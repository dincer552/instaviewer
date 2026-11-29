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


## YouTube playback and download support

- YouTube playback uses the maintained `android-youtube-player` 13.1.0 wrapper around YouTube's IFrame Player API. The library supplies the Android app identity as the embed origin/Referer and manages the WebView player lifecycle.
- YouTube embeds can still be refused for individual videos (for example, when the owner disables embedding, or the video is unavailable). The app then offers an explicit hand-off to the official YouTube app.
- This app does not extract YouTube audiovisual streams or save third-party YouTube videos as files. YouTube's developer policies prohibit downloading/caching audiovisual content without prior written approval. Creators can save their own uploaded videos through YouTube/YouTube Studio, and Premium offline playback remains inside the official YouTube app.
- Direct media URLs ending in supported video extensions continue to use Android DownloadManager. Public Instagram Reel downloads continue to use the existing resolver service, subject to the content being publicly accessible and permitted to download.
- Other supported social URLs are accepted for viewing/link routing, but are not automatically downloadable unless the platform provides an approved download route or the user supplies an authorized direct media URL.

Official references:
- https://developers.google.com/youtube/terms/required-minimum-functionality
- https://developers.google.com/youtube/terms/developer-policies/
- https://support.google.com/youtube/answer/56100
- https://github.com/PierfrancescoSoffritti/android-youtube-player/releases/tag/13.1.0
