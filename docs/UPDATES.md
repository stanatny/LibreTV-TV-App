# 应用内更新 · In-app updates

[中文](#电视端) · [English](#on-the-tv)

## 电视端

0.1.4 及更早版本没有在线更新功能。0.1.5 至 0.2.0-alpha.2 仅支持 GitHub。如果旧版无法在线更新，用 U 盘覆盖安装最新同签名正式版。0.2.0 正式版已包含 Gitee 备用源和签名读取修复。保留原应用以免丢失本机记录。调试版不参与更新。

1. 登录页或首页打开「更新」，小屏首页先打开「更多」。选「检查更新」优先查询 [GitHub](https://github.com/stanatny/LibreTV-TV-App/releases)。启动检查默认开启，检查成功后间隔 24 小时再自动检查，升级后首次启动会重新检查。
2. 从 0.2.0-alpha.3 起，查询版本、获取清单和签名或下载 APK 时遇到网络故障或限流，应用会尝试 [Gitee](https://gitee.com/stanatbj/libretv-tv-app/releases)。状态行显示实际来源。可选「本次尝试 Gitee」直接检查备用源，之后仍优先使用 GitHub。两个来源分别遵守各自的限流时间。
3. 确认版本和来源后选择「下载并安装」。如果备用源还未同步已知更新，请稍后重试。验签或文件校验失败时，应用会停止更新。安装需在电视系统中确认，有些电视会先要求允许本应用安装其他应用。

默认只接收正式版。勾选「接收 Alpha 测试版」后，会在正式版和 Alpha 里选择版本号最高的可用更新。已装 Alpha 的用户也需要主动勾选。取消勾选不会降级，仍可升级到同一主版本、次版本、补丁号的正式版或更高正式版。

| 已安装 | 已发布 | 只接收正式版 | 同时接收 Alpha |
| --- | --- | --- | --- |
| 1.2.0 | 1.2.1、1.3.0-alpha.1 | 1.2.1 | 1.3.0-alpha.1 |
| 1.3.0-alpha.2 | 1.3.0-alpha.10 | 等待正式版 | 1.3.0-alpha.10 |
| 1.3.0-alpha.2 | 1.3.0-alpha.10、1.3.0 | 1.3.0 | 1.3.0 |

### 电视提示安装包校验失败

先看「更新」顶部的当前版本。下方「发现」的是待安装版本。部分 Android 9、10 设备上的旧版读取不到 APK 签名，换源后仍可能报错。若顶部仍显示 Alpha.3 或 Alpha.4，请从本项目的 [GitHub 发行页](https://github.com/stanatny/LibreTV-TV-App/releases) 或 [Gitee 镜像](https://gitee.com/stanatbj/libretv-tv-app/releases) 下载同签名正式版，通过电视文件管理器打开 U 盘中的 APK，按系统提示覆盖安装一次。不要卸载。重新打开应用，确认顶部版本已变。Alpha.5 起已包含此修复，无需逐版升级。

新版提示 U01 时重新下载，U02 时检查可用空间。U03 表示系统无法解析安装包，U04 表示包名、版本或系统要求不符，U05 表示没有获取到签名。反馈时请附错误码和显示的 API 级别。U06 表示签名不一致，请停止安装并核对来源。

## On the TV

Versions through 0.1.4 require manual installation. Versions 0.1.5 through 0.2.0-alpha.2 support GitHub only. If an older build cannot update online, install the latest stable APK with the same signing certificate via USB. Stable 0.2.0 includes the Gitee mirror and the signature fix. Keep the existing app installed to preserve local data. Debug builds do not receive updates.

1. Open **Updates** on the sign-in or home screen, under **More** on compact home screens. **Check now** tries [GitHub](https://github.com/stanatny/LibreTV-TV-App/releases) first. Startup checks default to on. A successful check delays the next automatic check for 24 hours, unless you upgrade.
2. Starting with 0.2.0-alpha.3, network errors or rate limits while fetching the release list, manifest, signature or APK trigger a retry via [Gitee](https://gitee.com/stanatbj/libretv-tv-app/releases). The status line identifies the source. Select **Try Gitee once** for a direct check. Subsequent checks still prefer GitHub. Each source has its own rate limit.
3. Review the version and source, then choose **Download and install**. If the mirror is behind a known update, try again later. Verification failures stop the update. Confirm installation in the TV system dialog. You may first need to allow installations from this app.

The default channel is stable. Choose **Include Alpha releases** to receive the newest eligible version across both channels. Even an installed Alpha does not opt you in. Turning this off preserves the installed version until a newer stable build is available. For example, 1.3.0-alpha.2 can move to 1.3.0-alpha.10 with Alpha enabled, or to 1.3.0 on either channel.

### APK verification errors

Check **Current version** at the top of **Updates**. The offer below shows the target. On some Android 9 and 10 devices, older builds cannot read APK signatures, even after switching mirrors. If Alpha.3 or Alpha.4 blocks the fix, open the latest stable APK with the same signer from USB in the TV file manager. Confirm the update without uninstalling. Reopen the app and check the version at the top. The fix shipped in Alpha.5. You can skip intermediate versions.

Retry the download for U01 or check storage for U02. U03 means the system could not parse the APK, U04 indicates a package, version or system mismatch and U05 indicates missing signer information. Report the error code and displayed API level. For U06, the signing certificates differ. Stop and check the source.

## 维护者打包 · Prepare release files

发行包如带有公开预设，请在构建时加入[同一份片源配置](BUILD.md#公开片源预设--public-source-presets)。对比上版的预设名称和地址，并确认 APK 不含私人信息。

For builds with public presets, include the [same catalog option](BUILD.md#公开片源预设--public-source-presets) when building the update. Compare names and endpoints with the last build and check the APK for private information.

以下示例只在本机创建文件。需要先按[构建指南](BUILD.md)配置原 APK 发布签名，并准备独立的更新清单签名密钥、Python 3.9+、OpenSSL 和 Android SDK Build Tools。密钥路径由维护者通过 `MANIFEST_KEY` 提供。目标目录必须未创建。按实际版本修改示例，每次发布都要增加 Android 的 `versionCode`，包括从 Alpha 升级到正式版。

The example below only stages local files. Configure [APK signing](BUILD.md) with the existing release identity. You also need the independent manifest signing key, Python 3.9+, OpenSSL and Android SDK Build Tools. Set `MANIFEST_KEY` to the key's path. Use a new destination directory. Replace the example version and increase Android's `versionCode` for every release, including promotions to stable.

```sh
version=1.3.0-alpha.10
code=42
./scripts/check.sh -PtvVersionName="$version" -PtvVersionCode="$code" :app:assembleRelease :app:lintRelease
python3 scripts/prepare_update.py \
  --apk app/build/outputs/apk/release/app-release.apk \
  --key "$MANIFEST_KEY" --version "$version" --out ".local/releases/$version"
```

脚本默认使用 SDK 中的 `build-tools/35.0.0`，也可以传入 `--build-tools DIR`。它会检查非调试通用 APK、包名、版本、Android v1/v2 签名和发布证书，再用独立的 P-256 密钥对清单原始字节签名，用应用内置公钥复核。预期输出如下。

The script uses SDK `build-tools/35.0.0` by default or the directory passed to `--build-tools DIR`. It checks the non-debuggable universal APK, application ID, version, Android v1/v2 signatures and release certificate. It signs the exact manifest bytes with a separate P-256 key and verifies them against the public key pinned in the app.

| 文件 · Asset | 内容 · Contents |
| --- | --- |
| `LibreTV-TV-1.3.0-alpha.10.apk` | 已签名通用安装包 · Signed universal APK |
| `LibreTV-TV-1.3.0-alpha.10.json` | UTF-8 清单 · UTF-8 manifest |
| `LibreTV-TV-1.3.0-alpha.10.json.sig` | 原始 DER 签名 · Binary DER signature using SHA256withECDSA |

清单的八个字段为 `packageName`、`version`、`versionCode`、`minSdk`、`abi`、`fileName`、`size` 和 `sha256`。其中 ABI 固定为 `universal`，大小以字节计，摘要为小写十六进制。签名后不要格式化、改名或修改换行符。

The eight fields above bind the package, version, Android version code, minimum API, ABI, file name, byte length and lowercase hexadecimal SHA-256 digest. The ABI must be `universal`. Preserve names, whitespace and line endings after signing.

## 发布与验收 · Publish and verify

[仓库发布规则 · Repository release rules](../AGENTS.md)

1. 核对提交和版本号。两处使用相同标签，正式版用 `vX.Y.Z`，Alpha 用 `vX.Y.Z-alpha.N`，N 从 1 开始，数字不能有前导零。仅 Alpha 同时勾选 GitHub Pre-release 和 Gitee 预览版本，且不要标成 Latest。
2. 经授权后，确认两站标签指向同一提交。同步 Git 引用并不会复制发行附件。将同一次打包的三个文件原样上传到两边对应的发行版。勿重新签名或修改文件名。Gitee 可能不提供附件大小，客户端会从已验签的清单中读取 APK 长度。
3. 分别匿名读取两边的版本列表，核对标签、预览标志和文件名。两站的 `prerelease` 必须是布尔值，正式版为 `false`。从每个来源下载三个文件，逐字节比对本地原件。若最高可用版本附件不全或验证失败，使用新版本修复，保留原标签。
4. 在隔离电视或模拟器上验证两个通道、手动选择 Gitee，以及 GitHub 不可达时的自动切换。确认已选版本保持不变，测试取消、拒绝权限、覆盖安装、重启和本机记录保留。

1. Review the commit and use the same tag on both services. Use `vX.Y.Z` for stable or `vX.Y.Z-alpha.N` for Alpha, starting at N=1 with no leading zeros. For Alpha only, set the pre-release flag on both services and keep the release out of Latest.
2. Once authorized, check that both tags point to the same commit. Git synchronization does not copy release assets. Upload the same three staged files to both releases. Preserve filenames and signatures. If Gitee omits asset sizes, the client reads the APK length from the verified manifest.
3. Fetch each list anonymously and check the tag, pre-release flag and filenames. Both feeds must include a boolean `prerelease` field, set to `false` for stable releases. Download all three assets from each service and compare each byte for byte with its staged copy. If the highest eligible version has missing or invalid files, fix it in a new release and preserve the old tag.
4. On an isolated TV or emulator, test both channels, **Try Gitee once** and automatic fallback when GitHub is unavailable. Verify that the selected version stays the same. Test cancellation, denied permissions, installation over an older version, restart and local data retention.

**签名密钥**应分开保管、备份，不随客户端或发布附件分发。轮换清单密钥时，先用现有密钥签发包含新信任公钥的过渡版本。旧版只认可其内置公钥，未安装过渡版的用户可能需要手动升级。

**Signing keys** should be backed up and protected separately. Keep private keys out of the app and release assets. To rotate the manifest key, first use the existing key to ship a bridge version that trusts the new public key. Clients that missed the bridge may need a manual update.
