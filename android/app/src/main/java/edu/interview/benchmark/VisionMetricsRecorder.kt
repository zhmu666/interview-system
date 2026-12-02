package edu.interview.benchmark
import android.content.Context
import android.os.Environment
import java.io.File
class VisionMetricsRecorder(context:Context):AutoCloseable {
 val file=File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,"vision_${System.currentTimeMillis()}.csv")
 private val writer=file.bufferedWriter().apply{write("frame_timestamp,image_conversion_ms,inference_ms,total_processing_ms,face_detected,frame_width,frame_height,processed_fps\n")}
 fun record(t:Long,c:Double,i:Double,total:Double,face:Boolean,w:Int,h:Int,fps:Double){writer.write("$t,$c,$i,$total,$face,$w,$h,$fps\n");writer.flush()}
 override fun close(){writer.close()}
}
