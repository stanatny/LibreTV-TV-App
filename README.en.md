# LibreTV TV App

[简体中文](README.md) · English

支持电视直连或自建 LibreTV 的 Android TV 客户端，提供双语界面、收藏和断点续播。

[![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-19584e)](app/build.gradle)
[![MIT](https://img.shields.io/badge/license-MIT-256c88)](LICENSE)

Search and play directly on Android TV or connect to your own [LibreTV](https://github.com/LibreSpark/LibreTV) server. Search for a title and hold OK to save it. Next time, open **Favorites** to pick up where you left off.

**Stable 0.2.0** · [Download APK from GitHub](https://github.com/stanatny/LibreTV-TV-App/releases/download/v0.2.0/LibreTV-TV-0.2.0.apk) · [Gitee mirror](https://gitee.com/stanatbj/libretv-tv-app/releases/download/v0.2.0/LibreTV-TV-0.2.0.apk) · [Release notes](CHANGELOG.md#020)

| Home and language switch | Episodes and resume | Player controls |
| :---: | :---: | :---: |
| [![Language switch in the upper right](docs/screenshots/home-en.png)](docs/screenshots/home-en.png) | [![Episode picker and saved position](docs/screenshots/episodes-en.png)](docs/screenshots/episodes-en.png) | [![Playback controls](docs/screenshots/player-en.png)](docs/screenshots/player-en.png) |

Screenshots show [version 0.1.4](CHANGELOG.md#014) on the Android TV emulator with fictional titles and a locally generated silent video.

## Landscape screens and touch

The app stays in landscape. Available space and font size determine the layout. On compact screens, open **More** for Playback, Connection, Updates and language. Short screens put recent searches next to the search field. Results and episodes adapt their column count to the window. Open **Details** to read the full synopsis.

Tap the video to show or hide controls, select **Menu** to choose episodes, or drag the timeline for seekable videos. The player preserves the video aspect ratio, so wide screens may show side bars. In vehicles, use passenger displays that accept Android APKs. Do not watch or operate while driving.

## Choose the app language

Open **中文 / EN** at the top right of the sign-in or home screen. Select **System default**, **简体中文** or **English**. By default, the app uses Simplified Chinese on TVs set to Chinese and English on other TVs. Your choice takes effect immediately and survives a restart.

Switching languages keeps your signed-in session, recent searches, favorites and playback progress. Titles, source names, descriptions and subtitles stay in their original language. The launcher label follows the TV language.

## Getting started

Use a TV or box running Android 5.0 (API 21) or newer. Download the stable APK above or [build your own](docs/BUILD.md), then install it via USB or ADB. Google Play services are optional.

**TV direct** is the default. Builds with presets show enabled sources on Home. Search for a title to see results as each source responds. You can use direct mode without signing in or running a server. A standard source build has no presets.

- Select **Sources** to choose active endpoints. Under **Add or manage → Add source**, enter a public Apple CMS domain or the full API URL, such as `https://example.org/api.php/provide/vod`. For bare hosts the app fills in HTTPS and the path. URLs with credentials or query parameters are excluded. Adding a removed address again restores access to its saved titles and progress.
- Open **Connection → Connect to a LibreTV server** and sign in with the server root address and password. Ports are supported, subpaths are not. Prefer HTTPS. Server addresses without a scheme default to HTTP. Tested with [LibreTV v2.24.4](https://github.com/LibreSpark/LibreTV/releases/tag/v2.24.4). The app remembers your explicit choice. Choose **TV direct** to switch back.
- Each mode has its own local library. After upgrading, use **Connection → Import from LibreTV**, sign in and review the sources. Choose **Sources only** or **Include history** to also copy recent searches, matching favorites and progress from this TV. The original records are kept. The two libraries do not sync automatically.

On a shared TV, consider unchecking **Remember password**. It is on by default. When enabled, the app encrypts the saved password and signs in to the last successful server on the next cold start. You can cancel the attempt or enter a new password if the server rejects the old one. [Security and local data](SECURITY.md)

## Update the app

Starting with **0.2.0-alpha.3**, the app checks [GitHub](https://github.com/stanatny/LibreTV-TV-App/releases) first and tries [Gitee](https://gitee.com/stanatbj/libretv-tv-app/releases) if a request fails or hits a rate limit. After installing, reopen **Updates** and check **Current version** at the top.

Open **Updates** from sign-in or Home. On compact screens, open **More** first. The status line shows the current source. Select **Try Gitee once** to check the mirror directly. The next regular check still prefers GitHub.

The app checks for stable releases at startup and waits 24 hours after each successful check before checking automatically again. Choose **Include Alpha releases** for early access. Turning it off keeps your installed version until a newer stable build is available. Choose **Download and install** and confirm on your TV. [Read the update guide](docs/UPDATES.md#on-the-tv)

**Upgrading from Alpha** is possible on either channel. On some Android 9 and 10 TVs, Alpha.3 and Alpha.4 may incorrectly report an APK verification failure. If this happens, copy the stable 0.2.0 APK to a USB drive, open it on your TV and confirm the update. Do not uninstall the old app or you will lose your favorites and progress.

## Favorites and resume

Hold OK on a search result to add or remove a favorite. You can also do this from the episode screen or playback menu. To save a show you've already watched, open **History** and hold OK on its entry.

When you have saved titles, **Favorites** gets focus after sign-in. Press OK to open the list, then press OK on a title. Unwatched shows open the episode picker. Partially watched episodes resume at the saved position. If you finished an episode, the next one starts from the beginning. After the final episode, you return to the episode picker. If a source disappears, hold OK to search for the title again.

Starting with 0.2.1-alpha.2, new favorites appear first. Opening a saved title from Favorites, Recently watched or search moves it to the top once the episode picker opens or playback resumes. Moving focus or failing to load the episode list leaves the order unchanged. The order persists across restarts.

Each library stores up to 200 favorites on this TV. A title from the same source with the same video ID is saved once. You can save the same show from different sources. When the list is full, the app asks you to remove a title first. A favorite keeps its progress even after the title leaves the 50 most recently watched items.

To reset one show, hold OK and choose **Delete watch record**. The title stays in Favorites. **Clearing watch history** resets all resume positions for favorites while keeping the saved titles. **Clearing favorites** preserves the entries and positions in Recently watched.

## Remote controls

| Where | Key | Action |
| --- | --- | --- |
| Browsing | D-pad and OK | Move focus and open an item |
| Search results | Hold OK | Add or remove a favorite |
| Video | OK, Left, Right | Pause or resume, seek back or forward 10 seconds |
| Video | Down | Focus the controls, then move left or right for previous, next or settings |
| Controls | Up | Return focus to the video |
| Video | Back | Starting with 0.2.1-alpha.1, hide visible controls or return to episodes if already hidden. During playback, controls hide after about 5 seconds of inactivity even when a button has focus. |
| Video | Up or Menu | Manage a favorite, choose an episode, switch playback routes or restart |
| Favorites | Right | Starting with 0.2.1-alpha.2, open the episode picker at the last watched episode. On a touchscreen, tap **Episodes** beside the title |
| Favorites | Hold OK | Open the menu for **Choose episode** or **Remove from favorites** without starting playback. Press Back to dismiss it |
| Recently watched | Hold OK | Add or remove a favorite, choose an episode, search again or delete a watch record |
| Returning to a list | Back | Restore focus to the previous selection |

## Playback and history

- Each library has its own list of 20 recent searches and 50 recently watched titles on this device. Select a term to repeat a search. Both lists can be cleared separately.
- Autoplay is on by default. Turn it off under **Playback** to stop at the end of each episode. Manual episode controls remain available. Playback stops after the final episode.
- Playback settings offer seven speeds from 0.5× to 2× in 0.25× steps. The default is 1×. The app remembers your selection across restarts.
- The subtitle switch controls separate tracks only. Burned-in captions remain visible. Automatic, smoother playback and highest quality modes select available tracks without transcoding.
- Server mode tries the media URL directly, then falls back to the server proxy. TV direct lets you change sources or choose a server search. Results depend on the source, network and device codecs.

This project focuses on on-demand playback. It ships without accounts or media. Connect only to services you are authorized to use. The project is independent of the LibreTV maintainers.

## Development

Use JDK 17, Android SDK 35 and the included Gradle Wrapper. No release signing key is needed for the following checks.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

[Build, test and source guide](docs/BUILD.md) · [Contributing](CONTRIBUTING.md) · [Report an issue](https://github.com/stanatny/LibreTV-TV-App/issues/new/choose) · [Security](SECURITY.md) · [Changelog](CHANGELOG.md)

The original client code is available under the [MIT License](LICENSE). LibreTV runs separately. The Gradle Wrapper and [third-party components](app/src/main/assets/THIRD_PARTY_NOTICES.txt) retain their respective licenses and notices.
