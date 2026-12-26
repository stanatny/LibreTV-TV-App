# 构建、安装与测试 · Build, install and test

[中文首页](../README.md) · [English overview](../README.en.md)

## 环境 · Requirements

- JDK 17
- Android SDK Platform 35 + Build Tools 35.0.0
- Android SDK Platform Tools（安装和设备测试 · installation and device tests）

设置 `ANDROID_HOME` 指向 Android SDK，或在仓库根目录的 `local.properties` 中设置 `sdk.dir`。首次构建需要联网下载 Gradle 和依赖。仓库自带 Gradle 8.9 Wrapper，无需系统 Gradle。Windows 上用 `gradlew.bat` 替换 `./gradlew`。

Set `ANDROID_HOME` to the Android SDK, or set `sdk.dir` in a local `local.properties` file. The first build downloads Gradle and dependencies. The bundled Gradle 8.9 Wrapper handles the build. On Windows, replace `./gradlew` with `gradlew.bat`.

## 调试版 · Debug build

```sh
git clone https://github.com/stanatny/LibreTV-TV-App.git
cd LibreTV-TV-App
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

将 `app/build/outputs/apk/debug/app-debug.apk` 复制到 U 盘，通过电视文件管理器安装。若已连接一台调试设备，也可用以下命令。调试版的包名带 `.debug`，可以与正式版并存，数据分开保存。

Copy `app/build/outputs/apk/debug/app-debug.apk` to USB and open it with the TV file manager. With a single authorized ADB device, you can also install from the command line. The debug package uses the `.debug` suffix and keeps its data separate from the release app.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Apple Silicon 上若 Gradle 下载的 AAPT2 无法执行，可改用 SDK 内的工具。On Apple Silicon, if the AAPT2 binary downloaded by Gradle cannot run, use the SDK copy.

```sh
./gradlew "-Pandroid.aapt2FromMavenOverride=$ANDROID_HOME/build-tools/35.0.0/aapt2" :app:assembleDebug
```

## 测试 · Tests

单元测试用本机模拟服务验证登录、Cookie 边界、搜索与详情。启动 Android TV 模拟器或连接测试设备后，可运行以下命令检查密钥存储、搜索和观看历史、按服务器隔离的收藏，以及倍速等播放偏好。测试不需要真实账号。

Unit tests use a loopback server for sign-in, cookie isolation, search and details. Start an Android TV emulator or connect a test device to check Keystore, search and watch histories, per-server favorites, playback speed and other preferences. The tests require no real account.

```sh
./gradlew :app:connectedDebugAndroidTest
```

**本地演示 · Local demo**

在安装了 Python 3 和带 libx264 的 FFmpeg 的主机上，从仓库根目录运行以下命令。测试服务仅在主机回环地址监听，Android 模拟器通过 `10.0.2.2` 访问。不要将示例地址用于实体电视。

Run the following from the repository root with Python 3 and FFmpeg with libx264. The fixture listens on host loopback. The Android emulator reaches it via `10.0.2.2`. This address is specific to the emulator.

```sh
mkdir -p .local/media
ffmpeg -f lavfi -i color=c=0x204b55:s=640x360:r=24 -t 60 -an -c:v libx264 -g 48 -pix_fmt yuv420p \
  -f hls -hls_time 2 -hls_playlist_type vod -hls_segment_filename '.local/media/segment_%03d.ts' .local/media/test.m3u8
python3 scripts/fixture_server.py --media .local/media
```

模拟器内输入 `http://10.0.2.2:18999` 和测试密码 `fixture-pass`，搜索任意片名，即可用本地生成的无声视频检查直连、代理回退和无扩展名 HLS。按 Ctrl+C 停止测试服务。

In the emulator, enter `http://10.0.2.2:18999` and the dummy password `fixture-pass`. Search for any title to try direct playback, proxy fallback and extensionless HLS with the generated silent video. Stop the server with Ctrl+C.

**手动检查收藏与续播 · Check favorites and resume**

| 操作与预期结果 | Steps and expected behavior |
| --- | --- |
| 在搜索结果上长按确认键收藏。打开第一集，将倍速改成 1.25×，播放约 15 秒后返回。 | Hold OK on a search result to save it. Open episode one, set the speed to 1.25× and play for about 15 seconds before going back. |
| 重新打开应用，从「我的收藏」选择这部剧。检查是否从上次进度继续播放，倍速是否仍为 1.25×。 | Restart the app and select the title in Favorites. Check that the episode resumes near the saved position at 1.25×. |
| 在「最近观看」里清空测试服务器的观看记录。检查收藏仍在，打开时应进入选集页。 | Clear watch history for the test server in Recently watched. Check that the title remains in Favorites and opens the episode picker. |

## 检查语言切换 · Check language switching

在登录页和首页各用遥控器打开「中文 / EN」。切换简体中文和英文，检查界面文字、错误提示、选集与播放控制。切换后应用应保留当前连接，重启后仍应使用选定的语言。最后选择「跟随系统」。

On both the sign-in and home screens, open **中文 / EN** with the D-pad. Check the labels, error messages, episode picker and playback controls in both languages. Confirm that switching keeps the session and restarting keeps the language. Finish by selecting **System default**.

## 公开片源预设 · Public source presets

普通构建从空的直连列表开始。需要开箱可用的版本时，向构建命令传入已审核的本地文件。每项只包含显示名称和 HTTPS 标准接口。文件内容会被打进 APK，持有安装包的人可以读取。请勿使用私人地址、密码、密钥或整份服务器配置。更新时沿用同一份预设文件。已有的本机自定义列表优先，用户可以在「片源 → 添加或管理」恢复缺少的预设。

A standard build starts with an empty direct catalog. To ship a preconfigured build, supply a reviewed local file with public names and HTTPS endpoints only. Every value in this file is readable by anyone with the APK. Never include personal addresses, credentials, keys or a server configuration dump. Use the same catalog when preparing updates. Saved choices take precedence. Missing presets can be restored under **Sources → Add or manage**.

```json
[{"name":"Example","url":"https://video.example.org/api.php/provide/vod"}]
```

```sh
./scripts/check.sh -PtvPublicSources=.local/public-sources.json :app:assembleRelease :app:lintRelease
```

验收时使用独立的测试片源和合成媒体。停用测试 LibreTV 服务器，验证电视冷启动、搜索、选集、播放和重启续播。检查源端未收到登录 Cookie、密码或授权头，再验证切换到自建服务器后可独立登录并使用自己的资料库。

Use a test source with synthetic media. Stop the test LibreTV server and check cold start, search, details, playback and resume across a restart. Confirm no login cookies, passwords or authorization headers reach the source. Check server sign-in and its separate library after switching modes.

## 自动检查 · Automation

运行 `./scripts/check.sh` 可执行单元测试、Android lint、调试包和设备测试包的构建。设备测试需另行运行。仓库提供[可选的 GitHub Actions 工作流](ci/android.yml)，默认不运行。要在维护的仓库中启用它，请将模板复制到 `.github/workflows/android.yml`，再用有工作流写入权限的账号提交。

Run `./scripts/check.sh` for JVM tests, Android lint and both debug APK builds. Run device tests separately. The [optional GitHub Actions template](ci/android.yml) is inactive in this location. To enable it in a repository you maintain, copy it to `.github/workflows/android.yml` and commit it with workflow write access.

## 正式版 · Release build

`./gradlew :app:assembleRelease` 默认生成未签名的 APK。发布自有版本时可使用 Android Studio 的签名向导，或在已忽略的 `.local/signing.properties` 中设置 `storeFile`（相对项目根目录或绝对路径）、`storePassword`、`keyAlias` 和 `keyPassword`。请妥善保留密钥和密码。同一包名的覆盖安装需要相同签名。

By default, `./gradlew :app:assembleRelease` produces an unsigned APK. Sign your own build in Android Studio or provide `storeFile` (absolute or relative to the project root), `storePassword`, `keyAlias` and `keyPassword` in the ignored `.local/signing.properties`. Keep the key and passwords private. Updating an installed package requires the same signing identity.

## 源码导览 · Source map

| 位置 · Location | 职责 · Purpose |
| --- | --- |
| [MainActivity](../app/src/main/java/org/stanatny/libretvtv/MainActivity.java) | 界面、遥控器和播放生命周期 · Screens, remote input and player lifecycle |
| [AppLanguage](../app/src/main/java/org/stanatny/libretvtv/AppLanguage.java) | 语言选择，英文与中文资源分别位于 [values](../app/src/main/res/values) 和 [values-zh](../app/src/main/res/values-zh) · Language selection and localized resources |
| [ViewingSession](../app/src/main/java/org/stanatny/libretvtv/ViewingSession.java) / [DirectVod](../app/src/main/java/org/stanatny/libretvtv/DirectVod.java) | 选择连接方式、匿名并发搜索与选集 · Routing, anonymous search and episode lists |
| [DirectSources](../app/src/main/java/org/stanatny/libretvtv/DirectSources.java) / [DirectLibrary](../app/src/main/java/org/stanatny/libretvtv/DirectLibrary.java) | 片源管理与本机导入 · Direct sources and library import |
| [ApiClient](../app/src/main/java/org/stanatny/libretvtv/ApiClient.java) | 服务端请求与内存会话 · Server requests and in-memory sessions |
| [ScopedHttpDataSource](../app/src/main/java/org/stanatny/libretvtv/ScopedHttpDataSource.java) | 媒体请求与重定向 · Media requests and redirects |
| [CredentialStore](../app/src/main/java/org/stanatny/libretvtv/CredentialStore.java) | 加密密码存储 · Encrypted credential storage |
| [FavoriteStore](../app/src/main/java/org/stanatny/libretvtv/FavoriteStore.java) | 按服务器保存和去重的收藏 · Per-server favorites and duplicate checks |
| [LibraryEntry](../app/src/main/java/org/stanatny/libretvtv/LibraryEntry.java) | 将收藏与观看进度关联 · Match favorites to watch progress |
| [SearchHistory](../app/src/main/java/org/stanatny/libretvtv/SearchHistory.java) / [WatchHistory](../app/src/main/java/org/stanatny/libretvtv/WatchHistory.java) | 按服务器隔离的本机历史 · Per-server local history |
| [PlaybackPreferences](../app/src/main/java/org/stanatny/libretvtv/PlaybackPreferences.java) | 倍速、联播、字幕与画质 · Speed, autoplay, subtitles and quality |
| [test](../app/src/test) / [androidTest](../app/src/androidTest) | 本机单元测试与设备测试 · JVM and instrumented tests |
