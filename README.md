# Root 工具箱（RootToolbox）

<p align="center">
  <img src="docs/icon.png" width="128" alt="Root 工具箱图标" />
</p>

[![Stars](https://img.shields.io/github/stars/p90rushb666/RootToolbox?style=for-the-badge&logo=github&label=Stars&color=FFB300)](https://github.com/p90rushb666/RootToolbox/stargazers)
[![Release](https://img.shields.io/github/v/release/p90rushb666/RootToolbox?style=for-the-badge&logo=github&label=Release&color=2EA043)](https://github.com/p90rushb666/RootToolbox/releases)
[![License](https://img.shields.io/github/license/p90rushb666/RootToolbox?style=for-the-badge&label=License&color=3B82F6)](https://github.com/p90rushb666/RootToolbox/blob/main/LICENSE)
[![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/p90rushb666/RootToolbox#运行环境)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)

面向 Android Root 环境的 **keybox.xml 管理与检测工具**，支持 **Tricky Store** 与 **Oh My Keymint (OMK)** 两种密钥模块。Kotlin + Jetpack Compose 编写，界面基于 [mochi-compose](https://github.com/feice11/mochi-compose)。

> [!WARNING]
> 需要 Root 并会写入 `/data/adb`。使用前请阅读[免责声明](#免责声明)并自行备份；本项目不托管、不生成、不分发任何密钥材料。
## 功能

| 功能 | 说明 |
| --- | --- |
| **一键体检** | 汇总 Root、SELinux、密钥模块、当前 keybox 到期、密钥认证、备份、吊销列表与到期提醒，按异常 / 注意 / 未确认 / 正常排序；每项可跳到对应页面处理，支持复制与分享脱敏报告；首页顶部小胶囊在冷启动自动体检后以红 / 黄 / 绿点标示异常 / 注意 / 正常 |
| **设备环境** | 系统（Android、安全补丁、SoC、ABI、内核、构建指纹）、安全（SELinux、Bootloader / verified boot、GMS）、Root 与密钥模块、应用版本；可复制脱敏摘要 |
| **诊断与反馈** | 日志按级别与来源筛选；导出 zip 诊断包到 Download 或系统分享（环境摘要 + 日志 + 崩溃报告）；一键复制问题反馈模板 |
| **检查更新与首次引导** | 关于页「检查更新」查询 GitHub 最新 Release 并与当前版本比较，有新版本时弹出更新日志并可前往下载；首次启动显示对齐官方 demo 的 5 页引导：APP 图标 + 手写「你好 → hello」、实时检测 su / 密钥模块工作状态（自动设置替换目标，TS+OMK 并存且 OMK 未运行时页内二选一）与当前 keybox 剩余时间、安全替换时间轴、独立的「主题与语言」页（Mochi / Nothing / iOS 预览卡、明暗模式、界面语言、壁纸取色与液态玻璃）、「准备就绪」完成页（开启到期提醒）；点「开始使用 / 关闭」与官方 demo 一样以缩小 + 模糊 + 圆角收拢的渐进转场揭开已就绪的主界面；设置 → 关于可「重新查看欢迎页」，跟随应用主题、可跳过 |
| **设置搜索与动效** | 设置页按关键词过滤分组与设置项；外观子页提供「减弱动效」与「省电流畅模式」（关闭玻璃、模糊与多余动效）；关于页补充问题反馈与许可说明 |
| **中英双语** | 全量界面、通知、体检 / 诊断报告与错误提示支持简体中文与 English；默认跟随系统（仅英文系统用英文，其余语言回退中文），可在设置 → 通用 → 显示语言或欢迎页「主题与语言」中切换为跟随系统 / 简体中文 / English；模块目录的分类与 35 条描述含英文，旧缓存 / 远端索引缺英文时自动用内置英文补齐 |
| **Root 环境检测** | 授权状态、Shell 身份、`su` 路径、SELinux、Root 管理方式；冷启动自动检测，可随时手动重测；首页 Hero 卡汇总运行环境与当前 keybox 剩余时间（渐变圆环、精确到秒倒计时、签发→到期时间条 + SELinux / 认证 / 备份 / 提醒快照点），手动刷新时文字模糊替换、完成后圆环自顶部顺时针重填 |
| **模块识别** | 自动区分 Tricky Store 与 Oh My Keymint，显示版本与 daemon 运行状态 |
| **模块运行检测** | 检测当前是 Tricky Store 还是 Oh My Keymint 在运行；两者同时在运行会提示冲突，待重启更新单独提示。检测脚本用 `pidof` / `pgrep` 只查候选进程并读取内置 prop，避免遍历 `/proc/*/cmdline` 逐个 fork，且与当前 keybox 读取并行执行 |
| **RKP 设备来源** | 解析 keybox 证书的 Provisioning Information 扩展（CBOR map[3]），在首页与密钥库显示英文品牌名与固定品牌色的来源胶囊（Xiaomi / OnePlus / Realme / Nubia / Samsung 等）；密钥库首次加载会等机型来源全部就绪后再统一显示 |
| **Keybox 在线索引** | 聚合两个第三方源，展示状态四态（有效 / 已过期 / 已吊销 / 状态未知）、三绿评级、到期时间与 SHA-256 |
| **密钥详情** | 点条目先在列表行内预下载（完成自动进入详情页）：概览与「安装 / 分享 / 保存到 Download（沿用官网文件名，重名追加序号）」；精简字段含能否过三绿、最早到期、更新时间、来源、SHA-256、设备来源、预配时解锁状态、补丁日期、近 30 天签发次数、签发服务；替换或备份恢复成功后自动跑一次密钥检测，在安装卡片内展示结论、失败原因与可操作建议，并与替换前会话内结果做对比；底部默认收起「证书链与更多信息」与复制详情报告 |
| **收藏 · 筛选 · 对比** | 按机型品牌固定色绘制的圆形环徽章 + 文件名/品牌 + 时间与到期双行的密钥行；行内星标收藏并分组内置顶；快速滚动带速度感应运动模糊；排序下拉按钮（默认 / 最晚到期 / 最近更新 / 名称 / 品牌）与对比 / 仅收藏 / 仅 RKP 工具条胶囊；列表选两条对比，详情页可与当前设备 keybox 对比（左当前设备、右新密钥，差异高亮） |
| **离线缓存** | 打开过的 keybox 原文件缓存在应用私有目录（上限 16MB，LRU 淘汰），断网或源站慢时仍可打开详情 / 安装 / 分享；设置 → 密钥库可查看占用并一键清理 |
| **到期提醒** | 当前设备 keybox 到期前本地通知：可选提前 1 / 3 / 7 / 14 / 30 天（默认 7 / 3 / 1 天），到期日 − N 天 09:00 提醒一次、到期当天再提醒一次；更换或续期后重新计时，Android 13+ 引导通知权限，点通知直达密钥库 |
| **安装预览** | 两阶段提交：先下载解析校验，确认后才写入 |
| **安全替换** | 备份 → 写临时文件 → 改属性 → 原子替换 → 回读校验，失败自动回滚 |
| **备份中心** | 预览、恢复、删除，或按「保留最近 N 个」批量清理 |
| **密钥检测** | Google 官方 KeyAttestation，**不需要 Root、不读取 keybox** |
| **模块更新** | 读取 `updateJson` 并对照 GitHub Release，下载可取消 |
| **模块&软件下载** | 7 大类 35 个软件与模块（Root 管理器与工具软件统一收进「软件」），全局 / 分类内搜索（按相关性排序）、详情页与仓库跳转、版本信息手动刷新、实时进度、下载记录 SHA-256 |
| **dex2oat 编译** | 范围 / 模式 / 线程分档选择，任务可续传，完成后生成报告 |
| **诊断** | 内存日志、崩溃报告、一键复制（已脱敏） |
| **设置** | 外观 / 密钥库 / 安全与 Root / 通用四组；外观子页含风格（Mochi / Nothing / iOS）、配色、材质与动效；替换目标仅保留 Tricky Store 与 Oh My Keymint 两个固定路径并自动跟随当前模块 |

界面全部使用 [mochi-compose](https://github.com/feice11/mochi-compose)：融球标签栏、连续圆角（G2）、越界回弹、统一模糊转场、iOS 风格加载指示器、文字/数字滚动模糊替换、按压形变与容器变形转场。

## 实现方式

**密钥检测** —— 在 `AndroidKeyStore` 生成 EC P-256 密钥（优先 StrongBox），取回证书链后逐级验签，比对已知信任根（Google 硬件 / RKP / AOSP / 三星 Knox / OEM），再解析 `KeyDescription` 校验质询与 `RootOfTrust`。证书只在本机解析、不上传；吊销状态用 Google 官方列表的本地缓存（24 小时 TTL；超过后照常出结论，但会在结果页醒目提示「需要更新吊销列表」）。

**写入流程** —— XML 校验（私钥签名 + 证书验签，确认配对）→ 备份为 `.bak.<时间戳>` → 写临时文件 → `chmod` / `chown` / `mv` / `restorecon` → SHA-256 回读。任一步失败保留备份并回滚；校验拿不到结果按失败处理，不会「无校验报成功」。属主按模块区分：Tricky Store 用 `root:root`，OMK 用 `keystore:keystore`（目录 770）。

**dex2oat** —— `cmd package compile -m quicken|speed-profile|speed -f <pkg>` 逐个编译（不使用 `--user`，AOSP 不支持）；线程数通过临时 `setprop` 生效并在结束后还原；任务队列写入 `job.json`，中断后从剩余应用续跑；完成时生成报告（保留 50 条）。

**模块工具** —— 更新检查读 `module.prop` 的 `updateJson` 并对照 GitHub Release；下载只存 app 私有目录，**不写入 `/data/adb`、不提供刷写**。

## 运行环境

| 项目 | 要求 |
| --- | --- |
| 设备 | Android 10（API 29）及以上 |
| 权限 | 已 Root（Magisk / KernelSU / APatch），并授予本应用 |
| 密钥模块 | 需要读写 keybox 时，安装 Tricky Store 或 Oh My Keymint |
| 构建 | JDK 17+（已在 21 验证）、SDK Platform 36、Gradle 8.14.3（自带 Wrapper） |

未 Root 时仍可使用环境检测、在线索引与密钥检测，仅写入类功能不可用。

## 构建

```bash
./gradlew :app:assembleRelease   # Windows: .\gradlew.bat :app:assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`。

单测（纯 JVM，JUnit 4，位于 `app/src/test`）：

```bash
./gradlew :app:testDebugUnitTest
```

> Windows 中文工程路径：Gradle 8.14 以 daemon 的 `file.encoding` 写测试 worker 的 `@argfile`，而 JDK launcher 按系统 ANSI 代码页读取。本仓库 `gradle.properties` 把 daemon 编码设为 GBK 以匹配中文 Windows，否则 JVM 单测会 `ClassNotFoundException`；Linux / ASCII 路径不受影响。

> 当前 release 复用 debug 签名，方便直接安装测试。正式分发前请换成自己的签名配置，**切勿提交 keystore**。

**版本约束**：锁定 `mochi-compose:0.6.6` / `mochi-icons:0.6.6` / `mochi-ios:0.6.6` / `mochi-nothing:0.6.6`。0.6.6 的 Android 制品以 Compose BOM 2026.02.00（Compose 1.10.3）为编译基线，本项目在 Compose 1.10.6 + Kotlin 2.3 上运行（同属 1.10 线）；升级 Compose 前仍请先在真机回归。请勿单独升级 Compose（1.12 会要求 AGP 9.1 与 compileSdk 37）。当前组合：AGP 8.13.2 · Kotlin 2.3.21 · Gradle 8.14.3 · Compose 1.10.6 · compileSdk 36 · minSdk 29。`gradle.properties` 的 `android.overridePathCheck=true` 用于兼容非 ASCII 路径，请保留。

## 目录结构

```
app/src/main/java/dev/mochi/rootbox/
├── core/   # Root 检测、Shell、模块扫描、keybox 解析与写入、dex2oat、密钥认证
├── data/   # 网络请求、设置、索引数据源
├── i18n/   # 中英双语词条与运行时翻译（T / tf / tp）
└── ui/     # Compose 页面
modules/index.json   # 模块下载索引（同时打包进 APK 作为兜底）
```

## 隐私与安全

- **日志脱敏**：读取 keybox 走敏感模式（只记退出码 / 耗时 / 长度），入库前再兜底替换 `<PrivateKey>` 与长 base64（含按 64/76 列折行的证书块）。
- **强制 HTTPS**：所有网络请求拒绝 `http://`。
- **下载上限**：响应头与读取过程双重检查（默认 8MB）。
- **校验不降级**：替换后必须拿到 SHA-256 或字节数比对结果，否则回滚。
- **命令转义**：所有进入 `su -c` 的外部数据经 `shQuote` 处理。
- **XML 安全**：禁用 DOCTYPE 与外部实体，防 XXE。
- **禁止截屏（可选）**：设置里开启后加 `FLAG_SECURE`，截屏与录屏均为黑屏。
- **无埋点**：不含统计或崩溃上报 SDK；联网仅用于索引、版本号、吊销列表与用户触发的下载。

## 已知限制

- **GitHub API 限流**：未登录 60 次/小时。成功结果缓存 6 小时；失败 / 限流结果只短缓存 1 分钟，且本轮命中限流后不再请求 GitHub。模块更新检查并发上限 4、成功缓存 5 分钟。
- **dex2oat 需要 Root**：线程控制是否生效取决于 ROM，失败会逐条记录。
- **密钥检测依赖厂商认证**：模拟器或无 GMS 认证设备只能得到「未知根 / AOSP 软件根」。
- **吊销列表需联网**：本地从未缓存过时，首次检测会尝试拉取一次（最多 8 秒，国内可能需要 VPN）；之后始终使用本地缓存，超过 24 小时会在结果页提示「需要更新吊销列表」，可手动更新。
- **模块运行状态取自运行中的进程**：Tricky Store 以 `TrickyStore` 进程为准，Oh My Keymint 以 `keymint-daemon` 进程为准；被系统隐藏进程或权限受限时可能显示「未运行」。
- **在线索引与更新源不受本项目管理**，内容随时可能变化。
- **`QUERY_ALL_PACKAGES`**：dex2oat 需列出全部应用才能按范围编译，仅在本机使用、不上传。

## 免责声明

- 本项目仅供**技术学习与个人设备研究**使用，按「原样」提供，不附带任何明示或默示担保。
- 不托管、不生成、不存储、不分发任何 `keybox.xml`、证书或私钥。内置索引指向第三方站点，与本项目无关联，不对其内容真实性、合法性、可用性作任何保证。
- Keybox 类文件通常涉及第三方厂商密钥与使用条款。请确保仅在**拥有合法授权**的设备与用途范围内使用，不得用于绕过他人安全机制、规避服务条款或任何违法用途。
- Root 与修改 `/data/adb` 可能导致设备无法启动、数据丢失或失去保修。自动备份与回滚不能覆盖所有意外，请自行保留离线备份。
- 因使用或无法使用本软件造成的任何损失，作者及贡献者不承担责任。详见 [LICENSE](LICENSE) 第 7、8 条。
- 本项目与 Magisk、KernelSU、APatch、Tricky Store、Google 及文中提及的第三方站点均无官方关联。

## 鸣谢

- [mochi-compose](https://github.com/feice11/mochi-compose) —— iOS 风格 Compose 组件库
- [vvb2060/KeyAttestation](https://github.com/vvb2060/KeyAttestation) —— 密钥检测参考实现
- [google/android-key-attestation](https://github.com/google/android-key-attestation) —— Google 官方示例与认证根

## Star 趋势

如果这个项目对你有帮助，欢迎点个 ⭐ Star。

[![Star History Chart](https://api.star-history.com/svg?repos=p90rushb666/RootToolbox&type=Date)](https://star-history.com/#p90rushb666/RootToolbox&Date)

## 贡献与许可

欢迎提交 Issue 或 PR；提交前请确认不含密钥、证书、账号凭据或本机绝对路径。

[Apache License 2.0](LICENSE) · Copyright 2026 Zyn
