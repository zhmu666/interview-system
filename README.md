# 智能模拟面试系统 · 实验四

《软件架构》郑树杰小组。原型 0.2.0，基于 new-flow 的 710974a。典型用例为考生在模拟面试时观察实时仪态反馈。实验聚焦视觉处理在手机和服务端之间的切分，反馈只描述可观察动作。

## 快速运行

下列 PowerShell 命令以本目录为起点。在 Windows 上建议将源码放在短英文路径（如 C:\lab4\interview-system），避免 Android 构建工具对非 ASCII 路径的限制。仅演示本地视觉时，直接在 Android 8.0 及以上设备安装随附的调试 APK，无需部署服务。

1. 打开应用，进入“模拟面试实时分析”，关闭 Auto，选全本地，点“开始视觉分析”，按提示授权相机。
2. 正对、转头、短暂遮挡，观察检出状态、头部姿态角和面部动作系数。使用“停止视觉分析”结束。
3. 测量时保持视觉分析运行，选场景和轮次，按“开始5+60秒实验”。前 5 秒预热，随后记录 60 秒。中止轮不纳入正式统计。

已开启 USB 调试且电脑已安装 Android SDK Platform-Tools 时，可从本目录执行以下命令。若手机已有其他签名的同包名应用，先导出所需实验数据，建议改用空白测试设备。

~~~powershell
adb devices
adb install -r dist/interview-0.2.0-debug.apk
~~~

## 一键复核

随课程压缩包提供的 APK 位于 dist/。Git 分支仅包含源码、实验数据和构建脚本，可按下文生成安装包。已验证环境为 Windows x64、Python 3.12.10。首次安装需联网。请在本目录打开 PowerShell，逐条执行。

~~~powershell
py -3.12 -m venv server/.venv
$py = (Resolve-Path server/.venv/Scripts/python.exe).Path
& $py -m pip install -r server/requirements-lock.txt
& $py run_all.py --charts
~~~

脚本在临时目录复算 20 轮数据，逐项对照 7 个汇总文件。启动临时服务不占用固定端口。出现 PASS: requested checks completed 表示所选检查全部完成。去掉 --charts 可跳过图表生成。配置好下文的 Java 与 Android SDK 后，执行以下命令可额外检查 Android 单测和打包。临时副本在验证后自动清理，保留 APK 请使用下文的构建命令。

~~~powershell
& $py run_all.py --charts --android
~~~

## 端云联调

先按“一键复核”建立环境并安装依赖。服务端读取 android/app/src/main/assets/face_landmarker.task，请保留项目目录结构。以下为 Windows x64、Python 3.12.10 上验证的依赖。requirements.txt 是直接依赖清单，requirements-lock.txt 记录测试环境的完整版本。

~~~powershell
$py = (Resolve-Path server/.venv/Scripts/python.exe).Path
& $py -m uvicorn app.main:app --app-dir server --host 127.0.0.1 --port 8000
~~~

在另一终端检查服务并启用真机 USB 反向端口转发。

~~~powershell
Invoke-RestMethod http://127.0.0.1:8000/health
adb reverse tcp:8000 tcp:8000
~~~

真机应用填写 http://127.0.0.1:8000 ，Android 官方模拟器可使用 http://10.0.2.2:8000 。在首页“测试服务连接 / 查询模块”后进入分析页，核对服务地址。调试版允许明文连接，建议采用 USB 和经授权的测试素材。

| 手动模式 | 上行输入 | 处理位置 |
|---|---|---|
| LOCAL_ALL | 无业务帧 | M1 至 M5 均在手机 |
| REMOTE_ALL | JPEG 图像 | M1 在手机，M2 至 M5 在服务端 |
| SPLIT_AFTER_M2 | 端侧预处理后的整帧 JPEG | M3 至 M5 在服务端 |
| SPLIT_AFTER_M3 | 特征数据 | M4、M5 在服务端 |

M4 处理动作系数，M5 估计头部姿态。M6 至 M10 的采音、预处理、语音识别、时间对齐和反馈保留在手机。M8 的中文流式 Zipformer 模型未随包提供，若需转写，将相互匹配的 encoder.int8.onnx、decoder.onnx、joiner.onnx 和 tokens.txt 放到 android/app/src/main/assets/sherpa-onnx-streaming-zipformer-zh/ 后重新构建。视觉用例可独立运行。

- 静态对照时关闭 Auto，固定设备、场景和方向，分别测试四种模式。UNLIMITED、WIFI_20M、4G_5M、WEAK_1M 是应用层仿真档。
- 动态演示时确保服务在线，选 20M，开启“模拟低电量/高负载”和 Auto。观察协同后换至 1M，稳定回本地后恢复 20M。判定依赖实际往返时间、负载和冷却期，详见 docs/part_c_design.md。
- 自动模式遇远端请求失败会退回本地。手动模式保留用户选择，连接出错时核对服务地址和 adb reverse 映射。

## 从源码构建

使用 JDK 17、Android SDK Platform 35、Build Tools 34.0.0，并设置 JAVA_HOME 和 ANDROID_HOME。首次运行 Gradle Wrapper 需联网获取 Gradle 8.9 与依赖。构建会检查人脸模型 SHA-256。

~~~powershell
Push-Location android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
Pop-Location
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
~~~

## 测试及复算

以下命令使用部署服务时建立的虚拟环境。回环脚本会自行启动临时 Uvicorn 服务，覆盖三个 HTTP 接口及三种远端路径与四档网络的组合。

~~~powershell
$py = (Resolve-Path server/.venv/Scripts/python.exe).Path
Push-Location server
& $py -m pytest -v
& $py tests/loopback.py
Pop-Location
& $py -m unittest discover -s experiments/scripts -p "test_*.py" -v
& $py experiments/scripts/analyze_results.py
& $py experiments/scripts/solve_min_cut.py
& $py experiments/scripts/verify_archive.py
& $py experiments/scripts/resource_tradeoff.py
~~~

- docs/verification/ 保存本次构建和测试摘要。Android 13 项、服务端 12 项、实验脚本 10 项通过。回环使用纯色图和空特征，另行计数。新版未进行真机性能复测。
- experiments/results/raw/ 是原型 0.1.0 的 20 轮归档。校验脚本针对这组固定数据，检查模型、帧记录和切换事件。summary/ 下 archive_runs.csv 与 archive_switches.csv 对应报告的分轮数据和切换时刻。
- solve_min_cut.py 比对图割与枚举结果。模型估计与实测耗时分开解释。contracts/ 下有模块清单及协议，docs/ 下有各阶段设计记录。
- 可选图表再生成命令如下。请在副本中执行，会覆盖同名汇总图，中文标注需系统提供中文字体。

~~~powershell
& $py experiments/scripts/generate_charts.py
& $py experiments/scripts/generate_partb_charts.py
$run = (Get-ChildItem experiments/results/raw/SPLIT*e648* -Directory).FullName
& $py experiments/scripts/generate_partc_timeline.py $run
& $py experiments/scripts/architecture.py
~~~

## 新一轮真机采集

使用 adb devices 获取设备序列号，先启动下列采集器，等到 READY 再在手机上开始新一轮实验。采集器读取设备进程统计，部分系统可能限制访问。等待手机显示完成、采集器输出 Saved 后再拉取文件。

~~~powershell
$serial = Read-Host '设备序列号'
& $py experiments/scripts/run_adb_monitor.py --serial $serial --out experiments/results/new
$id = Read-Host '本次 run_id（Saved 路径末级目录名）'
adb -s $serial pull "/sdcard/Android/data/edu.interview/files/Documents/$id" experiments/results/new/
& $py experiments/scripts/analyze_results.py --raw experiments/results/new --out experiments/results/new_summary
~~~

核对本轮目录中的 run_metadata.json、vision_frames.csv 和 adb_resources.csv。切换事件见 partition_switches.csv。新采集的数据单独保存，避免与归档轮次混算。归档的 20 轮电池采样均处于充电状态，resource_tradeoff.csv 列示充电计数差、单位有效帧进程 CPU 核毫秒及应用层收发量，不能据此换算整机耗电量。
