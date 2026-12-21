package com.example.ai

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val IMG_GEN_TAG = "MarsImageGenerator"
private const val POLLINATIONS_TIMEOUT_SEC = 25L
private const val PICSUM_TIMEOUT_SEC = 15L
const val PLACEHOLDER_FALLBACK_NOTE = "Pollinations was down, here is placeholder"

sealed interface ImageGenUiState {
    data object Idle : ImageGenUiState
    data class Generating(
        val prompt: String,
        val progressPercent: Int,
        val statusText: String
    ) : ImageGenUiState

    data class Success(
        val prompt: String,
        val bitmap: Bitmap,
        val filePath: String,
        val uri: Uri?,
        val fileName: String,
        val isPlaceholder: Boolean = false,
        val statusNote: String? = null
    ) : ImageGenUiState

    data class Error(
        val prompt: String,
        val reason: String
    ) : ImageGenUiState
}

data class GeneratedImageResult(
    val success: Boolean,
    val prompt: String,
    val bitmap: Bitmap? = null,
    val uri: Uri? = null,
    val filePath: String = "",
    val fileName: String = "",
    val fileExists: Boolean = false,
    val usedPlaceholder: Boolean = false,
    val statusNote: String? = null,
    val error: String? = null
)

/**
 * Free, zero-billing, zero-Firebase image generation via direct HTTP GET requests.
 * - Optional Custom Image API URL (configured in Settings > Image Settings).
 * - Primary: Pollinations.ai (https://image.pollinations.ai/prompt/{prompt}) — no API key required.
 * - Backup: Picsum placeholder (https://picsum.photos/seed/{prompt}/1024/1024) with honest notice.
 * Saves verified JPEG bytes to Pictures/Mars/mars_image_<timestamp>.jpg via MediaStore.
 */
object MarsImageGenerator {

    private val primaryClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12L, TimeUnit.SECONDS)
            .readTimeout(POLLINATIONS_TIMEOUT_SEC, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val backupClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10L, TimeUnit.SECONDS)
            .readTimeout(PICSUM_TIMEOUT_SEC, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun encodePrompt(prompt: String): String {
        return URLEncoder.encode(prompt.trim(), "UTF-8").replace("+", "%20")
    }

    fun buildPollinationsUrl(prompt: String): String {
        val encoded = encodePrompt(prompt)
        return "https://image.pollinations.ai/prompt/$encoded?width=1024&height=1024&nologo=true"
    }

    fun buildPicsumBackupUrl(prompt: String): String {
        val seed = encodePrompt(prompt.lowercase(Locale.US).take(64).ifBlank { "mars" })
        return "https://picsum.photos/seed/$seed/1024/1024"
    }

    fun buildCustomImageUrl(templateOrBase: String, prompt: String): String? {
        val clean = templateOrBase.trim()
        if (clean.isBlank()) return null
        if (!clean.startsWith("http://", ignoreCase = true) &&
            !clean.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val encoded = encodePrompt(prompt)
        return when {
            clean.contains("{prompt}") -> clean.replace("{prompt}", encoded)
            clean.endsWith("/") || clean.endsWith("=") || clean.endsWith("?") -> "$clean$encoded"
            clean.contains("?") -> "$clean&prompt=$encoded"
            else -> "$clean/$encoded"
        }
    }

    fun hasSavePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            true // MediaStore insert into Pictures/Mars needs zero storage permission on API 29+
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    suspend fun generateAndSave(
        context: Context,
        prompt: String,
        customApiUrl: String = "",
        onStatus: (progressPercent: Int, statusText: String) -> Unit = { _, _ -> }
    ): GeneratedImageResult = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) {
            return@withContext GeneratedImageResult(
                success = false,
                prompt = "",
                error = "Empty image prompt."
            )
        }

        if (!hasSavePermission(context)) {
            return@withContext GeneratedImageResult(
                success = false,
                prompt = cleanPrompt,
                error = "Storage permission is required on Android 9 or older to save to Pictures/Mars."
            )
        }

        var usedPlaceholder = false
        var statusNote: String? = null
        var generatedBitmap: Bitmap? = null
        var primaryFailureReason: String? = null

        val customUrl = buildCustomImageUrl(customApiUrl, cleanPrompt)
        if (customUrl != null) {
            onStatus(25, "Generating via Custom Image API...")
            val customAttempt = fetchBitmapFromUrl(primaryClient, customUrl)
            if (customAttempt.bitmap != null) {
                generatedBitmap = customAttempt.bitmap
                statusNote = "Generated via custom API"
            } else {
                primaryFailureReason = customAttempt.error ?: "Custom Image API failed"
                Log.w(IMG_GEN_TAG, "Custom API failed ($primaryFailureReason); trying Pollinations.ai")
            }
        }

        if (generatedBitmap == null) {
            onStatus(35, "Generating via Pollinations.ai (free)...")
            val pollinationsUrl = buildPollinationsUrl(cleanPrompt)
            val pollinationsAttempt = fetchBitmapFromUrl(primaryClient, pollinationsUrl)
            if (pollinationsAttempt.bitmap != null) {
                generatedBitmap = pollinationsAttempt.bitmap
            } else {
                primaryFailureReason = pollinationsAttempt.error ?: "Pollinations.ai unavailable"
                Log.w(IMG_GEN_TAG, "Pollinations failed ($primaryFailureReason); falling back to Picsum placeholder")
            }
        }

        if (generatedBitmap == null) {
            onStatus(55, "$PLACEHOLDER_FALLBACK_NOTE...")
            val picsumUrl = buildPicsumBackupUrl(cleanPrompt)
            val backupAttempt = fetchBitmapFromUrl(backupClient, picsumUrl)
            if (backupAttempt.bitmap != null) {
                generatedBitmap = backupAttempt.bitmap
                usedPlaceholder = true
                statusNote = PLACEHOLDER_FALLBACK_NOTE
            } else {
                val backupError = backupAttempt.error ?: "Backup image service unavailable"
                val finalErr = if (!primaryFailureReason.isNullOrBlank()) {
                    "Image download failed ($primaryFailureReason; backup: $backupError)."
                } else {
                    backupError
                }
                return@withContext GeneratedImageResult(
                    success = false,
                    prompt = cleanPrompt,
                    error = finalErr
                )
            }
        }

        val finalBitmap = generatedBitmap
            ?: return@withContext GeneratedImageResult(
                success = false,
                prompt = cleanPrompt,
                error = "Could not decode downloaded image."
            )

        onStatus(80, "Saving to Pictures/Mars...")

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "mars_image_$timestamp.jpg"
        val saveOutcome = saveJpegToPicturesMars(context, finalBitmap, fileName)
        if (!saveOutcome.fileExists) {
            return@withContext GeneratedImageResult(
                success = false,
                prompt = cleanPrompt,
                bitmap = finalBitmap,
                usedPlaceholder = usedPlaceholder,
                statusNote = statusNote,
                error = saveOutcome.error ?: "Could not save image to Pictures/Mars."
            )
        }

        val doneMsg = if (usedPlaceholder) {
            "$PLACEHOLDER_FALLBACK_NOTE — saved to Pictures/Mars/$fileName"
        } else {
            "Done — saved to Pictures/Mars/$fileName"
        }
        onStatus(100, doneMsg)
        GeneratedImageResult(
            success = true,
            prompt = cleanPrompt,
            bitmap = finalBitmap,
            uri = saveOutcome.uri,
            filePath = saveOutcome.displayPath,
            fileName = fileName,
            fileExists = true,
            usedPlaceholder = usedPlaceholder,
            statusNote = statusNote
        )
    }

    private data class FetchOutcome(
        val bitmap: Bitmap? = null,
        val error: String? = null
    )

    private fun fetchBitmapFromUrl(client: OkHttpClient, url: String): FetchOutcome {
        return try {
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "image/*")
                .header("User-Agent", "MarsJarvis/1.0 (Android)")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return FetchOutcome(error = "HTTP ${response.code}")
                }
                val bytes = response.body?.bytes()
                if (bytes == null || bytes.isEmpty()) {
                    return FetchOutcome(error = "Empty image response")
                }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return FetchOutcome(error = "Unreadable image bytes")
                FetchOutcome(bitmap = decoded)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = friendlyHttpError(e)
            FetchOutcome(error = msg)
        }
    }

    private data class SaveOutcome(
        val uri: Uri?,
        val displayPath: String,
        val fileExists: Boolean,
        val error: String? = null
    )

    private fun saveJpegToPicturesMars(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): SaveOutcome {
        return try {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, baos)
            val jpegBytes = baos.toByteArray()
            if (jpegBytes.isEmpty()) {
                return SaveOutcome(null, "", false, "Encoded JPEG image was empty.")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Mars")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return SaveOutcome(null, "", false, "MediaStore could not create image entry.")

                val wrote = resolver.openOutputStream(uri)?.use { out ->
                    out.write(jpegBytes)
                    out.flush()
                    true
                } ?: false

                if (!wrote) {
                    runCatching { resolver.delete(uri, null, null) }
                    return SaveOutcome(null, "", false, "Failed writing JPEG bytes to MediaStore.")
                }

                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                val verifiedSize = runCatching {
                    resolver.query(uri, arrayOf(MediaStore.Images.Media.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getLong(0) else 0L
                    } ?: 0L
                }.getOrDefault(jpegBytes.size.toLong())

                SaveOutcome(
                    uri = uri,
                    displayPath = "Pictures/Mars/$fileName",
                    fileExists = verifiedSize > 0L,
                    error = if (verifiedSize > 0L) null else "Saved image file reported 0 bytes."
                )
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Mars"
                )
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { it.write(jpegBytes) }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outFile.absolutePath),
                    arrayOf("image/jpeg"),
                    null
                )
                val exists = outFile.exists() && outFile.length() > 0L
                SaveOutcome(
                    uri = Uri.fromFile(outFile),
                    displayPath = outFile.absolutePath,
                    fileExists = exists,
                    error = if (exists) null else "File missing after save."
                )
            }
        } catch (e: Exception) {
            SaveOutcome(null, "", false, (e.localizedMessage ?: e.message ?: "Save failed").take(100))
        }
    }

    private fun friendlyHttpError(e: Exception): String {
        val raw = (e.localizedMessage ?: e.message ?: "Unknown network error").trim()
        val lower = raw.lowercase(Locale.US)
        return when {
            lower.contains("timeout") -> "Request timed out"
            lower.contains("unable to resolve") || lower.contains("no address") || lower.contains("network") ->
                "No internet connection"
            else -> raw.take(90)
        }
    }
}
