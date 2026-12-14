package edu.interview

import edu.interview.domain.model.AsrSegment
import edu.interview.domain.model.PartitionMode
import edu.interview.domain.model.RuntimeTelemetry
import edu.interview.domain.usecase.AdaptivePartitionDecider
import edu.interview.domain.usecase.MultimodalAligner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeliveryTest {
    private val local = PartitionMode.LOCAL_ALL
    private val split = PartitionMode.SPLIT_AFTER_M2
    private val lowPower = RuntimeTelemetry(1000L, true, 60.0, 23, false, 0, 31.0)

    @Test
    fun outageOverridesCooldown() {
        val policy = AdaptivePartitionDecider()
        assertNull(policy.decide(local, lowPower))
        assertEquals(split, policy.decide(local, lowPower.copy(timestampMs = 3000))?.toMode)
        assertEquals(local, policy.decide(split, lowPower.copy(timestampMs = 3100, networkAvailable = false))?.toMode)
        assertNull(policy.decide(local, lowPower.copy(timestampMs = 4100)))
        assertNull(policy.decide(local, lowPower.copy(timestampMs = 6100)))
        assertEquals(split, policy.decide(local, lowPower.copy(timestampMs = 8100))?.toMode)
    }

    @Test
    fun equalityAtRttThresholdDoesNotSwitch() {
        val policy = AdaptivePartitionDecider()
        repeat(3) { assertNull(policy.decide(local, lowPower.copy(rttMs = 110.0))) }
        repeat(3) { assertNull(policy.decide(split, lowPower.copy(rttMs = 160.0))) }
    }

    @Test
    fun noOffloadOnHealthyDeviceOrWithoutProbe() {
        val policy = AdaptivePartitionDecider()
        repeat(3) { assertNull(policy.decide(local, lowPower.copy(isCharging = true))) }
        repeat(3) { assertNull(policy.decide(local, lowPower.copy(rttMs = null))) }
    }

    @Test
    fun segmentEndingOnBoundaryIsCountedOnce() {
        val aligner = MultimodalAligner()
        aligner.recordAsr(AsrSegment(1100, 2000, "你好", true, 12.0))
        val timeline = aligner.buildSummary(1000, 3000, 0).timeline
        assertEquals(listOf("你好", ""), timeline.map { it.transcriptText })
    }
}
