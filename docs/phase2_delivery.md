# 第二阶段交付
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

## 最终自动验收结果
Debug构建与单元测试：BUILD SUCCESSFUL in 12s。CoreTest共4项，0 failures、0 errors：已知旋转矩阵（含正负混合角）、无效矩阵、Blendshapes排序过滤、录音状态转换。APK实际大小60457183字节，路径android/app/build/outputs/apk/debug/app-debug.apk；签名校验证据phase2-apk-signature.txt。模型构建校验任务已执行。ADB仍无设备（phase2-adb.txt）。Blendshapes测试覆盖内部数据排序，实际MediaPipe输出与声音采集仍需设备测试。CameraX setTargetResolution有弃用警告，当前固定版本仍可用，不影响构建。
