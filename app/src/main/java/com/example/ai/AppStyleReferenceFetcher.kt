package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

data class FetchedStyleReference(
    val query: String,
    val bitmaps: List<Bitmap>,
    val sourceSummary: String
)

/**
 * Detects when a UI Rebuild prompt references any external app, brand, or platform style
 * (e.g. "ChatGPT", "TikTok style", "WhatsApp", "Gemini", "Spotify UI", "Windows 95", etc.)
 * and fetches real online screenshots so Mars Jarvis can visually scan and rebuild the layout.
 */
object AppStyleReferenceFetcher {
    private const val TAG = "AppStyleRefFetcher"
    private const val MAX_IMAGE_BYTES = 2_500_000
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val explicitAppPattern = Regex(
        """(?i)(?:look\s+like|looks\s+like|styled?\s+(?:like|as|after)|inspired\s+by|rebuild\s+(?:like|as|into)|copy|clone|match|recreate|replicate|mimic|turn\s+into|transform\s+into|build\s+like)\s+(?:the\s+|a\s+|an\s+)?([A-Za-z0-9][A-Za-z0-9 +._'-]{1,34})"""
    )
    private val trailingStylePattern = Regex(
        """(?i)(?:^|\b)([A-Za-z0-9][A-Za-z0-9 +._'-]{1,28})\s+(?:style|ui|ux|theme|layout|interface|design|home\s*screen|app\s*ui|look|vibe|mode)\b"""
    )

    private val genericWords = setOf(
        "dark", "light", "black", "white", "gold", "yellow", "blue", "red", "green", "purple",
        "pink", "orange", "cyan", "neon", "glass", "frosted", "minimal", "minimalist", "modern",
        "clean", "sleek", "simple", "flat", "soft", "sharp", "round", "rounded", "bold", "retro",
        "futuristic", "luxury", "premium", "cyber", "cyberpunk", "pastel", "matte", "gradient",
        "transparent", "translucent", "bright", "warm", "cool", "cozy", "elegant", "pro", "custom",
        "mars", "jarvis", "mars jarvis", "app", "home", "ui", "ux", "theme", "style", "layout",
        "exact", "same", "this", "that", "it", "me", "my", "new", "make", "build", "rebuild",
        "change", "transform", "uploaded", "reference", "photo", "image", "video", "screenshot"
    )

    private val skippedHosts = listOf(
        "shutterstock.", "gettyimages.", "istockphoto.", "alamy.", "depositphotos.",
        "123rf.", "dreamstime.", "vecteezy.", "flaticon.", "iconfinder."
    )

    private val deprioritizedConceptHosts = listOf(
        "behance.", "dribbble.", "freepik.", "pinterest.", "pinimg.",
        "deviantart.", "artstation.", "mockupworld.", "uplabs.", "figma."
    )

    fun detectAppStyleQuery(rawPrompt: String): String? {
        val prompt = rawPrompt.trim()
        if (prompt.isBlank()) return null

        val explicitMatch = explicitAppPattern.find(prompt)?.groupValues?.getOrNull(1)
            ?.let { cleanCandidate(it) }
        if (!explicitMatch.isNullOrBlank() && isLikelyNamedStyle(explicitMatch)) {
            return explicitMatch
        }

        val trailingMatch = trailingStylePattern.find(prompt)?.groupValues?.getOrNull(1)
            ?.let { cleanCandidate(it) }
        if (!trailingMatch.isNullOrBlank() && isLikelyNamedStyle(trailingMatch)) {
            return trailingMatch
        }

        // Handle short bare names like "Gemini", "ChatGPT", "TikTok", "WhatsApp", "Spotify"
        val words = prompt.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size in 1..3) {
            val cleaned = cleanCandidate(prompt)
            if (cleaned.isNotBlank() && isLikelyNamedStyle(cleaned)) {
                return cleaned
            }
        }
        return null
    }

    private fun cleanCandidate(raw: String): String {
        var c = raw.trim().trimEnd('.', ',', '!', '?', ':', ';')
        val trailingStop = Regex("""(?i)\s+(?:style|ui|ux|theme|layout|interface|design|app|screen|with|and|but|colors?|dark|light|exact|please|version|mode|vibe|home|pls)$""")
        repeat(3) {
            c = c.replace(trailingStop, "").trim()
        }
        val leadingStop = Regex("""(?i)^(?:make|build|rebuild|use|like|the|a|an|copy|clone|style|exact|mars|jarvis|for|me|it|into|to)\s+""")
        repeat(3) {
            c = c.replace(leadingStop, "").trim()
        }
        return c.take(36).trim()
    }

    private fun isLikelyNamedStyle(candidate: String): Boolean {
        val lower = candidate.lowercase(Locale.US).trim()
        if (lower.length < 2) return false
        if (lower in genericWords) return false
        val tokens = lower.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty() || tokens.all { it in genericWords }) return false
        return true
    }

    suspend fun fetchOnlineScreenshots(
        appQuery: String,
        maxImages: Int = 2
    ): FetchedStyleReference = withContext(Dispatchers.IO) {
        val searchTerm = "$appQuery official app interface screenshot android"
        val candidateUrls = LinkedHashSet<String>()

        runCatching {
            candidateUrls.addAll(searchDuckDuckGoImages(searchTerm))
        }.onFailure { err ->
            Log.w(TAG, "DuckDuckGo image search failed for '$appQuery': ${err.message}")
        }

        if (candidateUrls.size < 4) {
            runCatching {
                candidateUrls.addAll(searchBingImages(searchTerm))
            }.onFailure { err ->
                Log.w(TAG, "Bing image search failed for '$appQuery': ${err.message}")
            }
        }

        val orderedUrls = candidateUrls
            .filter { url ->
                val lower = url.lowercase(Locale.US)
                lower.startsWith("https://") &&
                    !lower.endsWith(".svg") &&
                    !lower.endsWith(".gif") &&
                    !lower.endsWith(".ico") &&
                    skippedHosts.none { it in lower }
            }
            .sortedBy { url ->
                val lower = url.lowercase(Locale.US)
                when {
                    deprioritizedConceptHosts.any { it in lower } -> 2
                    listOf("play-lh.googleusercontent", "is1-ssl.mzstatic", "is2-ssl.mzstatic", "is3-ssl.mzstatic", "is4-ssl.mzstatic", "is5-ssl.mzstatic", "apkmirror", "uptodown", "softonic", "9to5", "theverge", "techcrunch", "androidpolice").any { it in lower } -> 0
                    else -> 1
                }
            }

        val bitmaps = mutableListOf<Bitmap>()
        val hosts = mutableListOf<String>()

        for (url in orderedUrls.take(16)) {
            if (bitmaps.size >= maxImages) break
            val bmp = downloadAndDecodeBitmap(url) ?: continue
            bitmaps.add(bmp)
            val host = runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
            if (host.isNotBlank() && host !in hosts) hosts.add(host)
        }

        val summary = when {
            bitmaps.isNotEmpty() && hosts.isNotEmpty() ->
                "Scanned ${bitmaps.size} online $appQuery UI screenshot${if (bitmaps.size > 1) "s" else ""} (${hosts.joinToString(", ")})"
            bitmaps.isNotEmpty() ->
                "Scanned ${bitmaps.size} online $appQuery UI screenshot${if (bitmaps.size > 1) "s" else ""}"
            else -> ""
        }

        FetchedStyleReference(
            query = appQuery,
            bitmaps = bitmaps,
            sourceSummary = summary
        )
    }

    private fun searchDuckDuckGoImages(query: String): List<String> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val initReq = Request.Builder()
            .url("https://duckduckgo.com/?q=$encoded&iax=images&ia=images")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()

        val vqd = httpClient.newCall(initReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val html = resp.body?.string().orEmpty()
            Regex("""vqd=["']?([0-9-]+)["']?""").find(html)?.groupValues?.getOrNull(1)
                ?: Regex("""vqd=([0-9-]+)&""").find(html)?.groupValues?.getOrNull(1)
        } ?: return emptyList()

        val apiReq = Request.Builder()
            .url("https://duckduckgo.com/i.js?l=us-en&o=json&q=$encoded&vqd=$vqd&f=,,,type:photo,&p=1")
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://duckduckgo.com/")
            .header("Accept", "application/json")
            .build()

        return httpClient.newCall(apiReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val json = JSONObject(resp.body?.string().orEmpty())
            val results = json.optJSONArray("results") ?: return emptyList()
            buildList {
                for (i in 0 until minOf(results.length(), 12)) {
                    val obj = results.optJSONObject(i) ?: continue
                    val imageUrl = obj.optString("image").trim()
                    val w = obj.optInt("width", 0)
                    val h = obj.optInt("height", 0)
                    if (imageUrl.startsWith("https://") && (w == 0 || w >= 220) && (h == 0 || h >= 220)) {
                        add(imageUrl)
                    }
                }
            }
        }
    }

    private fun searchBingImages(query: String): List<String> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://www.bing.com/images/search?q=$encoded&form=HDRSC2&first=1")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()

        val html = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            resp.body?.string().orEmpty()
        }

        val regex = Regex("""&quot;murl&quot;:&quot;(https://[^&]+?)&quot;""")
        val altRegex = Regex(""""murl":"(https://[^"]+?)"""")
        val urls = LinkedHashSet<String>()
        regex.findAll(html).take(12).forEach { m ->
            val raw = m.groupValues[1].replace("\\/", "/").replace("&amp;", "&")
            if (raw.startsWith("https://")) urls.add(raw)
        }
        if (urls.isEmpty()) {
            altRegex.findAll(html).take(12).forEach { m ->
                val raw = m.groupValues[1].replace("\\/", "/")
                if (raw.startsWith("https://")) urls.add(raw)
            }
        }
        return urls.toList()
    }

    private fun downloadAndDecodeBitmap(url: String): Bitmap? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "image/webp,image/png,image/jpeg,*/*;q=0.8")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (ct.isNotBlank() && !ct.startsWith("image/")) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) return null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth < 200 || bounds.outHeight < 200) return null

                val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim = 768)
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
                scaleDownBitmap(decoded, maxDim = 768)
            }
        }.getOrNull()
    }

    private fun computeInSampleSize(w: Int, h: Int, maxDim: Int): Int {
        var sample = 1
        while (maxOf(w / sample, h / sample) > maxDim * 2) {
            sample *= 2
        }
        return sample
    }

    private fun scaleDownBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDim || largest <= 0) return src
        val ratio = maxDim.toFloat() / largest.toFloat()
        val nw = (src.width * ratio).toInt().coerceAtLeast(1)
        val nh = (src.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        if (scaled != src) src.recycle()
        return scaled
    }
}
