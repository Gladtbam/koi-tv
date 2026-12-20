# 参与开发

## 环境

- JDK 21（运行 Gradle 用；代码编译目标为 Java 17）
- Android SDK：platform `android-37.0`、build-tools `37.0.0`
- NDK `28.2.13676358`（r28c）和 CMake `3.31.6`：没装的话 Gradle 第一次构建时会自动从 SDK 下载
- 在 `local.properties` 里写上 `sdk.dir=<SDK 路径>`，或设置环境变量 `ANDROID_HOME`
- 编译 FFmpeg 要用 bash、make、curl 和 tar，所以目前只支持在 macOS 和 Linux 上构建

`player:ffmpeg` 第一次构建时会从 ffmpeg.org 下载 FFmpeg 源码，核对 SHA-256 后编译成静态库，约一分钟。
结果放进 Gradle 构建缓存，以后只有 [build-ffmpeg.sh](player/ffmpeg/build-ffmpeg.sh)、NDK 版本或 minSdk 变了才重新编译。
FFmpeg 的版本和开启的解码器都写在这个脚本里。

常用命令：

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest lintDebug
```

正式版开启了代码混淆和资源压缩，相关问题只在正式版构建时出现。CI 也会构建正式版，提交前可以先在本地跑一遍：

```bash
./gradlew assembleRelease
```

## 正式版签名

正式版的签名信息从本机读取，不进仓库。每一项先找环境变量，再找 `local.properties`：

| `local.properties` | 环境变量 | 说明 |
| --- | --- | --- |
| `koi.signing.storeFile` | `KOI_SIGNING_STORE_FILE` | 密钥库路径，可以用 `~/` 开头 |
| `koi.signing.storePassword` | `KOI_SIGNING_STORE_PASSWORD` | 密钥库密码 |
| `koi.signing.keyAlias` | `KOI_SIGNING_KEY_ALIAS` | 可选，默认 `koi` |
| `koi.signing.keyPassword` | `KOI_SIGNING_KEY_PASSWORD` | 可选，默认和密钥库密码相同（PKCS12 密钥库就是这样） |

- 一项都没配时，正式版照常构建，但不签名，输出 `app-<ABI>-release-unsigned.apk`。CI 就是这种情况。
- 配了密钥库路径和密码时，输出签好名的 `app-<ABI>-release.apk`。
- 只配了一部分，或者密钥库文件不存在时，构建直接报错，免得打出没签名的包还以为签过了。

`local.properties` 和 `*.jks` 都已被 `.gitignore` 排除，但密码是明文存在 `local.properties` 里的；不想这样的话就只用环境变量。

检查签名用的证书：

```bash
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

## 版本号和安装包

版本号只在 `app/build.gradle.kts` 的 `versionName` 里改，格式是 `主.次.修订`，比如 `0.8.0`。`versionCode` 由它算出：`(主 × 10000 + 次 × 100 + 修订) × 10`，个位按 ABI 区分。

每次构建按 ABI 输出三个安装包：

| 安装包 | 原生库 | `versionCode` 个位 | 适用设备 |
| --- | --- | --- | --- |
| `armeabi-v7a` | 32 位 | 1 | 32 位系统的电视和盒子（多数中低端盒子） |
| `arm64-v8a` | 64 位 | 2 | 64 位系统的电视和盒子 |
| `universal` | 32 位 + 64 位 | 0 | 不确定系统位数时使用 |

同一版本里 64 位包的 `versionCode` 最大，装了 32 位包或通用包的设备可以直接覆盖安装 64 位包，反过来则不行。不打包 x86 的原生库。

设置页“关于”和播放诊断报告里的版本依次显示版本名、安装包类型（通用包另注明实际以 32 位还是 64 位运行）、调试版标记和提交号，比如 `0.8.0·64 位·dd3fc36`。提交号只有 CI 构建才有：构建时由环境变量 `KOI_BUILD_COMMIT` 传入完整的提交号，写进清单。

## 下载 CI 构建和发版

每次推送到 `main`，CI 完成检查后为正式版签名，把三个安装包分别作为构建产物发布，保留 30 天：在 GitHub 的 Actions 页面打开该次运行，下载 `koi-<versionName>-<提交>-<ABI>`（需要登录 GitHub）。它们和正式发布的版本使用同一签名，可以直接覆盖安装。未签名的安装包只在签名任务之间传递，签名完成后即删除；PR 的构建不签名，也不发布安装包。

正式发版由 `.github/workflows/release.yml` 完成，推送 `v*` 标签时触发：

1. 在 `app/build.gradle.kts` 里改好 `versionName`，提交到 `main`。
2. 打标签并推送，标签必须是 `v` 加上 `versionName`，比如 `versionName = "0.8.0"` 对应 `v0.8.0`，不一致时工作流直接失败。

   ```bash
   git tag -s v0.8.0 -m "Koi v0.8.0"
   ```

   ```bash
   git push origin v0.8.0
   ```

3. 工作流构建正式版、签名、校验签名证书指纹，然后创建 Release 草稿，附上 `koi-0.8.0-armeabi-v7a.apk`、`koi-0.8.0-arm64-v8a.apk`、`koi-0.8.0-universal.apk`、它们的 `SHA256SUMS` 和 FFmpeg 源代码。检查无误后在 GitHub 上手动发布。

两条线都是先由 Gradle 构建未签名的 APK，再在单独的任务里用 apksigner 签名（`.github/actions/sign-apk`），签名密钥不经过 Gradle。密钥存在仓库的 `release` 环境里，这个环境只允许 `main` 分支和 `v*` 标签使用：

| Secret | 内容 |
| --- | --- |
| `KOI_SIGNING_KEYSTORE_BASE64` | 密钥库文件的 base64 |
| `KOI_SIGNING_STORE_PASSWORD` | 密钥库密码 |

## 调试字幕渲染

调试版每 10 秒在日志里写一次 ASS 字幕层的统计：上屏和漏掉的帧数、libass 每帧的耗时、提交时离视频帧上屏还剩多少时间，以及当前的降级档位和预渲染队列。降级档位变化时也会写一条。

```bash
adb logcat -s KoiAssOverlay KoiAssPrerender
```

在快的设备上可以模拟慢设备，检查降级：往调试版的私有目录写一个毫秒数，字幕每帧额外花这么久（按排版的像素数折算），删掉文件就恢复。每秒读一次，播放中改动直接生效。

```bash
adb shell "run-as io.github.gladtbam.koi.debug sh -c 'mkdir -p files/debug && echo 100 > files/debug/subtitle-extra-ms'"
```

```bash
adb shell run-as io.github.gladtbam.koi.debug rm files/debug/subtitle-extra-ms
```

## 调试音视频解码

调试版会在日志里写出每条音轨、视频轨能不能播，选上的轨道，用的解码器，送进 AudioTrack 的格式和丢掉的视频帧。
解码器名字以 `ffmpeg` 开头说明是 FFmpeg 软解（比如 `ffmpegLavc63.24.100-h264`），`c2.`、`OMX.` 开头是设备自带的解码器；
输出格式是 `passthrough …` 说明是直通，这时不经过解码器。音频除了直通都应该是 FFmpeg，
出现设备解码器说明这个格式 Koi 的 FFmpeg 没有编进去。

视频走 FFmpeg 软解时，每 10 秒还会写一条 `video gl`：上屏的帧数、晚于上屏时间才提交的帧数（`late`）、
来不及显示被丢掉的帧数、每帧上传和绘制的耗时，以及提交时离上屏最少还剩多少时间（`min margin`，负数说明晚了）。
正常播放时 `late` 应该是 0，跳转和刚开始播放的那一下例外。

```bash
adb logcat -s KoiDecoders
```

## 界面文字

- 界面上的文字都写在各模块的 `res/values/strings.xml`（英文，默认语言）和 `res/values-zh/strings.xml`（简体中文），不在代码里直接写。加、改、删一条文字时两个文件一起改，名字和占位符（`%1$s` 等）保持一致；只有一边有的，Lint 会报 `MissingTranslation` 或 `ExtraTranslation` 错误。
- 带数量的英文用 `<plurals>`，中文只写 `other` 一项。
- 英文里的引号用直引号 `\"`：界面字体是 Noto Sans CJK，弯引号会显示成全角。
- 字体上传页（`core/data/.../FontUploadPage.kt`）在手机或电脑的浏览器里打开，语言跟着浏览器走，文字写在那个文件里，两种语言一起改。

## 分支

- `main` 保持随时可构建，不直接在上面开发。
- 新分支按 `<类型>/<简短英文描述>` 命名，例如 `feat/libass-overlay`、`fix/focus-loss`，类型与下面的提交类型一致。

## 提交信息

遵循 [Conventional Commits 1.0.0](https://www.conventionalcommits.org/zh-hans/v1.0.0/)，**描述使用中文**。

```
<类型>(<范围>): <中文描述>

<正文，可选，中文>

<脚注，可选>
```

### 规则

| 项 | 要求 |
|---|---|
| 类型 | 小写，只能是下表中的一种 |
| 范围 | 可选，小写，用模块或领域名，见下文 |
| 描述 | 必须包含中文；说明做了什么，不加句号 |
| 标题长度 | 不超过 72 个字符 |
| 破坏性变更 | 类型后加 `!`，或在脚注写 `BREAKING CHANGE: <中文说明>` |
| 正文 | 可选，与标题空一行，说明为什么这样改 |

### 类型

| 类型 | 用途 |
|---|---|
| `feat` | 新功能 |
| `fix` | 修复缺陷 |
| `perf` | 性能优化 |
| `refactor` | 重构（不改变行为） |
| `style` | 代码格式（不改变逻辑） |
| `test` | 测试 |
| `docs` | 文档 |
| `build` | 构建系统、依赖 |
| `ci` | 持续集成配置 |
| `chore` | 其他杂项 |
| `revert` | 回滚先前的提交 |

### 常用范围

`app`、`model`、`data`、`designsystem`、`icons`、`ui`、`detail`、`home`、`library`、`login`、`player`、`search`、`settings`、`subtitle`、`ffmpeg`、`jellyfin`、`emby`、`build-logic`、`deps`。多级可以用斜杠，例如 `server/jellyfin`。

### 示例

```
feat(player): 按设备档位设置缓冲上限
fix(jellyfin): 修复令牌过期后不会重新登录
perf(subtitle): 预渲染队列改为按帧时间戳驱动
build(deps): 升级 Media3 到 1.11.1
docs: 补充构建环境说明
feat(jellyfin)!: 移除旧版登录方式
```

### 自动检查

- **本地**：克隆后执行一次下面的命令，`commit-msg` 钩子会在每次提交时检查。

  ```bash
  git config core.hooksPath .githooks
  ```

- **CI**：Pull Request 中的每个提交都会用同一个脚本（`scripts/check-commit-msg.sh`）检查。

Git 自动生成的 `Merge …`、`Revert "…"` 以及 `fixup!`/`squash!` 临时提交不做检查。
