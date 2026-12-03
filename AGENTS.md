# 项目开发约定（interview-system）

## 代码风格技能调用

- 在编写或修改 `android/` 下的 Kotlin / Jetpack Compose / CameraX 代码前，先加载并遵循 `camerax-android-style` 技能（位于 `.agents/skills/camerax-android-style/SKILL.md`）
- 在编写或修改 `server/` 下的 Python / FastAPI / Pydantic 代码前，先加载并遵循 `fastapi-boilerplate-style` 技能（位于 `.agents/skills/fastapi-boilerplate-style/SKILL.md`）

## 核心架构与开发注意

- **模块边界与切分约束**：`M1`（视频采集）、`M6`（音频采集）和 `M10`（训练反馈展示）固定在移动端本地执行；`M2`–`M5` 与 `M7`–`M9` 须保持输入输出契约清晰，支持本地或远程卸载执行，契约定义以 `contracts/modules.json` 与 `contracts/api.md` 为准
- **端侧性能禁忌**：CameraX `ImageAnalysis` 帧处理禁止在 Kotlin 层逐像素循环拷贝，注意及时回收临时 `Bitmap` 并在 `finally` 中关闭 `ImageProxy`；正式性能测量期间避免同步逐帧刷盘造成 I/O 干扰
- **实验与数据口径**：严格区分局部处理耗时与采集到展示的端到端延迟，不混用 UTC 时间与单调时钟相减；禁止伪造实验 CSV、资源监测数据或性能图表
- **仓库整洁度**：过程日志、临时构建输出与真机原始大文件勿提交到源码目录，原始实验数据统一归档于 `experiments/results/raw/`
