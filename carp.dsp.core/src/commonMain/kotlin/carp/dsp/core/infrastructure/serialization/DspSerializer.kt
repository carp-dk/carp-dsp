package carp.dsp.core.infrastructure.serialization

import carp.dsp.core.application.plan.CommandSpec
import carp.dsp.core.application.plan.InTasksRun
import carp.dsp.core.application.plan.TasksRun
import dk.cachet.carp.analytics.infrastructure.serialization.CoreAnalyticsSerializer
import dk.cachet.carp.common.infrastructure.serialization.CLASS_DISCRIMINATOR
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass


/**
 * Serializers for the analytics core types plus the runtime types CARP-DSP adds, such as execution plans.
 */
object DspSerializer
{
    val module: SerializersModule = SerializersModule {
        include( CoreAnalyticsSerializer.module )
        polymorphic( TasksRun::class ) {
            subclass( InTasksRun::class )
            subclass( CommandSpec::class )
        }
    }

    val json: Json = Json {
        serializersModule = module
        classDiscriminator = CLASS_DISCRIMINATOR
        encodeDefaults = true
        ignoreUnknownKeys = true
    }
}
