package edu.interview
import org.junit.Test
import org.junit.Assert.*
import edu.interview.vision.*
import edu.interview.capture.RecordingState
import kotlin.math.*
class CoreTest {
 private fun matrix(y:Double,p:Double,r:Double):FloatArray {
  val a=Math.toRadians(y);val b=Math.toRadians(p);val c=Math.toRadians(r)
  val cy=cos(a);val sy=sin(a);val cp=cos(b);val sp=sin(b);val cr=cos(c);val sr=sin(c)
  return floatArrayOf((cr*cy).toFloat(),(sr*cy).toFloat(),(-sy).toFloat(),0f,(cr*sy*sp-sr*cp).toFloat(),(sr*sy*sp+cr*cp).toFloat(),(cy*sp).toFloat(),0f,(cr*sy*cp+sr*sp).toFloat(),(sr*sy*cp-cr*sp).toFloat(),(cy*cp).toFloat(),0f,0f,0f,0f,1f)
 }
 @Test fun pose(){for(v in listOf(Triple(0.0,0.0,0.0),Triple(30.0,20.0,-15.0),Triple(-30.0,-20.0,15.0))){val p=HeadPoseEstimator.estimate(matrix(v.first,v.second,v.third))!!;assertEquals(v.first,p.yaw,0.001);assertEquals(v.second,p.pitch,0.001);assertEquals(v.third,p.roll,0.001)}}
 @Test fun invalid(){assertNull(HeadPoseEstimator.estimate(FloatArray(16)));assertNull(HeadPoseEstimator.estimate(floatArrayOf(Float.NaN)))}
 @Test fun blendshapes(){val top=BlendshapeExtractor.top((0..8).map{ActionScore("b$it",it/10f)}+ActionScore("bad",Float.NaN));assertEquals(5,top.size);assertEquals("b8",top[0].name)}
 @Test fun audioState(){val s=RecordingState();assertTrue(s.start());assertFalse(s.start());s.stop();assertFalse(s.running());assertTrue(s.start())}
}
