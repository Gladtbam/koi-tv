# Koi

面向中低端 Android TV（Android 8.0+）的 Jellyfin/Emby 播放器，重点是在弱设备上逐帧准确地渲染 ASS 字幕。个人开源项目，GPL-3.0-or-later。

## 构建

本机 JDK 21 是 Homebrew 的 keg-only 版本，运行 Gradle 前要指定：

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
```

- 构建：`./gradlew assembleDebug`
- 测试与检查：`./gradlew testDebugUnitTest lintDebug`
- 代码格式：`./gradlew format` 修正，`./gradlew formatCheck` 检查（提交前的钩子和 CI 都跑它），规则在 `.editorconfig` 和 `.clang-format`

## 结构

- `build-logic/`：约定插件（`koi.android.application`、`koi.android.library`、`koi.android.compose`、`koi.android.uitest`、`koi.jvm.library`、`koi.hilt`）。SDK 版本等公共配置都在 `KoiBuild.kt`，模块的 `build.gradle.kts` 只写自己特有的部分。
- 依赖版本只在 `gradle/libs.versions.toml` 里声明。
- AGP 9 内置了 Kotlin 支持：不要应用 `org.jetbrains.kotlin.android` 插件，也不要使用 `kotlinOptions`。
- 页面里不直接写颜色值，用 `KoiTheme` 提供的 ColorScheme 和 `KoiTheme.colors`。
- 界面文字默认英文（`values/strings.xml`），简体中文（`values-zh/strings.xml`）和繁体中文（`values-b+zh+Hant/strings.xml`，台湾用语）是翻译，三份一起改，规则见 `CONTRIBUTING.md`。

## 提交

- 遵循 Conventional Commits，描述用中文，完整规则见 `CONTRIBUTING.md`。
- `scripts/check-commit-msg.sh` 是唯一的校验实现，本地钩子和 CI 共用。
- 不在 `main` 上直接开发，分支名为 `<类型>/<简短英文描述>`。
