# Part C 运行时动态切分系统设计、架构视图与 ADR

## 1. 总体目标与核心机制

在 Part A（单机基线）和 Part B（多因素静态切分实验）的结论基础上，Part C 在移动端构建支持**运行时动态重切分（Runtime Dynamic Re-partitioning）**的自适应调度系统，使应用在不中断摄像头预览和作答流程的前提下，根据实时网络、电量与设备负载自动在 `LOCAL_ALL`（全本地）与 `SPLIT_AFTER_M2`（M2 端侧压缩后卸载 M3–M5）之间热切换

## 2. 核心组件设计与实现方案

### 2.1 状态监测器（`RuntimeStateMonitor`）

位于客户端 `data/adaptive/RuntimeStateMonitor.kt`，负责统一采集三类运行时指标并输出 `RuntimeTelemetry`：

- **网络状态与主动探测**：
  - 使用系统 `ConnectivityManager.NetworkCallback` 监听网络可用性与连接类型变化（WiFi / 蜂窝 / 无网）作为**事件触发源**
  - 在 `UNLIMITED` 或远程模式下直接复用 WebSocket 返回的实测 `networkRoundtripMs`（滑动平均最近 5 帧）；当处于 `LOCAL_ALL` 模式且网络在线时，每 3 秒通过 WebSocket 发送轻量的 `ping` 心跳探针（16 字节头 + 空负载）测量当前真实往返 `probeRttMs`（包含服务端限速模拟的 RTT 延迟，便于演示网络恢复）
- **电量与充电状态**：通过 `BatteryManager` 读取当前电量百分比（`batteryPct`）与是否插电（`isCharging`），并注册电量变化监听
- **设备负载与温控状态**：通过 `PowerManager.currentThermalStatus`（API 29+）读取系统温控等级（`thermalStatus`），并统计端侧最近 5 帧的 `localProcessingMs` 滑动均值及 `ActivityManager.MemoryInfo` 可用内存比例

### 2.2 切分决策器（`AdaptivePartitionDecider`）

位于 `domain/usecase/AdaptivePartitionDecider.kt`（纯 Kotlin，可 100% 单元测试），结合 Part B 实测拐点采用**“事件触发 + 周期兜底（2 秒）”**与**滞回防抖（冷却窗口 5 秒）**策略：

| 触发条件（基于 Part B 实测拐点） | 目标模式 | 决策逻辑说明 |
|---|---|---|
| 网络断开或 `probeRttMs > 160 ms`（连续 2 次或当前处于远程） | `LOCAL_ALL` | Part B 实测 4G 5M（RTT 183ms）下 P90 已超 200ms 阈值，必须回切本地保流畅 |
| 网络恢复（连续 2 次探针 `probeRttMs < 110 ms`）且（`!isCharging && batteryPct <= 25` 或 `thermalStatus >= 2` 或 `localAvgMs > 55 ms`） | `SPLIT_AFTER_M2` | 处于低电、发热或低算力（如 `SM4450` 本地 65ms）且网络良好时，卸载降 CPU 与省电 |
| 电量恢复/插电、设备不发热且端侧算力充裕（`localAvgMs <= 45 ms`） | `LOCAL_ALL` | 旗舰设备充裕状态下本地 P90 仅 47ms，切回本地获取最高帧率 |
| 距上次切换不足 `5000 ms`（断网保护除外） | 保持不变 | 滞回与冷却窗口防止临界带宽附近反复横跳 |

- **双模运行支持**：在 `VisionViewModel` 中提供 **“自动动态切分（Auto）”** 与 **“手动锁定模式（Manual）”** 开关；开启 Auto 时，界面顶部实时展示当前模式、实时 RTT/电量/热状态，以及最近 5 条带时间戳的切换原因日志（供产品展示与演示验收）
- **热切换演示辅助**：支持在 Auto 模式下手动切换服务端网络模拟档位（如从 `WiFi 20M` 切到 `弱网 1M` 再切回 `WiFi 20M`），或开启“模拟低电量/高负载”演示开关，方便现场 10 秒内稳定触发完整动态切换闭环

### 2.3 切分执行器（`PartitionedVisionRepository` 热切换增强）

- 切分执行器复用 `PartitionedVisionRepository` 的 `@Volatile var partitionMode`：当决策器输出新模式后，仅更新目标模式枚举并在后台静默建立/复用或保活 WebSocket 连接（在 Auto 模式下保留 WebSocket 心跳连接以便随时无感卸载与回切），**完全不重建 CameraX `Preview` 与 `ImageAnalysis` 用例**，实现零黑屏热切换
- `BenchmarkControl` 扩展记录动态切分事件流（`partition_switches.csv`：记录每次切换的 `timestamp_ns`、`from_mode`、`to_mode`、`reason`、`rtt_ms`、`battery_pct`），以及 `vision_frames.csv` 每帧实际使用的 `partition_mode`，用于绘制动态切换时间线图

## 3. 组件—连接器（C&C）视图

```mermaid
flowchart LR
    subgraph Mobile["移动终端 (Android App)"]
        Cam["视频采集端 (M1 CameraX)"]
        Mon["状态监测器 (RuntimeStateMonitor)"]
        Dec["切分决策器 (AdaptivePartitionDecider)"]
        Exec["切分执行器 (PartitionedVisionRepository)"]
        Local["本地推理引擎 (M2-M5 MediaPipe)"]
        UI["反馈展示与调度面板 (M10 Compose UI)"]
        Bench["基准与切换记录器 (BenchmarkControl)"]
    end

    subgraph Server["远程服务器 (Python FastAPI)"]
        GW["WebSocket 推理网关 (/ws/v1/vision)"]
        NetSim["限速与 RTT 模拟器 (NetworkSimulator)"]
        Remote["同构推理服务 (M2-M5 Python MediaPipe)"]
    end

    Cam -->|"内存 ImageProxy 帧流"| Exec
    Mon -->|"StateFlow 遥测状态 (事件/2s周期)"| Dec
    Dec -->|"热切换指令 (PartitionMode)"| Exec
    Dec -->|"切换原因日志"| UI
    Exec -->|"本地内存调用"| Local
    Exec -->|"OkHttp WebSocket 二进制长连接 / 心跳 Ping"| GW
    GW -->|"异步限速队列"| NetSim
    NetSim -->|"线程池调用"| Remote
    Local -->|"VisionResult"| UI
    GW -->|"JSON 推理结果 + 耗时"| Exec
    Exec -->|"帧结果与分段耗时"| Bench
```

## 4. 部署视图

```mermaid
flowchart TD
    subgraph Phone["移动设备节点 (Android 8.0+ / API 26+)"]
        App["edu.interview APK\n(Compose UI + CameraX + MediaPipe 0.10.21\n+ OkHttp WebSocket + 状态监测/决策器)"]
    end

    subgraph Link["可控网络链路"]
        Net["USB ADB Reverse (tcp:8000) / WiFi 局域网\n(网关模拟 WiFi 20M / 4G 5M / 弱网 1M)"]
    end

    subgraph Host["PC / 云端服务器节点 (Python 3.12+ / Uvicorn)"]
        Srv["FastAPI 异步进程 + MediaPipe 推理线程池\n(复用 face_landmarker.task 模型)"]
    end

    App <-->|"TCP / WebSocket 二进制帧 + JSON 控制/响应"| Net
    Net <-->|"TCP / WebSocket"| Srv
```

## 5. 架构决策记录（ADR）

### ADR-01：状态监测与切分决策放在客户端而非云端
- **背景**：运行时需要根据网络、电量和负载决定本地或远程执行，决策模块可以放在手机端，也可以放在服务端集中决策后下发指令
- **备选方案**：
  1. **云端决策**：手机定时上报电量/负载给服务端，服务端计算后下发切分策略
  2. **客户端本地决策（选用）**：由手机端 `RuntimeStateMonitor` 与 `AdaptivePartitionDecider` 直接在本地完成监测与决策
- **选择理由**：当网络突然断开或严重拥塞时，云端决策指令根本无法及时到达手机；客户端本地决策在弱网/断网瞬间即可 0 延迟回切 `LOCAL_ALL`，天然具备离线兜底能力，且保护电量与系统负载隐私不上报

### ADR-02：重切分触发机制采用“事件触发 + 周期兜底”
- **背景**：纯定时轮询（如每 100ms）会增加耗电与锁竞争，纯事件监听又可能遗漏渐进式网络恶化或连续发热
- **备选方案**：
  1. 纯固定周期轮询
  2. 纯系统回调事件驱动
  3. **事件触发 + 2 秒周期兜底 + 5 秒冷却滞回（选用）**
- **选择理由**：网络断连、充电插拔等离散变化由系统回调即时响应；渐进式 RTT 升高与端侧耗时爬坡由 2 秒周期兜底捕获；同时通过 **RTT 滞回区间（回切阈值 160ms vs 恢复阈值 110ms）+ 5 秒冷却期** 彻底避免临界带宽下的模式震荡

### ADR-03：热切换采用无状态帧路由而非重建 CameraX 会话
- **背景**：切换本地与远程执行时，需保证摄像头画面与面试作答过程不断流
- **备选方案**：
  1. 切换模式时重新绑定 CameraX 用例并重新建立 WebSocket
  2. **保持 CameraX 采集流与 WebSocket 长连接常驻，仅切换每帧路由分支（选用）**
- **选择理由**：重新绑定 CameraX 会导致 300–800 ms 的预览黑屏闪断；保持采集与长连接常驻、仅原子切换 `PartitionMode` 枚举可实现帧级无缝切换

### ADR-04：使用轻量 WebSocket Ping 探针实现本地模式下的网络恢复感知
- **背景**：当系统因弱网回切至 `LOCAL_ALL` 后，业务图像帧不再发往服务端，若不探测网络则无法感知网络何时恢复
- **备选方案**：
  1. 回切本地后不再主动恢复远程，等待用户手动重置
  2. **在 `LOCAL_ALL` 下每 3 秒发送 16 字节 WebSocket Ping 探针测量真实 RTT（选用）**
- **选择理由**：16 字节探针几乎不占带宽与 CPU，却能持续感知外部网络（及网关限速档位）的恢复，保证“弱网切回本地 $\rightarrow$ 网络恢复再切回云端”闭环完整可用

## 6. 动态切换验证与演示方案

1. **单元测试**：在 `CoreTest.kt` 中覆盖 `AdaptivePartitionDecider` 的全部状态转移（弱网回切、冷却防抖、低电/高负载卸载、网络恢复重新卸载）
2. **真机动态切换录屏/实测脚本**：在 `Auto` 模式下连续录制 60 秒动态场景：
   - `0–15s`：低电/模拟高负载 + `WiFi 20M` $\rightarrow$ 稳定运行在 `SPLIT_AFTER_M2`（低 CPU 占用）
   - `15–35s`：切换至 `弱网 1M` $\rightarrow$ 自动触发 **切回 `LOCAL_ALL`**（帧率从 1–2 FPS 迅速恢复至 15–30 FPS）
   - `35–60s`：网络恢复为 `WiFi 20M` $\rightarrow$ 探针测得 RTT < 110ms 后自动 **切回 `SPLIT_AFTER_M2`**
3. **时间线图表产出**：新增 `experiments/scripts/generate_partc_timeline.py`，读取真机动态运行 CSV 绘制“端到端延迟、CPU 占用与切分模式随时间跳变”的时间线图作为最终报告与演示核心证据
