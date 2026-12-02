# 后续实验工具检查
S1-R1两份原始记录未修改；没有安装APK、没有开始实验。
## 分辨率结论
CSV frame_width/height来自旋转后bitmap.width/height，BitmapImageBuilder直接封装同一Bitmap，无额外resize，故1080×1088是传入MediaPipe图像大小，不是模型内部固定张量分辨率。raw Bitmap与ImageProxy相同；旋转90/270度会交换宽高。旧记录没有rotation/imageproxy尺寸，不能断言ImageProxy一定1088×1080。
CameraX setTargetResolution是目标而非保证，尺寸由设备能力、目标旋转、宽高比和Preview+Analysis绑定组合共同协商。现有代码640×480横向请求在竖屏可能不是期望方向。设备相机能力清单含1088×1080，但没有充分日志能唯一证明该机为何选中此尺寸。官方依据：https://developer.android.com/media/camera/camerax/configuration 。本次不改请求尺寸、转换、旋转或模型输入。
建议后续同一手机、固定竖屏、相同配置继续以实际MediaPipe输入1080×1088为比较条件。新元数据逐轮记录imageproxy_width/height、rotation_degrees、bitmap_width/height、mediapipe_input_width/height；尺寸变化会更新元数据，逐帧CSV继续记录实际模型输入尺寸。每轮必须检查所有尺寸；如果不一致，单独标记不可直接合并，不擅自缩放。模型内部预处理张量不在该尺寸定义内。
## ADB监测检查
已只读探测当前vivo V2415A/Android16：CLK_TCK=100，/proc/进程stat可读；PSS读取109093KB（仅检查时瞬时值，不是实验结果）；Thermal Status=0。没有开始60秒采集。
旧脚本有人工点击误差、CPU首样本为空、资源与视觉时钟无法直接对应的问题；改为等待active_run.json中新的run_id，预热期间就采样，保存整个窗口和边缘样本。CPU100%为单核，PSS为KB。in_formal_window仅标记CPU增量区间和PSS采样括号都在正式窗口内的样本，汇总只读这些样本。
时钟用设备/proc/uptime（BOOTTIME，约10ms精度）与应用elapsedRealtimeNanos对齐，不减主机时钟。ADB命令有往返与执行开销，保存采样起止以呈现误差；不能保证数学意义的连续60秒无间隙监测，目标是覆盖整个正式窗口的离散样本。开始时间过晚、断线、进程重启会影响覆盖，需检查首尾及元数据，不能声称已有真机完整监测验收。
## 新元数据
已添加实验start、warmup_end、measurement_start/end的elapsed ns，结束观察时间（metadata_observed_elapsed_ns）；measurement_end是计划截断边界，非UI回调时刻。记录采集/Bitmap/MediaPipe尺寸、角度、热状态前后观察值；原有设备型号Android等保留。热状态-1为未知。没有改S1-R1。
## S1资源补测流程（本次不执行）
1. 手机保持连接，原S1-R1不删除。安装新APK：
```powershell
$adb = 'C:\Users\23766\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb -s 10AEAA33PT000PG install -r android/app/build/outputs/apk/debug/app-debug.apk
```
安装命令留给后续执行；本次未安装。打开App进入视觉页、开始分析但先不要开始实验。固定与S1-R1相同竖屏和环境，检查新一轮真实输入应1080×1088。
2. 电脑项目根目录先运行：
```powershell
python experiments/scripts/run_adb_monitor.py --adb "$adb" --serial 10AEAA33PT000PG --out experiments/results/raw --purpose resource_supplement
```
看到READY后，手机选择S1、第1轮，点击开始5+60秒实验。自动生成新的UUID run_id，绝不复用S1-R1。监测识别新id后显示Monitoring，文件保存在raw/新id/。手机等待完成，脚本正式窗口后自动停止；提前取消使用Ctrl+C，记录finished_normally=false，不能算完整补测。若无Monitoring不要继续等待后声称监测成功，应核查新APK与marker。
3. 记下新run_id，拉取两个视觉文件（不要拉取覆盖整个目录；监测文件已在电脑）：
```powershell
$run = '替换为手机显示的新run_id'
& $adb -s 10AEAA33PT000PG pull "/sdcard/Android/data/edu.interview/files/Documents/$run/vision_frames.csv" "experiments/results/raw/$run/vision_frames.csv"
& $adb -s 10AEAA33PT000PG pull "/sdcard/Android/data/edu.interview/files/Documents/$run/run_metadata.json" "experiments/results/raw/$run/run_metadata.json"
```
首次拉取前确认目标两文件不存在，不覆盖任何现有记录。最终目录应四文件，核对run_id、complete、finished_normally、采样首尾、尺寸和热状态。
4. device_monitor_metadata.json的record_purpose=resource_supplement明确标记资源补充记录；不修改手机原始JSON；默认analyze_results.py排除此补充轮，避免冒充原S1-R1或增加正式重复数。CPU/PSS补测分析需单列，不能回填原轮历史值。
后续八轮使用同一监测命令但--purpose visual_baseline，每轮提前启动新的监测进程；结束和拉取后再启动下一轮。脚本拒绝覆盖已有资源CSV。不会发出启动手机实验或权限接受命令。
## 验证与限制
Debug构建和Android单元测试通过；Python语法及统计测试另见检查输出。未执行补测或九轮正式测量。改后工具仍需一次新run真机验证自动识别与窗口覆盖；老APK无active_run marker，不支持新自动等待功能。原轮哈希见retrieval_S1_1_audit.json。
