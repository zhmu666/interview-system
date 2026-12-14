package edu.interview.data.vision

import edu.interview.domain.model.NetworkProfile
import edu.interview.domain.model.PartitionMode
import edu.interview.vision.ActionScore
import edu.interview.vision.Pose
import edu.interview.vision.VisionResult
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class RemoteInferencePayload(
    val visionResult: VisionResult,
    val serverTotalMs: Double,
    val simulatedNetworkMs: Double,
    val uploadBytes: Int,
    val downloadBytes: Int
)

/**
 * Data/Vision: OkHttp WebSocket 长连接客户端，负责二进制切分帧收发与限速配置同步。
 */
class RemoteVisionClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val frameCounter = AtomicInteger(0)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<RemoteInferencePayload>>()
    private val pendingPings = ConcurrentHashMap<Long, CompletableFuture<Double>>()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var currentUrl: String = ""

    @Synchronized
    fun connect(baseHttpUrl: String, profile: NetworkProfile) {
        val wsUrl = toWsUrl(baseHttpUrl)
        if (webSocket != null && currentUrl == wsUrl) {
            sendConfig(profile)
            return
        }
        close()
        currentUrl = wsUrl

        val openFuture = CompletableFuture<Unit>()
        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    openFuture.complete(Unit)
                }

                override fun onMessage(ws: WebSocket, text: String) {
                    if (webSocket !== ws) return
                    val json = try {
                        JSONObject(text)
                    } catch (error: org.json.JSONException) {
                        onFailure(ws, error, null)
                        ws.cancel()
                        return
                    }
                    val type = json.optString("type", "")
                    if (type == "pong") {
                        val ts = json.optLong("client_ts_ns", 0L)
                        val pingFuture = pendingPings.remove(ts) ?: return
                        val rttMs = (android.os.SystemClock.elapsedRealtimeNanos() - ts) / 1e6
                        pingFuture.complete(rttMs)
                        return
                    }
                    if (type.isNotEmpty()) return
                    if (json.has("error")) {
                        val errMsg = json.optString("error", "服务端推理错误")
                        val error = IllegalStateException(errMsg)
                        if (json.has("frame_id")) {
                            pending.remove(json.optInt("frame_id", -1))?.completeExceptionally(error)
                        } else {
                            pending.values.forEach { it.completeExceptionally(error) }
                        }
                        return
                    }
                    val frameId = json.optInt("frame_id", -1)
                    val future = pending.remove(frameId) ?: return
                    try {
                        future.complete(parseResponse(json))
                    } catch (error: org.json.JSONException) {
                        future.completeExceptionally(error)
                    }
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    openFuture.completeExceptionally(t)
                    if (webSocket !== ws) return
                    pendingPings.values.forEach { it.completeExceptionally(t) }
                    pendingPings.clear()
                    pending.values.forEach { it.completeExceptionally(t) }
                    pending.clear()
                    webSocket = null
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    if (webSocket !== ws) return
                    webSocket = null
                    pending.values.forEach { it.cancel(true) }
                    pendingPings.values.forEach { it.cancel(true) }
                }
            }
        )
        try {
            openFuture.get(5, TimeUnit.SECONDS)
        } catch (error: Exception) {
            webSocket?.cancel()
            webSocket = null
            throw error
        }
        sendConfig(profile)
    }

    fun sendConfig(profile: NetworkProfile) {
        val ws = webSocket ?: return
        val msg = JSONObject()
            .put("type", "config")
            .put("network_profile", profile.wireName)
            .toString()
        ws.send(msg)
    }

    fun infer(
        mode: PartitionMode,
        rotationDeg: Int,
        payload: ByteArray,
        clientTimestampNs: Long
    ): RemoteInferencePayload {
        val ws = webSocket ?: error("WebSocket 尚未连接")
        val frameId = frameCounter.incrementAndGet()
        val packet = ByteBuffer.allocate(HEADER_SIZE + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
            put(1.toByte())
            put(mode.modeCode.toByte())
            putShort(rotationDeg.toShort())
            putInt(frameId)
            putLong(clientTimestampNs)
            put(payload)
        }.array()

        val future = CompletableFuture<RemoteInferencePayload>()
        pending[frameId] = future
        val sent = ws.send(packet.toByteString())
        if (!sent) {
            pending.remove(frameId)
            error("WebSocket 发送失败")
        }
        return try {
            future.get(8, TimeUnit.SECONDS)
        } finally {
            pending.remove(frameId)
        }
    }

    /**
     * 发送 JSON Ping 探针，测量当前端云 WebSocket 往返 RTT（ms）。
     */
    fun ping(baseHttpUrl: String, profile: NetworkProfile, timeoutMs: Long = 2000L): Double? {
        return runCatching {
            connect(baseHttpUrl, profile)
            val ws = webSocket ?: return null
            val ts = android.os.SystemClock.elapsedRealtimeNanos()
            val future = CompletableFuture<Double>()
            pendingPings[ts] = future
            val msg = JSONObject()
                .put("type", "ping")
                .put("client_ts_ns", ts)
                .toString()
            if (!ws.send(msg)) {
                pendingPings.remove(ts)
                return null
            }
            try {
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } finally {
                pendingPings.remove(ts)
            }
        }.getOrNull()
    }

    @Synchronized
    fun close() {
        pending.values.forEach { it.cancel(true) }
        pending.clear()
        pendingPings.values.forEach { it.cancel(true) }
        pendingPings.clear()
        webSocket?.close(1000, "closed")
        webSocket = null
        currentUrl = ""
    }

    private fun parseResponse(json: JSONObject): RemoteInferencePayload {
        val landmarksArr = json.optJSONArray("landmarks")
        val points = if (landmarksArr != null) {
            (0 until landmarksArr.length()).map { i ->
                val item = landmarksArr.getJSONArray(i)
                Triple(
                    item.getDouble(0).toFloat(),
                    item.getDouble(1).toFloat(),
                    item.getDouble(2).toFloat()
                )
            }
        } else {
            emptyList()
        }

        val actionsArr = json.optJSONArray("actions")
        val actions = if (actionsArr != null) {
            (0 until actionsArr.length()).map { i ->
                val obj = actionsArr.getJSONObject(i)
                ActionScore(obj.getString("name"), obj.getDouble("score").toFloat())
            }
        } else {
            emptyList()
        }

        val poseObj = json.optJSONObject("pose")
        val pose = poseObj?.let {
            Pose(
                yaw = it.getDouble("yaw"),
                pitch = it.getDouble("pitch"),
                roll = it.getDouble("roll")
            )
        }

        val result = VisionResult(
            points = points,
            actions = actions,
            pose = pose,
            inferenceMs = json.optDouble("m3_ms", 0.0),
            m4Ms = json.optDouble("m4_ms", 0.0),
            m5Ms = json.optDouble("m5_ms", 0.0)
        )
        return RemoteInferencePayload(
            visionResult = result,
            serverTotalMs = json.optDouble("server_total_ms", 0.0),
            simulatedNetworkMs = json.optDouble("simulated_network_ms", 0.0),
            uploadBytes = json.optInt("upload_bytes", 0),
            downloadBytes = json.optInt("download_bytes", 0)
        )
    }

    companion object {
        private const val HEADER_SIZE = 16

        fun toWsUrl(baseHttpUrl: String): String {
            val clean = baseHttpUrl.trim().trimEnd('/')
            val wsBase = when {
                clean.startsWith("https://") -> "wss://" + clean.removePrefix("https://")
                clean.startsWith("http://") -> "ws://" + clean.removePrefix("http://")
                else -> "ws://$clean"
            }
            return "$wsBase/ws/v1/vision"
        }
    }
}
