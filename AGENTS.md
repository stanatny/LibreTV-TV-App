# LibreTV TV App · 仓库规则

适用于整个仓库。开发和测试见 [CONTRIBUTING.md](CONTRIBUTING.md)。发布前阅读 [构建指南](docs/BUILD.md) 和 [双源更新指南](docs/UPDATES.md)，其中包含中英文步骤、签名要求和故障处理。

## 发布前

- 确认本次授权的版本、通道和仓库。检查远端主分支、标签及已发布版本。在干净工作树中准备标准版，保留其他分支和未提交工作。禁止把其他变体、签名材料、本机地址、登录信息或用户记录带进提交或安装包。
- 同步修改 `app/build.gradle`、双语更新记录和必要的安装说明。每次发布都要递增 `versionCode`，包括同版本 Alpha 转正式。正式版使用 `vX.Y.Z`，Alpha 使用 `vX.Y.Z-alpha.N`，N 从 1 开始。不要移动已发布的标签。
- 用计划打标签的确切提交构建。运行 `python3 scripts/check_translations.py`、`./scripts/check.sh`、`:app:lintRelease`、`:app:assembleRelease` 和隔离设备上的 `:app:connectedDebugAndroidTest`。核对预设与上版一致或有明确变更说明，源码默认不注入个人配置。
- 使用原 APK 签名和独立的清单签名密钥，按指南运行 `scripts/prepare_update.py`。核对应用 ID、版本、证书、清单签名、长度及 SHA-256。只生成一次 APK、JSON 及 JSON 签名。任何校验失败都要停止，禁止删除或绕过校验。

## 发布和验收

1. 正式版先将已测试的提交合入 `main`，核对远端提交再打标签。[GitHub](https://github.com/stanatny/LibreTV-TV-App) 是主源，[Gitee](https://gitee.com/stanatbj/libretv-tv-app) 是备用源。同步前检查镜像独有的提交和标签，禁止覆盖独有工作。同步 Git 标签后，仍需在两个平台分别创建发行版。
2. GitHub 草稿核对三件附件后再公开。Gitee 使用相同标签、提交和同一份附件，不重新打包或签名。两站仅 Alpha 勾选预览，正式版取消预览并设为 GitHub Latest。发行说明用简短中英文纯文本，重要的升级提醒放在前面，电视只展示前 640 个字符。
3. 匿名检查两站的发行版列表与实际下载。核对标签、预览标志、三个文件名和逐字节一致性。只看到网页或发现更新不能证明可安装。
4. 用上一版签名 APK 验证应用内升级。正式版需覆盖仅正式版和接收 Alpha 两种设置。测试 GitHub 首选、手动切到 Gitee 及网络中断回退。修改更新器时，另测 Android 9/10 兼容性及拒绝安装权限。需要两版联测时，先装较低版本，再发布较高版本。
5. 经系统安装器确认后，重新打开「更新」，以顶部当前版本和已安装 APK 为准，检查本地设置、记录和再次检查更新的结果。若旧版拦截修复包，按[旧版迁移说明](docs/UPDATES.md#电视提示安装包校验失败)处理。交付两个下载链接并区分模拟器、实机验证和未测项。
