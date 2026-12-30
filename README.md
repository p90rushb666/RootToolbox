# Root 工具箱（RootToolbox）

<p align="center">
  <img src="docs/icon-v3.png" width="200" alt="Root 工具箱图标" />
</p>

[![Stars](https://img.shields.io/github/stars/p90rushb666/RootToolbox?style=for-the-badge&logo=github&label=Stars&color=FFB300)](https://github.com/p90rushb666/RootToolbox/stargazers)
[![Release](https://img.shields.io/github/v/release/p90rushb666/RootToolbox?style=for-the-badge&logo=github&label=Release&color=2EA043)](https://github.com/p90rushb666/RootToolbox/releases)
[![License](https://img.shields.io/github/license/p90rushb666/RootToolbox?style=for-the-badge&label=License&color=3B82F6)](https://github.com/p90rushb666/RootToolbox/blob/main/LICENSE)
[![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/p90rushb666/RootToolbox#运行环境)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)

面向 Android Root 环境的 **keybox.xml 管理与检测工具**，支持 **Tricky Store** 与 **Oh My Keymint (OMK)**，并实验性支持用设备 RKP 自签发 Keybox。Kotlin + Jetpack Compose，界面基于 [mochi-compose](https://github.com/feice11/mochi-compose)。

> [!WARNING]
> 需要 Root 并会写入 `/data/adb`。使用前请阅读[免责声明](#免责声明)并自行备份；本项目不托管、不分发任何密钥材料，可选的 Keybox 自签发仅在你确认后于本机生成。

## 功能

| 功能 | 说明 |
| --- | --- |
| **首页 Hero 卡** | 运行环境 + 当前 keybox：有效期圆环、按整分钟刷新的到期时间与独立秒数小组件、签发→到期时间条与安全快照点；冷启动自动体检 |
| **一键体检** | 汇总 Root、SELinux、密钥模块、到期、认证、备份与提醒，可分享脱敏报告；首页胶囊红 / 黄 / 绿点提示 |
| **密钥库** | 双来源在线索引、搜索、收藏置顶、排序、对比与离线缓存；品牌色圆形徽章 + 滚动运动模糊（默认关闭） |
| **密钥详情** | 列表内预下载后进入：证书链、RKP 预配字段、能否过三绿；安装 / 分享 / 保存；替换后自动认证验证 |
| **密钥安全等级** | evoker 来源密钥在密钥库列表收藏按钮左侧和详情页按叶证书 Subject `O` 显示 `TEE` / `StrongBox`（无法确认时显示「未识别」）；筛选区换行提供 `TEE` / `StrongBox` 筛选按钮；列表呈现后后台渐进解析，不阻塞冷启动 |
| **安装与备份** | 两阶段提交（预览确认后才写入）；自动备份、校验与回滚；备份中心可恢复、删除、按数量清理 |
| **到期提醒** | 到期前 1 / 3 / 7 / 14 / 30 天与到期当天本地通知；更换或续期自动重新计时 |
| **密钥检测** | Google 官方 KeyAttestation，**不需要 Root、不读取 keybox**；含证书链解析与吊销检查 |
| **Keybox 自签发（实验性）** | 用设备 RKP 生成 keybox：`auto` / `v2` / `v1` / `v1-native`，每轮确认（提示确保网络可访问 Google）、逐协议错误、始终显示并实时刷新的脱敏日志与一键复制；可选自动覆盖（先备份、失败回滚），可导出或分享。仅部分机型支持，需 Root 与联网 |
| **设备环境** | 系统、安全（SELinux / Bootloader / GMS）、Root 与模块、应用版本；可复制脱敏摘要 |
| **诊断** | 日志按级别与来源筛选，导出 zip 诊断包或复制反馈模板；日志与崩溃报告已脱敏 |
| **模块&软件下载** | 7 大类 35 个软件与模块：搜索、详情、版本刷新、实时进度与 SHA-256 |
| **模块更新** | 读取 `updateJson` 对照 GitHub Release，下载可取消 |
| **dex2oat 编译** | 范围 / 模式 / 线程可选，任务可续传，完成后生成报告 |
| **外观与体验** | Mochi / Nothing / iOS 三种风格、明暗模式、液态玻璃（旧设备慎用）、连续圆角与模糊转场；省电流畅 / 减弱动效；中英双语；5 页首次引导 |
| **设置** | 四组设置 + 关键词搜索；替换目标自动跟随当前运行中的密钥模块；启动时自动检查更新（发现新版本立即弹窗，可在设置关闭） |

界面全部使用 [mochi-compose](https://github.com/feice11/mochi-compose) 0.7.0：融球标签栏、连续圆角、越界回弹、模糊转场与 iOS 风格加载指示器。

## 实现方式

- **写入流程**：XML 校验（私钥签名 + 证书验签）→ 备份 `.bak.<时间戳>` → 写临时文件 → `chmod` / `chown` / `mv` / `restorecon` → SHA-256 回读；任一步失败自动回滚，校验无结论按失败处理。TS 属主 `root:root`，OMK 为 `keystore:keystore`。
- **密钥检测**：`AndroidKeyStore` 生成 EC P-256 密钥（优先 StrongBox），逐级验签并比对已知信任根，解析 `KeyDescription` 校验质询与 `RootOfTrust`；证书只在本机解析、不上传。
- **Keybox 自签发（实验性）**：内嵌 Duck ToolBox v0.2.3-Stable 的设备 RKP 签发组件（预编译 `duckd`，MIT）；仅在用户确认后运行。生成结果默认只保存在内存，不写入设备；开启自动覆盖后复用既有的备份、写入与失败回滚流程。运行日志始终显示并实时更新，不折叠、不记录 keybox 或私钥，可一键复制。
- **dex2oat**：`cmd package compile` 逐个编译；线程数临时 `setprop` 后还原；任务写入 `job.json` 可中断续跑。
- **模块工具**：检查 `updateJson` 与 GitHub Release；下载只存应用私有目录，不写入 `/data/adb`、不提供刷写。

## 运行环境

| 项目 | 要求 |
| --- | --- |
| 设备 | Android 10（API 29）及以上 |
| 权限 | 已 Root（Magisk / KernelSU / APatch）并授予本应用 |
| 密钥模块 | 读写 keybox 需安装 Tricky Store 或 Oh My Keymint |

未 Root 时仍可使用环境检测、在线索引与密钥检测；写入类功能与 Keybox 自签发不可用。

## 构建

```bash
./gradlew :app:assembleRelease    # 产物：app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest  # 纯 JVM 单测（JUnit 4）
```

- 工具链：JDK 17+（21 已验证）· AGP 8.13.2 · Kotlin 2.3.21 · Gradle 8.14.3 · Compose 1.10.6 · mochi-compose 0.7.0 · compileSdk 36 · minSdk 29
- 约束：mochi 0.7.0 以 Compose 1.10.3 为编译基线，本项目在 1.10.6 运行；请勿单独升级到 Compose 1.12（要求 AGP 9.1 与 compileSdk 37）
- Windows 中文路径：`gradle.properties` 将 daemon 编码设为 GBK 并开启 `android.overridePathCheck=true`，否则单测会 `ClassNotFoundException`
- 当前 release 复用 debug 签名，方便直接安装测试；正式分发前请换成自己的签名，**切勿提交 keystore**

## 目录结构

```
app/src/main/java/dev/mochi/rootbox/
├── core/   # Root / Shell、keybox 解析与写入、dex2oat、密钥认证、体检与提醒
├── data/   # 网络请求、设置、索引数据源
├── i18n/   # 中英双语词条（T / tf / tp）
└── ui/     # Compose 页面
modules/index.json   # 模块下载索引（同时打包进 APK 作为兜底）
```

## 隐私与安全

- **日志脱敏**：读取 keybox 走敏感模式（只记退出码 / 耗时 / 长度），入库前替换 `<PrivateKey>` 与长 base64
- **强制 HTTPS**：所有请求拒绝 `http://`，重定向逐跳复检
- **下载上限**：响应头与读取过程双重检查（默认 8MB）
- **校验不降级**：替换后必须拿到 SHA-256 或字节数比对结果，否则回滚
- **命令转义**：进入 `su -c` 的外部数据均经 `shQuote` 处理
- **XML 安全**：禁用 DOCTYPE 与外部实体，防 XXE
- **禁止截屏（可选）**：开启后窗口加 `FLAG_SECURE`，截屏与录屏均为黑屏
- **无埋点**：不含统计或崩溃上报 SDK；联网仅用于索引、版本号、吊销列表、用户触发的下载与 Keybox 自签发

## 已知限制

- **GitHub API 限流**：未登录 60 次/小时；成功结果缓存 6 小时、失败短缓存 1 分钟，模块更新检查并发 4
- **dex2oat 需要 Root**：线程控制是否生效取决于 ROM，失败会逐条记录
- **密钥检测依赖厂商认证**：模拟器或无 GMS 认证设备只能得到「未知根 / AOSP 软件根」
- **吊销列表优先用本地**：全新安装先用 APK 内置快照，首次检测无需等待联网；之后使用本地缓存，超过 24 小时提示更新，仍可手动联网获取（国内可能需要 VPN）
- **Keybox 自签发依赖设备 RKP**：仅部分机型支持，需要 Root 与联网；模拟器通常无法生成真实结果，失败原因会逐协议显示
- **模块运行状态取自运行中的进程**：被系统隐藏进程或权限受限时可能显示「未运行」
- **在线索引与更新源不受本项目管理**，内容随时可能变化
- **`QUERY_ALL_PACKAGES`**：dex2oat 需列出全部应用才能按范围编译，仅在本机使用、不上传

## 免责声明

- 本项目仅供**技术学习与个人设备研究**使用，按「原样」提供，不附带任何明示或默示担保。
- 本项目不托管、不存储、不分发任何 `keybox.xml`、证书或私钥。可选的设备 RKP 自签发由你主动确认后在本机生成，其联网请求由 Duck ToolBox 组件按所选协议发出，不经过本项目服务器。内置索引指向第三方站点，与本项目无关联，不对其内容真实性、合法性、可用性作任何保证。
- Keybox 类文件通常涉及第三方厂商密钥与使用条款。请确保仅在**拥有合法授权**的设备与用途范围内使用，不得用于绕过他人安全机制、规避服务条款或任何违法用途。
- Root 与修改 `/data/adb` 可能导致设备无法启动、数据丢失或失去保修。自动备份与回滚不能覆盖所有意外，请自行保留离线备份。
- 因使用或无法使用本软件造成的任何损失，作者及贡献者不承担责任。详见 [LICENSE](LICENSE) 第 7、8 条。
- 本项目与 Magisk、KernelSU、APatch、Tricky Store、Duck ToolBox、Google 及文中提及的第三方站点均无官方关联。

## 鸣谢

- [mochi-compose](https://github.com/feice11/mochi-compose) —— iOS 风格 Compose 组件库
- [vvb2060/KeyAttestation](https://github.com/vvb2060/KeyAttestation) —— 密钥检测参考实现
- [eltavine/Duck-ToolBox](https://github.com/eltavine/Duck-ToolBox) —— 设备 RKP 签发组件（v0.2.3-Stable，MIT）
- [LazyBonesLZY/rkp-v1-oracle](https://github.com/LazyBonesLZY/rkp-v1-oracle) —— Duck ToolBox 的 v1 协议实现参考（MIT）
- [google/android-key-attestation](https://github.com/google/android-key-attestation) —— Google 官方示例与认证根

## Star 趋势

如果这个项目对你有帮助，欢迎点个 ⭐ Star。

[![Star History Chart](https://api.star-history.com/svg?repos=p90rushb666/RootToolbox&type=Date)](https://star-history.com/#p90rushb666/RootToolbox&Date)

## 贡献与许可

欢迎提交 Issue 或 PR；提交前请确认不含密钥、证书、账号凭据或本机绝对路径。

[Apache License 2.0](LICENSE) · Copyright 2026 Zyn
