package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.repository.ApiKeyRepository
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
import java.util.concurrent.TimeUnit

private const val TAG = "OpenRouterClient"
private const val OPENROUTER_CHAT_URL = "https://openrouter.ai/api/v1/chat/completions"

object OpenRouterClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val sharedPool = ConnectionPool(5, 5, TimeUnit.MINUTES)

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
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

    suspend fun testOpenRouterKey(
        rawKey: String,
        rawModel: String = ApiKeyRepository.DEFAULT_OPENROUTER_MODEL
    ): ApiKeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext ApiKeyTestResult(
                success = false,
                message = "Please enter an OpenRouter API key to test."
            )
        }
        val model = ApiKeyRepository.sanitizeFreeOpenRouterModel(rawModel)
        val payload = JSONObject().apply {
            put("model", model)
            put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", "You are Mars Jarvis."))
                    .put(JSONObject().put("role", "user").put("content", "Hello"))
            )
            put("max_tokens", 32)
        }

        val request = Request.Builder()
            .url(OPENROUTER_CHAT_URL)
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json")
            .header("HTTP-Referer", "https://marsjarvis.app")
            .header("X-Title", "Mars Jarvis")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val content = extractChatCompletionText(rawBody)
                    if (!content.isNullOrBlank()) {
                        ApiKeyTestResult(success = true, message = "Key is valid \u2713")
                    } else {
                        ApiKeyTestResult(
                            success = false,
                            message = "OpenRouter returned an empty response."
                        )
                    }
                } else {
                    val err = extractOpenRouterError(rawBody, response.code, response.message)
                    ApiKeyTestResult(success = false, message = err)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "OpenRouter key test failed", e)
            ApiKeyTestResult(
                success = false,
                message = e.localizedMessage ?: "Network error while contacting OpenRouter."
            )
        }
    }

    suspend fun generateCompletion(
        apiKey: String,
        model: String,
        systemPrompt: String?,
        userMessage: String,
        imageBitmap: Bitmap? = null,
        imageBitmaps: List<Bitmap> = emptyList(),
        maxTokens: Int = 2048
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val safeModel = ApiKeyRepository.sanitizeFreeOpenRouterModel(model)

        val messages = JSONArray()
        if (!systemPrompt.isNullOrBlank()) {
            messages.put(
                JSONObject()
                    .put("role", "system")
                    .put("content", systemPrompt)
            )
        }

        val allBitmaps = buildList {
            if (imageBitmap != null) add(imageBitmap)
            addAll(imageBitmaps)
        }

        if (allBitmaps.isNotEmpty()) {
            val contentParts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", userMessage))
            allBitmaps.forEach { bmp ->
                val dataUrl = "data:image/jpeg;base64,${encodeBitmapJpegBase64(bmp, maxDim = if (allBitmaps.size > 1) 720 else 1024)}"
                contentParts.put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", dataUrl))
                )
            }
            messages.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", contentParts)
            )
        } else {
            messages.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", userMessage)
            )
        }

        val payload = JSONObject().apply {
            put("model", safeModel)
            put("messages", messages)
            put("max_tokens", maxTokens)
        }

        val request = Request.Builder()
            .url(OPENROUTER_CHAT_URL)
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json")
            .header("HTTP-Referer", "https://marsjarvis.app")
            .header("X-Title", "Mars Jarvis")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (response.isSuccessful) {
                val text = extractChatCompletionText(rawBody).orEmpty()
                if (text.isBlank()) {
                    throw IllegalStateException("OpenRouter returned an empty response.")
                }
                return@withContext text.trim()
            } else {
                val err = extractOpenRouterError(rawBody, response.code, response.message)
                throw IllegalStateException(err)
            }
        }
    }

    suspend fun streamCompletion(
        apiKey: String,
        model: String,
        systemPrompt: String?,
        userMessage: String,
        imageBitmap: Bitmap? = null,
        imageBitmaps: List<Bitmap> = emptyList(),
        maxTokens: Int = 2048,
        onToken: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val safeModel = ApiKeyRepository.sanitizeFreeOpenRouterModel(model)

        val messages = JSONArray()
        if (!systemPrompt.isNullOrBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        val allBitmaps = buildList {
            if (imageBitmap != null) add(imageBitmap)
            addAll(imageBitmaps)
        }
        if (allBitmaps.isNotEmpty()) {
            val contentParts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", userMessage))
            allBitmaps.forEach { bmp ->
                val dataUrl = "data:image/jpeg;base64,${encodeBitmapJpegBase64(bmp, maxDim = if (allBitmaps.size > 1) 720 else 1024)}"
                contentParts.put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", dataUrl))
                )
            }
            messages.put(JSONObject().put("role", "user").put("content", contentParts))
        } else {
            messages.put(JSONObject().put("role", "user").put("content", userMessage))
        }

        val payload = JSONObject().apply {
            put("model", safeModel)
            put("messages", messages)
            put("max_tokens", maxTokens)
            put("stream", true)
        }

        val request = Request.Builder()
            .url(OPENROUTER_CHAT_URL)
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("HTTP-Referer", "https://marsjarvis.app")
            .header("X-Title", "Mars Jarvis")
            .post(payload.toString().toRequestBody(jsonMediaType))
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
                    val err = extractOpenRouterError(rawBody, response.code, response.message)
                    throw IllegalStateException(err)
                }
                val reader = response.body?.charStream()?.buffered(256)
                    ?: throw IllegalStateException("OpenRouter returned an empty stream.")
                while (isActive) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data.isEmpty() || data.startsWith(":")) continue
                    if (data == "[DONE]") break
                    val delta = runCatching {
                        val root = JSONObject(data)
                        val choices = root.optJSONArray("choices") ?: return@runCatching ""
                        if (choices.length() == 0) return@runCatching ""
                        val deltaObj = choices.optJSONObject(0)?.optJSONObject("delta") ?: return@runCatching ""
                        deltaObj.optString("content", "")
                    }.getOrDefault("")
                    if (delta.isNotEmpty()) {
                        accumulated.append(delta)
                        onToken(delta)
                    }
                }
                if (!isActive) throw CancellationException("OpenRouter stream cancelled")
                val full = accumulated.toString().trim()
                if (full.isBlank()) {
                    throw IllegalStateException("OpenRouter stream returned an empty response.")
                }
                return@withContext full
            }
        } catch (e: CancellationException) {
            runCatching { call.cancel() }
            throw e
        } catch (e: Exception) {
            if (!isActive) throw CancellationException("OpenRouter stream cancelled", e)
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun encodeBitmapJpegBase64(bitmap: Bitmap, maxDim: Int = 1024): String {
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
        scaled.compress(Bitmap.CompressFormat.JPEG, if (maxDim < 900) 72 else 78, stream)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    private fun extractChatCompletionText(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        val root = JSONObject(rawBody)
        val choices = root.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val first = choices.optJSONObject(0) ?: return null
        val message = first.optJSONObject("message") ?: return null
        return message.optString("content", "").takeIf { it.isNotBlank() }
    }

    private fun extractOpenRouterError(rawBody: String, code: Int, httpMessage: String): String {
        val parsed = runCatching {
            val root = JSONObject(rawBody)
            val errObj = root.optJSONObject("error")
            val msg = errObj?.optString("message")?.trim().orEmpty()
            val rawMeta = errObj?.optJSONObject("metadata")?.optString("raw")?.trim().orEmpty()
            val cleanMeta = if (rawMeta.startsWith("{")) {
                runCatching {
                    JSONObject(rawMeta).optJSONObject("error")?.optString("message")?.trim().orEmpty()
                        .ifBlank { JSONObject(rawMeta).optString("message").trim() }
                }.getOrDefault("")
            } else {
                rawMeta
            }.take(120)
            when {
                cleanMeta.isNotBlank() && !cleanMeta.equals(msg, ignoreCase = true) && msg.equals("Provider returned error", ignoreCase = true) ->
                    "AI provider error: $cleanMeta"
                cleanMeta.isNotBlank() && msg.isNotBlank() && !msg.contains(cleanMeta, ignoreCase = true) ->
                    "$msg — $cleanMeta"
                msg.isNotBlank() -> msg
                else -> ""
            }
        }.getOrNull()
        return if (!parsed.isNullOrBlank()) {
            parsed
        } else {
            "HTTP $code ${httpMessage.ifBlank { "OpenRouter Error" }}"
        }
    }
}
