# Third-party notices

InstaViewer is distributed under GNU GPL version 3 (GPL-3.0-only).

## yt-dlp Android runtime

- Library: `io.github.junkfood02.youtubedl-android`
- Version: `0.18.1`
- Upstream: https://github.com/yausername/youtubedl-android
- License: GNU GPL v3.0
- Runtime engine: https://github.com/yt-dlp/yt-dlp

The Android wrapper bundles yt-dlp and its Python runtime. InstaViewer also uses the companion FFmpeg package from the same project. Their source and license are available from the upstream repository.

## YTDLnis reference

The runtime lifecycle and yt-dlp command integration were reviewed against https://github.com/deniscerri/ytdlnis. YTDLnis is GPL-3.0. InstaViewer does not copy YTDLnis application source files; it integrates the GPL-3.0 Android yt-dlp wrapper used by that ecosystem and implements an InstaViewer-specific adapter and worker.

## Corresponding source

The corresponding source for this build, including Gradle configuration and app-side integration, is published in this repository. When redistributing an APK, provide recipients with the exact corresponding source and GPL-3.0 license and preserve these notices.
