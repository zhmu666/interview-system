# 公务员模拟面试系统（移动应用计算切分与运行时自适应）

面向《软件架构》课程项目的端云协同架构技术原型系统，围绕“考生端实时 AI 面试反馈”主线，完整覆盖 **Part A（单机多模态基线）**、**Part B（DAG 最小割静态切分与多因素实验）** 与 **Part C（运行时动态重切分自适应调度）**

## 1. 核心业务链路与模块划分

系统将实时面试反馈流水线拆分为 10 个核心节点（契约定义见 `contracts/modules.json` 与 `contracts/api.md`）：

| 编号 | 模块名称 | 计算特征 | 部署约束 | 实现位置 |
|---|---|---|---|---|
| M1 | 视频采集 | I/O 与硬件绑定 | 强制本地 | `android/.../presentation/VisionAnalysisScreen.kt` |
| M2 | 图像预处理 | 轻量转换与编码 | 本地或远程 | `android/.../vision/ImagePreprocessor.kt` / `server/.../vision_service.py` |
| M3 | 人脸检测与特征提取 | 计算密集 | 本地或远程 | `android/.../vision/FaceLandmarkerProcessor.kt` / `server/.../vision_service.py` |
| M4 | 面部表情识别 | 轻量排序过滤 | 本地或远程 | `android/.../vision/HeadPoseEstimator.kt` / `server/.../vision_service.py` |
| M5 | 头部姿态估计 | 轻量矩阵分解 | 本地或远程 | `android/.../vision/HeadPoseEstimator.kt` / `server/.../vision_service.py` |
| M6 | 音频采集 | I/O 与硬件绑定 | 强制本地 | `android/.../capture/AudioCaptureManager.kt` |
| M7 | 音频预处理 | 轻量重采样与归一化 | 本地或远程 | `android/.../domain/usecase/AudioPreprocessor.kt` |
| M8 | 流式语音识别（ASR） | 计算密集 | 本地或远程 | `android/.../data/audio/SherpaOnnxAsrRepository.kt` |
| M9 | 多模态时间戳对齐 | 轻量窗口汇聚 | 本地或远程 | `android/.../domain/usecase/MultimodalAligner.kt` |
| M10 | 训练反馈与展示 | UI 渲染与规则提示 | 强制本地 | `android/.../domain/usecase/InterviewFeedbackEngine.kt` & `VisionAnalysisScreen.kt` |

## 2. 项目目录结构

```text
interview-system/
├─ README.md                                  # 项目总览、详细部署、排障与实验复现指南
├─ contracts/                                 # 双端接口契约与 M1-M10 元数据定义
│  ├─ api.md
│  └─ modules.json
├─ android/                                   # Android 移动端（单模块 Clean Architecture）
│  ├─ build.gradle.kts / settings.gradle.kts / gradle.properties / gradlew(.bat)
│  └─ app/
│     ├─ build.gradle.kts                     # Android 依赖、MediaPipe Tasks 与 Sherpa-ONNX 配置
│     └─ src/
│        ├─ main/AndroidManifest.xml          # 相机、录音与网络权限声明
│        ├─ debug/AndroidManifest.xml         # Debug 明文 HTTP 访问配置
│        ├─ main/assets/face_landmarker.task  # MediaPipe 人脸关键点模型（构建自动校验 SHA256）
│        ├─ main/java/edu/interview/
│        │  ├─ MainActivity.kt                # 首页（服务连通性测试、会话创建、进入实时分析）
│        │  ├─ InterviewApi.kt                # 基础 HTTP 客户端
│        │  ├─ di/AppContainer.kt             # 手动依赖注入组合根
│        │  ├─ domain/
│        │  │  ├─ model/InterviewModels.kt    # 切分模式、网络档位、遥测与切换事件领域模型
│        │  │  ├─ repository/AsrRepository.kt # 语音识别仓库契约接口
│        │  │  └─ usecase/                    # AdaptivePartitionDecider、AudioPreprocessor、MultimodalAligner、InterviewFeedbackEngine
│        │  ├─ data/
│        │  │  ├─ adaptive/RuntimeStateMonitor.kt        # 电量、温控、网络事件与 RTT 监测器
│        │  │  ├─ audio/SherpaOnnxAsrRepository.kt         # Sherpa-ONNX 流式 ASR 实现
│        │  │  └─ vision/                                  # PartitionedVisionRepository（四模式切分路由）与 RemoteVisionClient（OkHttp WS）
│        │  ├─ vision/                        # FaceLandmarkerProcessor、HeadPoseEstimator、ImagePreprocessor
│        │  ├─ capture/AudioCaptureManager.kt # 16kHz 单声道 PCM16 录音采集
│        │  ├─ benchmark/                     # BenchmarkControl（5s 预热 + 60s 测速与切换日志）与 VisionMetricsRecorder
│        │  └─ presentation/                  # VisionViewModel 与 VisionAnalysisScreen（Compose 界面）
│        └─ test/java/edu/interview/CoreTest.kt  # Android 核心逻辑单元测试（9 项）
├─ server/                                    # Python 服务端（FastAPI + MediaPipe 同构推理）
│  ├─ requirements.txt
│  ├─ app/
│  │  ├─ __init__.py
│  │  ├─ main.py                              # FastAPI 应用入口与 lifespan 管理
│  │  ├─ core/
│  │  │  ├─ errors.py                         # 统一 JSON 错误信封与异常处理
│  │  │  └─ network_sim.py                    # 四档可控带宽与 RTT 延迟注入器
│  │  ├─ schemas/vision_dto.py                # Pydantic v2 DTO 模型
│  │  ├─ services/vision_service.py           # MediaPipe Python 同构推理（M2-M5）
│  │  └─ api/routes/
│  │     ├─ health_routes.py                  # /health 健康检查路由
│  │     ├─ session_routes.py                 # /api/v1/sessions 与 /api/v1/modules 路由
│  │     └─ vision_ws_routes.py               # /ws/v1/vision WebSocket 切分推理与 Ping 网关
│  └─ tests/test_api.py                       # 服务端接口与 WebSocket 单元测试（8 项）
├─ experiments/
│  ├─ scripts/                                # analyze_results.py、solve_min_cut.py、run_adb_monitor.py、各类绘图与测试脚本
│  └─ results/
│     ├─ raw/                                 # 真机原始实验数据（CSV + 元数据 + 切换日志）
│     └─ summary/                             # 汇总指标表与最小割求解结果
└─ docs/                                      # 课程最终报告、设计文档、实验记录与图表素材
   ├─ 软件架构课程项目最终报告.docx            # 最终提交课程项目报告（含完整数据、C&C/部署视图与 ADR）
   ├─ midterm_performance_results.md          # Part A 单机性能基线报告（9 轮）
   ├─ part_b_design.md                        # Part B 切分与限速网关详细设计
   ├─ part_b_results.md                       # Part B 跨设备多因素实验与 ATAM 权衡报告（19 轮）
   ├─ part_c_design.md                        # Part C 运行时动态切分设计、C&C/部署视图与 ADR
   └─ report-assets/                          # Mermaid 源文件与架构图/对比图/时间线图 PNG
```

## 3. 详细部署与运行步骤（以下命令均从仓库根目录执行）

### 3.0 前置环境准备

- **Python 环境**：Python 3.12+（推荐 3.13）
- **Android 构建环境**：JDK 17 或 JDK 21（Gradle 8.9 最高支持 JDK 21，切勿使用 JDK 25）、Android SDK 35、Build-Tools 34、Gradle 8.9
- **联调设备**：Android 手机或平板（开启开发者选项与 USB 调试），以及一根 USB 数据线或同一局域网 Wi-Fi / 个人热点

### 3.1 部署并启动 Python 服务端

1. 创建虚拟环境并安装依赖（国内网络建议添加清华镜像参数 `-i https://pypi.tuna.tsinghua.edu.cn/simple`）：

```powershell
python -m venv server/.venv
server/.venv/Scripts/python -m pip install -i https://pypi.tuna.tsinghua.edu.cn/simple -r server/requirements.txt
```

2. 确认模型文件 `android/app/src/main/assets/face_landmarker.task` 存在。若需将 `server/` 单独拷贝至其他主机部署，请一并携带该 `.task` 模型文件，并保持相对路径一致或修改 `server/app/services/vision_service.py` 中的 `DEFAULT_MODEL_PATH`
3. 启动 FastAPI 服务（注意必须监听 `0.0.0.0`，否则手机无法通过局域网访问）：

```powershell
server/.venv/Scripts/python -m uvicorn app.main:app --app-dir server --host 0.0.0.0 --port 8000
```

4. 验证服务端运行正常：浏览器访问 `http://127.0.0.1:8000/health` 应返回 `{"code":"OK",...}`；接口文档见 `http://127.0.0.1:8000/docs`
5. 另开终端运行服务端单元测试（预期 `8 passed`）：

```powershell
Push-Location server
.venv/Scripts/python -m pytest -v
Pop-Location
```

### 3.2 构建并安装 Android 客户端

1. 在 `android/` 目录下创建或编辑 `android/local.properties`，配置本机 Android SDK 路径（Windows 需注意反斜杠转义）：

```properties
sdk.dir=D\:\\Android\\Sdk
```

2. `android/settings.gradle.kts` 已内置阿里云与腾讯云 Maven 镜像。推荐使用 **Android Studio** 直接打开 `android/` 目录同步构建，或在命令行运行单元测试与 Debug APK 编译：

```powershell
Push-Location android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
Pop-Location
```

3. 手机开启 **开发者选项 -> USB 调试** 后连接电脑，确认设备在线（状态应为 `device`）：

```powershell
adb devices
```

4. 安装 Debug APK 到真机（若 `adb` 未加入系统 `PATH`，请替换为 `<AndroidSDK>\platform-tools\adb.exe`）：

```powershell
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

5. **可选端侧流式语音识别模型（M8）**：因中文 Zipformer 模型体积较大未纳入仓库，如需完整体验实时语音转写，请下载 `sherpa-onnx` 中文流式 Zipformer 模型文件（`encoder.int8.onnx`、`decoder.onnx`、`joiner.onnx`、`tokens.txt`），放入 `android/app/src/main/assets/sherpa-onnx-streaming-zipformer-zh/` 后重新编译，或通过 `adb push` 推送至应用私有目录 `files/models/sherpa-onnx-streaming-zipformer-zh/`

### 3.3 端云联调连接方式（二选一）

- **方式 A（推荐，免防火墙与校园网干扰）：USB `adb reverse` 隧道**
  1. 在电脑终端执行端口反向代理：`adb reverse tcp:8000 tcp:8000`
  2. 打开手机 App 首页，在“服务端地址”输入 `http://127.0.0.1:8000`
- **方式 B（无线测试场景）：局域网 Wi-Fi / 个人热点**
  1. 在电脑执行 `ipconfig` 查看当前无线网卡的 `IPv4 地址`（例如 `192.168.1.25`）
  2. 确保手机与电脑处于同一局域网（或手机开热点让电脑连接）
  3. 打开手机 App 首页，在“服务端地址”输入 `http://<电脑IPv4>:8000`

点击首页 **“测试服务连接 / 查询模块”**，提示“服务连接成功”并显示 M1–M10 模块列表后，点击 **“进入模拟面试实时分析”** 并授予相机与麦克风权限即可开始使用

## 4. 常见意外情况与排查指南

| 现象 / 报错 | 可能原因 | 解决方法 |
|---|---|---|
| Gradle 报错不支持当前 Java 版本或下载 `gradle-8.9` 超时 | 本机默认 JDK 为 25 或网络拦截 Gradle 分发包 | 切换 `JAVA_HOME` 或 Android Studio Gradle JDK 为 **JDK 17 / 21**；下载超时时可手动下载 `gradle-8.9-bin.zip` 解压后改用本地 `gradle.bat` 构建 |
| `adb devices` 显示 `unauthorized` 或安装 APK 被系统拦截 | 手机未授权调试或厂商安全策略拦截 | 拔插数据线并在手机弹窗勾选“一律允许”；vivo/OPPO/小米等机型请在开发者选项中同时打开“USB 调试（安全设置）”与“USB 安装” |
| 电脑访问 `127.0.0.1:8000` 正常，但手机填局域网 IP 连接超时 | 防火墙拦截、校园网 AP 隔离、全局代理劫持或监听地址错误 | 1) 确认 Uvicorn 使用 `--host 0.0.0.0`；2) 关闭系统全局代理或排除局域网网段；3) 在管理员 PowerShell 放行端口 `New-NetFirewallRule -DisplayName "InterviewServer8000" -Direction Inbound -Protocol TCP -LocalPort 8000 -Action Allow`；4) 校园网存在 AP 隔离时改用手机热点或方式 A `adb reverse` |
| WebSocket 切分推理报错 `Face model not found` | 服务端未找到 `face_landmarker.task` | 确认 `android/app/src/main/assets/face_landmarker.task` 未被移动，且按 3.1 节命令从仓库根目录启动 |
| 反复测试后担心实验数据占用手机存储空间 | 每次基准测试会在公共目录导出 CSV 与 JSON | 数据保存在手机 `Documents/<RUN_ID>/`（单次 60 秒约数百 KB），电脑端 `adb pull` 拉取完毕后可在手机文件管理中直接删除，不影响 App 运行 |
| 进入界面后只有视觉分析而无语音转写文字 | 外部中文 ASR 模型未内置在仓库中 | 不影响 Part A/B/C 所有视觉切分与自适应实验；如需启用语音转写，按 3.2 节步骤补齐 Zipformer 模型文件即可 |

## 5. 计算切分与实验复现命令（均从仓库根目录执行）

1. 在电脑端启动资源监测脚本等待手机实验开始（`--adb` 可按需指定 `adb.exe` 完整路径）：

```powershell
server/.venv/Scripts/python experiments/scripts/run_adb_monitor.py --adb adb --serial <DEVICE_SERIAL> --out experiments/results/raw
```

2. 在手机/平板选择切分模式（`全本地` / `全远程` / `M2后切分` / `M3后切分`）、网络档位（`局域网无限制` / `WiFi 20M` / `4G 5M` / `弱网 1M`）与场景（`S1`/`S2`/`S3`），点击“开始5+60秒实验”
3. 拉取手机 `Documents/<RUN_ID>/` 下的 `vision_frames.csv`、`run_metadata.json`（及动态模式下的 `partition_switches.csv`）至 `experiments/results/raw/<RUN_ID>/`
4. 使用 `server/.venv/Scripts/python`（已包含 `matplotlib`）运行指标汇总、最小割求解与图表生成：

```powershell
server/.venv/Scripts/python experiments/scripts/analyze_results.py
server/.venv/Scripts/python experiments/scripts/solve_min_cut.py --config experiments/results/summary/partb_profiling.json
server/.venv/Scripts/python experiments/scripts/generate_charts.py
server/.venv/Scripts/python experiments/scripts/generate_partb_charts.py
server/.venv/Scripts/python experiments/scripts/generate_partc_timeline.py experiments/results/raw/<PARTC_RUN_ID>
```

5. 运行实验脚本单元测试：

```powershell
server/.venv/Scripts/python -m unittest discover -s experiments/scripts -p "test_*.py" -v
```

## 6. 文档与实验产物索引

- **课程项目最终报告**：`docs/软件架构课程项目最终报告.docx`（汇总 Part A/B/C 架构演进、实测数据、ATAM 权衡矩阵、C&C/部署视图与 ADR）
- **Part A 单机基线报告**：`docs/midterm_performance_results.md`（覆盖 vivo `V2307A` 9 轮测试，端到端 P90 稳定在 47.2–49.5 ms，28.7–29.9 FPS）
- **Part B 设计与实验报告**：`docs/part_b_design.md` 与 `docs/part_b_results.md`（覆盖旗舰手机 `SM8650` + 入门平板 `SM4450` 共 19 轮实测与 ATAM 权衡分析）
- **Part C 动态切分设计与视图**：`docs/part_c_design.md`（包含 C&C 视图、部署视图与 4 项 ADR，动态时间线图见 `docs/report-assets/partc_dynamic_timeline.png`）
