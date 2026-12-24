# AGENTS.md — Root 工具箱（给接手的 AI Agent）

**先读 `docs/HANDOFF.md`（交接全景与发布流程）与 `docs/PITFALLS.md`（踩坑记录），再动手。**

## 项目一句话

Android 10+ 的 Root 工具箱（Kotlin + Jetpack Compose，界面基于 mochi-compose 0.6.6）。核心功能：Tricky Store / Oh My Keymint（OMK）的 keybox.xml 管理与检测、替换前预览与失败回滚、密钥认证（KeyAttestation）、一键体检、Keybox 在线库、到期提醒、模块&软件下载、dex2oat 编译。包名 `dev.mochi.rootbox`，仓库 `p90rushb666/RootToolbox`，分支 `main`，Apache-2.0。

## 当前状态（2026-12-24）

- 最新已发布 **v3.0.3**（versionName `3.0.3` / versionCode `21`，commit `67bd088`），Release 资产 `RootToolbox-3.0.3-release.apk`（7,708,625 B，SHA-256 `ea38e5c5d64c4292cbd6732a9bc29c80a8466032acddd9ae54782ce9e40de45e`）。上一个 Release 是 `v3.0.2`。
- 3.0.3 要点：全新安装默认关闭列表滚动模糊并标注旧设备闪退提示；欢迎页加入滚动模糊开关；模块页状态卡按「方案 B」重做；模块检测兼容 TrickyStoreOSS、OMK 多种进程路径、`modules_update` 待重启安装，并修正「重新检测」沿用旧未授权状态的问题。
- 本地有已提交、未推送的 **v3.1.0**（`versionCode 22`）：统一设置/首页/列表等项的边距与列表左对齐，去掉设置通用项等多余 leading 图标，描述放宽换行并精简过长中英文副标题；密钥检测内置 Google 吊销列表快照（1824 条，抓取时间 `2026-12-24T20:25:50.757+08:00`；无缓存优先用内置，24 小时过期提示逻辑不变）。单测 108 项全过、`lintRelease` 0 error、I18N PASS。根目录 `RootToolbox-3.1.0-release.apk`（7,737,120 B，SHA-256 `9a1638e0f7b0b1b4b37dae20161c6d83377ee33b111e9a1e5df252b54253065a`）；**未推送、未打 tag、未发布**。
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

## 发布（仅用户明确要求时）

1. 升版本：`app/build.gradle.kts` 的 `versionCode` +1、`versionName` 更新。
2. 编译并验证单测/lint；APK 复制到根目录 `RootToolbox-<版本>-release.apk` 并记录 SHA-256 / 字节数。
3. 提交；`python tools/release/push_main.py`；`python tools/release/wait_ci.py <sha>` 等 CI 通过。
4. 写发布文案 `.toolchain/release_body_<版本号>.md`（模板见 `docs/HANDOFF.md`，含 `__SHA256__` 占位符），然后
   `python tools/release/publish.py --tag vX.Y.Z --apk RootToolbox-X.Y.Z-release.apk --body .toolchain/release_body_<...>.md --expected-main <上一版main sha>`。
5. 回填本地文案 SHA，再跑
   `python tools/release/verify_release.py --tag vX.Y.Z --apk ... --body ... --prev-tag <上一 tag>`，必须 **ALL PASS**。

## 签名（非常重要）

所有 3.0.x APK 都用同一把调试签名（SHA-256 `92:91:F4:C9:…:FC:19`）。项目内 `keystore.properties` + `signing/debug.keystore`（均不入库）就是这把钥匙；没有它们时 Gradle 会退回 `~/.android/debug.keystore`（别的机器生成的是另一把，会导致用户无法覆盖安装）。**迁移时这两个文件必须一起带走，且严禁提交/公开。**
