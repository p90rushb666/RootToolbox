# 交接手册（Root 工具箱 / RootToolbox）

> 最后更新：2026-12-30 · 适用分支：`main` · 最新发布：`v3.1.3`（发布代码提交 `5bca31d`，tag `v3.1.3` 跟随已通过 CI 的 main 最新提交，versionCode `26`） · 上一发布：`v3.1.2`（发布代码提交 `1d67443`，versionCode `25`） · 更早发布：`v3.1.0`（commit `c186fba`，tag `v3.1.0`）
> 接手 Agent 请先读本文件与 `AGENTS.md`、`docs/PITFALLS.md`，其余历史细节在 `.workbuddy/memory/`（本机）。

## 1. 当前状态

- 仓库：`https://github.com/p90rushb666/RootToolbox`（public，Apache-2.0），开发分支 `main`，CI 为 GitHub Actions `Unit tests`（push main / PR 时跑 `./gradlew :app:testDebugUnitTest`）。
- 最新已发布版本：**v3.1.3**（`versionName = "3.1.3"`，`versionCode = 26`），发布代码提交 `5bca31d`，tag `v3.1.3` 跟随已通过 CI 的 main 最新提交。
  - Release：`https://github.com/p90rushb666/RootToolbox/releases/tag/v3.1.3`；资产 `RootToolbox-3.1.3-release.apk`，12,023,096 字节，SHA-256 `c90feed0decbd661f356a358b577a76e2f18ee16cd0c0d580d9a4748bb6437d9`
  - 上一个 Release：`v3.1.2`（发布代码提交 `1d67443`，`RootToolbox-3.1.2-release.apk`，12,006,716 字节，SHA-256 `fc448e12483766e102eafdeb6722982cd87283142a3b6614635facd410274c4d`）；更早 `v3.1.0`、`v3.0.3`、`v3.0.2`、`v3.0.0`、`v2.9.1` …（`v3.0.1` 从未发布）
- **上一发布 v3.1.2**（`versionName = "3.1.2"`，`versionCode = 25`，发布代码提交 `1d67443`，tag `v3.1.2` 跟随已通过 CI 的 main 最新提交，2026-12-26）：在 v3.1.1 基础上新增「冷启动自动检查更新」——应用进程启动后请求 GitHub 最新 Release，发现更高版本立即弹出更新说明（清理 Markdown/HTML），可前往下载或稍后处理；设置 → 通用可关闭。v3.1.1 内容一并包含：密钥模块页大卡片改为「方案 C2 · 双家族对照」，TS / OMK 各一列，展示安装、启用、运行证据和动态名称（AlwaysStrong / TrickyStoreOSS / TEESimulator-RS / Oh My Keymint / CustomMyKeymint；短标签 `OMK` / `CMK`）；替换目标改为按运行家族自动选择，首次不提示、只在与上次不同时提示，无法确认时保留原目标并提示；双家族同时启用/运行有弹窗警告 + 设置页常驻提示；RKP 自签发页精简为「开始按钮置顶、协议/覆盖、日志」，协议与权限收纳；mochi 相关依赖升至 **0.7.0**，根导航迁移到 `MochiNavDisplay` 的密封页面返回栈。性能：`ModuleLoadChecker.script` 中逐进程遍历 cmdline 改为 `grep -f` 预筛，实测 RootBoxA17 上检测脚本约 2.7s→0.02s；`RootChecker.detect` 合并为单次 su probe；首页进入页复用状态、倒计时拆成 1 秒小组件、Hero 骨架最短显示 520ms→220ms。验证：**137 项单测全过（21 套件）**、`lintRelease` **0 error**（38 warnings / 34 hints）、I18N PASS，发布后独立校验 **ALL PASS**。交付文件：根目录 `RootToolbox-3.1.2-release.apk`，**12,006,716 字节**，SHA-256 `fc448e12483766e102eafdeb6722982cd87283142a3b6614635facd410274c4d`；Release：`https://github.com/p90rushb666/RootToolbox/releases/tag/v3.1.2`。验证记录：临时 3.0.0 构建在 RootBoxA17 冷启动 8s 内弹出「发现新版本 v3.1.0」并展示清理后的说明，点稍后关闭；设置搜索 `update` 显示开关，关闭后重启 10s 无弹窗；最终 3.1.2 包已安装、冷启动无崩溃。
- **最新发布 v3.1.3**（`versionName = "3.1.3"`，`versionCode = 26`，发布代码提交 `5bca31d`，tag `v3.1.3` 跟随已通过 CI 的 main 最新提交，2026-12-30）：evoker 来源密钥的安全等级同时显示在密钥库列表每行收藏按钮左侧和详情页的「安全等级」行，按叶证书 Subject `O` 判断（`O=TEE` → TEE，`O=StrongBox` → StrongBox；缺失、非法、混合、空值显示「未识别」）；密钥库筛选区换行增加「TEE」「StrongBox」筛选按钮（互斥，与搜索/仅收藏/仅 RKP/可用范围叠加，清除筛选时一并重置）；`KeyboxDetail.securityLevel` 解析全部链的叶证书 `O`（DER OID `2.5.4.10`），解析失败不影响详情其余信息；列表加载提示改为「正在解析机型来源与安全等级」，列表呈现后由后台任务对 evoker 条目渐进解析安全等级并持久化缓存（指纹包含 `sourceId`/`name`/`sha256`/`updatedAt`/`downloadUrl`，失败不覆盖缓存；详情打开时复用并更新缓存）。不改变冷启动 `KeyboxParser.parse` / `loadCurrentKeybox` 路径。验证：**146 项单测全过（23 套件）**、`lintRelease` **0 error**（42 warnings / 34 hints）、I18N PASS，发布后独立校验 **ALL PASS**；RootBoxA17 实测列表 evoker 行显示 TEE 徽章、非 evoker 行不显示，加载提示显示新文案；release APK `RootToolbox-3.1.3-release.apk`（12,023,096 B，SHA-256 `c90feed0decbd661f356a358b577a76e2f18ee16cd0c0d580d9a4748bb6437d9`）；Release：`https://github.com/p90rushb666/RootToolbox/releases/tag/v3.1.3`。
- 模拟器：RootBoxA17 目前通过独立 patched ramdisk 启动带 KernelSU（LKM，KernelSU v3.3.2）环境，未改 SDK 原始 `ramdisk.img`。带 KernelSU 启动命令见 `.workbuddy/rootbox-ksu/` 与 `docs/PITFALLS.md`（如未记录，以 `avd-ksu` 支持的 `-ramdisk` 路径为准）；正常从 Android Studio 冷启动仍是原厂无 Root。RootToolbox release 包已授予 KernelSU superuser。真实模块目录/进程场景仍需真机或安装对应模块后复验。
- 迁移准备提交：`915f57f`（基于 `67bd088`，新增 `AGENTS.md`、`docs/HANDOFF.md`、`docs/PITFALLS.md`、`tools/i18n/`、`tools/release/` 等；已随 v3.1.0 发布推送到远端 main）。
- CI 状态：v3.1.3 的 Unit tests 已 success（run #18）；发布后独立校验 **ALL PASS**。v3.1.2 为 **137 项 / 21 套件**、38 warnings / 34 hints；v3.1.3 为 **146 项 / 23 套件**、42 warnings / 34 hints（release 构建无 error，全部单测通过）。
- 前一本地提交 `e483bc8`（`versionName = "3.1.0"`，`versionCode = 22`）：统一设置页、首页卡片、列表与内嵌内容行的上下/左右内边距，设置通用三项及若干列表行去掉多余 leading 图标；首页、目录等描述文字放开换行，精简过长中英文文案。其改动保留在当前最终版本。
- **v3.1.0 密钥检测补丁**：全新安装 / 清数据后没有缓存时，`RevocationStore.load` 改用 APK 内置的 Google 吊销列表快照兜底；缓存仍优先，内置快照是否过期也按 `fetchedAt` 的 24 小时阈值判断（过期只提示更新，不阻断检测），用户仍可手动联网更新。快照 `app/src/main/assets/revocation-status.json`：2026-12-24 20:25:50 +08 抓取，1824 条（`KEY_COMPROMISE` 1798 条、`SOFTWARE_FLAW` 26 条），资产 SHA-256 `1588916d555b56270a803914c2de0b81b60d774853b1326e709c177189f5cf73`；原始 Google 响应 SHA-256 `5c1372dbea87d09c5373e8f509c69ab3d2fe1af7c5ebd86563067454e67d45f4`。刷新脚本 `tools/revocation/update_bundled.py`，详见 `AGENTS.md`「内置吊销列表」。
- 验证（2026-12-24）：单测 108 项全过（19 个套件），`lintRelease` 0 error（38 warnings / 32 hints），I18N PASS；APK 内快照与源文件逐字节一致。RootBoxA17 无 Root 模拟器用最终 APK 全新安装（先卸载再安装，清空应用数据并走完欢迎引导）后，首次密钥检测在约 3 秒内结束，不再长时间停留在「检测中」；由于 AVD 无法生成密钥，结果为 `ProviderException: Failed to generate key pair`，并非吊销列表缺失（英文设置页同时显示 `7 min ago · 1824 entries`，时间对应内置快照抓取时刻，证明读取的是内置数据而非临时联网结果）。内置快照解除了首次检测必须等待联网撤销列表的依赖，但无 Root AVD 仍不能产生真实认证结论；真机 Root/OMK 场景尚未在本轮回归。
- **v3.1.0 发布验证**：单测 114 项全过（20 套件），`lintRelease` 0 error（38 warnings / 33 hints），I18N PASS；发布后独立校验 ALL PASS（远端 main、annotated tag、Release 文案与 SHA、资产下载字节/GitHub digest、CI run #11、README 与工作区洁净均通过）。`verify_release.py` 已把资产区大小检查改为 GitHub 当前使用的 3 位有效数字格式（如 `11.4 MB`），并保留两位小数兼容；此前仅 `11.37 MB` 与页面 `11.4 MB` 的格式差异导致一次误报，其余检查全部通过。
- 首页布局与交互：首页在密钥检测之后、模块更新之前新增两卡——左「Keybox自签发（实验性）」进入设备 RKP 签发页，右「开发中......」占位；首页中文标题用 `Keybox自签发\n（实验性）`、英文用 `Keybox self-sign\n(beta)` 手动两行。

### v3.1.0 改动概要

- 新增 `ui/RkpSelfSignScreen.kt`：实验性提示；`auto` / `v2` / `v1` / `v1-native` 协议选择；每次生成前确认，弹窗提示「仅部分设备支持，生成时需要联网。」「确保设备的网络可以访问Google」；`自动覆盖当前密钥库` 开关（默认关，开启时成功覆盖当前 TS/OMK 目标，复用既有备份/回滚）；成功后导出到 Download、分享；失败后显示错误码/信息，并逐协议列出 `v2` / `v1` / `v1-native` 的结果；**运行日志始终显示在页面上**（初始占位、运行中逐行刷新等待秒数、结束替换 `status: finished`），不再有展开/收起按钮；`复制日志` 在无日志时禁用。英文开关标题用 `Auto-overwrite keybox` 避免被开关截断。
- 新增 `core/RkpSelfSign.kt`：把 Duck ToolBox v0.2.3-Stable 的预编译 arm64-v8a `duckd`（MIT）作为 APK asset 携带，运行时先校验 SHA-256 再经 Root 复制到 `/data/adb/rootbox-rkp/bin/duckd`（带 `module.prop`），设置 `DUCK_TOOLBOX_ROOT` / `DUCK_TOOLBOX_DATA_ROOT` 后调用 `duckd rkp-device provision --acknowledge-limitations --protocol <...>`；解析 JSON envelope 与 `certificate_chain` / `keybox_xml` / `attempts` / `all_methods_failed`；结果中的 keybox_xml 含私钥，绝不写入日志。`duckd` 8,442,072 B，SHA-256 `e1b2e02c03ca2fce6a543e1fc43ef8cbb3812d45b3b0571209508ed23fa200e7`；上游源码 commit `7b298b0d0a6952d6e603d3c3a96ff4dcc908537c`（2026-12-24 release v0.2.3-Stable），许可原文随 `app/src/main/assets/duck/` 分发。
- 扩展 `Settings.kt`：新增持久化 `rkpAutoOverwrite`（`rkp_auto_overwrite`，默认 false，与语言无关）；`RkpUi` 新增 `protocol` / `running` / `autoOverwrite` / `result` / `log`（去掉 `logExpanded`）；`AppViewModel` 提供 `setRkp*` / `runRkpSelfSign` / `saveRkpKeyboxToDownloads`，`runRkpSelfSign` 把 `RkpSelfSign.sign(..., onLog)` 的日志快照持续写入 `RkpUi.log`，并复用 `KeyboxInstaller.install` 做可选自动覆盖；抽出 `writeXmlToDownloads` 供 keybox 与 RKP 导出共用。分享复用 `ui/Common.kt:shareXmlFile`，清理了 KeyboxDetailScreen 的重复实现。`RkpLog` 把 `status` 从 `running` 更新为 `finished`，运行中每 5 秒追加等待秒数，结果日志只使用元数据，绝不记录 `keybox_xml`。
- 首页布局：源卡片常量与 `HomeScreen` 的网格按行重排；两个新卡位于密钥检测那一行（左签发入口，右开发中占位），其后才是模块更新与模块下载；路由为 `RouteRkpSelfSign`（`ui/RootToolboxApp.kt`）。
- 新增 `app/src/test/java/dev/mochi/rootbox/core/RkpSelfSignTest.kt`，覆盖协议名解析、`all_methods_failed` 单条/多条/多行错误解析与结果日志不含 `keybox_xml`/私钥内容，总测试 114 项。
- 验证边界：用户明确真机自己测试；无 Root 的 RootBoxA17 只用于 UI/文案/交互验证。实际验证通过：中文与英文首页及新页、协议 chip 选中变化、每次生成前确认弹窗（含取消与开始及新增 Google 网络提示）、自动覆盖开关可切换、无 Root 时 `prepare_failed` 失败卡与错误码、日志区初始即显示且无展开/收起、运行后 `status: finished`、中文日志文本、`复制日志` 成功提示“已复制日志”；无 Root 无法触发真实 RKP 签发，因此真实成功、自动覆盖、TEE 与导出/分享文件需真机验证。

### v3.0.3 改动概要

- 全新安装默认关闭「列表滚动动态模糊」（老用户已开启的保持），欢迎页「主题与语言」和设置都加入开关/说明；
- 液态玻璃与滚动模糊标注「部分旧设备可能导致闪退，慎用」；液态玻璃不再写功能描述、只留风险提示；滚动模糊描述分两行显示；
- 模块页顶部状态卡按方案 B 重做：接管模块为主角（大图标、标题+状态胶囊、副标题、版本胶囊+等宽构建号单独一行），另一模块弱化成细行；冲突/待重启提示与全宽「重新检测」按钮保留；状态未知（未授权/读取失败）时不再误显示「未安装密钥模块」；
- 模块检测加固：兼容开源版 TrickyStoreOSS（`./daemon "$MODDIR"`，进程名 `daemon`，按 exe/cwd 归属模块目录判断）；官方版按 `/proc/*/comm` 以 `TrickyStore` 开头判断；OMK 兼容 `oh_my_keymint/daemon`、模块内 `keymint`、`libs/*/keymint`、`/data/adb/omk/keymint` 等路径；`modules_update/<id>/module.prop` 视为已安装并给待重启提示；「重新检测」时未授权会重新走 Root 检测、Root 检测期间不再抢跑；检测超时 30s；
- 密钥库滚动性能延续 3.0.1/3.0.2 优化；材质页提示玻璃折射更吃 GPU，可换毛玻璃或关闭。

## 2. 环境要求与全新机器准备

| 组件 | 版本 / 说明 |
| --- | --- |
| JDK | 17+（本机 `E:/jdk21/jdk-21.0.2`，CI 用 Temurin 21） |
| Gradle | 项目自带 Wrapper 8.14.3（`./gradlew`，`gradle-wrapper.properties` 已锁 sha256）；本机另有离线解压版 `.toolchain/gradle-8.14.3/bin/gradle`（146MB，未入库） |
| Android SDK | `platforms;android-36`、`build-tools;36.1.0`、`platform-tools`；`compileSdk 36` / `minSdk 29`。本机路径从环境变量 `ANDROID_HOME` 读取，本文不记录个人目录。 |
| `local.properties` | 不入库；内容 `sdk.dir=...`（指向本机 Android SDK，换机器改路径即可） |
| Python | 3.10+，脚本仅用标准库 |
| Git | 需要 GitHub 账号凭据（本机为 `p90rushb666`，存 Windows 凭据管理器）；仓库身份 `Zyn <zyn@users.noreply.github.com>` |

新机器初始化（Windows 示例）：

```bash
git clone https://github.com/p90rushb666/RootToolbox.git
cd RootToolbox
# 1) 把本机专用文件拷进来（见第 9 节）：keystore.properties、signing/debug.keystore、local.properties
# 2) 配置环境变量（按实际安装位置）
export JAVA_HOME="C:/Program Files/Java/jdk-21"      # 任意 JDK 21/17
export ANDROID_HOME="<Android SDK 路径>"
# 3) 验证（首次会下载 Gradle 与依赖）
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain
```

- 依赖：Compose 1.10.6、mochi-compose / mochi-icons / mochi-ios / mochi-nothing 0.7.0、AGP 8.13.2、Kotlin 2.3.21。**不要单独升级 Compose 1.12**（需 AGP 9.1 / compileSdk 37）。
- 项目内 `gradle/verification-metadata.xml` 锁了全部依赖哈希；改依赖/AGP 要同步更新（含 CI 用的 Linux `aapt2` jar 条目），否则 GitHub Actions 会报依赖校验失败。可用 `./gradlew --write-verification-metadata sha256 ...` 生成后对比，不要把无关条目删掉。
- **环境相关注意项**：
  - `~/.gradle/init.gradle` 把仓库镜像换成了阿里云（`repo1.maven.org` 慢）。本机升级 mochi 0.6.6 时曾临时 `mv ~/.gradle/init.gradle ~/.gradle/init.gradle.tmpbak` 并用 `-I .workbuddy/tmp/central-first.gradle`（本地 m2repo 优先）。换机器后默认仓库即可（CI 已证明 Maven Central 能解析全部依赖），一般不需要这套。
  - 访问 github.com 直连不稳，命令前加代理：
    `export HTTPS_PROXY="http://<proxy-host>:<port>" HTTP_PROXY="http://<proxy-host>:<port>"`
  - Android 模拟器 AVD：`RootBoxA17`（Android 17，x86_64，1080×2400 420dpi）。原厂 ramdisk 无 Root；带 KernelSU 验证时使用本地已生成的 patched ramdisk，并在启动命令里加 `-ramdisk <patched-ramdisk.img>`（模拟器已关闭时），配合 `-no-window -no-snapshot-load -gpu swiftshader_indirect`。窗口模式崩溃时加 `-feature -Vulkan` 规避 Chromium/Vulkan AVX 问题。
    （后台跑，用 `adb -s emulator-5554 shell getprop sys.boot_completed` 等 `1`；adb 在 `<ANDROID_HOME>/platform-tools/adb.exe`，与 SDK 的 platform-tools 二选一）
  - 真机：一台带 Root/OMK 的 Android 17 测试机（本文不记录型号与序列号）；Root 相关真实检测（OMK/TS 运行中）需要真机。

## 3. 构建、测试与验证

```bash
# 一键验证（推荐）
export JAVA_HOME="E:/jdk21/jdk-21.0.2"   # 本机
./.toolchain/gradle-8.14.3/bin/gradle :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain
# 或任意机器：./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain

# 单测统计
grep -h -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' app/build/test-results/testDebugUnitTest/*.xml | awk -F'"' '{t+=$2;s+=$4;f+=$6;e+=$8} END{print "tests",t,"skipped",s,"failures",f,"errors",e}'
```

- 产物：`app/build/outputs/apk/release/app-release.apk`。交付前复制到根目录 `RootToolbox-<版本>-release.apk` 并 `sha256sum`。根目录历史 APK 已被 `.gitignore` 忽略、不会入库。
- **签名（关键）**：`app/build.gradle.kts` 优先读根目录 `keystore.properties`（字段为 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`；具体值只保存在本机，严禁写入文档、仓库或日志）。项目使用统一调试签名（证书 SHA-256 `92:91:F4:C9:...:FC:19`），与旧 `~/.android/debug.keystore` 相同。**若 `keystore.properties` 与 `signing/debug.keystore` 丢失，Gradle 会退回当前机器的 `~/.android/debug.keystore`，签名变了用户无法覆盖安装。**
- 验证 APK 版本/签名：
  ```bash
  "$ANDROID_HOME/build-tools/36.1.0/aapt2.exe" dump badging RootToolbox-3.0.3-release.apk | head -1
  "E:/jdk21/jdk-21.0.2/bin/java.exe" -jar "C:/.../build-tools/36.1.0/lib/apksigner.jar" verify --print-certs RootToolbox-3.0.3-release.apk | grep -i "certificate SHA-256"
  ```
- 模拟器冒烟：
  ```bash
  ADB=.../adb.exe
  "$ADB" -s emulator-5554 install -r RootToolbox-3.0.3-release.apk
  "$ADB" -s emulator-5554 shell am start -n dev.mochi.rootbox/.MainActivity
  "$ADB" -s emulator-5554 exec-out screencap -p > shot.png
  "$ADB" -s emulator-5554 logcat -d -b crash | tail
  ```
  截图坐标换算：截图 1080 宽显示约 490 宽时，实际坐标 ≈ 显示坐标 × 2.2。模拟器无 Root：模块页会显示「状态未知」；要验证「OMK 运行中」状态可在 `ModuleScreen` 临时用假 `ModuleLoadStatus` 构建截图，**测完必须还原并确认最终 APK 里无假数据**（详见 `.workbuddy/memory/2026-12-23.md`）。
- `docs/PITFALLS.md`：图标安全区、蓝屏后 AAPT 损坏、中文路径单测、release/instrumented 测试坑等，动手前扫一眼。
- **内置 Google 吊销列表**：发布新版前运行 `python tools/revocation/update_bundled.py` 刷新 `app/src/main/assets/revocation-status.json`（格式 `{fetchedAt, entries:{serial: reason}}`）；受限网络可先把 `https://android.googleapis.com/attestation/status` 原始响应保存到本地，再 `python tools/revocation/update_bundled.py --input status.json --fetched-at-ms <抓取毫秒时间戳>`。脚本会统一小写序列号、校验非空并打印条数与原始 SHA-256。`RevocationStore.load` 是「本地缓存 → 内置快照」，`fetchedAt` 同时决定 24 小时过期提示；不要手改快照，也不要在脚本/文档里写入凭据。

## 4. 国际化（全量中英双语）

- 运行时：`dev.mochi.rootbox.i18n.T("中文")` / `tf("格式 %s", …)` / `tp(count, "中文")`，`I18nEn.kt` 是生成文件，**不要手改**。
- 真源：`tools/i18n/en_all.json`（中文原文 key → English，严格 UTF-8 无 BOM，JSON 按 key 排序缩进 1）。
- 新增/修改 `T(...)` 文案流程：
  1. 改代码（`T("…")`、`T("… %s …")` 等）；
  2. 在 `tools/i18n/en_all.json` 增改对应词条；
  3. `python tools/i18n/gen_en_kt.py` → 生成 `app/src/main/java/dev/mochi/rootbox/i18n/I18nEn.kt`（固定 LF）；
  4. `python tools/i18n/verify_i18n.py` → 必须 `I18N PASS`（检查缺翻、未走 i18n 的残余中文、XML 中英 key 对齐；打印的 EXTRA 是历史废弃词条，不阻塞）。
- XML 文案（设置项等）：`app/src/main/res/values/strings.xml` 与 `values-en/strings.xml` 必须同时加同名 key；`settings_*_desc` 里换行用 `\n`（注意列表副标题 `MochiListRow.subtitle` 最多两行）。
- 欢迎页（`OnboardingScreen.kt`）用 `T(...)`；其它页面/设置用 `stringResource(R.string.…)`。
- 枚举 `label` 需 `get() = T(...)`，不能在构造参数里调 `T()`（会锁死首次初始化语言）。

## 5. 发布流程（用户明确说「发布」后才做）

前置：工作区干净；`main` 已推送且 CI 通过；版本号已升（`app/build.gradle.kts`）；APK 在根目录。本机网络加 本地代理环境变量 `HTTPS_PROXY` / `HTTP_PROXY`（地址只在本地配置）。

```bash
# 0) 提交 & 推 main（带重试，自动校验远端 = HEAD）
python tools/release/push_main.py
# 1) 等 CI（传新 HEAD sha；退出码 0=PASS）
python tools/release/wait_ci.py <HEAD-sha>
# 2) 写发布文案 .toolchain/release_body_xxx.md（不进 git）
#    顶部图标：<p align="center"><img src="https://raw.githubusercontent.com/p90rushb666/RootToolbox/main/docs/icon-v3.png" width="140" alt="Root Toolbox 图标" /></p>
#    正文包含：## Root Toolbox vX.Y.Z、导语、### ✨ 更新内容、### 版本（版本号/versionCode、同签名可覆盖、兼容要求）、**SHA-256** 代码块（先写 __SHA256__ 占位符）、> [!WARNING] Root 提示块。
# 3) 打 tag + 建 Release + 上传 APK（幂等、自动重试；--expected-main 填上一个已发布 main 的 sha）
python tools/release/publish.py --tag v3.0.4 --apk RootToolbox-3.0.4-release.apk \
  --body .toolchain/release_body_304.md --expected-main <上一版main sha>
# 4) 把文案里的 __SHA256__ 换成真实 SHA（本地留档），然后独立核对（必须 ALL PASS）
python tools/release/verify_release.py --tag v3.0.4 --apk RootToolbox-3.0.4-release.apk \
  --body .toolchain/release_body_304.md --prev-tag v3.0.3
```

- Token：`publish.py` 优先用环境变量 `ROOTBOX_GH_TOKEN` / `GH_TOKEN`，否则 `git credential fill`（本机已存凭据）。脚本不会打印/落盘 token。
- 发布顺序必须是：先确认 main 已是 HEAD（push + CI）→ 再打 tag/Release，避免 tag 指向 CI 失败的提交。
- Release 资产只能有 1 个 APK；`verify_release.py` 会重新下载资产逐字节比对、检查 GitHub digest、Release 页面、README、CI。
- 历史文案/脚本可在 `.toolchain/` 找到（`release_body_300/302/303.md`、`publish_v303.py` 等），`tools/release/` 是通用版。

## 6. 代码地图与实现约定

- 包名 `dev.mochi.rootbox`；入口 `MainActivity` / `RootToolboxApp.kt`；ViewModel：`AppViewModel.kt`（持有 `AppState`，包含 root/scan/currentMeta/moduleLoad/install/attestation/dexopt/keys 等）。
- `core/`：`RootChecker`、`Shell`（`su -c` 封装、超时、截断保护、`suWrite`）、`TrickyStoreScanner`、`KeyboxInstaller`、`KeyboxMeta/KeyboxDetail`、`ModuleLoadChecker`、`Attestation`、`HealthReport/HealthChecker`、`KeyboxExpiryPlanner/Reminder`、`Dexopt/DexoptService`、`BackupStore`、`ModuleCatalog/ModuleUpdate`、`Http`、`DiagLog`、`OnboardingLogic` 等。
- 密钥模块：
  - Tricky Store 目标 `/data/adb/tricky_store/keybox.xml`（root:root）
  - Oh My Keymint 目标 `/data/adb/omk/omkdata/keybox.xml`（真实文件 `/data/misc/keystore/omk/keybox.xml`，属主 keystore:keystore，omkdata 是指向目录的符号链接）
  - 替换目标只保留这两个固定路径，自动跟随当前运行模块；无法确认时保留旧目标，两家族同时启用/运行会在设置页和管理页告警并弹窗。
- 检测约定：TS 官方/OSS、OMK 进程路径差异见 `ModuleLoadChecker.kt` 顶部注释；模块识别、启用状态与进程检测统一在 `ModuleLoadChecker.check/parseStatus`，`TrickyStoreScanner.scan(load)` 只负责读取文件路径候选，不再重复判断进程。改检测时务必更新单测。
- UI：mochi-compose 0.7.0；`ui/AppTheme.kt` 根节点套一次 `MochiTheme`；公共组件在 `ui/Common.kt`（`StatusPill`、`ExpiryGauge`、`StatusChip` 等）；主题风格 `AppearanceStyle`（MOCHI/NOTHING/IOS）；根导航 `ui/RootToolboxApp.kt` 使用 `MochiNavDisplay` + 密封页面类返回栈。
- 设置模型 `data/Settings.kt`（`AppSettings` + `SettingsStore`，SharedPreferences `root_toolbox_settings.xml`）；默认值改动需考虑老用户保留原值（例如 `scrollBlur` 默认 `false` 只影响全新安装）。
- Keybox 在线索引与解析在 `data/KeyboxSources.kt`，网络封装在 `data/Http.kt`；模块下载索引在 `modules/index.json`（同时打包进 APK）。
- 构建/依赖注意：mochi-compose 0.7.0 编译基线 Compose 1.10.3、项目用 1.10.6；AGP 8.13.2 + Gradle 8.14.3；Windows 中文路径下 `gradle.properties` 的 `-Dfile.encoding=GBK` 不能改回 UTF-8（见 PITFALLS §10）。更新检查复用 `core/AppUpdate.kt` 的 `AppUpdateChecker`，`AppUpdateDialog` 是唯一弹窗实现；`Settings.autoCheckUpdate` 默认开启。

## 7. 用户协作偏好（务必遵守）

- 语言：简体中文；回复直接、有结论，先做后报。
- 改完默认要 release APK（根目录 + 路径/大小/SHA-256）；但**推送 main / 打 tag / 发 GitHub Release 必须等用户明确说「发布」**。
- 触发构建前若用户本轮没要求编译，先问；用户说「改完发我 release / 不用过模拟器」之类即视为已授权对应构建。
- 有歧义或设计取舍先问；UI 重设计先给方案（历史上用 HTML 方案库：浅/深色 + 状态切换 + 对比表）让用户选编号。
- 不要重复做无意义操作；同一逻辑不要多套实现；改前读源码，照 mochi 官方示例。
- 不把内部自检/流程清单写给用户看。
- 每次安全改动后：单测 + lint（+ 能截图就截图），并写当天工作日志。

## 8. 本机（WorkBuddy 会话）里不可迁移的部分

- WorkBuddy 平台能力：自动记忆注入、Skills（grill-me / lieflat-less-ai-tone 等）、`present_files` 预览、HTML 面板、消息内 widget。DeepSeek harness 下用普通文件 + 终端命令替代：截图存文件、方案 HTML 用浏览器/直接打开文件。
- 原系统提示里的个人长期偏好已浓缩进本文件第 7 节与 `AGENTS.md`。
- 历史对话不在仓库里；工程状态以 git + 本手册 + `.workbuddy/memory/` 为准。

## 9. 本机专用文件清单（不入 Git，迁移时按需带走）

| 路径 | 作用 | 是否必须带走 |
| --- | --- | --- |
| `keystore.properties`、`signing/debug.keystore` | 3.0.x 发布签名身份（升级兼容全靠它） | **必须**（否则新机器签名变了） |
| `local.properties` | 不入库；内容 `sdk.dir=...`（指向本机 Android SDK，换机器改路径即可） |
| `.workbuddy/memory/`（含 `MEMORY.md`、`2026-*.md`） | 每日工作日志与历史决策细节 | 建议（给新 Agent 查历史） |
| `.toolchain/`（146MB，含 gradle-8.14.3 与历史发布脚本/文案） | 离线 Gradle、发布文案模板 | 可选（新机器可只用 `./gradlew`）；至少可带走 `release_body_303.md` 做模板 |
| `.workbuddy/tmp/en_all.json` | 已复制到 `tools/i18n/en_all.json`（入库），旧副本可不用 | 否 |
| `.workbuddy/tmp/m2repo`（~10MB） | mochi 0.6.6 本地 Maven 缓存 | 否（CI 已证明中央仓可解析） |
| `.workbuddy/android-pitfalls.md` | 已复制为 `docs/PITFALLS.md`（入库） | 否 |
| 根目录 `RootToolbox-*.apk` | 历史交付包（不入库） | 否（GitHub Release 都有） |
| `.gradle/`、`app/build/`、`.kotlin/` | 构建缓存 | 否（会自动重建） |

## 10. 遗留事项 / 下一步可做（未确认，不要擅自开工）

- 真机复测 3.0.3 的模块检测（OMK 运行中 / Tricky Store / TrickyStoreOSS / 刚刷未重启），上次 3.0.3 仅模拟器确认未知状态与预览方案 B 布局；真机未连接。
- 之前讨论过但未开工的首页实用功能：模块一键安装、Tricky Store `target.txt`/`security_patch.txt` 管理、隐藏环境检测、快捷操作等。
- 之前提过的「滚动时临时降级玻璃光学」方案未实现（用户未确认）。
- 当前 release 仍用调试签名（README 已注明），正式分发若要换正式签名需用户决策（会断升级链）。

## 11. 转移步骤（从 WorkBuddy 切到 DeepSeek harness）

### 情况 A：同一台 Windows 电脑，只换 harness（最简单）

1. 先确认本机准备提交已落盘：`git status` 干净、`git log -1` 含迁移准备提交；如需从别的目录访问或换机器继续，执行 `git push origin main`（会触发 CI；可在本机以 `tools/release/wait_ci.py <sha>` 确认绿色）。
2. DeepSeek harness 打开项目目录（本文不记录本机绝对路径）。
3. 告诉它先读 `AGENTS.md` 与 `docs/HANDOFF.md`；然后直接提需求（如「先跑单测确认环境」「继续做 xxx」）。
4. 所有本机专用文件（签名、local.properties、`.workbuddy/memory`、`.toolchain`）都还在原位，不用动。DeepSeek 构建用：
   ```bash
   export JAVA_HOME="E:/jdk21/jdk-21.0.2"
   ./.toolchain/gradle-8.14.3/bin/gradle :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain
   ```
   如要用 GitHub 发布，记得带代理环境变量（见 §5）。

### 情况 B：换一台电脑 / 全新环境

1. **在本机**先确保迁移准备提交推到 GitHub：`python tools/release/push_main.py`（确保有 GitHub 凭据/代理）。之后代码、文档、`tools/` 都从远端可得。
2. **在本机**把必须带走的本机文件打包：已生成 **`.workbuddy/handoff/rootbox-local-files-2026-12-24.zip`**（约 110KB，本机专用文件归档，可直接拷到新机器后解压到项目根目录）。里面包含：
   - `keystore.properties` + `signing/debug.keystore`（必须；这是升级签名）
   - `local.properties`（或到新机器重写）
   - `memory/`（`.workbuddy/memory/` 副本，建议；历史日志）
   - `release_body_303.example.md`（发布文案模板）
   - `README.txt`（归档说明）
   注意该 zip 含签名密钥，**不要上传到任何公开位置，用完删除/妥善保管**。
3. **新机器**安装：JDK 17+（推荐 21）、Android SDK（platforms;android-36 / build-tools;36.1.0 / platform-tools）、Git、Python；安装 Android 模拟器（可选，用于 UI 验证）或连接真机。
4. 新机器执行：
   ```bash
   git clone https://github.com/p90rushb666/RootToolbox.git
   cd RootToolbox
   # 放入 keystore.properties、signing/debug.keystore；新建 local.properties 指向新 SDK
   git config user.name "Zyn"; git config user.email "zyn@users.noreply.github.com"
   export JAVA_HOME="<新 JDK 路径>"
   ./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain
   ```
   然后核对签名：`apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk | grep -i "SHA-256"` 应为 `9291F4C9…FC:19`。
5. 新 harness 首次对话：让它读 `AGENTS.md` / `docs/HANDOFF.md` / `docs/PITFALLS.md`；确认 `python tools/i18n/verify_i18n.py` 为 I18N PASS；之后按需开发/发布。
6. 发布前配置 GitHub 凭据（`gh auth login` 或保存 git credential；或 `export ROOTBOX_GH_TOKEN=...`）。

### 转移后自检清单（让新 harness 或你自己跑一遍）

- [ ] `git status` 干净，`git log -1` 是预期提交，`git ls-remote origin main` 与 HEAD 一致（若已推送）。
- [ ] `./gradlew :app:testDebugUnitTest` 通过（108 项）。
- [ ] `./gradlew :app:assembleRelease` 成功，产出 APK 的证书 SHA-256 = `9291F4C9…FC:19`、versionName/versionCode 正确。
- [ ] `python tools/i18n/verify_i18n.py` 输出 `I18N PASS`。
- [ ] 模拟器或真机能装上并启动；相关页面无崩溃。
- [ ] GitHub 账号/代理配置好（需要发布时）。
