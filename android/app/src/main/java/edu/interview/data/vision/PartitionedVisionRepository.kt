package edu.interview.data.vision

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import edu.interview.domain.model.NetworkProfile
import edu.interview.domain.model.PartitionFrameResult
import edu.interview.domain.model.PartitionMode
import edu.interview.vision.FaceLandmarkerProcessor
import edu.interview.vision.ImagePreprocessor
import edu.interview.vision.RawVisionFeatures
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Data/Vision: Part B 切分路由执行器。
 * 按当前 PartitionMode 路由本地全量、远程全量、M2后切分或 M3后切分执行路径。
 */
class PartitionedVisionRepository(private val context: Context) {

    @Volatile
    private var processor: FaceLandmarkerProcessor? = null
    private val remoteClient = RemoteVisionClient()

    @Volatile
    var serverBaseUrl: String = "http://10.0.2.2:8000"

    @Volatile
    var partitionMode: PartitionMode = PartitionMode.LOCAL_ALL

    @Volatile
    var networkProfile: NetworkProfile = NetworkProfile.UNLIMITED

    fun initialize(): Result<Unit> = runCatching {
        if (processor == null) {
            processor = FaceLandmarkerProcessor(context)
        }
    }

    fun updateNetworkConfig(
        baseUrl: String,
        mode: PartitionMode,
        profile: NetworkProfile,
        keepAlive: Boolean = false
    ) {
        serverBaseUrl = baseUrl
        partitionMode = mode
        networkProfile = profile
        if (mode != PartitionMode.LOCAL_ALL || keepAlive) {
            runCatching { remoteClient.connect(baseUrl, profile) }
        }
    }

    fun probeRttMs(): Double? {
        return remoteClient.ping(serverBaseUrl, networkProfile)
    }

    fun analyzeProxy(frame: ImageProxy, uptimeMs: Long): Result<PartitionFrameResult> = runCatching {
        val mode = partitionMode
        val profile = networkProfile
        val startNs = SystemClock.elapsedRealtimeNanos()
        var tempBitmap: Bitmap? = null

        try {
            when (mode) {
                PartitionMode.LOCAL_ALL -> {
                    val active = processor ?: error("本地推理模型尚未初始化")
                    tempBitmap = ImagePreprocessor.convert(frame)
                    val convertedNs = SystemClock.elapsedRealtimeNanos()
                    val result = active.process(tempBitmap, uptimeMs)
                    val inferredNs = SystemClock.elapsedRealtimeNanos()
                    PartitionFrameResult(
                        visionResult = result,
                        mode = mode,
                        networkProfile = profile,
                        localConversionMs = (convertedNs - startNs) / 1e6,
                        localInferenceMs = (inferredNs - convertedNs) / 1e6,
                        networkRoundtripMs = 0.0,
                        remoteComputeMs = 0.0,
                        simulatedNetworkMs = 0.0,
                        uploadBytes = 0,
                        downloadBytes = 0,
                        outputWidth = tempBitmap.width,
                        outputHeight = tempBitmap.height
                    )
                }

                PartitionMode.REMOTE_ALL -> {
                    remoteClient.connect(serverBaseUrl, profile)
                    val raw = frame.toBitmap()
                    tempBitmap = raw
                    val jpeg = encodeJpeg(raw, quality = 95)
                    val encodedNs = SystemClock.elapsedRealtimeNanos()
                    val remote = remoteClient.infer(
                        mode = mode,
                        rotationDeg = frame.imageInfo.rotationDegrees,
                        payload = jpeg,
                        clientTimestampNs = startNs
                    )
                    val doneNs = SystemClock.elapsedRealtimeNanos()
                    val rot = frame.imageInfo.rotationDegrees
                    val outW = if (rot == 90 || rot == 270) raw.height else raw.width
                    val outH = if (rot == 90 || rot == 270) raw.width else raw.height
                    PartitionFrameResult(
                        visionResult = remote.visionResult,
                        mode = mode,
                        networkProfile = profile,
                        localConversionMs = (encodedNs - startNs) / 1e6,
                        localInferenceMs = 0.0,
                        networkRoundtripMs = (doneNs - encodedNs) / 1e6,
                        remoteComputeMs = remote.serverTotalMs,
                        simulatedNetworkMs = remote.simulatedNetworkMs,
                        uploadBytes = remote.uploadBytes,
                        downloadBytes = remote.downloadBytes,
                        outputWidth = outW,
                        outputHeight = outH
                    )
                }

                PartitionMode.SPLIT_AFTER_M2 -> {
                    remoteClient.connect(serverBaseUrl, profile)
                    tempBitmap = ImagePreprocessor.convert(frame)
                    val jpeg = encodeJpeg(tempBitmap, quality = 70)
                    val encodedNs = SystemClock.elapsedRealtimeNanos()
                    val remote = remoteClient.infer(
                        mode = mode,
                        rotationDeg = 0,
                        payload = jpeg,
                        clientTimestampNs = startNs
                    )
                    val doneNs = SystemClock.elapsedRealtimeNanos()
                    PartitionFrameResult(
                        visionResult = remote.visionResult,
                        mode = mode,
                        networkProfile = profile,
                        localConversionMs = (encodedNs - startNs) / 1e6,
                        localInferenceMs = 0.0,
                        networkRoundtripMs = (doneNs - encodedNs) / 1e6,
                        remoteComputeMs = remote.serverTotalMs,
                        simulatedNetworkMs = remote.simulatedNetworkMs,
                        uploadBytes = remote.uploadBytes,
                        downloadBytes = remote.downloadBytes,
                        outputWidth = tempBitmap.width,
                        outputHeight = tempBitmap.height
                    )
                }

                PartitionMode.SPLIT_AFTER_M3 -> {
                    remoteClient.connect(serverBaseUrl, profile)
                    val active = processor ?: error("本地推理模型尚未初始化")
                    tempBitmap = ImagePreprocessor.convert(frame)
                    val convertedNs = SystemClock.elapsedRealtimeNanos()
                    val rawFeatures = active.extractRawFeatures(tempBitmap, uptimeMs)
                    val serialized = serializeFeatures(rawFeatures)
                    val localDoneNs = SystemClock.elapsedRealtimeNanos()
                    val remote = remoteClient.infer(
                        mode = mode,
                        rotationDeg = 0,
                        payload = serialized,
                        clientTimestampNs = startNs
                    )
                    val doneNs = SystemClock.elapsedRealtimeNanos()
                    PartitionFrameResult(
                        visionResult = remote.visionResult,
                        mode = mode,
                        networkProfile = profile,
                        localConversionMs = (convertedNs - startNs) / 1e6,
                        localInferenceMs = (localDoneNs - convertedNs) / 1e6,
                        networkRoundtripMs = (doneNs - localDoneNs) / 1e6,
                        remoteComputeMs = remote.serverTotalMs,
                        simulatedNetworkMs = remote.simulatedNetworkMs,
                        uploadBytes = remote.uploadBytes,
                        downloadBytes = remote.downloadBytes,
                        outputWidth = tempBitmap.width,
                        outputHeight = tempBitmap.height
                    )
                }
            }
        } finally {
            tempBitmap?.recycle()
        }
    }

    fun release() {
        processor?.close()
        processor = null
        remoteClient.close()
    }

    private fun encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    private fun serializeFeatures(features: RawVisionFeatures): ByteArray {
        val root = JSONObject()
        val landmarks = JSONArray()
        features.points.forEach { (x, y, z) ->
            landmarks.put(JSONArray().put(x.toDouble()).put(y.toDouble()).put(z.toDouble()))
        }
        val blendshapes = JSONArray()
        features.rawBlendshapes.forEach { action ->
            blendshapes.put(
                JSONObject()
                    .put("name", action.name)
                    .put("score", action.score.toDouble())
            )
        }
        root.put("landmarks", landmarks)
        root.put("blendshapes", blendshapes)
        features.matrix?.let { mat ->
            val matArr = JSONArray()
            mat.forEach { v -> matArr.put(v.toDouble()) }
            root.put("matrix", matArr)
        }
        return root.toString().toByteArray(Charsets.UTF_8)
    }
}
