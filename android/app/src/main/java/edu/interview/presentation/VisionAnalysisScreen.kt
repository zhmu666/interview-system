package edu.interview.presentation

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Size
import android.view.Choreographer
import android.view.View
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.interview.benchmark.BenchmarkControl
import edu.interview.benchmark.VisionMetricsRecorder
import edu.interview.di.AppContainer
import edu.interview.domain.repository.VisionRepository
import edu.interview.vision.ImagePreprocessor
import edu.interview.vision.VisionResult
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Presentation: 实时视觉分析、流式语音识别与面试反馈展示页面。
 */
@Composable
fun VisionAnalysisScreen(back: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val container = remember { AppContainer(context) }
    val viewModel: VisionViewModel = viewModel(factory = VisionViewModelFactory(container))
    val uiState by viewModel.uiState.collectAsState()

    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.setCameraRunning(true) else viewModel.onCameraPermissionDenied()
    }

    val audioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startAudioAndAsr() else viewModel.onAudioPermissionDenied()
    }

    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.onHostStop()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(onClick = back) { Text("返回首页") }
        Text("模拟面试实时分析与反馈", style = MaterialTheme.typography.titleLarge)

        Row {
            listOf("S1", "S2", "S3").forEach { item ->
                TextButton(onClick = { viewModel.selectScenario(item) }) {
                    Text(if (uiState.scenario == item) "[$item]" else item)
                }
            }
            TextButton(onClick = { viewModel.cycleRepeat() }) {
                Text("第${uiState.repeat}轮")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.startBenchmark() },
                enabled = uiState.cameraRunning
            ) {
                Text("开始5+60秒实验")
            }
            Button(onClick = { viewModel.stopBenchmark() }) {
                Text("中止实验")
            }
        }
        Text(uiState.benchStatus)

        if (uiState.cameraRunning) {
            CameraPreviewAndAnalyzer(
                owner = owner,
                mainExecutor = mainExecutor,
                visionRepository = remember { container.createVisionRepository() },
                benchmark = viewModel.benchmark,
                onResult = viewModel::onVisionFrame,
                onError = viewModel::onVisionError
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { cameraPermission.launch(Manifest.permission.CAMERA) },
                enabled = !uiState.cameraRunning
            ) {
                Text("开始视觉分析")
            }
            Button(
                onClick = { viewModel.setCameraRunning(false) },
                enabled = uiState.cameraRunning
            ) {
                Text("停止视觉分析")
            }
        }

        Text(uiState.visionMessage)
        if (uiState.visionTiming.isNotEmpty()) {
            Text(uiState.visionTiming)
        }
        uiState.latestVision?.pose?.let { pose ->
            Text("Yaw %.1f° / Pitch %.1f° / Roll %.1f°".format(pose.yaw, pose.pitch, pose.roll))
        }
        uiState.latestVision?.actions?.forEach { action ->
            Text("${action.name}: %.3f".format(action.score))
        }
        Text("面部动作系数不代表真实情绪或面试评分。")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { audioPermission.launch(Manifest.permission.RECORD_AUDIO) },
                enabled = !uiState.audioRunning
            ) {
                Text("开始录音与识别")
            }
            Button(
                onClick = { viewModel.stopAudioAndAsr() },
                enabled = uiState.audioRunning
            ) {
                Text("停止录音")
            }
        }
        Text(uiState.audioStatus)
        if (uiState.asrLatencyText.isNotEmpty()) {
            Text(uiState.asrLatencyText)
        }
        if (uiState.liveTranscript.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("实时语音转写", style = MaterialTheme.typography.labelLarge)
                    Text(uiState.liveTranscript)
                }
            }
        }

        if (uiState.activeAlerts.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("实时仪态与语速提示", style = MaterialTheme.typography.labelLarge)
                    uiState.activeAlerts.forEach { alert ->
                        Text("• ${alert.message}")
                    }
                }
            }
        }

        uiState.summary?.let { summary ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("本次模拟面试复盘汇总", style = MaterialTheme.typography.titleMedium)
                    Text("时长：%.1f 秒 | 有效字数：%d 字".format(summary.durationMs / 1000.0, summary.totalChars))
                    Text("平均语速：%.0f 字/分 | 人脸检出率：%.0f%%".format(summary.avgCharsPerMinute, summary.faceDetectedRate * 100))
                    Text("仪态偏离提醒次数：%d 次".format(summary.postureDeviationCount))
                    summary.observableActionNotes.forEach { note ->
                        Text("• $note")
                    }
                    if (summary.fullTranscript.isNotEmpty()) {
                        Text("完整转写：${summary.fullTranscript}")
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraPreviewAndAnalyzer(
    owner: LifecycleOwner,
    mainExecutor: Executor,
    visionRepository: VisionRepository,
    benchmark: BenchmarkControl,
    onResult: (VisionResult, String, String) -> Unit,
    onError: (String) -> Unit
) {
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp),
        factory = { ctx ->
            val container = FrameLayout(ctx)
            val preview = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FIT_CENTER
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
            val overlay = LandmarkOverlayView(ctx)
            container.addView(preview, FrameLayout.LayoutParams(-1, -1))
            container.addView(overlay, FrameLayout.LayoutParams(-1, -1))

            val executor = Executors.newSingleThreadExecutor()
            val alive = AtomicBoolean(true)
            var metrics: VisionMetricsRecorder? = null
            var provider: ProcessCameraProvider? = null
            var analysis: ImageAnalysis? = null
            var cameraPreview: Preview? = null
            var modelReady = false

            executor.execute {
                visionRepository.initialize()
                    .onSuccess {
                        modelReady = true
                        metrics = VisionMetricsRecorder(ctx)
                    }
                    .onFailure { err ->
                        mainExecutor.execute { onError("模型初始化失败：${err.message}") }
                    }
            }

            val future = ProcessCameraProvider.getInstance(ctx)
            var frameCount = 0L
            var firstStartNs = 0L
            var lastUptimeMs = -1L

            future.addListener({
                if (!alive.get()) return@addListener
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    check(cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                        "前置摄像头不可用"
                    }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val previewUseCase = Preview.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .build()
                        .also { it.setSurfaceProvider(preview.surfaceProvider) }
                    cameraPreview = previewUseCase

                    val analysisUseCase = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis = analysisUseCase

                    analysisUseCase.setAnalyzer(executor) { frame ->
                        val receivedNs = SystemClock.elapsedRealtimeNanos()
                        var bitmap: Bitmap? = null
                        try {
                            if (!alive.get() || !modelReady) return@setAnalyzer
                            if (firstStartNs == 0L) firstStartNs = receivedNs

                            val sourceTransform = ImageProxyTransformFactory()
                                .apply { isUsingRotationDegrees = true }
                                .getOutputTransform(frame)

                            bitmap = ImagePreprocessor.convert(frame)
                            val convertedNs = SystemClock.elapsedRealtimeNanos()

                            val timestampMs = maxOf(lastUptimeMs + 1, SystemClock.uptimeMillis())
                            lastUptimeMs = timestampMs

                            val value = visionRepository.analyzeFrame(bitmap, timestampMs).getOrThrow()
                            val inferredNs = SystemClock.elapsedRealtimeNanos()
                            frameCount++

                            val fps = frameCount * 1e9 / (inferredNs - firstStartNs)
                            val conversionMs = (convertedNs - receivedNs) / 1e6
                            val inferenceMs = (inferredNs - convertedNs) / 1e6
                            val processingMs = (inferredNs - receivedNs) / 1e6
                            val width = bitmap.width
                            val height = bitmap.height
                            val cameraTs = frame.imageInfo.timestamp
                            val faceDetected = value.points.isNotEmpty()

                            benchmark.dimensions(
                                pw = frame.width,
                                ph = frame.height,
                                bw = width,
                                bh = height,
                                angle = frame.imageInfo.rotationDegrees
                            )

                            if (!benchmark.isRunning()) {
                                metrics?.record(
                                    timestamp = timestampMs,
                                    conversionMs = conversionMs,
                                    inferenceMs = inferenceMs,
                                    totalMs = processingMs,
                                    faceDetected = faceDetected,
                                    width = width,
                                    height = height,
                                    fps = fps
                                )
                            }

                            mainExecutor.execute {
                                if (!alive.get()) return@execute
                                val targetTransform = preview.outputTransform
                                if (targetTransform != null) {
                                    val points = value.points
                                        .flatMap { listOf(it.first * width, it.second * height) }
                                        .toFloatArray()
                                    CoordinateTransform(sourceTransform, targetTransform).mapPoints(points)
                                    overlay.points = points
                                    overlay.invalidate()
                                }

                                val msg = if (faceDetected) {
                                    "检测到 ${value.points.size} 个关键点（最多一脸）"
                                } else {
                                    "未检测到人脸"
                                }

                                Choreographer.getInstance().postFrameCallback {
                                    if (!alive.get()) return@postFrameCallback
                                    val renderedNs = SystemClock.elapsedRealtimeNanos()
                                    val e2eMs = (renderedNs - receivedNs) / 1e6
                                    val timeText = "转换 %.1fms / 推理 %.1fms / 处理 %.1fms / 端到端 %.1fms / FPS %.1f"
                                        .format(conversionMs, inferenceMs, processingMs, e2eMs, fps)
                                    onResult(value, msg, timeText)
                                    benchmark.record(
                                        receiveNs = receivedNs,
                                        inferredNs = inferredNs,
                                        renderedNs = renderedNs,
                                        cameraTimestampNs = cameraTs,
                                        conversionMs = conversionMs,
                                        inferenceMs = value.inferenceMs,
                                        m4Ms = value.m4Ms,
                                        m5Ms = value.m5Ms,
                                        faceDetected = faceDetected,
                                        failed = false,
                                        width = width,
                                        height = height
                                    )
                                }
                            }
                        } catch (e: Exception) {
                            benchmark.record(
                                receiveNs = receivedNs,
                                inferredNs = SystemClock.elapsedRealtimeNanos(),
                                renderedNs = -1L,
                                cameraTimestampNs = frame.imageInfo.timestamp,
                                conversionMs = Double.NaN,
                                inferenceMs = Double.NaN,
                                m4Ms = Double.NaN,
                                m5Ms = Double.NaN,
                                faceDetected = false,
                                failed = true,
                                width = frame.width,
                                height = frame.height
                            )
                            mainExecutor.execute {
                                if (alive.get()) onError("分析失败：${e.message}")
                            }
                        } finally {
                            bitmap?.recycle()
                            frame.close()
                        }
                    }

                    cameraProvider.bindToLifecycle(
                        owner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        previewUseCase,
                        analysisUseCase
                    )
                } catch (e: Exception) {
                    onError("摄像头失败：${e.message}")
                }
            }, mainExecutor)

            container.tag = {
                alive.set(false)
                analysis?.clearAnalyzer()
                provider?.let { p ->
                    cameraPreview?.let { p.unbind(it) }
                    analysis?.let { p.unbind(it) }
                }
                executor.execute {
                    visionRepository.release()
                    metrics?.close()
                }
                executor.shutdown()
            }
            container
        },
        onRelease = { view ->
            @Suppress("UNCHECKED_CAST")
            (view.tag as? (() -> Unit))?.invoke()
        }
    )
}

private class LandmarkOverlayView(context: Context) : View(context) {
    var points: FloatArray = FloatArray(0)
    private val paint = Paint().apply {
        color = Color.GREEN
        strokeWidth = 3f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPoints(points, paint)
    }
}
