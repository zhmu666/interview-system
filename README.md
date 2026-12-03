# 公务员模拟面试系统（计算切分与运行时自适应）

## 目录结构

- `android/`：Android 客户端（Kotlin + Jetpack Compose + CameraX + MediaPipe + sherpa-onnx）
- `server/`：Python 服务端（FastAPI + Pydantic + pytest）
- `contracts/`：双端接口契约 `api.md` 与业务节点元数据 `modules.json`
- `experiments/`：真机资源采集脚本、性能汇总分析脚本、图表生成脚本及原始数据目录 `results/raw/`
- `docs/`：性能基线口径文档 `midterm_performance_results.md` 与架构图素材 `report-assets/`

## 服务端启动与测试

需要 Python 3.12，在项目根目录执行：

```powershell
python -m venv server/.venv
server/.venv/Scripts/python -m pip install -r server/requirements.txt
server/.venv/Scripts/python -m uvicorn app.main:app --app-dir server --host 0.0.0.0 --port 8000
```

运行服务端测试：

```powershell
cd server
.venv/Scripts/python -m pytest -q
```

Swagger 文档地址：`http://127.0.0.1:8000/docs`

## Android 构建与模型准备

- 环境要求：JDK 17、Android SDK 35、Gradle 8.9（仓库已提供 Gradle Wrapper）
- 命令行构建与单元测试：

```powershell
cd android
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
```

- **流式语音识别模型（M8）**：将中文流式 Zipformer 模型文件（`encoder.int8.onnx`、`decoder.onnx`、`joiner.onnx`、`tokens.txt`）放入 `android/app/src/main/assets/sherpa-onnx-streaming-zipformer-zh/`，或通过 ADB 推送至设备应用私有目录 `files/models/sherpa-onnx-streaming-zipformer-zh/`
- 模拟器访问宿主机服务使用 `http://10.0.2.2:8000`，真机使用同局域网电脑 IP 并确保放行 8000 端口
- 视觉与语音分析页需按需授予 `CAMERA` 与 `RECORD_AUDIO` 权限

## Part A 单机基线实验与分析

1. 在真机运行 `S1`（正面稳定）、`S2`（缓慢转头/抬低头）、`S3`（适度遮挡）各 3 轮（共 9 轮），每轮点击“开始5+60秒实验”，同时在电脑端运行资源采集：

```powershell
python experiments/scripts/run_adb_monitor.py --serial <DEVICE_SERIAL> --run-dir experiments/results/raw/<RUN_ID>
```

2. 拉取手机端 `Documents/` 下生成的轮次目录至 `experiments/results/raw/`，补充每轮 `run_metadata.json` 中的 `brightness_and_environment` 与 `thermal_notes`
3. 运行汇总与绘图脚本（验证视觉端到端延迟 `e2e_render_ms` P90 ≤ 200 ms 等阈值）：

```powershell
python experiments/scripts/analyze_results.py
python experiments/scripts/generate_charts.py
```
