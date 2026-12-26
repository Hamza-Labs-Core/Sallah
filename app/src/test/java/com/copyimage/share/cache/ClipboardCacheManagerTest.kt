package com.copyimage.share.cache

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClipboardCacheManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `saves bytes atomically with expected extension and leaves no tmp files`() {
        val cacheDir = tempFolder.newFolder("cache")
        val manager = ClipboardCacheManager(cacheDir, maxEntries = 5)
        val payload = byteArrayOf(1, 2, 3, 4, 5)

        val saved = manager.saveBytesAtomic(payload, extension = "png", nowMs = 1_000L)

        assertTrue(saved.exists())
        assertTrue(saved.name.endsWith(".png"))
        assertArrayEquals(payload, saved.readBytes())
        val leftoverTmp = saved.parentFile?.listFiles()?.filter { it.name.endsWith(".tmp") } ?: emptyList()
        assertEquals(0, leftoverTmp.size)
    }

    @Test
    fun `prunes oldest entries beyond maxEntries while keeping newest intact`() {
        val cacheDir = tempFolder.newFolder("cache_prune")
        val manager = ClipboardCacheManager(cacheDir, maxEntries = 3)

        val files = (1..5).map { idx ->
            manager.saveBytesAtomic(
                bytes = byteArrayOf(idx.toByte()),
                extension = "jpg",
                nowMs = 10_000L + idx * 100L
            )
        }

        val remaining = manager.listCachedFiles()
        assertEquals(3, remaining.size)
        // Oldest two should be deleted; newest three kept
        assertTrue(!files[0].exists())
        assertTrue(!files[1].exists())
        assertTrue(files[2].exists())
        assertTrue(files[3].exists())
        assertTrue(files[4].exists())
    }
}
