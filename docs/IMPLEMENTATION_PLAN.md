# Implementation Plan for InstaViewer

## Overview

This document details the implementation approach for transforming InstaViewer into a comprehensive media download application. The plan preserves existing architecture while adding new capabilities.

## Architecture Enhancement

### Current Architecture Components

1. **PlatformAdapter / PlatformRegistry** - Handle source detection and resolution
2. **VideoSourceResolver** - Orchestrates detection and resolution
3. **YouTubeAdapter / InstagramAdapter / etc.** - Platform-specific adapters
4. **YtDlnisEngine** - yt-dlp integration for YouTube
5. **YtDlnisDownloadWorker** - Background download worker using yt-dlp
5. **DownloadEngine** - Generic HTTP download engine
6. **DownloadWorker** - Generic WorkManager worker
7. **DownloadManagerImpl** - Manages WorkManager requests
8. **Room Database** - Download tracking and history
9. **MediaStore Integration** - File publishing to Downloads folder

### Target Architecture

The enhanced architecture will maintain the same component structure while improving:

1. **Format Analysis**: Enhanced format parsing from yt-dlp JSON
2. **Download Queue**: Smarter queue management in WorkManager
3. **Progress Reporting**: Better progress with ETA and speed
4. **File Size Estimation**: Real-time estimation based on stream data
5. **Resume Capability**: Proper Range header support
6. **History Tracking**: Enhanced database schema

## Implementation Phases

### Phase 1: Core Engine Improvements (P0)

#### 1.1 Enhanced Format Analysis
- Modify `YtDlnisEngine.inspect()` to parse all available formats from yt-dlp
- Extract video/audio streams, bitrates, codecs, and file sizes
- Group by resolution and create meaningful quality options

#### 1.2 File Size Estimation
- Calculate approximate file sizes from format bitrates and duration
- Display "(estimated)" when exact size unavailable
- Update UI to show estimated sizes

#### 1.3 Download Queue Enhancement
- Add duplicate detection (URL + format selector)
- Implement queue priority management
- Add Wi-Fi-only constraint option

#### 1.4 Resume Support
- Implement Range header support in DownloadEngine
- Handle 206 Partial Content responses
- Persist download state for resume after interruption

#### 1.5 Cancel/Retry
- Add cancel action to notifications
- Implement exponential backoff retry
- Track retry counts

### Phase 2: UI Enhancements (P0)

#### 2.1 Download Screen
- Show two-line compact status during download
- Display speed, downloaded/total MB, percentage, ETA
- Add cancel and retry buttons

#### 2.2 Downloads List
- Show date, size, platform
- Sort by name, date, size
- Search and filter capabilities
- Delete, share, open folder actions

#### 2.3 Share Intent
- Already implemented in MainActivity.handleIntent()
- Verify functionality and improve UX

### Phase 3: Advanced Features (P1/P2)

#### 3.1 Playlist Support
- Detect playlist URLs in adapters
- Show video selection UI
- Batch download selected items

#### 3.2 Subtitles & Metadata
- Add subtitle download options
- Embed subtitles in video
- Download thumbnails and metadata

#### 3.3 Engine Updates
- Independent yt-dlp version checking
- Stable/nightly channel selection
- Signature verification for updates

## Technical Details

### Format Analysis Implementation

```kotlin
// Enhanced format data structure
data class FormatInfo(
    val formatId: String,
    val resolution: String,
    val videoCodec: String,
    val audioCodec: String,
    val bitrate: Long,
    val fileSize: Long?,
    val width: Int?,
    val height: Int?,
    val fps: Int?,
    val isVideoOnly: Boolean,
    val isAudioOnly: Boolean,
    val protocol: String
)

data class QualityChoice(
    val label: String,
    val formatSelector: String,
    val estimatedSize: Long?,
    val isAudioOnly: Boolean
)
```

### Download Queue Enhancement

```kotlin
// Enhanced work constraints
val constraints = Constraints.Builder()
    .setRequiredNetworkType(NetworkType.CONNECTED)
    .setRequiresCharging(false)
    .setRequiresBatteryNotLow(true)
    .build()

// Unique work for duplicate prevention
workManager.enqueueUniqueWork(
    "download_${hash(url)}",
    ExistingWorkPolicy.KEEP,
    workRequest
)
```

### Resume Implementation

```kotlin
// In DownloadEngine.downloadSingle()
if (destination.exists()) {
    val existingBytes = destination.length()
    if (existingBytes > 0 && totalBytes > 0 && existingBytes < totalBytes) {
        connection.setRequestProperty("Range", "bytes=$existingBytes-")
        // Handle 206 Partial Content
    }
}
```

## Testing Strategy

1. **Unit Tests**: Test format parsing, size estimation, queue logic
2. **Integration Tests**: Test WorkManager integration, MediaStore publishing
3. **Manual Tests**: Test on actual device with various platforms
4. **Platform Testing**: X/Twitter, YouTube, Instagram, other adapters

## Migration Plan

1. Preserve all existing functionality
2. Add new features alongside existing code
3. Gradually migrate UI to new components
4. Remove deprecated code only after validation

---

*Document Version: 1.0*
*Date: December 11, 2026*
