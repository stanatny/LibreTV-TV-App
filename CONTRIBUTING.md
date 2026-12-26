# 参与贡献 · Contributing

欢迎用中文或英文提交问题和拉取请求。Choose either Chinese or English for issues and pull requests.

[社区行为准则 · Code of Conduct](CODE_OF_CONDUCT.md)

## 中文

1. 先搜索[现有问题](https://github.com/stanatny/LibreTV-TV-App/issues)。报告故障时请写明应用和服务端版本、电视型号、Android 版本，以及从哪个页面开始、按了哪些键、焦点去了哪里。安全问题请按[安全政策](SECURITY.md)私下报告。
2. 从 `main` 创建分支，每次提交一个主题的改动。参考[构建指南](docs/BUILD.md)准备环境，运行下方检查。修复缺陷时，尽量加一个能复现原问题的测试。
3. 在拉取请求中说明用户能看到的变化、验证过的设备和未测试的场景。界面改动请用遥控器走一遍相关路径，检查焦点是否清晰、返回键能否回到预期页面。

请使用模拟数据或有权分享的样例。移除日志和截图中的服务器地址、密码、Cookie、播放链接和观看记录。请勿提交签名密钥、个人配置或 APK。

## English

1. Search [existing issues](https://github.com/stanatny/LibreTV-TV-App/issues) first. For a bug, include the app and server versions, TV model, Android version, starting screen, remote buttons pressed, and where focus moved. Report security issues privately using the [security policy](SECURITY.md).
2. Branch from `main` and keep each pull request focused on one change. Follow the [build guide](docs/BUILD.md) and run the checks below. For bug fixes, add a regression test where practical.
3. Describe what changes for users, which devices you tested, and what remains untested. For UI changes, try the affected flow with a remote. Check that focus stays visible and Back returns to the expected screen.

Use synthetic data or samples you have permission to share. Remove server addresses, passwords, cookies, playback URLs, and viewing history from logs and screenshots. Keep signing keys, personal settings, and APKs out of commits.

## 发布 · Releases

[仓库规则 · Repository rules](AGENTS.md) · [打包、双源发布与升级验收 · Packaging, mirror publishing and upgrade checks](docs/UPDATES.md)

## 本地检查 · Local checks

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

连接测试设备或启动 Android TV 模拟器后，可运行设备测试。To run device tests, connect a test device or start an Android TV emulator.

```sh
./gradlew :app:connectedDebugAndroidTest
```

## 界面文案 · Interface text

在 [values](app/src/main/res/values) 中填写英文，在 [values-zh](app/src/main/res/values-zh) 中添加相同键名的简体中文。保留格式参数编号，并在两种语言下检查遥控器焦点和文字是否完整显示。

Add English text in [values](app/src/main/res/values) and Simplified Chinese in [values-zh](app/src/main/res/values-zh). Keep argument numbers consistent and check both languages on a TV for clipped labels and visible focus.

```sh
python3 scripts/check_translations.py
```
