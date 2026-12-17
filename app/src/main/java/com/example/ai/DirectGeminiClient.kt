package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

private const val TAG = "DirectGeminiClient"
internal const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
internal const val PRIMARY_REST_MODEL = "gemini-3.5-flash-lite"
internal const val FALLBACK_REST_MODEL = "gemini-4-hydrogen"

data class ApiKeyTestResult(
    val success: Boolean,
    val message: String
)

object DirectGeminiClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val sharedPool = ConnectionPool(5, 5, TimeUnit.MINUTES)

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val streamHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun testApiKey(rawKey: String): ApiKeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext ApiKeyTestResult(
                success = false,
                message = "Please enter a Gemini API key to test."
            )
        }

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Hello"))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", 32)
            )
        }

        val request = Request.Builder()
            .url("$GEMINI_BASE_URL/$PRIMARY_REST_MODEL:generateContent")
            .header("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val text = extractTextFromResponse(rawBody)
                    if (text != null) {
                        ApiKeyTestResult(success = true, message = "Key is valid \u2713")
                    } else {
                        ApiKeyTestResult(
                            success = false,
                            message = "Unexpected empty response from Google Gemini."
                        )
                    }
                } else {
                    val googleErr = extractGoogleError(rawBody, response.code, response.message)
                    ApiKeyTestResult(success = false, message = googleErr)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "API key test request failed", e)
            ApiKeyTestResult(
                success = false,
                message = e.localizedMessage ?: "Network request failed while contacting Google."
            )
        }
    }

    suspend fun generateContentWithKey(
        apiKey: String,
        systemInstruction: String? = null,
        userText: String,
        imageBitmap: Bitmap? = null,
        imageBitmaps: List<Bitmap> = emptyList(),
        responseMimeType: String? = null,
        responseSchemaJson: JSONObject? = null,
        maxOutputTokens: Int = 2048
    ): String = withContext(Dispatchers.IO) {
        val parts = JSONArray()
        val allBitmaps = buildList {
            if (imageBitmap != null) add(imageBitmap)
            addAll(imageBitmaps)
        }
        allBitmaps.forEach { bmp ->
            val encoded = encodeBitmapJpegBase64(bmp, maxDim = if (allBitmaps.size > 1) 768 else 1280)
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", encoded)
                    }
                )
            )
        }
        parts.put(JSONObject().put("text", userText))

        val payload = JSONObject().apply {
            if (!systemInstruction.isNullOrBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
            }
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", parts)
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("maxOutputTokens", maxOutputTokens)
                    if (!responseMimeType.isNullOrBlank()) {
                        put("responseMimeType", responseMimeType)
                    }
                    if (responseSchemaJson != null) {
                        put("responseSchema", responseSchemaJson)
                    }
                }
            )
        }

        val modelsToTry = listOf(PRIMARY_REST_MODEL, FALLBACK_REST_MODEL)
        var lastError: Exception? = null

        for ((idx, modelName) in modelsToTry.withIndex()) {
            val request = Request.Builder()
                .url("$GEMINI_BASE_URL/$modelName:generateContent")
                .header("x-goog-api-key", apiKey.trim())
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            try {
                httpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val extracted = extractTextFromResponse(rawBody).orEmpty()
                        return@withContext if (responseMimeType == "application/json") {
                            stripJsonFences(extracted)
                        } else {
                            extracted
                        }
                    }
                    val googleErr = extractGoogleError(rawBody, response.code, response.message)
                    val transient = response.code == 429 || response.code == 503 || response.code == 504
                    if (transient && idx < modelsToTry.lastIndex) {
                        Log.w(TAG, "Model $modelName returned HTTP ${response.code}; falling back")
                    } else {
                        throw IllegalStateException(googleErr)
                    }
                }
            } catch (e: SocketTimeoutException) {
                lastError = e
                if (idx == modelsToTry.lastIndex) throw e
                Log.w(TAG, "Model $modelName timed out; falling back", e)
            } catch (e: IOException) {
                lastError = e
                if (idx == modelsToTry.lastIndex) throw e
            }
        }

        throw lastError ?: IllegalStateException("Gemini API request failed.")
    }

    suspend fun streamGenerateContentWithKey(
        apiKey: String,
        systemInstruction: String? = null,
        userText: String,
        imageBitmap: Bitmap? = null,
        imageBitmaps: List<Bitmap> = emptyList(),
        maxOutputTokens: Int = 2048,
        onToken: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val parts = JSONArray()
        val allBitmaps = buildList {
            if (imageBitmap != null) add(imageBitmap)
            addAll(imageBitmaps)
        }
        allBitmaps.forEach { bmp ->
            val encoded = encodeBitmapJpegBase64(bmp, maxDim = if (allBitmaps.size > 1) 768 else 1280)
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", encoded)
                    }
                )
            )
        }
        parts.put(JSONObject().put("text", userText))

        val payload = JSONObject().apply {
            if (!systemInstruction.isNullOrBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
            }
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", parts)
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", maxOutputTokens)
            )
        }

        val modelsToTry = listOf(PRIMARY_REST_MODEL, FALLBACK_REST_MODEL)
        var lastError: Exception? = null
        val payloadBytes = payload.toString()

        for ((idx, modelName) in modelsToTry.withIndex()) {
            val request = Request.Builder()
                .url("$GEMINI_BASE_URL/$modelName:streamGenerateContent?alt=sse")
                .header("x-goog-api-key", apiKey.trim())
                .header("Accept", "text/event-stream")
                .post(payloadBytes.toRequestBody(jsonMediaType))
                .build()
            val call = streamHttpClient.newCall(request)
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
                if (it != null) runCatching { call.cancel() }
            }
            val accumulated = StringBuilder()
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val rawBody = response.body?.string().orEmpty()
                        val googleErr = extractGoogleError(rawBody, response.code, response.message)
                        val transient = response.code == 429 || response.code == 503 || response.code == 504
                        if (transient && idx < modelsToTry.lastIndex) {
                            Log.w(TAG, "Stream model $modelName returned HTTP ${response.code}; falling back")
                            return@use
                        }
                        throw IllegalStateException(googleErr)
                    }
                    val source = response.body?.charStream()?.buffered(256)
                        ?: throw IllegalStateException("Empty Gemini stream body.")
                    while (isActive) {
                        val line = source.readLine() ?: break
                        val trimmed = line.trim()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue
                        val delta = runCatching { extractTextFromResponse(data) }.getOrNull().orEmpty()
                        if (delta.isNotEmpty()) {
                            accumulated.append(delta)
                            onToken(delta)
                        }
                    }
                    if (!isActive) throw CancellationException("Gemini stream cancelled")
                    val full = accumulated.toString()
                    if (full.isNotBlank()) return@withContext full
                    throw IllegalStateException("Gemini stream returned empty response.")
                }
            } catch (e: CancellationException) {
                runCatching { call.cancel() }
                throw e
            } catch (e: Exception) {
                if (!isActive) throw CancellationException("Gemini stream cancelled", e)
                lastError = e
                // If tokens were already emitted, return partial/rethrow without restarting silently mid-sentence
                if (accumulated.isNotEmpty()) throw e
                if (idx == modelsToTry.lastIndex) throw e
                Log.w(TAG, "Stream model $modelName failed; trying fallback", e)
            } finally {
                cancelHandle?.dispose()
            }
        }
        throw lastError ?: IllegalStateException("Gemini streaming request failed.")
    }

    private fun encodeBitmapJpegBase64(bitmap: Bitmap, maxDim: Int = 1280): String {
        val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            val scale = minOf(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, if (maxDim < 1000) 74 else 82, stream)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    private fun extractTextFromResponse(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        val root = JSONObject(rawBody)
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val first = candidates.optJSONObject(0) ?: return null
        val content = first.optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) sb.append(text)
        }
        return sb.toString()
    }

    private fun extractGoogleError(rawBody: String, code: Int, httpMessage: String): String {
        val parsed = runCatching {
            val obj = JSONObject(rawBody)
            obj.optJSONObject("error")?.optString("message")?.trim()
        }.getOrNull()
        return if (!parsed.isNullOrBlank()) {
            parsed
        } else {
            "HTTP $code ${httpMessage.ifBlank { "Error" }}"
        }
    }

    private fun stripJsonFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }
}
