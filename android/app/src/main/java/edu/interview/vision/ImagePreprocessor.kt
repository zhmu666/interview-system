package edu.interview.vision
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
object ImagePreprocessor {
 fun convert(frame:ImageProxy):Bitmap {
  // RGBA camera output: respect padded rowStride and pixelStride.
  val p=frame.planes[0];val buffer=p.buffer;val pixels=IntArray(frame.width*frame.height)
  for(y in 0 until frame.height) for(x in 0 until frame.width){val i=y*p.rowStride+x*p.pixelStride
   val r=buffer.get(i).toInt() and 255; val g=buffer.get(i+1).toInt() and 255;val b=buffer.get(i+2).toInt() and 255;val a=buffer.get(i+3).toInt() and 255
   pixels[y*frame.width+x]=(a shl 24) or (r shl 16) or (g shl 8) or b }
  val raw=Bitmap.createBitmap(pixels,frame.width,frame.height,Bitmap.Config.ARGB_8888)
  if(frame.imageInfo.rotationDegrees==0)return raw
  val rotated=Bitmap.createBitmap(raw,0,0,raw.width,raw.height,Matrix().apply{postRotate(frame.imageInfo.rotationDegrees.toFloat())},false)
  if(rotated!==raw)raw.recycle();return rotated
 }
}
