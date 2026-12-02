package edu.interview.vision
import android.os.SystemClock
import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
class FaceLandmarkerProcessor(context: Context): AutoCloseable {
 private val model=FaceLandmarker.createFromOptions(context,FaceLandmarker.FaceLandmarkerOptions.builder()
 .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
 .setRunningMode(RunningMode.VIDEO).setNumFaces(1).setOutputFaceBlendshapes(true).setOutputFacialTransformationMatrixes(true).build())
 fun process(bitmap: Bitmap,time:Long): VisionResult {
  val image=BitmapImageBuilder(bitmap).build()
  try { val begin=SystemClock.elapsedRealtimeNanos();val result=model.detectForVideo(image,time);val inferred=SystemClock.elapsedRealtimeNanos()
   val points=result.faceLandmarks().firstOrNull()?.map { Triple(it.x(),it.y(),it.z()) } ?: emptyList()
   val m4Start=SystemClock.elapsedRealtimeNanos()
   val actions=if(result.faceBlendshapes().isPresent) result.faceBlendshapes().get().firstOrNull()?.map { ActionScore(it.categoryName(),it.score()) } ?: emptyList() else emptyList()
   val top=BlendshapeExtractor.top(actions);val m4End=SystemClock.elapsedRealtimeNanos()
   val pose=if(result.facialTransformationMatrixes().isPresent) result.facialTransformationMatrixes().get().firstOrNull()?.let { HeadPoseEstimator.estimate(it) } else null
   return VisionResult(points,top,pose,(inferred-begin)/1e6,(m4End-m4Start)/1e6,(SystemClock.elapsedRealtimeNanos()-m4End)/1e6)
  } finally {image.close()}
 }
 override fun close(){model.close()}
}
data class VisionResult(val points:List<Triple<Float,Float,Float>>,val actions:List<ActionScore>,val pose:Pose?,val inferenceMs:Double,val m4Ms:Double,val m5Ms:Double)
