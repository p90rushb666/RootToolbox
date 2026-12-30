# AGENTS.md — Root 工具箱（给接手的 AI Agent）

**先读 `docs/HANDOFF.md`（交接全景与发布流程）与 `docs/PITFALLS.md`（踩坑记录），再动手。**

## 项目一句话

Android 10+ 的 Root 工具箱（Kotlin + Jetpack Compose，界面基于 mochi-compose 0.7.0）。核心功能：Tricky Store / Oh My Keymint（OMK）的 keybox.xml 管理与检测、替换前预览与失败回滚、密钥认证（KeyAttestation）、设备 RKP 的 Keybox 自签发（实验性）、一键体检、Keybox 在线库、到期提醒、模块&软件下载、dex2oat 编译。包名 `dev.mochi.rootbox`，仓库 `p90rushb666/RootToolbox`，分支 `main`，Apache-2.0。

## 当前状态（2026-12-30）

- 上一个已发布 **v3.1.0**（versionName `3.1.0` / versionCode `23`，commit `c186fba`，tag `v3.1.0`），Release：`https://github.com/p90rushb666/RootToolbox/releases/tag/v3.1.0`，资产 `RootToolbox-3.1.0-release.apk`（11,923,796 B，SHA-256 `25a2c6a5d2dba28692e26d71aa3e84b1dc13e4e013b8cc2999b9337469ed9466`）；Unit tests run #11 success，发布后独立校验 ALL PASS。再上一个 Release 是 `v3.0.3`（commit `67bd088`，资产 7,708,625 B，SHA-256 `ea38e5c5d64c4292cbd6732a9bc29c80a8466032acddd9ae54782ce9e40de45e`）。
- **上一已发布 v3.1.2**（versionName `3.1.2` / versionCode `25`，发布代码提交 `1d67443`，tag `v3.1.2` 跟随已通过 CI 的 main 最新提交，2026-12-26）：Release `https://github.com/p90rushb666/RootToolbox/releases/tag/v3.1.2`，资产 `RootToolbox-3.1.2-release.apk`（12,006,716 B，SHA-256 `fc448e12483766e102eafdeb6722982cd87283142a3b6614635facd410274c4d`），Unit tests run #13 success，发布后独立校验 ALL PASS。本版新增「冷启动自动检查更新」——启动时检查最新 Release，发现新版本立即弹出清理过 Markdown/HTML 的更新说明，可前往下载或稍后处理；可在设置 → 通用 → 启动时检查更新关闭。v3.1.1 的改动一并包含：密钥模块页大卡片按「方案 C2 · 双家族对照」重构，两列始终显示 TS 与 OMK 的安装/启用/运行证据，动态区分 AlwaysStrong、TrickyStoreOSS、TEESimulator-RS 与 Oh My Keymint / CustomMyKeymint，短标签使用 `CMK` / `OMK`；替换目标按运行家族自动选择，首次不提示、仅变化时提示，无法确认或双家族同时启用/运行时有提示与弹窗；RKP 自签发页改为「开始按钮置顶 + 协议/覆盖 + 日志」的精简结构；mochi 升级到 0.7.0，导航迁移至 `MochiNavDisplay` 的密封页面返回栈。性能：模块检测脚本去掉逐进程 cmdline 循环，Root 检测合并为单次 su；首页倒计时拆为独立小组件并按整分钟刷新，Hero 最短骨架 520ms→220ms。单测 **137 项全过（21 套件）**，`lintRelease` 0 error（38 warnings / 34 hints），I18N PASS。
- **最新已发布 v3.1.3**（versionName `3.1.3` / versionCode `26`，发布代码提交 `5bca31d`，tag `v3.1.3` 跟随已通过 CI 的 main 最新提交，2026-12-30）：Release `https://github.com/p90rushb666/RootToolbox/releases/tag/v3.1.3`，资产 `RootToolbox-3.1.3-release.apk`（12,023,096 B，SHA-256 `c90feed0decbd661f356a358b577a76e2f18ee16cd0c0d580d9a4748bb6437d9`），Unit tests run #18 success，发布后独立校验 ALL PASS。evoker 来源密钥的安全等级（叶证书 Subject `O`；`O=TEE` → TEE，`O=StrongBox` → StrongBox；缺失、非法、混合、空值显示「未识别」）同时显示在密钥库列表每行收藏按钮左侧和密钥详情页；密钥库筛选区换行增加「TEE」「StrongBox」筛选按钮（互斥，与搜索/仅收藏/仅 RKP/可用范围叠加）；列表首次加载提示改为「正在解析机型来源与安全等级」，安全等级在列表数据呈现后由后台并发渐进解析并缓存，冷启动 `KeyboxParser.parse` / `loadCurrentKeybox` 路径不变。单测 **146 项全过（23 套件）**、`lintRelease` 0 error（42 warnings / 34 hints）、I18N PASS。历史：v3.1.0（commit c186fba）为更早 Release。
- 3.0.3 要点：全新安装默认关闭列表滚动模糊并标注旧设备闪退提示；欢迎页加入滚动模糊开关；模块页状态卡按「方案 B」重做；模块检测兼容 TrickyStoreOSS、OMK 多种进程路径、`modules_update` 待重启安装，并修正「重新检测」沿用旧未授权状态的问题。
- **v3.1.0** 由 `e483bc8`（界面统一排版 + 内置吊销列表快照）与 `c186fba`（设备 RKP 自签发 + 实时日志）组成：统一设置/首页/列表等项的边距与列表左对齐，去掉设置通用项等多余 leading 图标，描述放宽换行并精简过长中英文副标题；密钥检测内置 Google 吊销列表快照（1824 条，抓取时间 `2026-12-24T20:25:50.757+08:00`；无缓存优先用内置，24 小时过期提示逻辑不变）。单测 114 项全过（20 套件），`lintRelease` 0 error（38 warnings / 33 hints），I18N PASS。
- **v3.1.0 Keybox 自签发（实验性）**：首页在密钥检测之后、模块更新之前新增两卡：左「Keybox自签发（实验性）」进入设备 RKP 签发页，右「开发中......」占位。新页支持 `auto` / `v2` / `v1` / `v1-native`、每次生成前确认、可选的自动覆盖当前目标（先备份、失败回滚）、导出/分享 keybox、逐协议错误及始终显示的实时脱敏运行日志（初始占位、运行中持续追加等待秒数、结束显示 finished；无展开/收起按钮，`复制日志` 在无日志时禁用）；**默认不写入设备**。确认弹窗包含「确保设备的网络可以访问Google」。内置 Duck ToolBox v0.2.3-Stable 的设备 RKP 签发组件（`duckd`，arm64-v8a，MIT；源码 commit `7b298b0d0a6952d6e603d3c3a96ff4dcc908537c`，资产 SHA-256 `e1b2e02c03ca2fce6a543e1fc43ef8cbb3812d45b3b0571209508ed23fa200e7`）。仅部分设备支持，需 Root + 联网；真实 RKP 成功路径仍需真机验证。本机 RootBoxA17 现已用独立 patched ramdisk 启动带 KernelSU 的环境（不改 SDK 原始 ramdisk），适合后续验证模块检测与 UI。
- 本项目使用 `docs/HANDOFF.md` 里的方式管理记忆与发布，不依赖某个特定 Agent 平台。

## 硬性约定（用户明确要求，务必遵守）

1. **全程简体中文、直接简洁**，不要客套与自检表演。
2. **改完代码默认要能直接编译 release 交付**：版本号增量改 `app/build.gradle.kts`，产物复制为根目录 `RootToolbox-<版本>-release.apk`，并在回复里给出路径、大小、SHA-256。
3. **不要擅自推送、打 tag 或发 GitHub Release**：只有用户明确说「发布 / 提交 release / 推送」时才执行发布流程。
4. **触发任何构建/发布之前先确认**（除非用户本轮已明确说「改完编译/发我/发 release」）。
5. **不确定或涉及设计取舍（UI 方案、交互、优先级、兼容性）先用选项问用户**；UI 大改先给多个方案（之前用 HTML 方案库）让用户选，不自己拍板。
6. **同一逻辑不要写多套实现**；用 mochi-compose 时先看官方源码/示例写法，别堆补丁。
7. **不要在代码、日志、仓库、文档里写入任何密钥、token、签名口令或私钥内容**。
8. 每次代码改动后跑单测 + lint；UI 改动尽量截图验证。纯逻辑改动可用单测覆盖，具体见 HANDOFF。
9. Python 脚本优先 `uv run`（若环境无 uv 用系统 `python` 亦可，项目工具只依赖标准库）。
10. 不要主动删除用户的文件/记忆/构建产物；迁移交接相关的 `.workbuddy/memory` 与 `.toolchain` 保留原位。

## 目录导览

- `app/src/main/java/dev/mochi/rootbox/core/` — Root/Shell、keybox 解析与写入、模块检测、dex2oat、KeyAttestation、体检、提醒等纯逻辑
- `data/` — 设置持久化、网络层、索引/排序数据源
- `i18n/` — `I18n.kt`（`T` / `tf` / `tp`）与生成的 `I18nEn.kt`
- `ui/` — 各页面 Composable（主题入口在 `ui/AppTheme.kt`，全站只在这里套一次 `MochiTheme`）
- `tools/i18n/` — 英文词库 `en_all.json`（真源）+ `gen_en_kt.py` + `verify_i18n.py`
- `tools/release/` — `push_main.py` / `wait_ci.py` / `publish.py` / `verify_release.py`
- `app/src/main/res/values{,-en}/strings.xml` — 设置/菜单类文案（中英 key 必须成对）
- `modules/index.json` — 模块下载索引（也打包进 APK）
- `gradle/verification-metadata.xml` — 依赖校验元数据（改依赖/AGP 必须同步，否则 CI 失败）
- `docs/HANDOFF.md`、`docs/PITFALLS.md` — 交接手册、项目踩坑
- `app/src/main/assets/duck/` — Duck ToolBox 的 `duckd` 与两份 MIT 许可原文（随 APK 分发，不可改上游许可）

## 构建 / 测试速查

```bash
# 通用（任意机器，使用仓库内 Gradle Wrapper 8.14.3；需要 JDK 17+，CI 用 21）
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain

# 本机（Windows Git Bash，无网络或速度要求时用项目内工具链）
export JAVA_HOME="E:/jdk21/jdk-21.0.2"
./.toolchain/gradle-8.14.3/bin/gradle :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --console=plain
# 产物：app/build/outputs/apk/release/app-release.apk
```

本机访问 GitHub / Gradle 的网络注意、签名文件、模拟器命令、发布与 i18n 步骤都在 `docs/HANDOFF.md`。

## 国际化改动流程（必读）

- 代码里 `T("中文")` / `tf("格式 %s", …)` / `tp(n, "中文")`；英文由 `tools/i18n/en_all.json`（中文原文 → English）生成 `I18nEn.kt`。
- 新增/改 `T(...)` 文案：改 `tools/i18n/en_all.json` → `python tools/i18n/gen_en_kt.py` → `python tools/i18n/verify_i18n.py`，必须 `I18N PASS`。
- 设置项文案改 `res/values/strings.xml` 与 `res/values-en/strings.xml`，key 必须成对。
- 枚举的 `label` 用 getter 实时 `T(...)`，**不要在枚举构造参数里调 `T()`**（静态初始化会锁死首次语言）。

## 内置吊销列表（发布新版前刷新）

- APK 内置快照：`app/src/main/assets/revocation-status.json`（`{fetchedAt, entries:{serial: reason}}`，2026-12-24 抓取 1824 条）。`RevocationStore.load` 先读本地缓存，无缓存才用内置；24 小时是否过期统一由 `fetchedAt` 判断，过期只提示更新、不阻断检测。
- 刷新：`python tools/revocation/update_bundled.py`（默认联网拉 Google）；网络受限时先保存 `https://android.googleapis.com/attestation/status` 原始响应，再运行 `python tools/revocation/update_bundled.py --input status.json --fetched-at-ms <抓取毫秒时间戳>`。脚本只用标准库，先更新快照再编译发布；不要手改资产。

## Keybox 自签发（实验性，Duck ToolBox）

- 参考实现：`eltavine/Duck-ToolBox` v0.2.3-Stable；本项目只内嵌其官方 release 的 arm64-v8a `duckd`（不内置 Rust/NDK 工具链、不自行编译）。上游 `generate.rs` 是另一套静态自签工具，**不是**本功能所用的设备 RKP 流程；设备 RKP 在 `crates/duck-rkp-device`，CLI 顶层为 `duckd rkp-device provision --acknowledge-limitations --protocol <auto|v1|v2|v1-native>`，输出 JSON（`ok/api/data/error`）。`auto` 按 `v2 → v1 → v1-native` 尝试并在成功处停下；固定协议不回退。失败时 `all_methods_failed` 只把各协议尝试放在 `error.message`（`method [code]: message; ...`），无结构化 attempts，`RkpSelfSign.parseAttemptsFromMessage` 负责解析展示。
- 集成：`core/RkpSelfSign.kt` 管快照校验、运行目录、调用及解析；`sign(..., onLog)` 通过 `RkpLog` 把日志快照逐行推给界面（状态行先 running，结束替换为 finished；每 5 秒追加 `waiting for device RKP service... Ns`），`resultLogLines()` 仅记录协议、结果、错误码/信息与安装结果，绝不包含 `keybox_xml`。`AppViewModel.kt` 的 `runRkpSelfSign()` / `saveRkpKeyboxToDownloads()` 等维护 `RkpUi.log`；`ui/RkpSelfSignScreen.kt` 始终渲染「运行日志」区（不再有 `logExpanded` / `toggleRkpLog`）；运行时通过 `su` 把 `duckd` 复制到 `/data/adb/rootbox-rkp`（模块根带 `module.prop` + `bin/duckd`，工作根 `DUCK_TOOLBOX_ROOT`，数据根 `DUCK_TOOLBOX_DATA_ROOT=/data/adb/rootbox-rkp/data`），每轮清理临时数据。导出走 `MediaStore`（Download），分享复用 `ui/Common.kt: shareXmlFile`（`keybox-exports` FileProvider 路径）；自动覆盖复用 `KeyboxInstaller.install`，确保备份/回滚。
- 验证边界：无 Root 的 RootBoxA17 会以 `prepare_failed`（需要 Root）收场，只适合检查 UI/日志/复制/中英文；真实 RKP 签发成功、自动覆盖与 TEE 需用户真机自行验证。改文案后务必重跑 i18n 生成 + 校验（长中英文避免在卡片标题里留下孤行断字；首页新卡标题用带 `\n` 的 `Keybox自签发\n（实验性）` 手动分两行）。

## 发布（仅用户明确要求时）

1. 升版本：`app/build.gradle.kts` 的 `versionCode` +1、`versionName` 更新。
2. 编译并验证单测/lint；APK 复制到根目录 `RootToolbox-<版本>-release.apk` 并记录 SHA-256 / 字节数。
3. 提交；`python tools/release/push_main.py`；`python tools/release/wait_ci.py <sha>` 等 CI 通过。
4. 写发布文案 `.toolchain/release_body_<版本号>.md`（模板见 `docs/HANDOFF.md`，含 `__SHA256__` 占位符），然后
   `python tools/release/publish.py --tag vX.Y.Z --apk RootToolbox-X.Y.Z-release.apk --body .toolchain/release_body_<...>.md --expected-main <上一版main sha>`。
5. 回填本地文案 SHA，再跑
   `python tools/release/verify_release.py --tag vX.Y.Z --apk ... --body ... --prev-tag <上一 tag>`，必须 **ALL PASS**。

## 签名（非常重要）

所有 3.0.x～3.1.x APK 都用同一把调试签名（SHA-256 `92:91:F4:C9:…:FC:19`）。项目内 `keystore.properties` + `signing/debug.keystore`（均不入库）就是这把钥匙；没有它们时 Gradle 会退回 `~/.android/debug.keystore`（别的机器生成的是另一把，会导致用户无法覆盖安装）。**迁移时这两个文件必须一起带走，且严禁提交/公开。**
