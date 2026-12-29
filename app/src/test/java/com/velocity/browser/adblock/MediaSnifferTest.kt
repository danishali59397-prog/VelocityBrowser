package com.velocity.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MediaSnifferTest {

    @Test
    fun `detects direct video audio apk archive and document URLs`() {
        val video = MediaSniffer.inspectUrl("https://cdn.example.com/movies/sample_4k.mkv?token=abc")
        assertNotNull(video)
        assertEquals(MediaCategory.VIDEO, video!!.category)
        assertEquals("mkv", video.extension)
        assertEquals("sample_4k.mkv", video.fileName)

        val apk = MediaSniffer.inspectUrl("https://releases.example.com/VelocityBrowser-1.0.apk")
        assertNotNull(apk)
        assertEquals(MediaCategory.APK, apk!!.category)

        val zip = MediaSniffer.inspectUrl("https://downloads.example.com/pack.zip")
        assertNotNull(zip)
        assertEquals(MediaCategory.ARCHIVE, zip!!.category)

        val pdf = MediaSniffer.inspectUrl("https://docs.example.com/guide.pdf")
        assertNotNull(pdf)
        assertEquals(MediaCategory.DOCUMENT, pdf!!.category)

        val mp3 = MediaSniffer.inspectUrl("https://audio.example.com/track.mp3")
        assertNotNull(mp3)
        assertEquals(MediaCategory.AUDIO, mp3!!.category)
    }

    @Test
    fun `extracts filename from query parameter when path has no extension`() {
        val media = MediaSniffer.inspectUrl(
            "https://storage.example.com/download?file=Inception_2010_1080p.mp4&sig=xyz"
        )
        assertNotNull(media)
        assertEquals("Inception_2010_1080p.mp4", media!!.fileName)
        assertEquals(MediaCategory.VIDEO, media.category)
    }

    @Test
    fun `detects downloadable media via MIME type hint`() {
        val media = MediaSniffer.inspectUrl(
            url = "https://stream.example.com/get/89213",
            mimeTypeHint = "video/mp4; codecs=avc1"
        )
        assertNotNull(media)
        assertEquals("mp4", media!!.extension)
        assertEquals(MediaCategory.VIDEO, media.category)
    }

    @Test
    fun `ignores html js css images manifests and ad domains`() {
        val blocker = AdBlocker()
        assertNull(MediaSniffer.inspectUrl("https://example.com/index.html", adBlocker = blocker))
        assertNull(MediaSniffer.inspectUrl("https://example.com/app.js", adBlocker = blocker))
        assertNull(MediaSniffer.inspectUrl("https://example.com/style.css", adBlocker = blocker))
        assertNull(MediaSniffer.inspectUrl("https://example.com/photo.jpg", adBlocker = blocker))
        assertNull(MediaSniffer.inspectUrl("https://example.com/chunk_01.ts", adBlocker = blocker))
        assertNull(MediaSniffer.inspectUrl("https://doubleclick.net/video.mp4", adBlocker = blocker))
        assertNull(MediaSniffer.inspectUrl("data:video/mp4;base64,AAAA", adBlocker = blocker))
    }

    @Test
    fun `detects HLS m3u8 playlists and extracts resolution hint`() {
        val hls = MediaSniffer.inspectUrl("https://cdn.example.com/video/1080p/master.m3u8?token=abc")
        assertNotNull(hls)
        assertEquals(MediaCategory.HLS_STREAM, hls!!.category)
        assertEquals("m3u8", hls.extension)
        assertEquals("1080p", hls.resolutionHint)
    }
}
