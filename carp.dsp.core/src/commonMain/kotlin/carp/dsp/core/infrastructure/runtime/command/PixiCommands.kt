package carp.dsp.core.infrastructure.runtime.command

import carp.dsp.core.application.plan.CommandSpec
import carp.dsp.core.application.plan.ExpandedArg
import dk.cachet.carp.analytics.domain.environment.PixiEnvironmentDefinition

/**
 * Pure builder for pixi-related commands.
 *
 * P0: returns only CommandSpec (executable + args).
 * Pixi expects workingDirectory to be the project dir (pixi.toml); pass via CommandPolicy.
 */
class PixiCommands {

    fun install(features: List<String> = emptyList()): CommandSpec {
        val args = mutableListOf("install")
        if (features.isNotEmpty()) {
            args += "--features"
            args.addAll(features)
        }

        return CommandSpec(executable = "pixi", args = args.map { ExpandedArg.Literal(it) })
    }

    fun run(
        environment: PixiEnvironmentDefinition,
        exe: String,
        args: List<String> = emptyList()
    ): CommandSpec =
        CommandSpec(
            executable = "pixi",
            args = (listOf("run", "-e", environment.name, exe) + args).map { ExpandedArg.Literal(it) }
        )
}
