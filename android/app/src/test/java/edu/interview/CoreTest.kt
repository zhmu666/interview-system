package edu.interview

import edu.interview.capture.RecordingState
import edu.interview.data.vision.RemoteVisionClient
import edu.interview.domain.model.AlertType
import edu.interview.domain.model.AlignedWindowSample
import edu.interview.domain.model.AsrSegment
import edu.interview.domain.model.PartitionMode
import edu.interview.domain.model.RuntimeTelemetry
import edu.interview.domain.model.VisionFrameSample
import edu.interview.domain.usecase.AdaptivePartitionDecider
import edu.interview.domain.usecase.AudioPreprocessor
import edu.interview.domain.usecase.InterviewFeedbackEngine
import edu.interview.domain.usecase.MultimodalAligner
import edu.interview.vision.ActionScore
import edu.interview.vision.BlendshapeExtractor
import edu.interview.vision.HeadPoseEstimator
import edu.interview.vision.Pose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class CoreTest {

    private fun matrix(yaw: Double, pitch: Double, roll: Double): FloatArray {
        val a = Math.toRadians(yaw)
        val b = Math.toRadians(pitch)
        val c = Math.toRadians(roll)
        val cy = cos(a)
        val sy = sin(a)
        val cp = cos(b)
        val sp = sin(b)
        val cr = cos(c)
        val sr = sin(c)
        return floatArrayOf(
            (cr * cy).toFloat(), (sr * cy).toFloat(), (-sy).toFloat(), 0f,
            (cr * sy * sp - sr * cp).toFloat(), (sr * sy * sp + cr * cp).toFloat(), (cy * sp).toFloat(), 0f,
            (cr * sy * cp + sr * sp).toFloat(), (sr * sy * cp - cr * sp).toFloat(), (cy * cp).toFloat(), 0f,
            0f, 0f, 0f, 1f
        )
    }

    @Test
    fun pose_decomposesEulerAnglesCorrectly() {
        val cases = listOf(
            Triple(0.0, 0.0, 0.0),
            Triple(30.0, 20.0, -15.0),
            Triple(-30.0, -20.0, 15.0)
        )
        for ((y, p, r) in cases) {
            val pose = HeadPoseEstimator.estimate(matrix(y, p, r))!!
            assertEquals(y, pose.yaw, 0.001)
            assertEquals(p, pose.pitch, 0.001)
            assertEquals(r, pose.roll, 0.001)
        }
    }

    @Test
    fun pose_returnsNullForInvalidMatrix() {
        assertNull(HeadPoseEstimator.estimate(FloatArray(16)))
        assertNull(HeadPoseEstimator.estimate(floatArrayOf(Float.NaN)))
    }

    @Test
    fun blendshapes_filtersNaNAndReturnsTop5() {
        val scores = (0..8).map { ActionScore("b$it", it / 10f) } + ActionScore("bad", Float.NaN)
        val top = BlendshapeExtractor.top(scores)
        assertEquals(5, top.size)
        assertEquals("b8", top[0].name)
    }

    @Test
    fun audioState_preventsConcurrentStart() {
        val state = RecordingState()
        assertTrue(state.start())
        assertFalse(state.start())
        state.stop()
        assertFalse(state.running())
        assertTrue(state.start())
    }

    @Test
    fun audioPreprocessor_convertsPcm16AndResamples() {
        // 0x00, 0x40 => 16384 => 0.5f; 0x00, 0xC0 => -16384 => -0.5f
        val pcm = byteArrayOf(0x00, 0x40, 0x00, 0xC0.toByte())
        val floats = AudioPreprocessor.pcm16ToFloat(pcm)
        assertEquals(2, floats.size)
        assertEquals(0.5f, floats[0], 0.001f)
        assertEquals(-0.5f, floats[1], 0.001f)

        val resampled = AudioPreprocessor.resampleLinear(floats, sourceRateHz = 8000, targetRateHz = 16000)
        assertEquals(4, resampled.size)
    }

    @Test
    fun multimodalAligner_alignsVisionAndAsrInWindow() {
        val aligner = MultimodalAligner()
        aligner.recordVision(
            VisionFrameSample(
                timestampMs = 1200L,
                faceDetected = true,
                pose = Pose(yaw = 5.0, pitch = -4.0, roll = 1.0),
                actions = listOf(ActionScore("eyeBlinkLeft", 0.2f))
            )
        )
        aligner.recordAsr(
            AsrSegment(startMs = 1000L, endMs = 1800L, text = "各位考官好，", isFinal = true, latencyMs = 25.0)
        )

        val window = aligner.alignWindow(nowMs = 2000L, windowMs = 1000L)
        assertEquals(1.0, window.faceRate, 0.001)
        assertEquals(5.0, window.avgYaw!!, 0.001)
        assertEquals("各位考官好，", window.transcriptText)
        assertEquals(300.0, window.charsPerMinute, 0.1)

        val summary = aligner.buildSummary(sessionStartMs = 1000L, sessionEndMs = 3000L, postureDeviationCount = 1)
        assertEquals(5, summary.totalChars)
        assertEquals(2, summary.timeline.size)
        assertEquals(1, summary.postureDeviationCount)
    }

    @Test
    fun feedbackEngine_triggersPostureAndSpeechRateAlerts() {
        val engine = InterviewFeedbackEngine()
        val w1 = AlignedWindowSample(
            windowStartMs = 0L,
            windowEndMs = 1000L,
            avgYaw = 0.0,
            avgPitch = -18.0,
            avgRoll = 0.0,
            faceRate = 1.0,
            topActions = emptyList(),
            transcriptText = "",
            charsPerMinute = 0.0
        )
        assertTrue(engine.evaluate(w1).isEmpty())

        val w2 = w1.copy(
            windowStartMs = 1600L,
            windowEndMs = 2600L,
            transcriptText = "今天我来谈谈看法",
            charsPerMinute = 320.0
        )
        val alerts = engine.evaluate(w2)
        val types = alerts.map { it.type }.toSet()
        assertTrue(AlertType.POSTURE_PITCH_LOW in types)
        assertTrue(AlertType.SPEECH_TOO_FAST in types)
        assertEquals(1, engine.postureDeviationCount)
    }

    @Test
    fun remoteVisionClient_convertsHttpToWsUrl() {
        assertEquals(
            "ws://192.168.1.10:8000/ws/v1/vision",
            RemoteVisionClient.toWsUrl("http://192.168.1.10:8000/")
        )
        assertEquals(
            "wss://api.example.com/ws/v1/vision",
            RemoteVisionClient.toWsUrl("https://api.example.com")
        )
    }

    @Test
    fun adaptiveDecider_offloadsOnLowBatteryAndFallsBackOnWeakNetwork() {
        val decider = AdaptivePartitionDecider()
        val goodLowBat = RuntimeTelemetry(
            timestampMs = 1000L,
            networkAvailable = true,
            rttMs = 65.0,
            batteryPct = 18,
            isCharging = false,
            thermalStatus = 0,
            localAvgMs = 30.0
        )
        assertNull(decider.decide(PartitionMode.LOCAL_ALL, goodLowBat))
        val offload = decider.decide(
            PartitionMode.LOCAL_ALL,
            goodLowBat.copy(timestampMs = 3000L)
        )
        assertEquals(PartitionMode.SPLIT_AFTER_M2, offload?.toMode)

        // Within 5s cooldown, weak network streak=2 still triggers emergency fallback
        val weak = goodLowBat.copy(timestampMs = 4000L, rttMs = 220.0)
        assertNull(decider.decide(PartitionMode.SPLIT_AFTER_M2, weak))
        val fallback = decider.decide(
            PartitionMode.SPLIT_AFTER_M2,
            weak.copy(timestampMs = 5000L)
        )
        assertEquals(PartitionMode.LOCAL_ALL, fallback?.toMode)
    }
}
