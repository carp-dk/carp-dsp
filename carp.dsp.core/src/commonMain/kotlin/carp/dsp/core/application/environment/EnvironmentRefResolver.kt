package carp.dsp.core.application.environment

import carp.dsp.core.application.plan.CondaEnvironmentRef
import carp.dsp.core.application.plan.EnvironmentRef
import carp.dsp.core.application.plan.PixiEnvironmentRef
import carp.dsp.core.application.plan.PlanIssue
import carp.dsp.core.application.plan.PlanIssueSeverity
import carp.dsp.core.application.plan.REnvironmentRef
import carp.dsp.core.application.plan.SystemEnvironmentRef
import dk.cachet.carp.analytics.domain.environment.CondaEnvironmentDefinition
import dk.cachet.carp.analytics.domain.environment.EnvironmentDefinition
import dk.cachet.carp.analytics.domain.environment.PixiEnvironmentDefinition
import dk.cachet.carp.analytics.domain.environment.REnvironmentDefinition
import dk.cachet.carp.analytics.domain.environment.SystemEnvironmentDefinition
import dk.cachet.carp.analytics.domain.workflow.Step
import dk.cachet.carp.common.application.UUID

/**
 * Resolves environment definitions to polymorphic EnvironmentRef implementations.
 */
class EnvironmentRefResolver {

    fun resolveEnvironments(
        steps: List<Step>,
        definitions: Map<UUID, EnvironmentDefinition>,
        issues: MutableList<PlanIssue>
    ): Map<UUID, EnvironmentRef> {
        val resolved = mutableMapOf<UUID, EnvironmentRef>()
        val uniqueEnvIds = steps.map { it.environmentId }.distinct()

        for (envId in uniqueEnvIds) {
            val definition = definitions[envId]
            if (definition == null) {
                // One issue per referencing step, so each names the step to fix.
                steps.filter { it.environmentId == envId }.forEach { step ->
                    issues.add(
                        PlanIssue(
                            severity = PlanIssueSeverity.ERROR,
                            code = "MISSING_ENVIRONMENT_DEFINITION",
                            message = "Step '${step.metadata.name}' uses environment '$envId', " +
                                "which the workflow does not define.",
                            stepId = step.metadata.id
                        )
                    )
                }
            } else {
                val envRef = createEnvironmentRef(envId, definition)
                if (envRef != null) {
                    resolved[envId] = envRef
                } else {
                    issues.add(
                        PlanIssue(
                            severity = PlanIssueSeverity.ERROR,
                            code = "UNSUPPORTED_ENVIRONMENT_KIND",
                            message = "Environment '$envId' has unsupported kind.",
                            stepId = null
                        )
                    )
                }
            }
        }

        return resolved
    }

    private fun createEnvironmentRef(
        envId: UUID,
        definition: EnvironmentDefinition
    ): EnvironmentRef? {
        val id = envId.toString()

        return when (definition) {
            is CondaEnvironmentDefinition -> {
                CondaEnvironmentRef(
                    id = id,
                    name = definition.name,
                    dependencies = definition.dependencies,
                    channels = definition.channels,
                    pythonVersion = definition.pythonVersion
                )
            }
            is PixiEnvironmentDefinition -> {
                PixiEnvironmentRef(
                    id = id,
                    name = definition.name,
                    dependencies = definition.dependencies,
                    pythonVersion = definition.pythonVersion,
                    channels = definition.channels,
                    lockFile = definition.lockFile,
                )
            }
            is REnvironmentDefinition -> {
                REnvironmentRef(
                    id = id,
                    name = definition.name,
                    rVersion = definition.rVersion,
                    rPackages = definition.rPackages,
                    renvLockFile = definition.renvLockFile,
                    installationPath = definition.installationPath,
                    dependencies = definition.dependencies,
                    environmentVariables = definition.environmentVariables
                )
            }
            is SystemEnvironmentDefinition -> {
                SystemEnvironmentRef(
                    id = id,
                    dependencies = definition.dependencies
                )
            }
            else -> null
        }
    }
}
