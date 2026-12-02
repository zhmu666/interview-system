package edu.interview.vision
import kotlin.math.*
data class Pose(val yaw: Double, val pitch: Double, val roll: Double)
object HeadPoseEstimator {
 // MediaPipe matrix: column-major; R = Rz(roll) Ry(yaw) Rx(pitch).
 fun estimate(m: FloatArray): Pose? {
  if(m.size != 16 || m.any { !it.isFinite() }) return null
  val r=DoubleArray(9)
  for(c in 0..2) { val norm=sqrt((0..2).sumOf { m[c*4+it].toDouble().pow(2) }); if(norm<1e-6) return null
   for(i in 0..2) r[c*3+i]=m[c*4+i]/norm }
  val yaw=asin((-r[2]).coerceIn(-1.0,1.0))
  val pitch:Double;val roll:Double
  if(abs(cos(yaw))>1e-6){pitch=atan2(r[5],r[8]);roll=atan2(r[1],r[0])}
  else {pitch=atan2(-r[7],r[4]);roll=0.0}
  return Pose(Math.toDegrees(yaw),Math.toDegrees(pitch),Math.toDegrees(roll))
 }
}
data class ActionScore(val name: String,val score: Float)
object BlendshapeExtractor {
 fun top(scores: List<ActionScore>) = scores.filter { it.score.isFinite() }.sortedByDescending { it.score }.take(5)
}
