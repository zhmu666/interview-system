# 公务员模拟面试基础框架
服务端需要 Python 3.12；从项目根目录执行：
```powershell
python -m venv server/.venv
server/.venv/Scripts/python -m pip install -r server/requirements.txt
server/.venv/Scripts/python -m uvicorn app.main:app --app-dir server --host 0.0.0.0 --port 8000
```
另开终端测试：
```powershell
cd server
.venv/Scripts/python -m pytest -q
```
Swagger：http://127.0.0.1:8000/docs 。
Android：用 Android Studio 打开 android，准备 JDK17、SDK35 和 Gradle8.9（已提供 Gradle 8.9 Wrapper，无需全局安装 Gradle），同步并运行 debug。命令行 cd android; .\gradlew.bat :app:assembleDebug。
模拟器输入 http://10.0.2.2:8000；真机输入电脑局域网IP，保证同网段并允许本地防火墙8000端口。先测试连接，再创建会话。HTTP仅在debug开放。
业务定义见 contracts/modules.json，五个业务组仅注册定义，尚无算法代码。网络代码与UI分离，协程IO执行。
报告与验证限制见 docs/phase1_delivery.md。

## 第二阶段视觉与录音
环境版本保持不变。android目录运行 `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain`；模型已在assets，构建自动校验SHA256；来源与校验值见docs/phase2_delivery.md。缺模型必须从该官方URL重新下载并核验，不允许空文件替代。
项目根目录：`adb install -r android/app/build/outputs/apk/debug/app-debug.apk`，`adb shell am start -n edu.interview/.MainActivity`。点击“进入视觉分析与录音”，分别按需授予CAMERA和RECORD_AUDIO；拒绝后可在系统设置授权。开始/停止按钮控制采集，退出或后台停止释放。前置摄像头不可用会显示错误。
真实结果仅在手机摄像头运行后可见；面部动作系数不等同于情绪或评分。音频不上传，PCM保存在私有缓存；CSV拉取命令和方向验收步骤见阶段报告。

## 第三阶段单机基线
安装最新APK，在视觉页选择S1/S2/S3和1—3轮，开始实验（预热5秒+正式60秒），中止轮不纳入汇总。九轮实际动作、ADB资源监测、CSV拉取和分析命令见docs/phase3_delivery.md。运行 `python experiments/scripts/analyze_results.py` 和 `python experiments/scripts/generate_charts.py`，无真实数据时不生成性能图。绘图依赖Matplotlib；统计仅用Python标准库。不要把本地处理耗时当采集到显示端到端延迟。
