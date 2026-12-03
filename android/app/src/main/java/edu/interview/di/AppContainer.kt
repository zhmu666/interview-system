package edu.interview.di

import android.content.Context
import edu.interview.benchmark.BenchmarkControl
import edu.interview.capture.AudioCaptureManager
import edu.interview.data.adaptive.RuntimeStateMonitor
import edu.interview.data.audio.SherpaOnnxAsrRepository
import edu.interview.data.vision.LocalVisionRepository
import edu.interview.data.vision.PartitionedVisionRepository
import edu.interview.domain.repository.AsrRepository
import edu.interview.domain.repository.VisionRepository
import edu.interview.domain.usecase.AdaptivePartitionDecider
import edu.interview.domain.usecase.InterviewFeedbackEngine
import edu.interview.domain.usecase.MultimodalAligner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * DI: 协程调度器抽象，方便单元测试替换。
 */
data class AppDispatchers(
    val main: CoroutineDispatcher = Dispatchers.Main,
    val io: CoroutineDispatcher = Dispatchers.IO,
    val default: CoroutineDispatcher = Dispatchers.Default
)

/**
 * DI: 手动组合根，统一管理端侧视觉、切分路由、音频 ASR、多模态对齐与反馈引擎。
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val dispatchers = AppDispatchers()

    fun createVisionRepository(): VisionRepository = LocalVisionRepository(appContext)

    fun createPartitionedVisionRepository(): PartitionedVisionRepository =
        PartitionedVisionRepository(appContext)

    fun createAsrRepository(): AsrRepository = SherpaOnnxAsrRepository(appContext)

    fun createAudioCaptureManager(): AudioCaptureManager = AudioCaptureManager(appContext)

    fun createBenchmarkControl(): BenchmarkControl = BenchmarkControl(appContext)

    fun createMultimodalAligner(): MultimodalAligner = MultimodalAligner()

    fun createFeedbackEngine(): InterviewFeedbackEngine = InterviewFeedbackEngine()

    fun createRuntimeStateMonitor(): RuntimeStateMonitor = RuntimeStateMonitor(appContext)

    fun createAdaptiveDecider(): AdaptivePartitionDecider = AdaptivePartitionDecider()
}
