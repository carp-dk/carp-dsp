package carp.dsp.core.infrastructure.execution

import carp.dsp.core.application.execution.ArtefactStore
import carp.dsp.core.application.execution.RunPolicy
import carp.dsp.core.application.execution.StepLogRecorder
import carp.dsp.core.application.execution.StepRunner
import carp.dsp.core.application.execution.toResolvedStrings
import carp.dsp.core.application.execution.workspace.ExecutionWorkspace
import carp.dsp.core.application.execution.workspace.WorkspaceManager
import carp.dsp.core.application.plan.CommandSpec
import carp.dsp.core.application.plan.InTasksRun
import carp.dsp.core.application.plan.PlannedStep
import carp.dsp.core.application.runtime.CommandResult
import carp.dsp.core.application.runtime.CommandRunner
import carp.dsp.core.infrastructure.runtime.JvmCommandRunner
import dk.cachet.carp.analytics.application.exceptions.ArtefactCollectionException
import dk.cachet.carp.analytics.application.exceptions.ExecutionIOException
import dk.cachet.carp.analytics.application.execution.*
import dk.cachet.carp.common.application.UUID
import io.github.oshai.kotlinlogging.KotlinLogging
import java.nio.file.Path
import kotlin.time.Clock

/**
 * Runs a single [PlannedStep] against a live [ExecutionWorkspace].
 *
 * After the command finishes, [StepOutputValidator] is called to check declared outputs
 * against what actually exists on disk. Issues are returned on [StepRunResult] and the
 * step status may be escalated to FAILED when [OutputValidationPolicy.strictOutputs] is true.
 *
 * @param workspaceManager    Prepares per-step directories and resolves absolute paths.
 * @param commandRunner       The underlying OS-process driver.
 * @param options             Optional collaborators and policies.
 */
class CommandStepRunner(
    private val workspaceManager: WorkspaceManager,
    private val commandRunner: CommandRunner,
    private val artefactStore: ArtefactStore,
    private val options: Options = Options()
) : StepRunner {

    /**
     * Optional collaborators and policies used by [CommandStepRunner].
     */
    private val logger = KotlinLogging.logger {}

    data class Options(
        val artefactRecorder: ArtefactRecorder = FileSystemArtefactRecorder(),
        val logRecorder: StepLogRecorder = FileSystemStepLogRecorder(),
        val outputValidationPolicy: OutputValidationPolicy = OutputValidationPolicy.DEFAULT,
        val clock: Clock = Clock.System
    )

    /**
     * Runs [step] inside [workspace] according to [policy] and returns a complete [StepRunResult].
     *
     * Steps whose [PlannedStep.process] is not a [CommandSpec] are immediately failed with
     * [FailureKind.INFRASTRUCTURE] — they cannot be handled by this runner.
     */
    override fun run(
        step: PlannedStep,
        workspace: ExecutionWorkspace,
        policy: RunPolicy
    ): StepRunResult {
        // Ensure the step's input/output/log directories exist on disk.
        workspaceManager.prepareStepDirectories(workspace, step.metadata.id)

        return when (val process = step.process) {
            is CommandSpec -> runCommand(step, process, workspace, policy)
            is InTasksRun -> unsupportedProcess(step, process)
            else -> unsupportedProcess(step, step.process)
        }
    }

    // CommandSpec Execution (Template Method Pattern)

    /**
     * Template method for CommandSpec execution.
     *
     * Orchestrates: prepare → execute → validate → record
     */
    private fun runCommand(
        step: PlannedStep,
        spec: CommandSpec,
        workspace: ExecutionWorkspace,
        policy: RunPolicy
    ): StepRunResult {
        val startedAt = options.clock.now()
        val absWorkingDir = Path.of(workspace.executionRoot)

        logger.debug { "Command: ${spec.executable} ${spec.args.joinToString(" ")}" }
        // Step 1: Execute command, noting any write outside the step's own folder
        val (outcome, outsideWrites) = executeWatched(step, spec, workspace, policy, absWorkingDir)

        // Step 2: Validate outputs (post-execution check)
        val validation = validateOutputs(step, outcome.status, workspace)
        val finalStatus = validation?.forcedStatus ?: outcome.status
        val finalFailure = if (validation?.forcedStatus != null) validation.failure else outcome.failure

        // Step 3: Record artefacts (only if succeeded)
        val producedArtifacts = try {
            if (finalStatus == ExecutionStatus.SUCCEEDED && absWorkingDir != null) {
                options.artefactRecorder.recordArtefacts(step, absWorkingDir, artefactStore)
            } else {
                emptyList()
            }
        } catch (e: ExecutionIOException) {
            // Log issue but don't fail the step
            _pendingIssues[step.metadata.id] = listOf(
                ExecutionIssue(
                    stepMetadata = step.metadata,
                    kind = ExecutionIssueKind.ARTIFACT_COLLECTION_FAILED,
                    message = "Failed to record artifact: ${e.message}"
                )
            )
            emptyList()
        } catch (e: ArtefactCollectionException) {
            // Log issue but don't fail the step
            _pendingIssues[step.metadata.id] = listOf(
                ExecutionIssue(
                    stepMetadata = step.metadata,
                    kind = ExecutionIssueKind.ARTIFACT_COLLECTION_FAILED,
                    message = "Artifact metadata invalid: ${e.message}"
                )
            )
            emptyList()
        }

        // Step 4: Record logs (only if we have a result)  ← NEW
        val logRef: ResourceRef? = if (absWorkingDir != null) {
            options.logRecorder.recordLogs(step, outcome.commandResult, workspace)
        } else {
            null
        }

        // Step 5: Collect issues, keeping any artefact issue recorded above
        val validationIssues = validation?.issues ?: emptyList()
        _pendingIssues[step.metadata.id] =
            _pendingIssues[step.metadata.id].orEmpty() + validationIssues + listOfNotNull(outsideWrites)

        // Return final result
        return StepRunResult(
            stepMetadata = step.metadata,
            status = finalStatus,
            startedAt = startedAt,
            finishedAt = options.clock.now(),
            outputs = producedArtifacts,
            failure = finalFailure,
            detail = outcome.detail.copy(
                stdout = logRef ?: outcome.detail.stdout,
                stderr = null
            )
        )
    }

    // Command Execution

    /**
     * Internal result of command execution.
     *
     * Contains everything needed to create StepRunResult.
     */
    private data class CommandOutcome(
        val status: ExecutionStatus,
        val failure: StepFailure?,
        val detail: StepRunDetail,
        val commandResult: CommandResult
    )

    /** [executeCommand], plus the warning for files the step wrote outside its own folder. */
    private fun executeWatched(
        step: PlannedStep,
        spec: CommandSpec,
        workspace: ExecutionWorkspace,
        policy: RunPolicy,
        root: Path
    ): Pair<CommandOutcome, ExecutionIssue?> {
        val ownDir = workspace.stepDir(step.metadata.id)
        val before = RunRootWriteCheck.snapshot(root, ownDir)
        val outcome = executeCommand(step, spec, policy, root)
        val after = RunRootWriteCheck.snapshot(root, ownDir)
        return outcome to RunRootWriteCheck.issue(step.metadata, RunRootWriteCheck.writes(before, after))
    }

    /**
     * Execute the command and map result to status/failure/detail.
     */
    private fun executeCommand(
        step: PlannedStep,
        spec: CommandSpec,
        policy: RunPolicy,
        absWorkingDir: Path?
    ): CommandOutcome {
        // Run the command (with working directory if available)
        val result = if (absWorkingDir != null && commandRunner is JvmCommandRunner) {
            commandRunner.run(spec, policy, absWorkingDir)
        } else {
            commandRunner.run(spec, policy)
        }

        // Map exit code to status
        val status = if (result.timedOut || result.exitCode != 0) {
            ExecutionStatus.FAILED
        } else {
            ExecutionStatus.SUCCEEDED
        }

        // Create failure if needed
        val failure: StepFailure? = when {
            result.timedOut -> StepFailure(
                FailureKind.TIMEOUT,
                "Step '${step.metadata.name}' timed out after ${policy.timeoutMs} ms"
            )
            result.exitCode != 0 -> StepFailure(
                FailureKind.COMMAND_FAILED,
                "Step '${step.metadata.name}' " +
                        "exited with code ${result.exitCode} and command ${spec.executable} ${spec.args.joinToString(
                    " "
                )}"
            )
            else -> null
        }

        // Create run detail with human-readable output. The process runs in the run root,
        // so that is the working directory recorded (relative to the run root).
        val detail = StepRunDetail(
            command = listOf(spec.executable) + spec.args.toResolvedStrings(),
            workingDirectory = RUN_ROOT,
            exitCode = result.exitCode,
            stdout = inlineRef(result.stdout),
            stderr = inlineRef(result.stderr)
        )

        return CommandOutcome(status, failure, detail, result)
    }

    // Output Validation

    /**
     * Validate declared outputs against actual files on disk.
     *
     * Returns null if validation is skipped (not succeeded or no working dir).
     */
    private fun validateOutputs(
        step: PlannedStep,
        status: ExecutionStatus,
        workspace: ExecutionWorkspace
    ): ValidationResult? {
        if (status != ExecutionStatus.SUCCEEDED) return null
        val executionRoot = Path.of( workspace.executionRoot )
        val outputsDir = executionRoot.resolve( workspace.stepOutputsDir( step.metadata.id ) )
        return StepOutputValidator.validate(
            stepMetadata = step.metadata,
            executionRoot = executionRoot,
            outputsDir = outputsDir,
            bindings = step.bindings,
            policy = options.outputValidationPolicy
        )
    }

    // Issue Tracking

    private val _pendingIssues = mutableMapOf<UUID, List<ExecutionIssue>>()

    /**
     * Drain issues recorded during last execution of [stepId].
     *
     * Used by orchestrators to collect all issues from a run.
     */
    fun drainIssues(stepId: UUID): List<ExecutionIssue> =
        _pendingIssues.remove(stepId) ?: emptyList()

    // Unsupported Process Types

    /**
     * Called when step process type is not CommandSpec.
     *
     * Returns FAILED with clear INFRASTRUCTURE error.
     */
    private fun unsupportedProcess(step: PlannedStep, process: Any): StepRunResult {
        val startedAt = options.clock.now()
        return StepRunResult(
            stepMetadata = step.metadata,
            status = ExecutionStatus.FAILED,
            startedAt = startedAt,
            finishedAt = startedAt,
            outputs = emptyList(),
            failure = StepFailure(
                kind = FailureKind.INFRASTRUCTURE,
                message = "CommandStepRunner cannot handle process type " +
                        "'${process::class.simpleName}' for step '${step.metadata.name}'"
            )
        )
    }

    // Helpers

    /**
     * Create ResourceRef for inline stdout/stderr.
     *
     * For empty output, returns null (no log to record).
     * For non-empty, uses data: URI for inline storage.
     */
    private fun inlineRef(text: String): ResourceRef? =
        if (text.isBlank()) null
        else ResourceRef(
            kind = ResourceKind.URI,
            value = "data:text/plain,${text.trim()}"
        )

    private companion object {
        /** The run root, as a path relative to itself. */
        const val RUN_ROOT = "."
    }
}
