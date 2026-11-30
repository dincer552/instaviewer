# InstaViewer

Android app for opening Instagram links without installing the Instagram app.

## Features
- Paste an Instagram URL or use the Android Share menu.
- Accepts shared text and Instagram HTTPS links.
- Opens public Instagram pages in an embedded WebView.
- No Instagram username or password is collected.

## Build
Requires JDK 17, Android SDK 35, and Gradle 8.9.

```bash
gradle assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Important limitation
Instagram controls access to its content. Public posts may open, but Instagram can still require login or restrict playback. This app does not bypass private-account permissions, login walls, or platform restrictions.



## YouTube playback and yt-dlp downloads

- YouTube playback remains on the existing YouTube IFrame Player integration.
- YouTube format inspection and downloads use the GPL-3.0 `youtubedl-android` runtime (yt-dlp with bundled Python/QuickJS) and the companion FFmpeg runtime.
- The app offers best quality, detected resolution choices, and MP3 audio extraction when the source exposes those formats.
- Downloads run in a WorkManager foreground task, report progress in a notification, and are saved under `Download/InstaViewer/`.
- Completed yt-dlp media files are scanned into MediaStore and displayed in the existing Downloads screen alongside DownloadManager downloads.
- Instagram's existing resolver, playback and download pipeline remain separate.

### GPL-3.0 distribution

This combined application is licensed under GPL-3.0-only. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). When distributing an APK, provide the complete corresponding source for that exact build, including build scripts and app-side changes, under the GPL-3.0 terms.

### Responsible use

Only download media that you own or are authorized to save. The app does not add account-cookie extraction, DRM circumvention, or private-content access. Platform terms and local copyright rules still apply.
