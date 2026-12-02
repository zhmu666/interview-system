from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',24)
charts={'vision_pipeline':['CameraX前置 Preview + ImageAnalysis / KEEP_ONLY_LATEST','RGBA行步长转换 → Bitmap旋转（不镜像模型输入）','MediaPipe VIDEO同步推理：1张脸，共享结果','关键点 / Blendshapes Top5 / 矩阵姿态 → Compose','单调计时 → 应用专属Documents CSV；真机效果待验收'], 'vision_module_mapping':['M1 → presentation/VisionAnalysisScreen：CameraX采集绑定','M2 → vision/ImagePreprocessor：RGBA + 旋转','M3 → vision/FaceLandmarkerProcessor：共享一次推理','M4 → vision/BlendshapeExtractor：真实系数排序','M5 → vision/HeadPoseEstimator：矩阵分解','M6 → capture/AudioCaptureManager；M10 → 独立Compose页面'], 'vision_dataflow':['ImageProxy RGBA → 旋转Bitmap → MPImage（同步生命周期）','478个XYZ关键点 → 坐标变换 → PreviewView叠加','同次推理分类 → 名称/分数 → Top5','同次推理4×4列主序矩阵 → Yaw/Pitch/Roll','计时与帧尺寸 → CSV；PCM16 → 私有缓存（不上传）']}
for name,lines in charts.items():
 im=Image.new('RGB',(1250,650),'#eef2f7');d=ImageDraw.Draw(im)
 d.text((25,20),name+'（实现链路；非真机运行证据）',font=font,fill='#172554')
 for i,line in enumerate(lines):
  y=85+i*85;d.rounded_rectangle((20,y,1230,y+65),radius=10,fill='white',outline='#94a3b8');d.text((35,y+18),line,font=font,fill='#0f172a')
 im.save('docs/report-assets/'+name+'.png')
 Path('docs/report-assets/'+name+'.mmd').write_text('flowchart TD\n'+'\n'.join(f'N{i}["{x}"]' for i,x in enumerate(lines))+'\n'+'\n'.join(f'N{i} --> N{i+1}' for i in range(len(lines)-1)),encoding='utf8')
Path('docs/phase2_delivery.md').write_text('''# 第二阶段交付
## 目标与实现
在现有工程新增独立视觉分析页；保留原首页HTTP与Session，Python未修改。代码已接入真实CameraX及MediaPipe，不使用模拟输出；真实摄像头效果尚未验证。
M1：页面内CameraX Preview与ImageAnalysis，前置、后台单线程、KEEP_ONLY_LATEST、finally关闭ImageProxy。M2：vision/ImagePreprocessor处理RGBA行/像素步长及一次旋转。M3：FaceLandmarkerProcessor同步VIDEO推理，最多一脸，输出XYZ点、分类、矩阵。M4：BlendshapeExtractor排序。M5：HeadPoseEstimator矩阵分解。M6：AudioCaptureManager后台PCM16单声道16000Hz缓存录音；M10：presentation/VisionAnalysisScreen。benchmark/VisionMetricsRecorder记录CSV。
## 依赖与模型
CameraX三个组件统一1.4.1，tasks-vision0.10.21，JUnit4.13.2；固定版本在Google Maven可用。维持AGP8.7.3、Kotlin2.0.21、Gradle8.9、compileSdk35。
模型：https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task
SHA256：64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff；实际下载校验通过；assets/face_landmarker.task。preBuild依赖verifyFaceModel，损坏或缺失阻止构建。
参考：https://developer.android.com/media/camera/camerax/analyze 及 https://github.com/google-ai-edge/mediapipe-samples/tree/main/examples/face_landmarker/android 。矩阵存储官方依据：https://github.com/google-ai-edge/mediapipe/blob/master/mediapipe/tasks/java/com/google/mediapipe/tasks/vision/facelandmarker/FaceLandmarkerResult.java 。
## 图像和坐标
分析输入不镜像，先RGBA转Bitmap再按rotationDegrees旋转。MPImage在同步detectForVideo结束后关闭，Bitmap在finally回收。预览FIT_CENTER，ImageProxyTransformFactory使用rotationDegrees，与PreviewView.outputTransform通过CoordinateTransform映射点；前置镜像由PreviewView目标变换负责。不对推理输入再镜像。尚需真机检验宽高比、旋转及镜像对齐。
只检测最多一脸，多人时不提供人数或可靠的多人告警；页面明确最多一脸。无人脸清空结果；异常显示错误。首次初始化和停止关闭在同一分析线程串行进行。
## 姿态约定
4×4列主序，去除各列尺度；右手轴，R=Rz(roll) Ry(yaw) Rx(pitch)，Yaw绕+Y、Pitch绕+X、Roll绕+Z，正号遵循右手规则，单位度；接近Yaw±90°时Roll置零。此为未镜像模型坐标，不宣称用户左右对应符号已经验证。正面可能有基准偏移，需真机记录正面/左右/抬低头/倾斜；不能以数学测试代替方向验收。
## 测量边界
elapsedRealtimeNanos单调时钟测耗时。frame_timestamp是本次任务uptimeMillis、严格递增，非原始曝光时间。conversion从分析回调开始至Bitmap就绪；inference从调用processor前至返回（含MPImage包装及结果提取）；total从回调至提取结束、排除CSV写入与UI绘制。有效FPS=成功处理帧数/从首个分析开始的实际单调时间，非相机采集FPS。初次模型初始化不计入逐帧。
CSV位于getExternalFilesDir(DIRECTORY_DOCUMENTS)/vision_*.csv；adb shell ls /sdcard/Android/data/edu.interview/files/Documents；adb pull /sdcard/Android/data/edu.interview/files/Documents experiments/results/device-vision 。录音cacheDir/audio_*.pcm，adb shell run-as edu.interview ls cache 可查看；PCM无WAV头。
## 验收证据
见experiments/results/phase2-build.log与android/app/build/test-results/testDebugUnitTest。模型SHA256通过，ADB无设备；摄像头、麦克风、姿态方向和叠加未作真实验收。APK预期android/app/build/outputs/apk/debug/app-debug.apk，构建最终结果在日志确认。
## 报告素材
report-assets/vision_pipeline.png、vision_module_mapping.png、vision_dataflow.png及同名mmd；均为实现关系图，不是运行截图。
人工截图：连接USB调试手机安装APK，首页进入视觉页并授权摄像头；开始分析后保存camera_preview.png、face_landmarks.png、blendshapes_result.png、head_pose_result.png、vision_analysis_full.png；授权录音开始/停止后保存audio_capture.png。建议图注分别为“真机前置预览”“真实人脸关键点叠加”“可观察面部动作系数”“头部姿态及方向验证”“本地视觉链路与耗时”“16000Hz单声道PCM采集”。adb shell screencap -p /sdcard/phase2.png；adb pull /sdcard/phase2.png docs/report-assets/对应名称.png。未生成模拟截图。
## 遗留与下一阶段
高优先级：真机方向和坐标对齐验证、中断恢复/权限拒绝/无人脸测试、音频实际可播放性及CSV采样。图像转换当前逐帧分配IntArray和Bitmap，有优化空间（中等难度）；完整多人告警未实现。下一阶段先完成这些验收，再建立性能实验；未实现M7/M8/M9、远程推理或动态切分。
''',encoding='utf8')
p=Path('README.md');s=p.read_text(encoding='utf8');s+='''
## 第二阶段视觉与录音
环境版本保持不变。android目录运行 `.\\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain`；模型已在assets，构建自动校验SHA256；来源与校验值见docs/phase2_delivery.md。缺模型必须从该官方URL重新下载并核验，不允许空文件替代。
项目根目录：`adb install -r android/app/build/outputs/apk/debug/app-debug.apk`，`adb shell am start -n edu.interview/.MainActivity`。点击“进入视觉分析与录音”，分别按需授予CAMERA和RECORD_AUDIO；拒绝后可在系统设置授权。开始/停止按钮控制采集，退出或后台停止释放。前置摄像头不可用会显示错误。
真实结果仅在手机摄像头运行后可见；面部动作系数不等同于情绪或评分。音频不上传，PCM保存在私有缓存；CSV拉取命令和方向验收步骤见阶段报告。
''';p.write_text(s,encoding='utf8')
