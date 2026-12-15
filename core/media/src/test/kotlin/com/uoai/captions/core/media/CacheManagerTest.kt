package com.uoai.captions.core.media

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CacheManagerTest {

    @Test
    fun `cleans up job files and sweeps stale caches older than 24 hours`() {
        val tempCache = Files.createTempDirectory("cache_mgr_test").toFile()
        try {
            val ctx = mockk<Context>()
            every { ctx.cacheDir } returns tempCache

            val mgr = CacheManager(ctx)

            // Create active job files
            val activeAudio = mgr.extractedAudioFile("job-active")
            activeAudio.writeBytes(ByteArray(1024))
            assertTrue(activeAudio.exists())

            // Cleanup job-active
            mgr.cleanupJob("job-active")
            assertFalse(activeAudio.exists())

            // Create a fresh job dir and a stale (>25h) job dir
            val freshFile = mgr.extractedAudioFile("job-fresh").apply { writeBytes(ByteArray(512)) }
            val staleFile = mgr.extractedAudioFile("job-stale").apply { writeBytes(ByteArray(2048)) }
            val staleDir = mgr.jobDir("job-stale")
            val oldTimestamp = System.currentTimeMillis() - (25L * 60L * 60L * 1000L)
            staleFile.setLastModified(oldTimestamp)
            staleDir.setLastModified(oldTimestamp)

            val freed = mgr.sweepStaleCaches(CacheManager.DEFAULT_STALE_AGE_MS)
            assertEquals(2048L, freed)
            assertFalse("Stale directory should be swept", staleDir.exists())
            assertTrue("Fresh directory must remain untouched", freshFile.exists())

            // Manual full temporary cache clear
            val cleared = mgr.clearAllTemporaryCache()
            assertEquals(512L, cleared)
            assertFalse(freshFile.exists())
        } finally {
            tempCache.deleteRecursively()
        }
    }
}
