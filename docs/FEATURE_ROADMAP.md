# Feature Roadmap for InstaViewer

This document outlines the planned features for InstaViewer, organized by priority level.

## P0 - Critical Features

1. **Real format analysis** - Analyze actual available formats from yt-dlp JSON output
2. **Quality-based approximate file sizes** - Estimate file sizes based on available stream data
3. **Smart download queue** - Implement queue management with duplicate detection
4. **Download cancellation / retry** - Allow users to cancel and retry failed downloads
5. **Resume on supported sources** - Continue interrupted downloads
6. **Share intent integration** - Allow receiving download links from Android share menu
7. **Download history and enhanced list** - Track all downloads with details
8. **Common platform download infrastructure** - Unified download architecture

## P1 - Second Stage Features

1. **Playlist item selection** - Choose which videos to download from playlists
2. **Bulk downloads** - Download multiple selected items at once
3. **Subtitle download and embedding** - Download and embed subtitles
4. **Thumbnail and metadata** - Download thumbnails and metadata
5. **SponsorBlock integration** - Use SponsorBlock for segment skipping
6. **Video cutting and chapter-based splitting** - Cut videos based on chapters
7. **Wi-Fi download option** - Restrict downloads to Wi-Fi only
8. **Parallel download limit** - Set maximum number of parallel downloads

## P2 - Advanced Features

1. **Independent yt-dlp engine updates** - Update yt-dlp engine independently of app updates
2. **Stable and nightly engine channels** - Maintain multiple yt-dlp channels
3. **Advanced error analysis screen** - Better error diagnostics
4. **FFmpeg transformation options** - Additional FFmpeg conversion options
5. **Download profiles and custom command templates** - Allow custom download profiles

## Implementation Strategy

The implementation will preserve the existing architecture:

- Platform adapters will continue to handle source resolution
- The yt-dlp integration will be enhanced with better format analysis
- WorkManager will continue to handle background downloads
- Room will be used for download history storage
- The UI will be enhanced without breaking existing functionality

---

*Document Version: 1.0*
*Date: December 11, 2026*
