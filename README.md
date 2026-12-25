# LibreTV 客厅版

简体中文 · [English](README.en.md)

[![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-19584e)](app/build.gradle)
[![MIT](https://img.shields.io/badge/license-MIT-256c88)](LICENSE)

用电视遥控器搜索、选集、全屏观看，下次打开「最近观看」就能接着上次的位置播放。客厅版是连接自建 [LibreTV](https://github.com/LibreSpark/LibreTV) 的独立 Android TV 客户端，使用 Java、Android Views 和 Media3，无需手机投屏。

| 选集与续播 | 最近观看 | 播放控制 |
| :---: | :---: | :---: |
| [![第 3 集与上次进度](docs/screenshots/episodes.png)](docs/screenshots/episodes.png) | [![按剧集恢复播放](docs/screenshots/history.png)](docs/screenshots/history.png) | [![遥控器选中下一集](docs/screenshots/player.png)](docs/screenshots/player.png) |

截图来自 Android TV 模拟器。演示片名为虚构，播放画面使用本地生成的无声视频。

## 开始使用

1. 准备 Android 5.0（API 21）或更高版本的电视或盒子，以及电视能够访问的 LibreTV 服务。服务端需设置访问密码和默认点播源。已验证的接口版本为 [LibreTV v2.24.4](https://github.com/LibreSpark/LibreTV/releases/tag/v2.24.4)。
2. 按[构建与安装指南](docs/BUILD.md)生成 APK，通过 U 盘或 ADB 安装。应用界面目前为简体中文，无需 Google Play 服务。
3. 输入服务器根地址和访问密码，选择「连接并登录」。例如 `https://tv.example.org`，请换成自己的地址。支持指定端口，暂不支持子路径。省略协议时使用 HTTP，建议优先用 HTTPS。
4. 搜索片名，选择来源和集数。首页的「片源」可以调整参与搜索的来源。「连接设置」可以更换地址、重新登录或清除密码。

**在共享电视上使用时**，可取消默认勾选的「记住密码」。启用时，应用会加密保存密码，下一次冷启动自动连接上次登录成功的服务器。自动登录可取消，密码失效时会提示重新输入。[数据与安全说明](SECURITY.md)

## 遥控器

| 使用场景 | 按键 | 操作 |
| --- | --- | --- |
| 浏览与选集 | 方向键、确认 | 移动焦点、打开内容 |
| 播放画面 | 确认、左、右 | 暂停或继续，快退或快进 10 秒 |
| 播放画面 | 下 | 进入控制条，左右选择上一集、下一集或播放设置 |
| 控制条 | 上 | 把焦点移回视频 |
| 播放画面 | 上或菜单 | 选集、切换直连与服务器代理、从头播放 |
| 最近观看 | 确认、长按确认 | 续播、删除单条记录 |
| 任意页面 | 返回 | 回到上一级 |

## 播放与记录

- 每个服务器分别保留最近 20 个搜索词和 50 条观看记录。点击搜索词即可重搜，搜索和观看记录可分别清空。记录只保存在当前设备。
- 「播完自动下一集」默认开启。关掉后会停在本集末尾，仍能手动切集。最后一集播完会停止。
- 字幕开关控制独立字幕轨，无法移除已压进画面的字幕。原片源自动、流畅优先和画质优先三种策略只在现有轨道中选择，不进行转码。
- 电视先直连媒体地址，失败时尝试 LibreTV 的代理接口。播放效果取决于网络、片源和电视支持的编码。

当前版本专注点播。应用不内置账号、片源或媒体内容，使用时请连接你有权访问的服务。本项目由社区独立维护，与 LibreTV 官方无隶属关系。

## 开发与参与

使用 JDK 17、Android SDK 35 和仓库自带的 Gradle Wrapper。以下命令无需发布签名密钥。

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

[构建、测试与源码导览](docs/BUILD.md) · [贡献指南](CONTRIBUTING.md) · [提交问题](https://github.com/stanatny/LibreTV-TV-App/issues/new/choose) · [安全报告](SECURITY.md) · [更新记录](CHANGELOG.md)

原创客户端代码采用 [MIT 许可](LICENSE)。上游 LibreTV 独立部署。Gradle Wrapper 及[第三方组件](app/src/main/assets/THIRD_PARTY_NOTICES.txt)保留各自的许可和版权声明。
