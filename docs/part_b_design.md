# Part B 计算切分与多因素实验详细设计方案

## 1. 切分范围与数据流图（DAG）定义

Part B 以视觉核心链路 `M1 -> M2 -> M3 -> M4 / M5 -> M10` 为实验对象，各节点职责、计算特征与部署约束如下：

| 节点 | 名称 | 计算特征 | 部署约束 | 核心输入与输出 |
|---|---|---|---|---|
| M1 | 视频采集 | I/O 与硬件绑定 | 强制本地 | CameraX 采集 `ImageProxy` 原始帧与时间戳 |
| M2 | 图像预处理 | 轻量计算 + 编码 | 本地或远程 | 方向旋转、尺寸调整及 JPEG 编码压缩 |
| M3 | 人脸检测与特征提取 | 计算密集 | 本地或远程 | MediaPipe 人脸关键点（478 点）与 4×4 变换矩阵 |
| M4 | 面部表情识别 | 轻量计算 / 排序 | 本地或远程 | 提取并过滤排序 Top 5 Blendshapes 动作系数 |
| M5 | 头部姿态估计 | 轻量矩阵分解 | 本地或远程 | 4×4 列主序矩阵分解为 Yaw / Pitch / Roll |
| M10 | 训练反馈与展示 | UI 渲染与交互 | 强制本地 | 关键点叠加绘制、姿态/动作展示与延迟统计 |

系统支持以下 4 种切分配置（覆盖所有合法切分边）：

1. `LOCAL_ALL`（全本地）：`M1 -> M2 -> M3 -> M4/M5 -> M10` 全部在手机端执行，跨端传输成本为 0
2. `REMOTE_ALL`（全远程）：`M1` 本地采集后通过高保真编码（JPEG 95% 原始方向帧）上传至服务端，服务端执行 `M2 -> M3 -> M4/M5`，结果回传手机 `M10`
3. `SPLIT_AFTER_M2`（轻预处理切分）：手机本地完成 `M2` 方向旋转、480×640 归一化及 70% 质量 JPEG 压缩，仅上传精简帧至服务端执行 `M3 -> M4/M5`
4. `SPLIT_AFTER_M3`（特征切分）：手机本地完成 `M2 + M3` 推理，仅将 478 个三维关键点、原始 Blendshapes 与 4×4 矩阵序列化为轻量 JSON 上传至服务端执行 `M4/M5` 后处理

## 2. Python 服务端架构与实现方案（`server/`）

服务端按 `fastapi-boilerplate-style` 分层重构，保持 `routes -> services -> core` 职责分离，不引入数据库以控制原型复杂度

### 2.1 目录结构规划

```text
server/
├─ requirements.txt                  # 新增 mediapipe、numpy、pillow、websockets
└─ app/
   ├─ main.py                        # FastAPI 入口、lifespan 管理与统一异常注册
   ├─ core/
   │  ├─ errors.py                   # 统一 error_response 异常信封
   │  └─ network_sim.py              # 可控带宽限速器与 RTT 延迟注入器
   ├─ schemas/
   │  └─ vision_dto.py               # 远程推理请求/响应与限速配置 Pydantic DTO
   ├─ services/
   │  ├─ vision_service.py           # MediaPipe Python 同构推理（M2-M5 独立算子）
   │  └─ partition_session.py        # WebSocket 会话统计（流量字节、R_i 耗时）
   └─ api/routes/
      ├─ health_routes.py            # /health 探活与状态
      ├─ session_routes.py           # /api/v1/sessions 与 /api/v1/modules
      └─ vision_ws_routes.py         # /ws/v1/vision 实时二进制切分推理网关
```

### 2.2 核心功能与对应技术方案

- **端云同构视觉推理（`app/services/vision_service.py`）**：使用 `mediapipe` Python SDK 加载与 Android 端完全一致的 `face_landmarker.task` 模型文件（`SHA256: 64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff`），使用 `Pillow` + `numpy` 完成 JPEG 解码与旋转（`M2`），复用与端侧 `HeadPoseEstimator` 完全一致的列主序矩阵欧拉角分解公式（`M5`）和 Blendshapes 排序过滤（`M4`），保证端云输出结构与计算口径一致
- **WebSocket 长连接推理网关（`app/api/routes/vision_ws_routes.py`）**：采用 FastAPI 原生 WebSocket 长连接消除 HTTP 短连接反复建连开销；客户端发送二进制帧（自定义 16 字节定长头：切分模式枚举 + 帧序号 + 旋转角度 + 客户端发送单调时间戳，后接 JPEG 字节流或 JSON 特征字节），服务端异步线程池（`asyncio.to_thread`）执行 CPU 推理避免阻塞事件循环，返回包含 `m2_ms`、`m3_ms`、`m4_ms`、`m5_ms`、`server_total_ms`、`upload_bytes`、`download_bytes` 的 JSON 响应
- **可控网络限速与 RTT 模拟（`app/core/network_sim.py`）**：在服务端网关内实现基于 `asyncio` 的令牌桶限速器与人工 RTT 延迟注入器，支持通过客户端初始化握手消息或 REST 接口切换网络档位：
  - `WIFI_20M`：上行/下行限速 20 Mbps，基础 RTT 10 ms
  - `4G_5M`：上行/下行限速 5 Mbps，基础 RTT 40 ms
  - `WEAK_1M`：上行/下行限速 1 Mbps，基础 RTT 120 ms
  - `UNLIMITED`：不限速，仅局域网真实物理 RTT（用于测算纯服务端算力 $R_i$）

## 3. Android 客户端扩展方案（`android/`）

客户端保持单 `:app` Gradle 模块与 `ui -> domain <- data` 分层，不改动原有本地推理准确率逻辑

### 3.1 领域层扩展（`domain/`）

- `PartitionMode` 枚举：`LOCAL_ALL`、`REMOTE_ALL`、`SPLIT_AFTER_M2`、`SPLIT_AFTER_M3`
- `NetworkProfile` 枚举：`UNLIMITED`、`WIFI_20M`、`4G_5M`、`WEAK_1M`
- `VisionExecutionMetrics` 模型：记录单帧本地转换耗时、本地推理耗时、网络往返与传输耗时、服务端各阶段耗时、上行字节数 `uploadBytes`、下行字节数 `downloadBytes`

### 3.2 端云通信与切分执行（`data/`）

- **WebSocket 客户端（`data/vision/RemoteVisionClient.kt`）**：使用 **OkHttp WebSocket**（需在 `app/build.gradle.kts` 引入 `com.squareup.okhttp3:okhttp`）维护长连接；内置帧序列号与单调时钟对齐，在接收服务端结果后精确计算整段网络+远程计算往返耗时 `remote_roundtrip_ms`
- **切分路由仓库（`data/vision/PartitionedVisionRepository.kt`）**：实现 `VisionRepository` 统一接口，按当前 `PartitionMode` 自动路由执行路径：

```text
PartitionedVisionRepository.analyzeFrame(...)（拟议流程）
  │
  ├─ [LOCAL_ALL]
  │    本地执行 M2 + M3 + M4 + M5 → 直接返回 VisionResult
  │
  ├─ [REMOTE_ALL]
  │    本地将原始 ImageProxy 编码为 95% JPEG（带旋转角元数据）
  │    → WebSocket 发送至服务端执行 M2 + M3 + M4 + M5
  │    → 接收结果并记录 uploadBytes / server_ms / network_ms
  │
  ├─ [SPLIT_AFTER_M2]
  │    本地完成 M2 旋转与 70% JPEG 压缩
  │    → WebSocket 发送至服务端执行 M3 + M4 + M5
  │    → 接收结果并记录各段成本
  │
  └─ [SPLIT_AFTER_M3]
       本地完成 M2 + M3 推理，提取关键点、原始 Blendshapes 与 4×4 矩阵
       → WebSocket 发送轻量 JSON 特征至服务端执行 M4 + M5
       → 接收结果并记录各段成本
```

### 3.3 界面与基准记录扩展（`presentation/` & `benchmark/`）

- `VisionAnalysisScreen.kt` 与 `VisionViewModel.kt`：增加服务端地址配置、切分模式切换栏（4 种模式）、网络带宽档位切换栏（`UNLIMITED` / `20M` / `5M` / `1M`），并在画面下方实时显示当前模式、上行带宽（KB/s）与端到端延迟
- `BenchmarkControl.kt`：CSV 与 `run_metadata.json` 扩展记录 `partition_mode`、`network_profile`、`upload_bytes`、`download_bytes`、`remote_compute_ms`、`network_rtt_ms`、`e2e_render_ms`

## 4. DAG 成本建模与最小割求解方案（`experiments/scripts/`）

严格遵循任务书附录 A 的标准两层模型，构建可复算求解脚本 `experiments/scripts/solve_min_cut.py`

### 4.1 成本口径与采集方式

- **本地执行成本 $L_i$**：从 `LOCAL_ALL` 真实 profiling CSV 提取各节点平均耗时（$L_1$ 相机回调准备、$L_2$ 图像转换与编码、$L_3$ MediaPipe 推理、$L_4$ 表情提取、$L_5$ 姿态解算、$L_{10}$ 主线程渲染提交）
- **远程执行成本 $R_i$**：从 `UNLIMITED` 局域网无额外限速测试中读取服务端返回的真实耗时（$R_2, R_3, R_4, R_5$），强制本地节点 $M_1, M_{10}$ 的远程成本设为无穷大（$\infty$）
- **跨端传输成本 $C_{ij}$**：根据不同切分边在指定带宽档位（20M / 5M / 1M）下的真实负载大小与 RTT 实测计算：$\text{传输成本} = \text{RTT}/2 + \text{数据字节} / \text{有效带宽}$

### 4.2 最小割求解逻辑

由于视觉 DAG 节点数为 6 个（其中 2 个强制本地，4 个可切分，共 $2^4 = 16$ 种合法切分），`solve_min_cut.py` 同时使用 **s-t 最小割（构造源点 Local、汇点 Remote 的流网络求解）** 与 **全枚举校验**，输出：

1. 每种合法切分的精确总成本分解（本地计算 + 远程计算 + 跨端传输）
2. 不同带宽（20M / 5M / 1M）和不同设备档位下的理论最优切分方案
3. 与 `LOCAL_ALL`、`REMOTE_ALL` 的可复算对比表

## 5. 多因素受控实验矩阵与权衡分析规划

### 5.1 多因素实验矩阵

在可控网络环境下，固定 `S1`（及对照 `S2`）输入执行以下核心实验组合（每组 60 秒正式窗口，同步运行 `run_adb_monitor.py`）：

| 编号 | 切分模式 | 模拟网络 | 带宽上限 | 测量指标 |
|---|---|---|---|---|
| E1 | `LOCAL_ALL` | 无网络 | — | 端到端延迟、FPS、CPU%、PSS、带宽(0) |
| E2 | `REMOTE_ALL` | WiFi | 20 Mbps | 端到端延迟、FPS、CPU%、PSS、上/下行带宽 |
| E3 | `SPLIT_AFTER_M2` | WiFi | 20 Mbps | 端到端延迟、FPS、CPU%、PSS、上/下行带宽 |
| E4 | `SPLIT_AFTER_M3` | WiFi | 20 Mbps | 端到端延迟、FPS、CPU%、PSS、上/下行带宽 |
| E5 | `REMOTE_ALL` | 4G | 5 Mbps | 端到端延迟、FPS、CPU%、PSS、上/下行带宽 |
| E6 | `SPLIT_AFTER_M2` | 4G | 5 Mbps | 端到端延迟、FPS、CPU%、PSS、上/下行带宽 |
| E7 | `REMOTE_ALL` | 弱网 | 1 Mbps | 端到端延迟、FPS、CPU%、PSS、上/下行带宽 |
| E8 | `SPLIT_AFTER_M2` | 弱网 | 1 Mbps | 端到端延迟、FPS、CPU%、PSS、上/下行带宽 |

### 5.2 分析与图表产出

- 扩展 `analyze_results.py` 与 `generate_charts.py`，生成多因素对比图：**不同切分 × 不同带宽下的端到端延迟对比图**、**上行带宽占用对比图**、**手机端 CPU 负载下降对比图**
- 输出基于真实数据的 **ATAM 质量属性权衡矩阵（性能 × 端侧算力/能耗 × 带宽）**，量化验证“带宽充裕时卸载可降端侧 CPU 负载、带宽恶化至 1 Mbps 时全远程延迟反超本地而需本地预处理或回切”的规律
