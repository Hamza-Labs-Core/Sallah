package com.copyimage.share.history

import com.copyimage.share.cache.ClipboardCacheManager
import com.copyimage.share.image.ImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClipboardHistoryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `pinned entries survive pruning while excess unpinned entries are removed`() {
        val cacheDir = tempFolder.newFolder("hist_cache")
        val cache = ClipboardCacheManager(cacheDir, maxEntries = 20)
        val repo = ClipboardHistoryRepository(cacheDir, maxUnpinnedEntries = 2)

        val f1 = cache.saveBytesAtomic(byteArrayOf(1, 2), "png", nowMs = 1_000L)
        val e1 = repo.recordCopy(f1, ImageFormat.PNG, 100, 100, "Share Menu", nowMs = 1_000L)
        repo.togglePin(e1.id)

        val f2 = cache.saveBytesAtomic(byteArrayOf(3, 4), "jpg", nowMs = 2_000L)
        val e2 = repo.recordCopy(f2, ImageFormat.JPEG, 200, 200, "Photo Picker", nowMs = 2_000L)

        val f3 = cache.saveBytesAtomic(byteArrayOf(5, 6), "png", nowMs = 3_000L)
        val e3 = repo.recordCopy(f3, ImageFormat.PNG, 300, 300, "Share Menu", nowMs = 3_000L)

        val f4 = cache.saveBytesAtomic(byteArrayOf(7, 8), "png", nowMs = 4_000L)
        val e4 = repo.recordCopy(f4, ImageFormat.PNG, 400, 400, "Share Menu", nowMs = 4_000L)

        val list = repo.entries.value
        // Pinned e1 + 2 newest unpinned (e4, e3)
        assertEquals(3, list.size)
        assertEquals(e1.id, list[0].id)
        assertTrue(list[0].isPinned)
        assertTrue(f1.exists())
        assertFalse("Oldest unpinned entry should be pruned", f2.exists())
        assertEquals(listOf(e1.id, e4.id, e3.id), list.map { it.id })

        // Verify persistence across fresh repository reload
        val reloaded = ClipboardHistoryRepository(cacheDir, maxUnpinnedEntries = 2)
        assertEquals(3, reloaded.entries.value.size)
        assertTrue(reloaded.entries.value[0].isPinned)
    }

    @Test
    fun `clearUnpinned keeps pinned items and clearAll wipes everything`() {
        val cacheDir = tempFolder.newFolder("hist_clear")
        val cache = ClipboardCacheManager(cacheDir, maxEntries = 20)
        val repo = ClipboardHistoryRepository(cacheDir, maxUnpinnedEntries = 10)

        val f1 = cache.saveBytesAtomic(byteArrayOf(1), "png", nowMs = 100L)
        val e1 = repo.recordCopy(f1, ImageFormat.PNG, nowMs = 100L)
        repo.togglePin(e1.id)

        val f2 = cache.saveBytesAtomic(byteArrayOf(2), "png", nowMs = 200L)
        repo.recordCopy(f2, ImageFormat.PNG, nowMs = 200L)

        val removedUnpinned = repo.clearUnpinned()
        assertEquals(1, removedUnpinned)
        assertEquals(1, repo.entries.value.size)
        assertTrue(f1.exists())
        assertFalse(f2.exists())

        val removedAll = repo.clearAll()
        assertEquals(1, removedAll)
        assertEquals(0, repo.entries.value.size)
        assertFalse(f1.exists())
    }
}
