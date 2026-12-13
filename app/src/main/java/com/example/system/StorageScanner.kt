package com.example.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class StorageScanResult(
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
    val usedPercent: Int,
    val cacheBytes: Long,
    val largeVideoCount: Int,
    val largeVideoBytes: Long,
    val oldDownloadCount: Int,
    val oldDownloadBytes: Long,
    val summarySpeech: String,
    val summaryCard: String,
    val scannedAt: Long = System.currentTimeMillis()
)

class StorageScanner(private val context: Context) {

    fun hasStorageReadPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VIDEO
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    suspend fun scanStorage(
        onProgress: suspend (Int, String) -> Unit
    ): StorageScanResult = withContext(Dispatchers.IO) {
        onProgress(10, "Scanning your storage... 10%...")
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalBytes = stat.totalBytes.coerceAtLeast(1L)
        val freeBytes = stat.availableBytes.coerceAtLeast(0L)
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)
        val usedPercent = ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
            .toInt()
            .coerceIn(0, 100)

        kotlinx.coroutines.delay(240L)
        onProgress(35, "Scanning your storage... 35%...")
        val appCacheBytes = computeAppAndJunkCacheBytes()

        kotlinx.coroutines.delay(240L)
        onProgress(65, "Scanning your storage... 65%...")
        val (largeVideoCount, largeVideoBytes) = scanLargeVideos()

        kotlinx.coroutines.delay(240L)
        onProgress(88, "Scanning your storage... 88%...")
        val (oldDownloadCount, oldDownloadBytes) = scanOldDownloads()

        kotlinx.coroutines.delay(180L)
        onProgress(100, "Scanning your storage... 100%...")

        val cacheFormatted = formatSize(appCacheBytes)
        val freeFormatted = formatSize(freeBytes)
        val videoNote = if (largeVideoCount > 0) {
            " and $largeVideoCount large video${if (largeVideoCount == 1) "" else "s"} (${formatSize(largeVideoBytes)})"
        } else {
            ""
        }
        val downloadNote = if (oldDownloadCount > 0) {
            ", plus $oldDownloadCount old download${if (oldDownloadCount == 1) "" else "s"} (${formatSize(oldDownloadBytes)})"
        } else {
            ""
        }

        val speech = "Your storage is $usedPercent% full with $freeFormatted free. " +
            "I found $cacheFormatted of cached data$videoNote$downloadNote. " +
            "Would you like me to clear cached space or leave it?"

        val card = "Your storage is $usedPercent% full ($freeFormatted free). " +
            "Found $cacheFormatted cache$videoNote$downloadNote. Clear cache now?"

        StorageScanResult(
            totalBytes = totalBytes,
            freeBytes = freeBytes,
            usedBytes = usedBytes,
            usedPercent = usedPercent,
            cacheBytes = appCacheBytes,
            largeVideoCount = largeVideoCount,
            largeVideoBytes = largeVideoBytes,
            oldDownloadCount = oldDownloadCount,
            oldDownloadBytes = oldDownloadBytes,
            summarySpeech = speech,
            summaryCard = card
        )
    }

    suspend fun clearSafeCacheOnly(): Long = withContext(Dispatchers.IO) {
        var cleared = 0L
        val dirs = buildList {
            add(context.cacheDir)
            add(context.codeCacheDir)
            context.externalCacheDir?.let { add(it) }
            context.externalCacheDirs?.forEach { if (it != null) add(it) }
        }.distinctBy { it.absolutePath }

        dirs.forEach { dir ->
            cleared += deleteDirectoryContentsSafely(dir)
        }
        cleared
    }

    private fun computeAppAndJunkCacheBytes(): Long {
        var bytes = 0L
        val dirs = buildList {
            add(context.cacheDir)
            add(context.codeCacheDir)
            context.externalCacheDir?.let { add(it) }
            context.externalCacheDirs?.forEach { if (it != null) add(it) }
        }.distinctBy { it.absolutePath }

        dirs.forEach { dir ->
            bytes += folderSize(dir)
        }
        return bytes
    }

    private fun scanLargeVideos(): Pair<Int, Long> {
        if (!hasStorageReadPermission()) return 0 to 0L
        var count = 0
        var total = 0L
        val minVideoBytes = 35L * 1024L * 1024L
        runCatching {
            val projection = arrayOf(MediaStore.Video.Media.SIZE)
            val selection = "${MediaStore.Video.Media.SIZE} >= ?"
            val args = arrayOf(minVideoBytes.toString())
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                "${MediaStore.Video.Media.SIZE} DESC"
            )?.use { cursor ->
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                while (cursor.moveToNext()) {
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size >= minVideoBytes) {
                        count++
                        total += size
                    }
                }
            }
        }
        return count to total
    }

    private fun scanOldDownloads(): Pair<Int, Long> {
        if (!hasStorageReadPermission()) return 0 to 0L
        var count = 0
        var total = 0L
        val thirtyDaysMs = 30L * 24L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - thirtyDaysMs
        runCatching {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (downloadsDir != null && downloadsDir.exists() && downloadsDir.isDirectory) {
                downloadsDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.lastModified() < cutoff) {
                        count++
                        total += file.length()
                    }
                }
            }
        }
        return count to total
    }

    private fun folderSize(file: File?): Long {
        if (file == null || !file.exists()) return 0L
        if (file.isFile) return file.length()
        var sum = 0L
        file.listFiles()?.forEach { child ->
            sum += folderSize(child)
        }
        return sum
    }

    private fun deleteDirectoryContentsSafely(dir: File?): Long {
        if (dir == null || !dir.exists() || !dir.isDirectory) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            freed += deleteFileOrDir(child)
        }
        return freed
    }

    private fun deleteFileOrDir(target: File): Long {
        var bytes = 0L
        if (target.isDirectory) {
            target.listFiles()?.forEach { child ->
                bytes += deleteFileOrDir(child)
            }
            target.delete()
        } else {
            val len = target.length()
            if (target.delete()) {
                bytes += len
            }
        }
        return bytes
    }

    companion object {
        fun formatSize(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
            val gb = mb / 1024.0
            return String.format(Locale.US, "%.2f GB", gb)
        }
    }
}
