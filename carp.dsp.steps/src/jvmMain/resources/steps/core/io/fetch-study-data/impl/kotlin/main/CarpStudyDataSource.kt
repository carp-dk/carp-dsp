package carp.dsp.steps.data

import carp.dsp.core.application.DeploymentTarget
import carp.dsp.core.application.StudyDataRequest
import carp.dsp.core.application.StudyDataSource
import dk.cachet.carp.common.application.UUID
import dk.cachet.carp.common.application.data.Data
import dk.cachet.carp.common.application.data.DataType
import dk.cachet.carp.data.application.DataStreamBatch
import dk.cachet.carp.data.application.DataStreamId
import dk.cachet.carp.data.application.DataStreamSequence
import dk.cachet.carp.data.application.DataStreamService
import dk.cachet.carp.data.application.DataStreamStatus
import dk.cachet.carp.data.application.Measurement
import dk.cachet.carp.data.application.MutableDataStreamBatch
import dk.cachet.carp.data.application.MutableDataStreamSequence
import dk.cachet.carp.data.application.applyToTimestamp

/**
 * A [StudyDataSource] backed by CARP's data service.
 */
class CarpStudyDataSource(
    private val dataStreams: DataStreamService,
) : StudyDataSource
{
    /**
     * Returns measurements matching [request] for the specified [targets].
     *
     * Results are filtered by data type and time range. The upper time bound
     * is exclusive. Deployments with no data streams contribute nothing.
     */
    override suspend fun fetch(request: StudyDataRequest, targets: List<DeploymentTarget>): DataStreamBatch
    {
        // Empty means "no filter".
        val dataTypes = request.dataTypes.map { DataType.fromString(it) }.toSet().ifEmpty { null }

        // Resolve each target to its streams first, so a stream asked for twice is fetched once.
        val streams = linkedSetOf<DataStreamId>()
        groupByRole(targets).forEach { (role, deployments) ->
            deployments.forEach { deployment ->
                statusOrEmpty(deployment)
                    .filter { it.lastSequenceId != null }
                    .map { it.dataStream }
                    .filter { role == null || it.deviceRoleName == role }
                    .filter { dataTypes == null || it.dataType in dataTypes }
                    .forEach { streams.add(it) }
            }
        }

        val merged = MutableDataStreamBatch()
        streams.forEach { stream ->
            dataStreams.getDataStream(stream, fromSequenceId = 0)
                .sequences
                .flatMap { clipByTime(it, request.fromMs, request.toMs) }
                .forEach { merged.appendSequence(it) }
        }
        return merged
    }

    // The service throws when a deployment never opened streams; treat that as no data.
    private suspend fun statusOrEmpty(deployment: UUID): List<DataStreamStatus> =
        try { dataStreams.getDataStreamsStatus(deployment) }
        catch (_: IllegalArgumentException) { emptyList() }
}

/**
 * Groups deployment targets by device role.
 */
internal fun groupByRole(targets: List<DeploymentTarget>): Map<String?, Set<UUID>> =
    targets.groupBy({ it.deviceRoleName }, { it.studyDeploymentId })
        .mapValues { (_, deployments) -> deployments.toSet() }

private const val MICROS_PER_MILLI = 1000L

/**
 * Splits [sequence] into the contiguous runs of measurements that overlap `[fromMs, toMs)`.
 */
internal fun clipByTime(sequence: DataStreamSequence<*>, fromMs: Long?, toMs: Long?): List<DataStreamSequence<*>>
{
    if (fromMs == null && toMs == null) return listOf(sequence)

    val measurements = sequence.measurements
    val runs = mutableListOf<DataStreamSequence<*>>()
    var runStart = -1
    for (i in measurements.indices)
    {
        val keep = overlaps(measurements[i], sequence, fromMs, toMs)
        if (keep && runStart == -1) runStart = i
        if (!keep && runStart != -1)
        {
            runs += slice(sequence, runStart, i)
            runStart = -1
        }
    }
    if (runStart != -1) runs += slice(sequence, runStart, measurements.size)
    return runs
}

// A measurement is kept when its [start, end] overlaps [fromMs, toMs). Timestamps are microseconds.
private fun overlaps(measurement: Measurement<*>, sequence: DataStreamSequence<*>, fromMs: Long?, toMs: Long?): Boolean
{
    val startMs = sequence.syncPoint.applyToTimestamp(measurement.sensorStartTime) / MICROS_PER_MILLI
    val endMs = measurement.sensorEndTime
        ?.let { sequence.syncPoint.applyToTimestamp(it) / MICROS_PER_MILLI }
        ?: startMs
    return (fromMs == null || endMs >= fromMs) && (toMs == null || startMs < toMs)
}

private fun slice(sequence: DataStreamSequence<*>, from: Int, toExclusive: Int): DataStreamSequence<*> =
    MutableDataStreamSequence<Data>(
        sequence.dataStream,
        sequence.firstSequenceId + from,
        sequence.triggerIds,
        sequence.syncPoint,
    ).apply {
        appendMeasurements(sequence.measurements.subList(from, toExclusive))
    }
