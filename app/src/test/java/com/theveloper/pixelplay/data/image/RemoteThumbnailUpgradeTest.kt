package com.theveloper.pixelplay.data.image

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RemoteThumbnailUpgradeTest {

    @Test
    fun `google square upgrades to the smallest bucket covering the target`() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1440-h1440-l90-rj",
            RemoteThumbnailUrls.upgradeFor("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", 1400),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w768-h768-l90-rj",
            RemoteThumbnailUrls.upgradeFor("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj", 700),
        )
        assertEquals(
            "https://yt3.ggpht.com/abc=s2048-c-k",
            RemoteThumbnailUrls.upgradeFor("https://yt3.ggpht.com/abc=s176-c-k", 3000),
        )
    }

    @Test
    fun `google never upgrades a url already large enough or not square`() {
        assertNull(RemoteThumbnailUrls.upgradeFor("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", 400))
        assertNull(RemoteThumbnailUrls.upgradeFor("https://lh3.googleusercontent.com/abc=w2048-h2048", 3000))
        assertNull(RemoteThumbnailUrls.upgradeFor("https://lh3.googleusercontent.com/abc=w640-h360", 1200))
    }

    @Test
    fun `youtube thumbnails go to maxresdefault without the signed query`() {
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
            RemoteThumbnailUrls.upgradeFor("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg?sqp=-oaymwEj&rs=AOn4CL", 1080),
        )
        assertEquals(
            "https://i.ytimg.com/vi_webp/dQw4w9WgXcQ/maxresdefault.webp",
            RemoteThumbnailUrls.upgradeFor("https://i.ytimg.com/vi_webp/dQw4w9WgXcQ/sddefault.webp", 800),
        )
    }

    @Test
    fun `youtube small targets and maxres stay as they are`() {
        assertNull(RemoteThumbnailUrls.upgradeFor("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", 300))
        assertNull(RemoteThumbnailUrls.upgradeFor("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg", 2000))
        assertNull(RemoteThumbnailUrls.upgradeFor("https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg", 2000))
    }

    @Test
    fun `spotify covers go to the uploaded size only when the target needs it`() {
        val cover640 = "https://i.scdn.co/image/ab67616d0000b2731234567890abcdef12345678"
        assertEquals(
            "https://i.scdn.co/image/ab67616d000082c11234567890abcdef12345678",
            RemoteThumbnailUrls.upgradeFor(cover640, 1200),
        )
        assertNull(RemoteThumbnailUrls.upgradeFor(cover640, 640))
        assertEquals(
            "https://i.scdn.co/image/ab67616d000082c11234567890abcdef12345678",
            RemoteThumbnailUrls.upgradeFor("https://i.scdn.co/image/ab67616d00001e021234567890abcdef12345678", 400),
        )
        // Artist images and already-original covers are left alone.
        assertNull(RemoteThumbnailUrls.upgradeFor("https://i.scdn.co/image/ab6761610000e5eb1234567890abcdef12345678", 1200))
        assertNull(RemoteThumbnailUrls.upgradeFor("https://i.scdn.co/image/ab67616d000082c11234567890abcdef12345678", 3000))
    }

    @Test
    fun `other hosts and bad input`() {
        assertNull(RemoteThumbnailUrls.upgradeFor("https://e-cdns-images.dzcdn.net/images/cover/ff/250x250-000000-80-0-0.jpg", 1000))
        assertNull(RemoteThumbnailUrls.upgradeFor("content://media/external/audio/albumart/1", 1000))
        assertNull(RemoteThumbnailUrls.upgradeFor("https://i.ytimg.com/vi/x/hqdefault.jpg", 0))
    }
}
