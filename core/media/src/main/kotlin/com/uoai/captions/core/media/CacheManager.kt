package com.uoai.captions.core.media

import android.content.Context
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages temporary audio, chunk, and export artifacts strictly inside context.cacheDir
 * (BRD §22 / System Design §5).
 */
@Singleton
class CacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val jobsRoot: File
        get() = File(context.cacheDir, "jobs").apply { mkdirs() }

    private val thumbnailsRoot: File
        get() = File(context.cacheDir, "thumbnails").apply { mkdirs() }

    private val exportsRoot: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    fun jobDir(projectId: String): File =
        File(jobsRoot, projectId).apply { mkdirs() }

    fun extractedAudioFile(projectId: String): File =
        File(jobDir(projectId), "extracted_16k_mono.wav")

    fun chunkFile(projectId: String, chunkIndex: Int): File {
        val dir = File(jobDir(projectId), "chunks").apply { mkdirs() }
        return File(dir, "chunk_%04d.wav".format(chunkIndex))
    }

    fun thumbnailFile(projectId: String): File =
        File(thumbnailsRoot, "$projectId.jpg")

    fun exportTempFile(fileName: String): File =
        File(exportsRoot, fileName)

    fun cleanupJob(projectId: String) {
        val dir = File(jobsRoot, projectId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    fun deleteProjectAssets(projectId: String) {
        cleanupJob(projectId)
        val thumb = File(thumbnailsRoot, "$projectId.jpg")
        if (thumb.exists()) thumb.delete()
    }

    /**
     * Startup sweep deleting any temporary job or export cache directory/file older than [maxAgeMs]
     * (default 24 hours per BRD §22).
     */
    fun sweepStaleCaches(maxAgeMs: Long = DEFAULT_STALE_AGE_MS): Long {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var freed = 0L
        listOf(jobsRoot, exportsRoot).forEach { root ->
            root.listFiles()?.forEach { child ->
                if (child.lastModified() < cutoff) {
                    freed += directorySize(child)
                    child.deleteRecursively()
                }
            }
        }
        return freed
    }

    fun clearAllTemporaryCache(): Long {
        var freed = 0L
        listOf(jobsRoot, exportsRoot).forEach { root ->
            freed += directorySize(root)
            root.listFiles()?.forEach { it.deleteRecursively() }
        }
        return freed
    }

    fun calculateTemporaryCacheBytes(): Long =
        directorySize(jobsRoot) + directorySize(exportsRoot) + directorySize(thumbnailsRoot)

    fun availableStorageBytes(): Long = runCatching {
        val stat = StatFs(context.cacheDir.absolutePath)
        stat.availableBytes
    }.getOrDefault(0L)

    private fun directorySize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { directorySize(it) } ?: 0L
    }

    companion object {
        const val DEFAULT_STALE_AGE_MS = 24L * 60L * 60L * 1000L
    }
}
