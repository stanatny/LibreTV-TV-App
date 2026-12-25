# 安全与隐私 · Security and privacy

## 私下报告 · Private reports

请通过 [GitHub 私密漏洞报告](https://github.com/stanatny/LibreTV-TV-App/security/advisories/new)报告安全问题。写明应用和 Android 版本、复现步骤及可能影响。请使用虚构的地址和测试账号，避免在公开 Issue、截图或日志中留下密码、Cookie、播放链接或内网信息。

Use [GitHub private vulnerability reporting](https://github.com/stanatny/LibreTV-TV-App/security/advisories/new) for security issues. Include app and Android versions, steps to reproduce and the impact. Use synthetic data. Keep credentials, cookies, media URLs and private network details out of public issues, screenshots and logs.

## 数据流 · Data flow

- **连接**　电视将密码和搜索请求发给配置的服务器。HTTP 连接没有传输加密，建议使用 HTTPS。应用只向协议、主机和端口均匹配的服务发送登录 Cookie。直连播放会让媒体提供方看到电视的网络请求。
- **设备**　记住密码默认开启。应用使用 Android Keystore 保护密钥，登录会话仅保留在内存中。服务器地址、搜索词、收藏、观看进度和偏好保存在应用私有存储中。能操作电视的人也能使用自动登录、查看收藏和历史。
- **删除**　「连接设置 → 修改地址 / 重新登录 → 清除记住的密码」会删除保存的密码。搜索、观看记录和收藏可在各自页面清空。清空观看记录会清除收藏的续播进度，保留收藏列表。清空收藏会保留最近观看的记录和进度。清除应用数据会删除本机全部配置。

- **Network**　The TV sends the password and search requests to the configured server. Use HTTPS because HTTP sends data without transport encryption. Session cookies stay in memory and are sent only to the matching scheme, host and port. Direct playback exposes the TV's network requests to the media provider.
- **Device**　Password saving defaults to on. Android Keystore protects key material. Server addresses, queries, favorites, progress and preferences live in private app storage. Anyone using the TV can access automatic sign-in, favorites and local history.
- **Removal**　From Connection settings, return to sign-in and choose **清除记住的密码** to remove saved credentials. Clear searches, watch history and favorites on their respective screens. Clearing watch history erases resume positions for favorites while keeping the saved titles. Clearing favorites keeps Recently watched and its progress. Clear app data in Android settings to reset all local state.
