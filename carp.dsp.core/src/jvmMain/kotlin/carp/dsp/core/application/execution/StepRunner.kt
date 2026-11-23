package carp.dsp.core.application.execution

import carp.dsp.core.application.execution.RunPolicy
import carp.dsp.core.application.execution.workspace.ExecutionWorkspace
import carp.dsp.core.application.plan.PlannedStep
import dk.cachet.carp.analytics.application.execution.StepRunResult


/**
 * Executes a single [PlannedStep].
 *
 * Implementations handle directory preparation, command execution, artefact recording,
 * and result collection.
 */
interface StepRunner {
    /**
     * Execute a single step and return complete result.
     *
     * @param step The step to execute
     * @param workspace The workspace containing all step directories
     * @param policy Controls timeouts, retries, and failure behaviour
     * @return Complete result with outputs, logs, and status
     */
    fun run(
        step: PlannedStep,
        workspace: ExecutionWorkspace,
        policy: RunPolicy = CommandPolicy()
    ): StepRunResult
}
