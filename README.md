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
├─ README.md                                  # 项目总览、构建运行与实验复现指南
├─ contracts/                                 # 双端接口契约与 M1-M10 元数据定义
│  ├─ api.md
│  └─ modules.json
├─ android/                                   # Android 移动端（单模块 Clean Architecture）
│  └─ app/src/
│     ├─ main/assets/face_landmarker.task     # MediaPipe 人脸关键点模型（构建自动校验 SHA256）
│     ├─ main/java/edu/interview/
│     │  ├─ MainActivity.kt                   # 首页（服务连通性测试、会话创建、进入实时分析）
│     │  ├─ InterviewApi.kt                   # 基础 HTTP 客户端
│     │  ├─ di/AppContainer.kt                # 手动依赖注入组合根
│     │  ├─ domain/                           # 领域模型、Repository 接口与纯 Kotlin 核心算法（M7/M9/M10/决策器）
│     │  ├─ data/                             # 本地与远程数据层实现（WebSocket 网关客户端、切分路由、状态监测）
│     │  ├─ vision/                           # MediaPipe 处理器、图像预处理与欧拉角解算
│     │  ├─ capture/                          # 16kHz 单声道 PCM16 录音采集
│     │  ├─ benchmark/                        # 5s 预热 + 60s 正式测速控制器与切换事件记录器
│     │  └─ presentation/                     # VisionViewModel 与 Compose 界面
│     └─ test/java/edu/interview/CoreTest.kt  # Android 核心逻辑单元测试（9 项）
├─ server/                                    # Python 服务端（FastAPI + MediaPipe 同构推理）
│  ├─ requirements.txt
│  ├─ app/
│  │  ├─ main.py                              # FastAPI 应用入口与 lifespan 管理
│  │  ├─ core/                                # 统一异常信封（errors.py）与限速/RTT 模拟器（network_sim.py）
│  │  ├─ schemas/vision_dto.py                # Pydantic v2 请求与响应模型
│  │  ├─ services/vision_service.py           # MediaPipe Python 同构推理（M2-M5）
│  │  └─ api/routes/                          # REST（health/sessions）与 WebSocket（/ws/v1/vision）路由
│  └─ tests/test_api.py                       # 服务端接口与 WebSocket 单元测试（8 项）
├─ experiments/
│  ├─ scripts/                                # ADB 资源监测、汇总统计、最小割求解与绘图脚本
│  └─ results/
│     ├─ raw/                                 # 真机原始实验数据（CSV + 元数据 + 切换日志）
│     └─ summary/                             # 汇总指标表与最小割求解结果
└─ docs/                                      # 技术设计方案、实验报告与图表素材
   ├─ midterm_performance_results.md          # Part A 单机性能基线报告（9 轮）
   ├─ part_b_design.md                        # Part B 切分与限速网关详细设计
   ├─ part_b_results.md                       # Part B 跨设备多因素实验与 ATAM 权衡报告（19 轮）
   ├─ part_c_design.md                        # Part C 运行时动态切分设计、C&C/部署视图与 ADR
   └─ report-assets/                          # 架构图、基线图、对比图与动态时间线图
```

## 3. 环境配置与快速启动（以下命令均从仓库根目录执行）

### 3.1 Python 服务端

建议使用 Python 3.12+，创建虚拟环境并安装依赖（若国内下载较慢可加 `-i https://pypi.tuna.tsinghua.edu.cn/simple`）：

```powershell
python -m venv server/.venv
server/.venv/Scripts/python -m pip install -r server/requirements.txt
```

启动服务端（监听 `0.0.0.0:8000`）：

```powershell
server/.venv/Scripts/python -m uvicorn app.main:app --app-dir server --host 0.0.0.0 --port 8000
```

另开终端运行服务端单元测试：

```powershell
Push-Location server
.venv/Scripts/python -m pytest -q
Pop-Location
```

- **模型路径提示**：服务端默认读取仓库内的 `android/app/src/main/assets/face_landmarker.task`；若将 `server/` 单独部署到云服务器，需一并携带该模型文件并保证相对路径一致或调整 `server/app/services/vision_service.py` 中的 `DEFAULT_MODEL_PATH`
- Swagger 接口文档地址：`http://127.0.0.1:8000/docs`

### 3.2 Android 客户端

- **环境要求**：JDK 17 或 JDK 21（Gradle 8.9 最高支持 JDK 21，请勿使用 JDK 25 作为 Gradle JVM）、Android SDK 35、Build-Tools 34、Gradle 8.9
- **本地 SDK 配置**：在 `android/local.properties` 中设置 `sdk.dir`（例如 `sdk.dir=D\:\\Android`）；`android/settings.gradle.kts` 已内置阿里云与腾讯云 Maven 镜像
- **运行单元测试与编译 Debug APK**：
  - 推荐直接用 **Android Studio** 打开 `android/` 目录同步并构建
  - 若在命令行构建，直接执行（若本机 `.\gradlew.bat` 在线下载 Gradle 8.9 遇到网络/SSL 拦截，可改用本地已解压的 `gradle-8.9\bin\gradle.bat`）：

```powershell
Push-Location android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
Pop-Location
```

- **真机安装与 USB 联调**（若 `adb` 未加入系统 `PATH`，请替换为 `<AndroidSDK>\platform-tools\adb.exe`）：

```powershell
adb reverse tcp:8000 tcp:8000
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

  - 在 App 首页“服务端地址”输入 `http://127.0.0.1:8000`（走 USB 隧道）或电脑局域网 IP，点击“测试服务连接 / 查询模块”确认连通后进入实时分析页
  - **可选端侧流式语音识别模型（M8）**：将 `sherpa-onnx` 中文流式 Zipformer 模型文件（`encoder.int8.onnx`、`decoder.onnx`、`joiner.onnx`、`tokens.txt`）放入 `android/app/src/main/assets/sherpa-onnx-streaming-zipformer-zh/` 后重新编译，或推送至设备应用私有目录 `files/models/sherpa-onnx-streaming-zipformer-zh/`

## 4. 计算切分与实验复现命令（均从仓库根目录执行）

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

## 5. 文档与实验产物索引

- **Part A 单机基线报告**：`docs/midterm_performance_results.md`（覆盖 vivo `V2307A` 9 轮测试，端到端 P90 稳定在 47.2–49.5 ms，28.7–29.9 FPS）
- **Part B 设计与实验报告**：`docs/part_b_design.md` 与 `docs/part_b_results.md`（覆盖旗舰手机 `SM8650` + 入门平板 `SM4450` 共 19 轮实测与 ATAM 权衡分析）
- **Part C 动态切分设计与视图**：`docs/part_c_design.md`（包含 C&C 视图、部署视图与 4 项 ADR，动态时间线图见 `docs/report-assets/partc_dynamic_timeline.png`）
