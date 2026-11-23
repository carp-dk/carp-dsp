package carp.dsp.core.application.plan

import carp.dsp.core.application.plan.ExecutionPlan
import carp.dsp.core.application.plan.PlanHasher
import carp.dsp.core.infrastructure.serialization.DspSerializer
import kotlinx.serialization.encodeToString
import java.security.MessageDigest

/**
 * SHA-256 based plan hasher.
 *
 * Lives in DSP (not core) because it uses Java's MessageDigest.
 * Keeps core/analytics completely MPP-compatible.
 */
class SHA256PlanHasher : PlanHasher {

    override fun hash(plan: ExecutionPlan): String {
        // 1. Canonicalize the plan (deterministic JSON)
        val canonical = canonicalizePlan(plan)

        // 2. Hash the canonical JSON
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(canonical.toByteArray(Charsets.UTF_8))

        // 3. Convert to hex string
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    private fun canonicalizePlan(plan: ExecutionPlan): String {
        // Serialize plan to JSON using DspSerializer
        return DspSerializer.json.encodeToString(plan)
    }
}
