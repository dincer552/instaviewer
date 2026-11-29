package com.dincer552.instaviewer.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectMediaProbeTest {
    @Test fun recognizesVideoMimeTypes() {
        assertTrue(DirectMediaProbe.isVideoMimeType("video/mp4"))
        assertTrue(DirectMediaProbe.isVideoMimeType("Video/WebM; codecs=vp9"))
        assertFalse(DirectMediaProbe.isVideoMimeType("text/html"))
        assertFalse(DirectMediaProbe.isVideoMimeType("application/octet-stream"))
        assertFalse(DirectMediaProbe.isVideoMimeType(null))
    }

    @Test fun mapsVideoMimeTypesToExtensions() {
        assertEquals(".mp4", DirectMediaProbe.extensionForMimeType("video/mp4"))
        assertEquals(".webm", DirectMediaProbe.extensionForMimeType("video/webm"))
        assertEquals(".mov", DirectMediaProbe.extensionForMimeType("video/quicktime"))
        assertEquals(".mkv", DirectMediaProbe.extensionForMimeType("video/x-matroska"))
    }
}
