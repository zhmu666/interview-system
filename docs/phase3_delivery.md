# 第三阶段交付
## 实现
保留视觉链路，细分共享推理/M4/M5计时；新增benchmark/BenchmarkControl与页面场景/轮次入口。预热5秒、测量60秒，后台或中止标记不完整。每轮独立UUID目录，元数据、帧CSV包含场景与轮次；失败帧保留，丢帧未知。一般浏览仍保留旧CSV，不应将旧格式混入正式汇总。
工具：experiments/scripts/run_adb_monitor.py、analyze_results.py、generate_charts.py及六个同名绘图入口。仅对complete=true且有原始CSV的轮次汇总，缺数据不造表不造图。CPU无法读取留空，不推测能耗。
## 测试环境与实际次数
当前ADB无设备，实际S1/S2/S3各0轮，合计0/9；无法完成真实基线结论或性能图。第二阶段人工验收通过依据用户说明。本轮原始数据目录experiments/results/raw为空；此前服务日志不是视觉实验数据。
## 操作流程
1. 安装最新APK，连接手机USB调试；记录测试前亮度、电量模式、环境、热状态。关闭音频，固定光线、距离、手机方向。
2. 首页进入视觉页，开始分析。选择S1、第1轮，点击开始5+60秒实验；先稳定等待5秒，再按场景动作保持60秒，等待“测量完成”。不要在测量时切后台。明显发热立即中止并记录，冷却后重测。
3. S1做3轮，S2做3轮缓慢转头/抬低头，S3做3轮适度遮挡；每轮独立文件，误操作中止不进入统计。每轮后检查帧数与分辨率一致性。
4. `adb shell ls /sdcard/Android/data/edu.interview/files/Documents` 查run_id；项目根目录 `adb pull /sdcard/Android/data/edu.interview/files/Documents experiments/results/raw`。递归扫描允许Documents子目录。勿把旧vision_*.csv当正式数据。
5. 资源监测需要电脑终端与手机按钮同步操作：先取`adb devices`序列号；先在电脑启动 `python experiments/scripts/run_adb_monitor.py --serial SERIAL --run-dir experiments/results/raw/RUN_ID`，立即点手机实验开始。工具等待5秒再采60秒，需在device_monitor_metadata中记录人工启动误差；误差大则不作为严格同期比较。可先用临时目录，结束后将资源文件移动到相应手机run_id目录，不覆盖原始帧文件。
6. 补充每轮元数据中的环境、亮度、电量模式、热状态；监测工具自动记录型号、系统、SoC、meminfo、电量与thermalservice原文。未知项保持unknown。
7. `python experiments/scripts/analyze_results.py`；`python experiments/scripts/generate_charts.py`。缺资源时不生成资源假图。检查每场景是否满3轮、所有窗口完整，再写结论。
## 数据、统计与证据
原始：experiments/results/raw/<run_id>/vision_frames.csv、run_metadata.json、adb_resources.csv、device_monitor_metadata.json；汇总summary下latency_summary.csv、throughput_summary.csv、resource_summary.csv；图位于charts及docs/report-assets。逐轮汇总，不能把帧当独立重复实验。
详见midterm_performance_results.md的计时和统计口径。原始CameraX时间戳与单调时钟未转换，报告称本地处理耗时。
## 图片素材清单（待真实数据生成，当前均不存在）
|文件名|说明/建议章节|建议图注|
|---|---|---|
|vision_latency_distribution.png|性能实验/延迟分布|三场景本地视觉处理链路延迟分布（注明帧数）|
|vision_latency_percentiles.png|性能实验/尾延迟|三场景各轮P50、P90、P99比较|
|vision_throughput_fps.png|性能实验/吞吐量|各场景正式60秒有效FPS|
|vision_jitter.png|性能实验/稳定性|连续结果间隔标准差比较|
|vision_resource_usage.png|性能实验/资源|应用CPU单核百分比和PSS内存|
|face_detection_rate.png|性能实验/检测可用性|有人脸有效帧比例（非准确率）|
同名可编辑Python入口位于experiments/scripts，共享generate_charts.py。已有六张架构/链路图仍在report-assets，未冒充实验图；没有真实截图新增。
## 未完成与结论
工具已实现，真实九轮采集、资源可用性校验和图表尚未完成，原因是没有连接设备。中期报告只能写“已建立可追溯采集与分析工具，实际性能待测”，不能声称达标或三步计划已全部验收。课程后续先补齐数据，再研究切分。

## 实际自动化验证
最终构建：BUILD SUCCESSFUL in 11s，42 actionable tasks: 9 executed, 33 up-to-date；证据experiments/results/phase3-build.log。Android CoreTest 4项通过、0失败；Python统计工具2项测试通过（分位数/标准差及中止轮排除）；Python脚本compileall通过。空数据分析返回Completed runs:0，绘图返回No completed real runs; no charts generated。未用测试夹具生成性能图。
APK：android/app/build/outputs/apk/debug/app-debug.apk。本阶段只有工具构建与逻辑测试完成，不代表实际性能测试或设备计时验证通过。
