package edu.interview.presentation
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.SystemClock
import android.util.Size
import android.view.View
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import edu.interview.vision.*
import edu.interview.capture.AudioCaptureManager
import edu.interview.benchmark.VisionMetricsRecorder
import edu.interview.benchmark.BenchmarkControl
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable fun VisionAnalysisScreen(back:()->Unit){
 val context=LocalContext.current;val owner=LocalLifecycleOwner.current
 val benchmark=remember{BenchmarkControl(context)};var scenario by remember{mutableStateOf("S1")};var repeat by remember{mutableStateOf(1)};var benchStatus by remember{mutableStateOf(benchmark.status)}
 LaunchedEffect(Unit){while(true){benchmark.tick();benchStatus=benchmark.status;delay(250)}}
 var running by remember{mutableStateOf(false)};var message by remember{mutableStateOf("等待开始")}
 var result by remember{mutableStateOf<VisionResult?>(null)};var timing by remember{mutableStateOf("")};var audioText by remember{mutableStateOf("未录音")}
 val audio=remember{AudioCaptureManager(context)};val main=remember{ContextCompat.getMainExecutor(context)}
 val cameraPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)running=true else message="摄像头权限被拒绝，请在设置中授权"}
 val audioPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)audio.start{v->main.execute{audioText=v}} else audioText="麦克风权限被拒绝"}
 DisposableEffect(Unit){val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_STOP){audio.stop();benchmark.stop();running=false} };owner.lifecycle.addObserver(observer);onDispose{owner.lifecycle.removeObserver(observer);benchmark.stop();audio.close()}}
 Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
  Button(onClick=back){Text("返回首页")};Text("实时视觉分析",style=MaterialTheme.typography.titleLarge)
  Row{listOf("S1","S2","S3").forEach{v -> TextButton(onClick={scenario=v}){Text(if(scenario==v)"[$v]" else v)}};TextButton(onClick={repeat=repeat%3+1}){Text("第${repeat}轮")}}
  Row{Button(onClick={runCatching{benchmark.start(scenario,repeat)}.onFailure{message=it.message ?: "实验错误"}},enabled=running){Text("开始5+60秒实验")};Button(onClick={benchmark.stop()}){Text("中止实验")}}
  Text(benchStatus)
  if(running){
   AndroidView(modifier=Modifier.fillMaxWidth().height(360.dp),factory={ctx ->
    val container=FrameLayout(ctx);val preview=PreviewView(ctx).apply{scaleType=PreviewView.ScaleType.FIT_CENTER;implementationMode=PreviewView.ImplementationMode.COMPATIBLE}
    val overlay=object:View(ctx){var points=FloatArray(0);val paint=android.graphics.Paint().apply{color=Color.GREEN;strokeWidth=3f}
     override fun onDraw(canvas:android.graphics.Canvas){super.onDraw(canvas);canvas.drawPoints(points,paint)}}
    container.addView(preview,FrameLayout.LayoutParams(-1,-1));container.addView(overlay,FrameLayout.LayoutParams(-1,-1))
    val executor=Executors.newSingleThreadExecutor();val alive=AtomicBoolean(true)
    var processor:FaceLandmarkerProcessor?=null;var metrics:VisionMetricsRecorder?=null;var provider:ProcessCameraProvider?=null;var analysis:ImageAnalysis?=null;var cameraPreview:Preview?=null
    executor.execute{try{processor=FaceLandmarkerProcessor(ctx);metrics=VisionMetricsRecorder(ctx)}catch(e:Exception){main.execute{message="模型初始化失败：${e.message}"}}}
    val future=ProcessCameraProvider.getInstance(ctx)
    var count=0L;var first=0L;var lastTime=-1L
    future.addListener({if(alive.get())try{
     provider=future.get();check(provider!!.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)){"前置摄像头不可用"}
     cameraPreview=Preview.Builder().build().also{it.setSurfaceProvider(preview.surfaceProvider)}
     analysis=ImageAnalysis.Builder().setTargetResolution(Size(640,480)).setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
     analysis!!.setAnalyzer(executor){frame ->
      val received=SystemClock.elapsedRealtimeNanos()
      var bitmap:android.graphics.Bitmap?=null
      try{if(alive.get() && processor!=null){
       val start=SystemClock.elapsedRealtimeNanos();if(first==0L)first=start
       val source=ImageProxyTransformFactory().apply{isUsingRotationDegrees=true}.getOutputTransform(frame)
       bitmap=ImagePreprocessor.convert(frame);val converted=SystemClock.elapsedRealtimeNanos()
       val timestamp=maxOf(lastTime+1,SystemClock.uptimeMillis());lastTime=timestamp
       val value=processor!!.process(bitmap!!,timestamp);val inferred=SystemClock.elapsedRealtimeNanos();count++
       val fps=count*1e9/(inferred-first);val conversion=(converted-start)/1e6;val inference=(inferred-converted)/1e6
       val total=(SystemClock.elapsedRealtimeNanos()-start)/1e6
       benchmark.dimensions(frame.width,frame.height,bitmap!!.width,bitmap!!.height,frame.imageInfo.rotationDegrees)
       benchmark.record(start,inferred,frame.imageInfo.timestamp,conversion,value.inferenceMs,value.m4Ms,value.m5Ms,value.points.isNotEmpty(),false,bitmap!!.width,bitmap!!.height)
       metrics?.record(timestamp,conversion,inference,total,value.points.isNotEmpty(),bitmap!!.width,bitmap!!.height,fps)
       val width=bitmap!!.width;val height=bitmap!!.height
       main.execute{if(alive.get()){
        result=value;message=if(value.points.isEmpty())"未检测到人脸" else "检测到 ${value.points.size} 个关键点（最多一脸）"
        timing="转换 %.1fms / 推理 %.1fms / 总计 %.1fms / 有效FPS %.1f".format(conversion,inference,total,fps)
        val target=preview.outputTransform
        if(target!=null){val points=value.points.flatMap{listOf(it.first*width,it.second*height)}.toFloatArray();CoordinateTransform(source,target).mapPoints(points);overlay.points=points;overlay.invalidate()}
       }}
      }}catch(e:Exception){benchmark.record(received,SystemClock.elapsedRealtimeNanos(),frame.imageInfo.timestamp,Double.NaN,Double.NaN,Double.NaN,Double.NaN,false,true,frame.width,frame.height);main.execute{if(alive.get())message="分析失败：${e.message}"}}finally{bitmap?.recycle();frame.close()}
     }
     provider!!.bindToLifecycle(owner,CameraSelector.DEFAULT_FRONT_CAMERA,cameraPreview,analysis)
    }catch(e:Exception){message="摄像头失败：${e.message}"}},main)
    container.tag={alive.set(false);analysis?.clearAnalyzer();provider?.let{p ->cameraPreview?.let{p.unbind(it)};analysis?.let{p.unbind(it)}};executor.execute{processor?.close();metrics?.close()};executor.shutdown()}
    container
   },onRelease={v -> @Suppress("UNCHECKED_CAST") (v.tag as? (() -> Unit))?.invoke()})
  }
  Row{Button(onClick={cameraPermission.launch(Manifest.permission.CAMERA)},enabled=!running){Text("开始分析")};Button(onClick={benchmark.stop();running=false;result=null;message="已停止"},enabled=running){Text("停止分析")}}
  Text(message);Text(timing)
  result?.pose?.let{Text("Yaw %.1f° / Pitch %.1f° / Roll %.1f°".format(it.yaw,it.pitch,it.roll))}
  result?.actions?.forEach{Text("${it.name}: %.3f".format(it.score))}
  Text("面部动作系数不代表真实情绪或面试评分。")
  Row{Button(onClick={audioPermission.launch(Manifest.permission.RECORD_AUDIO)}){Text("开始录音")};Button(onClick={audio.stop()}){Text("停止录音")}}
  Text(audioText)
 }
}
