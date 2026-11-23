package carp.dsp.core.application.execution.workspace

import dk.cachet.carp.analytics.domain.data.DataLocation
import dk.cachet.carp.analytics.domain.data.FileLocation


/**
 * Returns where this location points within the run workspace for the output [outputName] of the step
 * [stepName] at position [executionIndex] in the plan.
 *
 * Only [FileLocation]s are placed in the workspace; every other location is returned unchanged.
 */
fun DataLocation.resolve( executionIndex: Int, stepName: String, outputName: String ): DataLocation =
    when ( this )
    {
        is FileLocation -> resolve( executionIndex, stepName, outputName )
        else -> this
    }

/**
 * Returns this file location placed in the run workspace.
 *
 * An absolute path is returned as-is. A blank path becomes `steps/{stepDir}/outputs/{outputName}.{extension}`,
 * and a relative path is placed under `steps/{stepDir}/outputs/`.
 */
fun FileLocation.resolve( executionIndex: Int, stepName: String, outputName: String ): FileLocation =
    when
    {
        path.startsWith( "/" ) || path.matches( Regex( "^[A-Za-z]:.*" ) ) -> this
        path.isBlank() ->
        {
            val stepDir = WorkspacePathFormatter.formatStepDirName( executionIndex, stepName )
            val suffix = format.extension.takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
            copy( path = "steps/$stepDir/outputs/$outputName$suffix" )
        }
        else ->
        {
            val stepDir = WorkspacePathFormatter.formatStepDirName( executionIndex, stepName )
            copy( path = "steps/$stepDir/outputs/$path" )
        }
    }
