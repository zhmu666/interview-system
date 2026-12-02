# Android 工程专项验收
检查日期：2026-11-21。本次仅基础工程验收，无第二阶段功能。

## 配置检查
AGP 8.7.3；Gradle Wrapper 8.9；Kotlin与Compose插件均2.0.21；compileSdk/targetSdk 35，minSdk 26；Java源码和Kotlin字节码目标17。版本组合符合AGP 8.7兼容要求，保持既有版本未升级。
官方依据：https://developer.android.com/build/releases/agp-8-7-0-release-notes （Gradle8.9、JDK17、最高API35、默认Build Tools34.0.0）。
Compose BOM2024.12.01、Activity1.9.3、Lifecycle2.8.7配置未发现明显静态构建问题；Kotlin2使用同版本Compose编译插件。依赖解析和编译尚未验证。

## Wrapper补齐
新增 android/gradlew、gradlew.bat、gradle/wrapper/gradle-wrapper.jar、gradle-wrapper.properties。来自Gradle官方GitHub v8.9.0；JAR与官方SHA256对比通过：498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17。properties包含官方发行包SHA256。无全局安装。

## Manifest与源码
INTERNET权限、启动Activity、exported声明存在；HTTP明文仅debug开启。Compose入口、ViewModel依赖及协程IO调用静态检查未见明显编译阻塞。网络超时5秒，异常在页面显示；未引入CameraX、MediaPipe。静态检查不能替代编译验收。

## 实际构建结果
执行 android目录下 .\gradlew.bat :app:assembleDebug --console=plain，退出码1：
ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.
现有PATH有Oracle javapath启动文件，但java -version退出1且无版本输出，不能认定有效JDK。JAVA_HOME未配置。未发现标准位置Android SDK、Android Studio、ADB、全局Gradle。未生成APK，也未验证Android联调。

## 人工准备组件与步骤
1. 准备JDK17（包含bin/java.exe、bin/javac.exe）；已有可用JDK可直接使用，无需升级。Android Studio中Gradle JDK选择该目录。
2. 安装Android Studio或独立Android SDK，在SDK Manager安装Android SDK Platform35、Build Tools34.0.0、Platform Tools；命令行管理另需Command-line Tools。模拟器验证另需Android Emulator和API35系统镜像，也可使用真机。
3. 仅当前PowerShell会话配置，不改全局：
```powershell
$env:JAVA_HOME = 'C:\实际路径\jdk-17'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$env:ANDROID_HOME = 'C:\实际路径\Android\Sdk'
cd D:\Projects\interview-system\android
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug --console=plain
```
也可在android/local.properties填写 sdk.dir=C:/实际路径/Android/Sdk（该文件已忽略，不提交个人路径）。首次构建需要访问Gradle、Google Maven及Maven Central，接受SDK许可。
4. 构建成功后预期产物 android/app/build/outputs/apk/debug/app-debug.apk（当前不存在）。运行SDK platform-tools下adb install -r该APK，或Android Studio选择app并Run。启动：adb shell am start -n edu.interview/.MainActivity。
5. Python服务监听0.0.0.0:8000；模拟器地址http://10.0.2.2:8000；真机使用电脑局域网IP，点击连接与创建会话，确认真实UUID。

## 遗留问题
阻塞：有效JDK17与SDK未准备，无法完成依赖解析、编译和设备验收。Wrapper下载及校验通过，但Gradle本体运行尚未验证。环境准备后以上述命令复验；无需另装全局Gradle。

## 本次用户级安装尝试（2026-11-21）
Windows系统架构X64；未检测到winget命令，标准WindowsApps路径也不存在winget.exe。用户级JAVA_HOME、ANDROID_HOME、ANDROID_SDK_ROOT均未设置；标准位置未检测到Android Studio或SDK。PATH存在Oracle Java启动入口及D:/java/bin，不能仅凭入口判断JDK可用性。

计划使用官方Eclipse Temurin17 Windows x64 ZIP安装至用户LOCALAPPDATA/Programs/Eclipse Adoptium，不覆盖已有Java。请求官方版本API https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=x64&image_type=jdk&os=windows 返回HTTP403 Forbidden。依照用户“遇到下载失败暂停”要求停止安装；没有改动用户或系统环境变量，没有下载/安装SDK，没有接受SDK许可。

当前无新增已安装版本。未执行安装后java/adb/sdkmanager/Gradle验收，未生成APK；此前构建仍因有效JDK缺失阻塞。后续需恢复官方API网络访问，或用户授权使用官方GitHub Temurin发行页下载，再继续SDK许可确认和构建。
补充检查：D:/Java/jdk-17 存在Oracle JDK17.0.12（release文件），java.exe与javac.exe存在；不是要求的Eclipse Temurin，因此未替换或配置该版本。

## 环境配置进展（2026-11-21，本次续办）
按用户授权复用Oracle JDK17.0.12：D:/Java/jdk-17。java -version实际输出17.0.12+8-LTS-286。
已设置用户JAVA_HOME=D:/Java/jdk-17；ANDROID_HOME=C:/Users/23766/AppData/Local/Android/Sdk。用户PATH前置JDK bin、SDK platform-tools与cmdline-tools/latest/bin，保留原有条目。未设置ANDROID_SDK_ROOT（避免重复配置），未改系统环境变量。
Google官方commandlinetools-win-15859902_latest.zip已下载、SHA256校验通过，并解压至SDK/cmdline-tools/latest；校验值90ae805d20434428bffcb699c290860f19bb5f66a67e6b330067e3de801fb04a。SDK CLI提示sdkmanager已弃用但仍可运行。
android/local.properties已配置实际sdk.dir；.gitignore已有local.properties忽略项。
sdkmanager --licenses提示8 of 8 SDK package licenses not accepted，停在Review licenses that have not been accepted (y/N)?。尝试输入y查看原文被自动审批审核拒绝，审核判定可能接受全部许可；未绕过、未接受许可。待用户确认许可处理后继续必要组件安装。
Platform35、Build Tools35.0.0、Platform Tools尚未安装；adb、已安装组件列表、Gradle版本与APK构建尚未进行本次验证；没有APK。未安装全局Gradle，未改业务代码。

## 已获许可后安装结果（2026-11-21）
用户明确同意android-sdk-license（2019-01-16）后，仅在该许可Accept提示输入y，未批量接受其他许可。
已安装：Platform35 revision2；Build Tools35.0.0；Platform Tools37.0.3（ADB1.0.41）；Command-line Tools23.0。证据experiments/results/sdk-installed.txt。
重新从用户变量加载JAVA_HOME后java -version通过，Oracle17.0.12；用户ANDROID_HOME=C:/Users/23766/AppData/Local/Android/Sdk。ADB设备清单为空，未操作手机数据。local.properties配置实际路径，已忽略。
SDK工具安装时产生latest-2目录，修复为latest；保留bootstrap-backup及嵌套工具备份，无删除原代码。SDK23的sdkmanager会转到Android CLI。
Gradle官方包直连超时，使用现有本地代理127.0.0.1:7897排查，未将代理写入项目配置。构建初次因并行Wrapper下载锁等待120秒超时，记录于android-build.log；后续结果继续补充。


## 最终验收结果：构建成功（2026-11-21）
本节为最新状态，前文失败项为过程记录。
- 用户环境：JAVA_HOME=D:/Java/jdk-17；ANDROID_HOME=C:/Users/23766/AppData/Local/Android/Sdk；用户PATH已加入JDK bin、SDK platform-tools、cmdline-tools/latest/bin。ANDROID_SDK_ROOT未设置。未修改系统变量，未安装全局Gradle。
- Java重新加载用户环境后验证：Oracle17.0.12+8-LTS-286。
- SDK：Platform35 revision2；Build Tools35.0.0；Platform Tools37.0.3（ADB1.0.41）；Command-line Tools23.0。AGP8.7.3按默认行为另外自动安装并使用Build Tools34.0.0；两版本共存，未更改AGP/SDK配置版本。
- Gradle Wrapper -version：8.9，Launcher/Daemon JVM17.0.12。见experiments/results/gradle-version.txt。
- 安装后sdkmanager --list_installed通过，见experiments/results/sdk-installed.txt。
- :app:assembleDebug --console=plain重试通过：BUILD SUCCESSFUL in 33s，35 actionable tasks: 8 executed, 27 up-to-date。见experiments/results/android-build.log。首次依赖TLS失败见android-build-first.log，重试解决，没有降低TLS安全配置。
- APK：D:/Projects/interview-system/android/app/build/outputs/apk/debug/app-debug.apk；8723548字节。apksigner verify --verbose通过，v2签名有效。
- adb devices -l为空；未安装到手机，未验证首页和真实端到端通信，未操作手机数据。
- local.properties已配置SDK实际路径，.gitignore包含local.properties；下载缓存目录也已加入忽略。没有修改业务源码。

### 后续运行
重新打开终端，或从用户环境重新加载JAVA_HOME和ANDROID_HOME。Android目录执行 .\gradlew.bat :app:assembleDebug --console=plain。
本次下载需要本地代理127.0.0.1:7897，构建时通过命令行-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7897 -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7897传入，没有写入共享工程配置；联网问题时可使用该现有代理。缓存已齐备。
连接启用USB调试的手机并确认授权后执行：adb install -r android/app/build/outputs/apk/debug/app-debug.apk（项目根目录）；adb shell am start -n edu.interview/.MainActivity。Python监听0.0.0.0:8000，真机输入电脑局域网IP再测试连接和创建Session。
