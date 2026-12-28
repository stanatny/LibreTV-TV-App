# 更新记录 · Changelog

## 0.3.0-alpha.1

Android `versionCode 17` · 测试版 · Pre-release

- 手机和电视共用同一个 APK。手机竖屏搜索、浏览收藏和选集，点一集后先竖屏播放。轻点画面唤出控件，点「横屏全屏」进入横屏，点「竖屏」切回。按系统返回键直接回到竖屏选集页。
- 客厅模式保持横屏。遥控器返回键先收起可见的播放控件，控件隐藏时返回选集。
- 默认在启动时自动选择界面。可在「界面模式」里改选「客厅」或「手机」。应用会记住选择。收藏和进度保存在本机，不会在设备之间自动同步。

- One APK supports phones and TVs. Search, browse favorites and pick episodes in portrait on a phone. Playback starts in portrait. Tap the video to show controls, then choose Landscape for full screen or Portrait to switch back. Android Back returns directly to the portrait episode picker.
- TV mode keeps its landscape layout. Back hides visible controls or returns to the episode picker if controls are hidden.
- The app chooses an interface at launch and remembers manual overrides. Favorites and progress stay on the device and do not sync automatically across devices.

## 0.2.1

Android `versionCode 16` · 正式版 · Stable

- 从 0.2.0 或 0.2.1 Alpha 升级时，无需切换更新通道。直接覆盖安装可保留收藏和观看进度。
- 新收藏或最近打开的剧排在最前。在「我的收藏」中按右键或点「选集」可挑集，短按确认键续播，长按确认键可取消收藏。
- 播放时闲置约 5 秒，控制条自动收起。按返回键先收起可见的控制条，隐藏后再按返回键回到选集。

- Update in place from 0.2.0 or a 0.2.1 Alpha on either channel to keep favorites and playback progress.
- Favorites shows newly saved and recently opened titles first. Press Right or tap **Episodes** to pick an episode, press OK to resume, or hold OK to remove a favorite.
- During playback, controls hide after about five seconds of inactivity. Back hides visible controls. With controls hidden, Back returns to episodes.

## 0.2.1-alpha.2

Android `versionCode 15` · 测试版 · Pre-release

新收藏或刚打开的剧会排在「我的收藏」首位。只移动焦点或加载选集失败时，顺序保持不变。

Newly saved and recently opened titles move to the top of Favorites. Moving focus or failing to load episodes leaves the order unchanged.

「我的收藏」底部新增操作提示。长按确认键，选择「取消收藏」，即可在列表里直接移除这部剧。

The Favorites screen now shows how to remove a title from the list. Hold OK and choose “Remove from favorites”.

在「我的收藏」中按遥控器右键，或点剧名旁的「选集」，即可打开选集页。短按确认键仍按原进度续播。

Press Right in Favorites or tap **Episodes** next to a title to pick an episode. Pressing OK still resumes playback.

## 0.2.1-alpha.1

Android `versionCode 14` · 测试版 · Pre-release

- 播放时，即使焦点停在「下一集」等按钮上，控制条也会在闲置约 5 秒后收起。方向键操作和拖动进度条会重新计时。
- 返回键先收起可见的控制条，保留播放或暂停状态。控制条隐藏时，按返回回到选集。

Playback controls now hide after about 5 seconds of inactivity even when a button has focus. Remote navigation and scrubbing reset the timer. Back hides visible controls without changing playback or pause. With controls hidden, Back returns to episodes.

## 0.2.0

Android `versionCode 13` · 正式版 · Stable

- 默认使用电视直连，可添加片源或连接自建 LibreTV。横屏布局适配不同尺寸，支持遥控器和触控。
- 更新优先使用 GitHub，网络故障或限流时尝试 Gitee。修复部分 Android 9、10 设备读取 APK 签名失败的问题。
- 两个通道都可从 0.2.0 Alpha 升到本版。若旧版误报校验失败，请用 U 盘覆盖安装同签名的正式版，保留本机记录。[升级说明](docs/UPDATES.md#电视端)

TV direct is the default. Add sources or connect to your own LibreTV server. Landscape layouts support remote and touch controls across screen sizes. Updates try GitHub first and fall back to Gitee on network errors or rate limits. This release fixes APK signature detection on affected Android 9 and 10 devices.

Both channels accept upgrades from 0.2.0 Alpha. If the old updater incorrectly reports a verification failure, install the stable APK with the same signer over the existing app via USB to keep local data. [Upgrade guide](docs/UPDATES.md#on-the-tv)

## 0.2.0-alpha.6

Android `versionCode 12`

用于验证从 Alpha.5 在线升级。包含相同的签名读取修复，播放功能和数据格式没有变化。

Use this release to test in-app updates from Alpha.5. It includes the same APK certificate fix and keeps playback and storage unchanged.

## 0.2.0-alpha.5

Android `versionCode 11`

修复部分 Android 9、10 电视读取 APK 签名失败的问题。保留文件摘要、应用身份、版本和当前签名检查。更新失败时能区分文件、存储、系统解析和证书问题。受影响的旧版请先用同签名 APK 手动覆盖安装一次。

Fixes APK certificate collection on affected Android 9 and 10 devices. The updater still verifies the signed hash, package, version and current signers. Error codes distinguish file, storage, parser and certificate failures. Install over the existing app manually once if an older updater blocks the fix.

## 0.2.0-alpha.4

Android `versionCode 10`

这是从 Alpha.3 测试覆盖安装的目标版本。更新后可在「更新」窗口确认版本号。沿用原有播放功能、数据格式和更新通道。

This build tests in-place upgrades from Alpha.3. Open Updates to confirm the installed version. Playback, local storage and update channels are unchanged.

## 0.2.0-alpha.3

Android `versionCode 9`

- 默认优先使用 GitHub。在检查版本、读取更新清单或下载 APK 时遇到网络故障或限流，会尝试 Gitee。更新窗口显示当前来源，也可选择「本次尝试 Gitee」。
- 两个来源使用相同的签名和校验规则。安装前仍须确认，正式版通道不会自动接收 Alpha。

The updater tries GitHub first and can switch to Gitee on network errors or rate limits. The dialog shows the current source. Choose **Try Gitee once** to test the mirror without changing the default. Both sources require the same signed manifest, APK checks and installation confirmation.

## 0.2.0-alpha.2

Android `versionCode 8`

- 该测试版采用横屏布局，按当前窗口和字体调整首页、收藏、搜索结果和选集布局。小屏从「更多」进入设置。
- 支持触屏呼出播放控件、拖动进度和打开选集菜单，保留遥控器按键。

The landscape layout adapts to the window and font size. Compact screens group settings under More. Tap the picture to toggle controls, drag to seek or open Menu to switch episodes. Remote controls remain available.

## 0.2.0-alpha.1

Android `versionCode 7`

- 默认打开电视直连，支持多源并发搜索、选集和播放。可以按域名添加公开点播源，或切换到自建服务器。
- 直连和服务器的收藏及进度相互独立，可登录后选择复制旧记录。预设接口为可选的构建参数。

TV direct is now the default. Search multiple sources concurrently, add a public Apple CMS host, or switch to your own LibreTV server. Separate libraries allow an optional import of local records after sign-in. Builders can supply public source presets.

## 0.1.5

Android `versionCode 6`

- 登录页和首页新增[「更新」](docs/UPDATES.md)。默认启动时检查正式版，可以关闭自动检查或选择同时接收 Alpha 测试版。
- 下载前需要确认。安装前会检查独立签名的更新清单、安装包完整性、版本、包名和签名证书，再交给电视系统确认安装。

Open [Updates](docs/UPDATES.md#on-the-tv) from sign-in or Home. Stable checks at startup are on by default. You can turn them off or opt in to Alpha builds. Downloads require your approval. The app verifies the signed manifest, file integrity, version, package and signing certificate before asking you to confirm installation on the TV.

## 0.1.4

Android `versionCode 5`

- 登录页和首页新增「中文 / EN」入口，默认跟随系统，也可以指定简体中文或英文。登录、搜索、收藏、选集、播放设置和错误提示均已适配两种语言。
- 切换时保留当前连接与本机记录。片名、简介、字幕等片源内容保持原文。

Choose **System default**, **简体中文** or **English** from **中文 / EN** on the sign-in or home screen. The app remembers your choice, including after an upgrade or restart. You can switch languages without signing in again or losing local history. Source metadata and subtitles stay in their original language.

## 0.1.3

Android `versionCode 4`

- 首页新增「我的收藏」。已有收藏时，登录后默认选中这个入口。长按搜索结果即可收藏，每个服务器最多保存 200 部。收藏中的剧集移出最近 50 条观看记录后，仍可续播。
- 打开收藏可从上次位置继续，已看完一集时可直接播放下一集。长按收藏或最近观看的条目可以选集或重新搜索。返回列表时恢复焦点。
- 播放设置增加 0.5× 至 2× 七档倍速，重启后沿用上次选择。

Hold OK on a search result to save it to Favorites. With saved titles, Favorites gets focus after sign-in. Each server has room for 200 titles. Favorites keep their place even after leaving the 50 most recently watched titles. Open a favorite to resume or start the next episode. Hold OK in either list to choose an episode or search again. Returning to a list restores focus. The player remembers your choice of seven speeds from 0.5× to 2×.

## 0.1.2

- 默认记住密码，冷启动时自动连接上次登录成功的服务器。可取消连接或关闭记忆。
- 增加最近搜索、观看历史、断点续播和清除记录。
- 增加遥控切集、自动连播、字幕开关和三种画质策略。

Remember passwords by default and reconnect on cold start. Cancel sign-in or opt out at any time. Reuse searches, resume episodes and clear local history. The player now supports episode navigation, optional autoplay, subtitle tracks and three quality policies.

## 0.1.1

按服务器加密保存密码，记住上次成功连接的地址。首次安装不再预填地址。

Save encrypted passwords per server and remember the last successful address. New installations start with a blank address.

## 0.1.0

首版支持访问自建 LibreTV、密码登录、多源搜索、选集和原生全屏播放。

Initial implementation with password sign-in, multi-source search, episode selection and native full-screen playback on Android TV.
