# LibreTV TV App

[简体中文](README.md) · English

[![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-19584e)](app/build.gradle)
[![MIT](https://img.shields.io/badge/license-MIT-256c88)](LICENSE)

Search your own [LibreTV](https://github.com/LibreSpark/LibreTV) server and hold OK on a result to save a show. Next time, open **我的收藏** (Favorites) on the home screen to pick up where you left off. This independent Android TV client uses Java, Android Views and Media3 to play video directly on the TV.

| Favorites | Episodes and resume | Player controls |
| :---: | :---: | :---: |
| [![Resume a favorite at episode three](docs/screenshots/favorites.png)](docs/screenshots/favorites.png) | [![Episode picker and saved position](docs/screenshots/episodes.png)](docs/screenshots/episodes.png) | [![Player at 1.5× speed](docs/screenshots/player.png)](docs/screenshots/player.png) |

Screenshots show [version 0.1.3](CHANGELOG.md#013) on the Android TV emulator with fictional titles and a locally generated silent video. The app interface is currently in Simplified Chinese.

## Getting started

1. Use a TV or box running Android 5.0 (API 21) or newer. Your TV needs access to a LibreTV server configured with a password and default on-demand sources. The client has been tested against [LibreTV v2.24.4](https://github.com/LibreSpark/LibreTV/releases/tag/v2.24.4).
2. [Build the APK](docs/BUILD.md) and install it via USB or ADB. Google Play services are optional.
3. Enter the server root URL and access password. Select **连接并登录** (Connect and sign in). Replace the example `https://tv.example.org` with your own address. Ports are supported, subpaths are not. An address without a scheme defaults to HTTP. Prefer HTTPS.
4. Search by title, choose a source and select an episode. Use **片源** (Sources) to narrow your search. Open **连接设置** (Connection settings) to change the server, sign in again or forget saved passwords.

On a shared TV, consider unchecking **记住密码** (Remember password). It is on by default. When enabled, the app encrypts the saved password and signs in to the last successful server on the next cold start. You can cancel the attempt or enter a new password if the server rejects the old one. [Security and local data](SECURITY.md)

## Favorites and resume

Hold OK on a search result to add or remove a favorite. You can also do this from the episode screen or playback menu. To save a show you've already watched, open **最近观看** (Recently watched) and hold OK on its entry.

When you have saved titles, **我的收藏** (Favorites) gets focus after sign-in. Press OK to open the list, then press OK on a title. Unwatched shows open the episode picker. Partially watched episodes resume at the saved position. If you finished an episode, the next one starts from the beginning. After the final episode, you return to the episode picker. If a source disappears, hold OK to search for the title again.

Each TV stores up to 200 favorites per server. A title from the same source with the same video ID is saved once. You can save the same show from different sources. When the list is full, the app asks you to remove a title first. A favorite keeps its progress even after the title leaves the 50 most recently watched items.

To reset one show, hold OK and choose **删除观看记录** (Delete watch record). The title stays in Favorites. **Clearing watch history** resets all resume positions for favorites while keeping the saved titles. **Clearing favorites** preserves the entries and positions in Recently watched.

## Remote controls

| Where | Key | Action |
| --- | --- | --- |
| Browsing | D-pad and OK | Move focus and open an item |
| Search results | Hold OK | Add or remove a favorite |
| Video | OK, Left, Right | Pause or resume, seek back or forward 10 seconds |
| Video | Down | Focus the controls, then move left or right for previous, next or settings |
| Controls | Up | Return focus to the video |
| Video | Up or Menu | Manage a favorite, choose an episode, switch playback routes or restart |
| Favorites or Recently watched | Hold OK | Choose an episode, search again or manage the entry |
| Returning to a list | Back | Restore focus to the previous selection |

## Playback and history

- Each server has its own list of 20 recent searches and [50 recently watched titles](docs/screenshots/history.png) on this device. Select a term to repeat a search. Both lists can be cleared separately.
- Autoplay is on by default. Turn it off under **播放设置** (Playback settings) to stop at the end of each episode. Manual episode controls remain available. Playback stops after the final episode.
- Playback settings offer seven speeds from 0.5× to 2× in 0.25× steps. The default is 1×. The app remembers your selection across restarts.
- The subtitle switch controls separate tracks only. Burned-in captions remain visible. Automatic, smoother playback and highest quality modes select available tracks without transcoding.
- The player tries the media URL directly, then falls back to the LibreTV server proxy if needed. Results depend on the source, network and device codecs.

This project focuses on on-demand playback. It ships without accounts, media or source lists. Connect only to services you are authorized to use. The project is independent of the LibreTV maintainers.

## Development

Use JDK 17, Android SDK 35 and the included Gradle Wrapper. No release signing key is needed for the following checks.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

[Build, test and source guide](docs/BUILD.md) · [Contributing](CONTRIBUTING.md) · [Report an issue](https://github.com/stanatny/LibreTV-TV-App/issues/new/choose) · [Security](SECURITY.md) · [Changelog](CHANGELOG.md)

The original client code is available under the [MIT License](LICENSE). LibreTV runs separately. The Gradle Wrapper and [third-party components](app/src/main/assets/THIRD_PARTY_NOTICES.txt) retain their respective licenses and notices.
