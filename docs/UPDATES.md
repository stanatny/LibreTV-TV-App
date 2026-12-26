# 应用内更新 · In-app updates

[中文](#电视端) · [English](#on-the-tv)

## 电视端

使用 0.1.4 或更早版本时，需要先手动覆盖安装一次带更新功能的同签名 APK。请保留原应用，以免丢失本机记录。调试版不参与更新。

在登录页或首页打开「更新」，选择「检查更新」可立即查询。「启动时自动检查更新」默认开启，检查成功后至少间隔 24 小时才会再次自动检查。升级后首次启动会重新检查。网络失败后会延长重试间隔，遇到 GitHub 限流会提示稍后重试。检查时会访问本项目的 [GitHub Releases](https://github.com/stanatny/LibreTV-TV-App/releases)，不会发送 LibreTV 服务器地址、登录信息或观看记录。确认「下载并安装」后才下载 APK。安装由电视系统确认，有些电视会先要求允许本应用安装其他应用。若电视禁止安装，可用 U 盘安装同签名的更高版本。

默认只接收正式版。勾选「接收 Alpha 测试版」后，会在正式版和 Alpha 里选择版本号最高的可用更新。已装 Alpha 的用户也需要主动勾选。取消勾选不会降级，仍可升级到同一主版本、次版本、补丁号的正式版或更高正式版。

| 已安装 | 已发布 | 只接收正式版 | 同时接收 Alpha |
| --- | --- | --- | --- |
| 1.2.0 | 1.2.1、1.3.0-alpha.1 | 1.2.1 | 1.3.0-alpha.1 |
| 1.3.0-alpha.2 | 1.3.0-alpha.10 | 等待正式版 | 1.3.0-alpha.10 |
| 1.3.0-alpha.2 | 1.3.0-alpha.10、1.3.0 | 1.3.0 | 1.3.0 |

## On the TV

If you have 0.1.4 or earlier, manually install a newer APK with the same signer once to enable updates. Keep the old app installed to preserve local data. Debug builds do not receive updates.

Open **Updates** on the sign-in or home screen and choose **Check now**. **Check for updates at startup** is on by default. After a successful check, the app waits at least 24 hours before its next automatic check unless you upgrade. It backs off on network errors and respects GitHub rate limits. Checks contact this project's [GitHub Releases](https://github.com/stanatny/LibreTV-TV-App/releases). They exclude your LibreTV server address, credentials and watch history. The app downloads an APK only after you choose **Download and install**. Confirm in the TV's system installer. You may first need to allow installations from this app. If your TV blocks in-app installation, try a newer APK with the same signature via USB.

The default channel is stable. Choose **Include Alpha releases** to receive the newest eligible version across both channels. Even an installed Alpha does not opt you in. Turning this off preserves the installed version until a newer stable build is available. For example, 1.3.0-alpha.2 can move to 1.3.0-alpha.10 with Alpha enabled, or to 1.3.0 on either channel.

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

1. 审核对应提交和标签。正式版使用 `vX.Y.Z`，Alpha 使用 `vX.Y.Z-alpha.N`，N 从 1 开始，数字不能有前导零。只给 Alpha 勾选 GitHub Pre-release，且不要将它标成 Latest。
2. 在取得发布授权后，将三个文件一起上传到同一版本的草稿。核对版本、附件名和下载内容后再公开。应用选择允许范围内的最高版本，若该版本的附件不全或校验失败，会停止更新。使用新版本修复发布问题，保留既有版本和标签。
3. 公开后从真实入口重新下载并逐字节比对三个文件。用隔离电视或模拟器验证两种订阅、取消、拒绝权限、正确覆盖安装、重启和历史数据保留。

1. Review the commit and tag. Use `vX.Y.Z` for stable and `vX.Y.Z-alpha.N` for Alpha, starting at N=1 with no leading zeros. Only Alpha uses GitHub's Pre-release flag. Keep Alpha out of Latest.
2. Once authorized, upload all three files to one draft release. Check versions, names and downloads before publication. Missing or invalid assets on the highest eligible version stop the update. Fix a broken release with a new version, preserving existing releases and tags.
3. After publication, download all three files again and compare them byte for byte with the staged copies. On an isolated TV or emulator test both channels, cancellation, denied installation permission, a successful update, restart and preservation of local data.

**签名密钥**应分开保管、备份，不随客户端或发布附件分发。轮换清单密钥时，先用现有密钥签发包含新信任公钥的过渡版本。旧版只认可其内置公钥，未安装过渡版的用户可能需要手动升级。

**Signing keys** should be backed up and protected separately. Keep private keys out of the app and release assets. To rotate the manifest key, first use the existing key to ship a bridge version that trusts the new public key. Clients that missed the bridge may need a manual update.
