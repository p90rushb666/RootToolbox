# 项目踩坑记录（RootToolbox）

> 格式：症状 → 根因 → 修法。同一症状先查这里，别重复踩。
> 记录项目私有经验，不写入专家包。

---

## 1. main 分支用 Gradle 9.9.3 编译必失败

**症状**
```
Failed to apply plugin 'com.android.internal.application'.
> Plugin 'com.android.internal.application' relies on
  'org.gradle.api.problems.internal.InternalProblems',
  a Gradle internal API that was removed in Gradle 9.6.0.
```

**根因**
main 分支的 AGP 是 8.13.2，只兼容 Gradle ≤ 9.5。
dev 分支升级到了 Gradle 9.9.3 + AGP 9.5.3，**切分支后沿用 dev 的构建命令就会炸**。

**修法**
main 分支固定用项目自带的稳定工具链：
```bash
export JAVA_HOME="E:/jdk21/jdk-21.0.2"
./.toolchain/gradle-8.14.3/bin/gradle :app:assembleRelease
```
不要用 `$HOME/.gradle/wrapper/dists/gradle-9.9.3-*/` 那个。

---

## 2. 蓝屏 / 断电后 AAPT 报 magic value 0x00000000

**症状**
```
ERROR: app/build/intermediates/merged_res/release/mergeReleaseResources/
  mipmap-mdpi_ic_launcher_background.png.flat:
  AAPT: error: failed to read file: magic value is 0x00000000 but AAPT expects 0x54504141.
```

**根因**
不是源资源坏了（源 PNG 完全正常），而是 **gradle 中间产物 `.flat` 文件被写坏**
（蓝屏时磁盘写入中断，文件只创建了没写内容）。

**修法**
```bash
./.toolchain/gradle-8.14.3/bin/gradle :app:assembleRelease --rerun-tasks
```
`--rerun-tasks` 强制重跑全部任务，覆盖损坏的中间产物。
只 `rm -rf intermediates/merged_res` 通常不够（增量缓存里还记着坏文件状态）。

**排查顺序**：先验证源文件完整性再怀疑构建
```bash
uv run --offline --with pillow python -c "
import os
for r,d,f in os.walk('app/src/main/res'):
    for n in f:
        if n.endswith('.png'):
            p=os.path.join(r,n)
            if open(p,'rb').read(8)!=b'\x89PNG\r\n\x1a\n': print('BAD',p)
"
```

---

## 3. 蓝屏后 uv 拉不到包（代理没恢复）

**症状**
```
uv run --with pillow ... → Failed to fetch https://pypi.org/simple/pillow/
  tunnel error: ... tcp connect error: 由于目标计算机积极拒绝连接 (os error 10061)
```

**根因**
蓝屏重启后网络代理（tunnel）没自动恢复，但 uv 的包已缓存在本地。

**修法**
加 `--offline` 走本地缓存：
```bash
uv run --offline --with pillow python script.py
```

---

## 4. 自适应图标的三层资源结构（别放错目录）

**要点**
- `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/` 下每层都要有**四张**：
  `ic_launcher.png`（legacy）、`ic_launcher_foreground.png`、
  `ic_launcher_background.png`、`ic_launcher_monochrome.png`
- `mipmap-anydpi-v26/ic_launcher.xml` 用 `@mipmap/xxx` 引用（**不是 `@drawable/`**）
- 同名 `.xml` 和 `.png` 放同一目录会**资源冲突报错**（如 `drawable/logo.xml` + `drawable/logo.png`）
- **自适应图标画布 108dp，安全区只有中心 72dp（66.7%）**：
  - **内容缩进安全区 → 唯一正确做法**。任何遮罩（圆/圆角方/水滴）都完整显示
  - 内容铺满 108dp → 遮罩后只露出原图中央 67%，**边缘内容（如图标底部文字）会被整段切掉**
- `monochrome` 是 Android 13+ 主题图标层，必须是**单色剪影**（系统按主题色着色）
- `mipmap-*/ic_launcher.png`（legacy）**没有遮罩裁切**，应铺满；
  只有自适应三层需要缩进安全区

### ⚠️ 图标类改动必须截真机桌面验证，不能只看自渲染图

**本项目实战翻车**：用户反馈「桌面实际显示效果和预期差距较大」，
KEYBOX XML 文字整段消失。原因是内容铺满 108dp 画布，
而可见区只有中心 72dp，文字在原图 y 83%~92% 全在裁切区外。

**我上一轮只看了自己画的预览图**（"完美"）就交付了 —— 预览图是
"108dp 画布 + 中心 72dp 遮罩"的自制模拟，**和真实启动器渲染不是一回事**
（我连遮罩中心都画错过）。

**正确验证流程**：
```bash
adb install xxx.apk
adb shell am start -n <pkg>/<activity>      # 先装先跑
adb shell input keyevent KEYCODE_HOME       # 回桌面
adb shell input swipe 540 2000 540 700 400  # 上滑出 Launcher3 应用抽屉
adb exec-out screencap -p > drawer.png     # 截图
```
再按 **实际截图尺寸**（1080×2400）换算坐标放大图标细看。
注意：预览截图显示时被缩放过，坐标要乘 `实际宽/显示宽`（本项目 1080/486 ≈ 2.222）。

**根因**：只看自制预览图 = 自己给自己打分；真机截图才是事实。


---

## 5. 抠图：粉色插画不要用饱和度阈值

**症状**：阈值抠图把角色自己的浅粉衣服一起抠掉了，或背后浅粉圆盘抠不干净。

**实测数据**（本项目这张 KEYBOX 插画）：
| 区域 | 饱和度 |
|---|---|
| 角色浅粉衣服 | 0.035 |
| 背后浅粉圆盘 | 0.11 ~ 0.19 |
| 头发 | 0.10 ~ 0.20 |

**区间完全重叠** → 颜色阈值根本无法区分，必须换方案。

**可行的替代方案（按优先级）**
1. **不抠图**：用圆角矩形遮罩切掉四角即可（用户要"四角粉色不要、背景白色"时首选）
2. **AI 抠图**：ImageGen 生成纯色底 → 再抠。注意：
   - `background: "transparent"` 参数可能被模型拒绝（hy-image-3.5 不支持），
     要改成「生成纯色底 → 自己抠」
   - AI 输出的"纯色底"**不是真纯色**（有渐变与压缩噪点），
     RGB 距离判据失效，**必须用色相判据**（HUE 75°~165° 且绿色为最大分量）
   - 输出会带「AI生成 XXX」水印，用底色覆盖去除
   - 会消耗积分（~5-10/张），**用前必须问用户**

---

## 6. 圆角边框定位：不要靠像素阈值猜，用圆拟合

**症状**：逐行扫描找"内区起点"结果全图（因为插画内部也有浅粉元素）。

**修法**：粉色边框若是超大圆角，逐行取"最左粉色像素位置"，这些点落在同一个圆上，
用最小二乘拟合圆心与半径：
```python
# 圆心 (cx,cy)，半径 r；遍历 cx/cy 网格，取 r 方差最小的解
r = math.hypot(x - cx, y - cy)
```
本项目原图实测：圆心 (198,196)，半径 197.6，残差 3.4px。

**更快的办法**：直接画 10% 网格图用眼睛看结构，比盲扫像素快得多。

---

## 7. 发布时踩的三个坑

**① `/tmp` 在 Git Bash 下路径映射异常**
`curl -o /tmp/x.json` 写的位置和 Python 读的位置可能不是同一个，
一度读到**别的项目的残留文件**，误判为「GitHub API 返回错仓库」。
**修法**：临时文件统一放项目内 `.workbuddy/tmp/`，全程用绝对路径。

**② 从 github.com 直接下载 release 资产会被截断**
```
curl -L https://github.com/OWNER/REPO/releases/download/TAG/file.apk
→ 只拿到 3045504 / 3901169 字节，SHA 不匹配（重试无效）
```
**修法**：走 API 下载
```bash
curl -sSL -H "Authorization: Bearer $TOKEN" -H "Accept: application/octet-stream" \
  -o out.apk "https://api.github.com/repos/OWNER/REPO/releases/assets/ASSET_ID"
```
下载后 `cmp` 与本地产物验证字节一致。

**③ 发布脚本的 EXPECTED_REMOTE_MAIN 必须填真实远端 hash**
脚本会先校验远端 main 是否与预期一致再推，防止误覆盖。
发版前先 `git ls-remote origin refs/heads/main` 取真实值
（本地 `origin/main` 引用可能是旧的）。

**④ 蓝屏后 Python urllib 可能瞬时 SSL 失败**
`URLError: [SSL: UNEXPECTED_EOF_WHILE_READING]`，
但同刻 curl 正常 —— 网络栈未恢复，重跑即好，不是代码问题。

---

## 8. instrumented 测试前必须装 debug APK（release 包会崩测试）

**症状**：`am instrument` 报 `Process crashed`，logcat：
```
ClassNotFoundException: kotlin.jvm.internal.Intrinsics
```
**根因**：设备上装的是 release 包（R8 混淆，kotlin stdlib 类名被改写），
androidTest APK 是按 debug 变体编的，找不到了。

**修法**：跑测试前 `adb install -r app/build/outputs/apk/debug/app-debug.apk`；
测完再换 release 包做启动冒烟。

## 9. 读别人 review 先核实「它引用的注释」是否本身写错了

2026-12-15：外部 review 有一条「高危：OMK keybox.xml 是符号链接，mv 会顶掉链接」，
依据是 `TrickyStoreScanner.kt` 里一句含糊注释「该路径是符号链接」。
查上游 OhMyKeymint 的 `template/customize.sh`：`ln -s /data/misc/keystore/omk "$CONFIG_DIR/omkdata"`
—— **符号链接的是目录 omkdata**，keybox.xml 是普通文件，`mv` 走中间目录链接没问题。

**判据**：review 结论若建立在「注释/文档」上，先去看真实来源（上游源码/实测），
再决定改不改；改注释本身就是防再被误读。

---

## 10. Windows 中文工程路径下 Gradle 8.14 JVM 单测 `ClassNotFoundException`

**症状**：测试类已编译到 `app/build/tmp/kotlin-classes/debugUnitTest/`，但 `:app:testDebugUnitTest` 报 4 个
`initializationError: java.lang.ClassNotFoundException: dev.mochi.rootbox.core.XxxTest`。

**根因**：Gradle 8.14 对 Java 9+ 测试 worker 一律用 `@argfile`（`~/.gradle/.tmp/gradle-worker-classpath*.txt`）传 `-cp`。
该文件按 **Gradle daemon 的 `file.encoding`** 写出（UTF-8），而 JDK launcher 解析 `@argfile` 用的是系统原生编码
（中文 Windows `chcp`=936/GBK）→ 中文 classpath 读出乱码。`jvmArgs("-Dsun.jnu.encoding=UTF-8")` 无效（launcher 层不受它控制）。

**修法**：`gradle.properties` 的 `org.gradle.jvmargs` 里把 `-Dfile.encoding=UTF-8` 改成 `-Dfile.encoding=GBK`
（让写 argfile 的编码与 launcher 读的编码一致）。Linux UTF-8 环境写出的 ASCII 路径不受影响。
不要在 `Test` 任务的 jvmArgs 里设 `sun.jnu.encoding`。

## 11. 真机/模拟器冒烟前先确认 adb 设备在线
本轮 emulator-5554 已在运行，安装 release 后 `pidof` 有值、logcat `FATAL EXCEPTION` 计数 0，主界面/模块下载页截图正常。

---

## 12. 本机访问 GitHub 直连不稳 → 用本机代理 <LOCAL_PROXY>

直连 `github.com:443`（20.205.243.166）与 `api.github.com` 会间歇性超时/连接重置；`curl` 不带代理偶尔通、
`git ls-remote` 随机挂 5 分钟、或吐出误导性的 `Authentication failed`（token 本身有效）。
**修法**：命令前加代理环境变量即可稳定（1~2 秒完成）：

```bash
export HTTPS_PROXY=http://<LOCAL_PROXY>
export HTTP_PROXY=http://<LOCAL_PROXY>
export NO_PROXY=localhost,127.0.0.1
```

验证发布/下载资产/`git fetch` 都走同一代理。
