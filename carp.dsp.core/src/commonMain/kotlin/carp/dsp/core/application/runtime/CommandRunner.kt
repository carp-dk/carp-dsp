package carp.dsp.core.application.runtime

import carp.dsp.core.application.execution.RunPolicy
import carp.dsp.core.application.plan.CommandSpec

interface CommandRunner
{
    fun run( command: CommandSpec, policy: RunPolicy ): CommandResult
}
