package edu.interview.benchmark

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.SystemClock
import edu.interview.domain.model.NetworkProfile
import edu.interview.domain.model.PartitionMode
import edu.interview.domain.model.PartitionSwitchEvent
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Data/Benchmark: 控制“5 秒预热 + 60 秒正式测量”的基准采集周期，
 * 记录端侧耗时、端到端渲染延迟以及 Part B 切分/网络/流量成本。
 */
class BenchmarkControl(private val context: Context) {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var writer: BufferedWriter? = null
    private var switchWriter: BufferedWriter? = null
    private var proxyW = 0
    private var proxyH = 0
    private var bitmapW = 0
    private var bitmapH = 0
    private var rotation = 0
    private var thermalBefore = -1
    private var startNs = 0L
    private var previousResultNs = 0L
    private var writtenFrames = 0
    private var runId = ""
    private var scenario = ""
    private var repeat = 1
    private var partitionMode = PartitionMode.LOCAL_ALL
    private var networkProfile = NetworkProfile.UNLIMITED
    private var folder: File? = null
    private var metadata = JSONObject()

    @Volatile
    var status: String = "实验未开始"
        private set

    @Synchronized
    fun isRunning(): Boolean = writer != null

    @Synchronized
    fun start(
        scene: String,
        repeatCount: Int,
        mode: PartitionMode = PartitionMode.LOCAL_ALL,
        profile: NetworkProfile = NetworkProfile.UNLIMITED
    ) {
        check(writer == null) { "已有实验正在运行" }
        scenario = scene
        repeat = repeatCount
        partitionMode = mode
        networkProfile = profile
        runId = "${mode.name}_${profile.wireName}_${scene}_${repeatCount}_${UUID.randomUUID()}"
        val runFolder = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), runId).apply {
            mkdirs()
        }
        folder = runFolder
        metadata = JSONObject()
        startNs = SystemClock.elapsedRealtimeNanos()
        previousResultNs = 0L
        writtenFrames = 0
        proxyW = 0
        proxyH = 0
        bitmapW = 0
        bitmapH = 0
        thermalBefore = queryThermalStatus()

        val csvWriter = File(runFolder, "vision_frames.csv").bufferedWriter()
        val swWriter = File(runFolder, "partition_switches.csv").bufferedWriter()
        writer = csvWriter
        switchWriter = swWriter
        ioExecutor.execute {
            csvWriter.write(CSV_HEADER)
            csvWriter.flush()
            swWriter.write("timestamp_ns,from_mode,to_mode,reason,rtt_ms,battery_pct\n")
            swWriter.flush()
        }
        writeMetadata(complete = false)
        status = "预热5秒 → 测量60秒：$runId"
    }

    @Synchronized
    fun dimensions(pw: Int, ph: Int, bw: Int, bh: Int, angle: Int) {
        if (writer == null) return
        if (proxyW != pw || proxyH != ph || bitmapW != bw || bitmapH != bh || rotation != angle) {
            proxyW = pw
            proxyH = ph
            bitmapW = bw
            bitmapH = bh
            rotation = angle
            writeMetadata(complete = false)
        }
    }

    @Synchronized
    fun recordSwitch(event: PartitionSwitchEvent) {
        val currentSwitchWriter = switchWriter ?: return
        val tsNs = SystemClock.elapsedRealtimeNanos()
        val safeReason = event.reason.replace(',', '；')
        val line = "$tsNs,${event.fromMode.name},${event.toMode.name},$safeReason,${event.rttMs ?: ""},${event.batteryPct}\n"
        ioExecutor.execute {
            runCatching {
                currentSwitchWriter.write(line)
                currentSwitchWriter.flush()
            }
        }
    }

    @Synchronized
    fun record(
        receiveNs: Long,
        inferredNs: Long,
        renderedNs: Long,
        cameraTimestampNs: Long,
        conversionMs: Double,
        inferenceMs: Double,
        m4Ms: Double,
        m5Ms: Double,
        faceDetected: Boolean,
        failed: Boolean,
        width: Int,
        height: Int,
        networkRttMs: Double = 0.0,
        remoteComputeMs: Double = 0.0,
        simulatedNetworkMs: Double = 0.0,
        uploadBytes: Int = 0,
        downloadBytes: Int = 0,
        actualMode: PartitionMode = partitionMode,
        actualProfile: NetworkProfile = networkProfile
    ) {
        val currentWriter = writer ?: return
        val elapsedSec = (inferredNs - startNs) / 1e9
        if (elapsedSec >= 65.0) {
            stop(complete = true)
            return
        }
        if (elapsedSec < 5.0 || receiveNs < startNs + WARMUP_NANOS) {
            return
        }

        status = "正式测量 %.0f/60秒 [${actualMode.label}]".format(elapsedSec - 5.0)
        val endNs = if (renderedNs >= receiveNs) renderedNs else inferredNs
        val intervalStr = if (previousResultNs == 0L || failed) {
            ""
        } else {
            ((endNs - previousResultNs) / 1e6).toString()
        }
        if (!failed) {
            previousResultNs = endNs
        }

        val totalProcessingMs = (inferredNs - receiveNs) / 1e6
        val e2eRenderMs = if (renderedNs >= receiveNs) (renderedNs - receiveNs) / 1e6 else Double.NaN
        val line = buildString {
            append(runId).append(',')
            append(scenario).append(',')
            append(repeat).append(',')
            append(actualMode.name).append(',')
            append(actualProfile.wireName).append(',')
            append(endNs).append(',')
            append(cameraTimestampNs).append(',')
            append(conversionMs).append(',')
            append(inferenceMs).append(',')
            append(m4Ms).append(',')
            append(m5Ms).append(',')
            append(totalProcessingMs).append(',')
            append(totalProcessingMs).append(',')
            append(e2eRenderMs).append(',')
            append(networkRttMs).append(',')
            append(remoteComputeMs).append(',')
            append(simulatedNetworkMs).append(',')
            append(uploadBytes).append(',')
            append(downloadBytes).append(',')
            append(faceDetected).append(',')
            append(failed).append(',')
            append(width).append(',')
            append(height).append(',')
            append(intervalStr).append('\n')
        }

        writtenFrames++
        val shouldFlush = writtenFrames % FLUSH_EVERY_N_FRAMES == 0
        ioExecutor.execute {
            runCatching {
                currentWriter.write(line)
                if (shouldFlush) {
                    currentWriter.flush()
                }
            }
        }
    }

    @Synchronized
    fun tick() {
        if (writer != null && SystemClock.elapsedRealtimeNanos() - startNs >= TOTAL_NANOS) {
            stop(complete = true)
        }
    }

    @Synchronized
    fun stop(complete: Boolean = false) {
        val closingWriter = writer ?: return
        val closingSwitchWriter = switchWriter
        writer = null
        switchWriter = null
        ioExecutor.execute {
            runCatching {
                closingWriter.flush()
                closingWriter.close()
                closingSwitchWriter?.flush()
                closingSwitchWriter?.close()
            }
        }
        writeMetadata(complete = complete)
        status = if (complete) {
            "测量完成：$runId"
        } else {
            "已中止：$runId（不进入正式汇总）"
        }
    }

    fun shutdown() {
        stop(complete = false)
        ioExecutor.shutdown()
    }

    private fun writeMetadata(complete: Boolean) {
        val runFolder = folder ?: return
        val battery = context.getSystemService(BatteryManager::class.java)
        val metaFile = File(runFolder, "run_metadata.json")
        // All updates run under the control lock. Do not read a file being written
        // by the I/O worker when the first camera frame arrives.
        val json = metadata
        if (!json.has("started_at")) {
            json.put("started_at", Instant.now().toString())
            json.put("battery_before", battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
        }
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        json.put("ram_bytes", memory.totalMem)
            .put("apk_version", context.packageManager.getPackageInfo(context.packageName, 0).versionName)
            .put("run_id", runId)
            .put("scenario", scenario)
            .put("repeat", repeat)
            .put("partition_mode", partitionMode.name)
            .put("network_profile", networkProfile.wireName)
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("android", Build.VERSION.RELEASE)
            .put("soc", if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "unknown")
            .put("camera", "front")
            .put("requested_resolution", "640x480")
            .put("camerax", "1.4.1")
            .put("mediapipe", "0.10.21")
            .put("model_sha256", "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff")
            .put("measurement_duration_s", 60)
            .put("warmup_s", 5)
            .put("complete", complete)
            .put("brightness_and_environment", "unknown; supplement manually")
            .put("thermal_notes", "unknown; supplement manually")
            .put("dropped_frames", JSONObject.NULL)
        if (complete) {
            json.put("ended_at", Instant.now().toString())
            json.put("battery_after", battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
        }
        json.put("experiment_start_elapsed_ns", startNs)
            .put("warmup_end_elapsed_ns", startNs + WARMUP_NANOS)
            .put("measurement_start_elapsed_ns", startNs + WARMUP_NANOS)
            .put("measurement_end_elapsed_ns", startNs + TOTAL_NANOS)
            .put("metadata_observed_elapsed_ns", SystemClock.elapsedRealtimeNanos())
            .put("imageproxy_width", proxyW)
            .put("imageproxy_height", proxyH)
            .put("rotation_degrees", rotation)
            .put("bitmap_width", bitmapW)
            .put("bitmap_height", bitmapH)
            .put("mediapipe_input_width", bitmapW)
            .put("mediapipe_input_height", bitmapH)
            .put("thermal_status_before", thermalBefore)
            .put("thermal_status_observed", queryThermalStatus())
            .put("record_purpose", "partition_experiment")

        val prettyText = json.toString(2)
        val compactText = json.toString()
        val marker = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "active_run.json")
        ioExecutor.execute {
            runCatching {
                publish(metaFile, prettyText)
                publish(marker, compactText)
            }
        }
    }

    private fun publish(file: File, text: String) {
        val staging = File(file.parentFile, file.name + ".tmp")
        staging.writeText(text)
        android.system.Os.rename(staging.absolutePath, file.absolutePath)
    }

    private fun queryThermalStatus(): Int {
        return if (Build.VERSION.SDK_INT >= 29) {
            context.getSystemService(PowerManager::class.java).currentThermalStatus
        } else {
            -1
        }
    }

    private companion object {
        const val WARMUP_NANOS = 5_000_000_000L
        const val TOTAL_NANOS = 65_000_000_000L
        const val FLUSH_EVERY_N_FRAMES = 30
        const val CSV_HEADER =
            "run_id,scenario,repeat,partition_mode,network_profile,result_elapsed_ns," +
                "camera_timestamp_ns,image_conversion_ms,mediapipe_inference_ms," +
                "m4_postprocess_ms,m5_postprocess_ms,total_processing_ms," +
                "analyzer_receive_to_result_ms,e2e_render_ms,network_rtt_ms," +
                "remote_compute_ms,simulated_network_ms,upload_bytes,download_bytes," +
                "face_detected,failed,frame_width,frame_height,result_interval_ms\n"
    }
}
