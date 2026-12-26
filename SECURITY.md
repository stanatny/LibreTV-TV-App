# 安全与隐私 · Security and privacy

## 私下报告 · Private reports

请通过 [GitHub 私密漏洞报告](https://github.com/stanatny/LibreTV-TV-App/security/advisories/new)报告安全问题。写明应用和 Android 版本、复现步骤及可能影响。请使用虚构的地址和测试账号，避免在公开 Issue、截图或日志中留下密码、Cookie、播放链接或内网信息。

Use [GitHub private vulnerability reporting](https://github.com/stanatny/LibreTV-TV-App/security/advisories/new) for security issues. Include app and Android versions, steps to reproduce and the impact. Use synthetic data. Keep credentials, cookies, media URLs and private network details out of public issues, screenshots and logs.

## 数据流 · Data flow

- **电视直连**　首页展示已启用的片源。搜索时会把片名直接发给这些片源，选集时向选中的来源查询影片编号。各提供方可看到请求和 IP。直连不使用 LibreTV 密码或会话。请检查片源列表再搜索，不要在片源地址或名称中输入密钥。直连资料库不要求登录，复制进去的记录对电视使用者可见。
- **服务器模式**　电视将密码和搜索请求发给配置的服务器。HTTP 连接没有传输加密，建议使用 HTTPS。应用只向协议、主机和端口均匹配的服务发送登录 Cookie。直连播放会让媒体提供方看到电视的网络请求。
- **设备**　记住密码默认开启。应用使用 Android Keystore 保护密钥，登录会话仅保留在内存中。服务器地址、搜索词、收藏、观看进度和偏好保存在应用私有存储中。能操作电视的人也能使用自动登录、查看收藏和历史。
- **删除**　「连接设置 → 修改地址 / 重新登录 → 清除记住的密码」会删除保存的密码。搜索、观看记录和收藏可在各自页面清空。清空观看记录会清除收藏的续播进度，保留收藏列表。清空收藏会保留最近观看的记录和进度。清除应用数据会删除本机全部配置。

- **TV direct**　Home shows active sources. Each receives the search term and can see your IP. Only the selected source receives the detail request for a title. Direct requests do not use LibreTV credentials or session cookies. Review sources before searching. Keep keys out of names and URLs. Anyone using this TV can see records copied into the direct library without signing in.
- **Server mode**　The TV sends the password and search requests to the configured server. Use HTTPS because HTTP sends data without transport encryption. Session cookies stay in memory and are sent only to the matching scheme, host and port. Direct playback exposes the TV's network requests to the media provider.
- **Device**　Password saving defaults to on. Android Keystore protects key material. Server addresses, queries, favorites, progress and preferences live in private app storage. Anyone using the TV can access automatic sign-in, favorites and local history.
- **Removal**　From Connection settings, return to sign-in and choose **清除记住的密码** to remove saved credentials. Clear searches, watch history and favorites on their respective screens. Clearing watch history erases resume positions for favorites while keeping the saved titles. Clearing favorites keeps Recently watched and its progress. Clear app data in Android settings to reset all local state.

## 应用内更新 · In-app updates

发行版默认在启动时向 GitHub 请求公开版本列表，发现新版本后获取清单和签名。从 0.2.0-alpha.3 起，遇到网络故障、限流或用户选择「本次尝试 Gitee」时，应用会访问 Gitee。实际访问的平台和文件分发服务可看到请求路径和来源 IP。更新请求不包含 LibreTV 地址、密码、登录凭据、搜索词或观看记录。在「更新」里可以关闭启动检查，仍可手动查询。

两处使用相同的签名文件和内置验证公钥。如果已经选定版本，切换来源只重试该版本。清单验签或 APK 校验失败会停止更新。

选择「下载并安装」后才会下载 APK。应用会校验清单签名、文件大小和 SHA-256、包名、版本及与本机应用一致的签名证书。用户在电视系统中确认安装。请通过私密渠道报告[更新流程](docs/UPDATES.md)中的异常。

By default, release builds request the public release list from GitHub at startup, then fetch the manifest and signature for an available update. From 0.2.0-alpha.3, a network failure, rate limit or **Try Gitee once** can send requests to Gitee. The providers and file hosts used can see the requested paths and source IP. Requests exclude your LibreTV address, credentials, searches and watch history. Disable startup checks under **Updates** to check manually only.

Both sources serve the same signed files. The app uses one pinned verification key and keeps the selected version when switching sources. If manifest or APK verification fails, the update stops.

APK downloads start only after you choose **Download and install**. The app verifies the manifest signature, file length, SHA-256 digest, package, version and signing certificate against the installed app. Confirm installation in the system UI. Report problems with the [update process](docs/UPDATES.md#on-the-tv) privately.
