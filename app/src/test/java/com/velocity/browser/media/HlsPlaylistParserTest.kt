package com.velocity.browser.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistParserTest {

    @Test
    fun `parses master playlist variants sorted highest resolution first and resolves relative URLs`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e"
            360p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028"
            1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
            https://cdn.other.com/720p/stream.m3u8
        """.trimIndent()

        val result = HlsPlaylistParser.parse(m3u8, "https://video.example.com/hls/master.m3u8")
        assertTrue(result is HlsPlaylistResult.Master)
        val master = result as HlsPlaylistResult.Master
        assertFalse(master.isEncrypted)
        assertEquals(3, master.variants.size)
        assertEquals("1080p", master.variants[0].label)
        assertEquals("https://video.example.com/hls/1080p/index.m3u8", master.variants[0].url)
        assertEquals("720p", master.variants[1].label)
        assertEquals("https://cdn.other.com/720p/stream.m3u8", master.variants[1].url)
        assertEquals("360p", master.variants[2].label)
    }

    @Test
    fun `parses media playlist segments and total duration`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            seg_000.ts
            #EXTINF:5.5,
            seg_001.ts
            #EXTINF:4.25,
            /abs/seg_002.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsPlaylistParser.parse(m3u8, "https://cdn.example.com/v1/playlist.m3u8")
        assertTrue(result is HlsPlaylistResult.Media)
        val media = result as HlsPlaylistResult.Media
        assertFalse(media.isEncrypted)
        assertEquals(3, media.segments.size)
        assertEquals("https://cdn.example.com/v1/seg_000.ts", media.segments[0].url)
        assertEquals("https://cdn.example.com/abs/seg_002.ts", media.segments[2].url)
        assertEquals(15.75, media.totalDurationSec, 0.001)
    }

    @Test
    fun `detects encrypted DRM HLS media playlist`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="https://keys.example.com/k"
            #EXTINF:6.0,
            seg_0.ts
        """.trimIndent()

        val result = HlsPlaylistParser.parse(m3u8, "https://cdn.example.com/drm.m3u8")
        assertTrue(result is HlsPlaylistResult.Media)
        val media = result as HlsPlaylistResult.Media
        assertTrue(media.isEncrypted)
        assertEquals("AES-128", media.encryptionMethod)
    }

    @Test
    fun `rejects invalid non-M3U8 content`() {
        val result = HlsPlaylistParser.parse("<html>not a playlist</html>", "https://example.com/file.m3u8")
        assertTrue(result is HlsPlaylistResult.Invalid)
    }
}
