package edu.interview.benchmark
import android.content.Context
import android.os.*
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.util.UUID
class BenchmarkControl(private val context:Context) {
 private var writer:java.io.BufferedWriter?=null
 private var proxyW=0;private var proxyH=0;private var bitmapW=0;private var bitmapH=0;private var rotation=0;private var thermalBefore=-1
 private var start=0L;private var previous=0L;private var id="";private var scene="";private var repeat=1;private var folder:File?=null
 @Volatile var status="实验未开始";private set
 @Synchronized fun start(scene:String,repeat:Int){check(writer==null){"已有实验正在运行"};this.scene=scene;this.repeat=repeat;id="${scene}_${repeat}_${UUID.randomUUID()}";folder=File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),id).apply{mkdirs()};start=SystemClock.elapsedRealtimeNanos();previous=0;proxyW=0;proxyH=0;bitmapW=0;bitmapH=0;thermalBefore=thermal()
  writer=File(folder,"vision_frames.csv").bufferedWriter().apply{write("run_id,scenario,repeat,result_elapsed_ns,camera_timestamp_ns,image_conversion_ms,mediapipe_inference_ms,m4_postprocess_ms,m5_postprocess_ms,total_processing_ms,analyzer_receive_to_result_ms,face_detected,failed,frame_width,frame_height,result_interval_ms\n")}
  metadata(false);status="预热5秒 → 测量60秒：$id"
 }
 private fun metadata(complete:Boolean){val battery=context.getSystemService(android.os.BatteryManager::class.java)
  val f=File(folder,"run_metadata.json");val old=if(f.exists())JSONObject(f.readText()) else JSONObject()
  if(!old.has("started_at")){old.put("started_at",Instant.now().toString()).put("battery_before",battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY))}
  val memory=android.app.ActivityManager.MemoryInfo();context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(memory)
  old.put("ram_bytes",memory.totalMem).put("apk_version",context.packageManager.getPackageInfo(context.packageName,0).versionName).put("run_id",id).put("scenario",scene).put("repeat",repeat).put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL).put("android",Build.VERSION.RELEASE).put("soc",if(Build.VERSION.SDK_INT>=31)Build.SOC_MODEL else "unknown").put("camera","front").put("requested_resolution","640x480").put("camerax","1.4.1").put("mediapipe","0.10.21").put("model_sha256","64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff").put("measurement_duration_s",60).put("warmup_s",5).put("complete",complete).put("brightness_and_environment","unknown; supplement manually").put("thermal_notes","unknown; supplement manually").put("dropped_frames",JSONObject.NULL)
  if(complete)old.put("ended_at",Instant.now().toString()).put("battery_after",battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY))
  old.put("experiment_start_elapsed_ns",start).put("warmup_end_elapsed_ns",start+5_000_000_000L).put("measurement_start_elapsed_ns",start+5_000_000_000L).put("measurement_end_elapsed_ns",start+65_000_000_000L).put("metadata_observed_elapsed_ns",SystemClock.elapsedRealtimeNanos()).put("imageproxy_width",proxyW).put("imageproxy_height",proxyH).put("rotation_degrees",rotation).put("bitmap_width",bitmapW).put("bitmap_height",bitmapH).put("mediapipe_input_width",bitmapW).put("mediapipe_input_height",bitmapH).put("thermal_status_before",thermalBefore).put("thermal_status_observed",thermal()).put("record_purpose","visual_baseline")
  f.writeText(old.toString(2))
  val marker=File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),"active_run.json")
  marker.writeText(old.toString())
 }
 private fun thermal()=if(Build.VERSION.SDK_INT>=29)context.getSystemService(PowerManager::class.java).currentThermalStatus else -1
 @Synchronized fun dimensions(pw:Int,ph:Int,bw:Int,bh:Int,angle:Int){if(writer!=null && (proxyW!=pw || proxyH!=ph || bitmapW!=bw || bitmapH!=bh || rotation!=angle)){proxyW=pw;proxyH=ph;bitmapW=bw;bitmapH=bh;rotation=angle;metadata(false)}}
 @Synchronized fun record(receive:Long,end:Long,camera:Long,c:Double,i:Double,m4:Double,m5:Double,face:Boolean,failed:Boolean,w:Int,h:Int){if(writer==null)return
  val seconds=(end-start)/1e9;if(seconds>=65){stop(true);return};if(seconds<5 || receive<start+5_000_000_000L)return
  status="正式测量 %.0f/60秒".format(seconds-5)
  val interval=if(previous==0L || failed) "" else ((end-previous)/1e6).toString();if(!failed)previous=end
  val total=(end-receive)/1e6
  writer!!.write("$id,$scene,$repeat,$end,$camera,$c,$i,$m4,$m5,$total,$total,$face,$failed,$w,$h,$interval\n");writer!!.flush()
 }
 @Synchronized fun tick(){if(writer!=null && SystemClock.elapsedRealtimeNanos()-start>=65_000_000_000L)stop(true)}
 @Synchronized fun stop(complete:Boolean=false){if(writer==null)return;writer?.close();writer=null;metadata(complete);status=if(complete)"测量完成：$id" else "已中止：$id（不进入正式汇总）"}
}
