package com.dincer552.instaviewer.platform.adapter

import com.dincer552.instaviewer.util.DiagnosticsLog

/**
 * VideoSourceResolver orchestrates detection + resolution.
 */
class VideoSourceResolver(private val detector: PlatformDetector) {
    fun resolve(url: String): ResolveResult {
        val adapter = detector.detect(url)
        return adapter.resolve(url)
    }

    fun extractMetadata(url: String): VideoMetadata {
        val adapter = detector.detect(url)
        return adapter.extractMetadata(url)
    }
}