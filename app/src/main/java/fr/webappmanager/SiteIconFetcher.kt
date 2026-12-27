package fr.webappmanager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Fetches icons only from the website being added.
 * It checks the site's Web App Manifest first, then HTML icon links,
 * Apple touch icons and the conventional /favicon.ico path.
 *
 * No remote favicon proxy or third-party icon service is used.
 */
object SiteIconFetcher {
    private const val MAX_HTML_BYTES = 700_000
    private const val MAX_ICON_BYTES = 2_000_000
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 6_000

    private data class Candidate(val url: String, val score: Int)

    fun fetch(context: Context, siteUrl: String): Bitmap? {
        val cacheFile = cacheFile(context, siteUrl)
        if (cacheFile.exists()) {
            BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { return it }
        }

        val pageUrl = runCatching { URL(siteUrl) }.getOrNull() ?: return null
        if (pageUrl.protocol != "https") return null

        val html = requestText(pageUrl, MAX_HTML_BYTES) ?: return null
        val candidates = linkedMapOf<String, Int>()
        val manifestUrls = mutableListOf<URL>()

        // Parse link tags without depending on a third-party HTML parser.
        TAG_REGEX.findAll(html).forEach { match ->
            val attrs = parseAttributes(match.value)
            val rel = attrs["rel"].orEmpty().lowercase()
                .split(Regex("\\s+")).filter { it.isNotBlank() }
            val href = attrs["href"] ?: return@forEach
            val resolved = resolveHttps(pageUrl, href) ?: return@forEach

            if ("manifest" in rel) {
                manifestUrls += resolved
            }
            if (rel.any { it == "icon" || it == "shortcut" || it == "apple-touch-icon" || it == "apple-touch-icon-precomposed" }) {
                val size = parseLargestSize(attrs["sizes"])
                val score = when {
                    "apple-touch-icon" in rel -> 900 + size
                    "icon" in rel -> 700 + size
                    else -> 600 + size
                }
                candidates[resolved.toString()] = maxOf(candidates[resolved.toString()] ?: 0, score)
            }
        }

        // Manifest icons usually provide the best home-screen assets (192/512 px).
        manifestUrls.distinct().take(3).forEach { manifestUrl ->
            val jsonText = requestText(manifestUrl, 180_000) ?: return@forEach
            val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return@forEach
            val icons = json.optJSONArray("icons") ?: return@forEach
            for (i in 0 until icons.length()) {
                val item = icons.optJSONObject(i) ?: continue
                val src = item.optString("src").takeIf { it.isNotBlank() } ?: continue
                val purpose = item.optString("purpose", "any").lowercase()
                if (purpose != "any" && "any" !in purpose && "maskable" !in purpose) continue
                val iconUrl = resolveHttps(manifestUrl, src) ?: continue
                val size = parseLargestSize(item.optString("sizes"))
                val score = 1_000 + size + if ("maskable" in purpose) 20 else 0
                candidates[iconUrl.toString()] = maxOf(candidates[iconUrl.toString()] ?: 0, score)
            }
        }

        // Conventional fallbacks are last, so manifest assets win.
        listOf("/apple-touch-icon.png", "/favicon.png", "/favicon.ico").forEachIndexed { index, path ->
            val url = runCatching { URL(pageUrl, path) }.getOrNull() ?: return@forEachIndexed
            candidates.putIfAbsent(url.toString(), 300 - index)
        }

        val sorted = candidates.entries.sortedByDescending { it.value }.take(18)
        for ((candidate, _) in sorted) {
            val bitmap = requestBitmap(URL(candidate)) ?: continue
            val normalized = normalize(bitmap)
            runCatching {
                cacheFile.parentFile?.mkdirs()
                cacheFile.outputStream().use { normalized.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            return normalized
        }
        return null
    }

    fun clearCache(context: Context, siteUrl: String) {
        runCatching { cacheFile(context, siteUrl).delete() }
    }

    private fun cacheFile(context: Context, siteUrl: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(siteUrl.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, "site-icons"), "$digest.png")
    }

    private fun requestText(url: URL, maxBytes: Int): String? {
        val bytes = requestBytes(url, maxBytes) ?: return null
        return runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
    }

    private fun requestBitmap(url: URL): Bitmap? {
        val bytes = requestBytes(url, MAX_ICON_BYTES) ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            val sample = if (largest > 512) (largest / 512).coerceAtLeast(1) else 1
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()
    }

    private fun requestBytes(url: URL, maxBytes: Int): ByteArray? {
        if (url.protocol != "https") return null
        val connection = runCatching { url.openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WebAppManager/0.3")
            connection.setRequestProperty("Accept", "text/html,application/manifest+json,application/json,image/*,*/*;q=0.5")
            connection.connect()
            if (connection.responseCode !in 200..299) return null
            if (connection.url.protocol != "https") return null
            val declared = connection.contentLengthLong
            if (declared > maxBytes) return null
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun resolveHttps(base: URL, raw: String): URL? {
        val cleaned = raw.trim().replace("&amp;", "&")
        if (cleaned.isBlank() || cleaned.startsWith("data:", true) || cleaned.startsWith("javascript:", true)) return null
        return runCatching { URL(base, cleaned) }.getOrNull()?.takeIf { it.protocol == "https" }
    }

    private fun parseAttributes(tag: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        ATTR_REGEX.findAll(tag).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }.ifEmpty { match.groupValues[4] }
            result[key] = value
        }
        return result
    }

    private fun parseLargestSize(value: String?): Int {
        if (value.isNullOrBlank() || value.equals("any", true)) return 0
        return value.split(Regex("\\s+")).mapNotNull {
            val parts = it.lowercase().split("x")
            if (parts.size != 2) null else parts[0].toIntOrNull()?.coerceAtMost(1024)
        }.maxOrNull() ?: 0
    }

    private fun normalize(bitmap: Bitmap): Bitmap {
        val maxSide = 512
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private val TAG_REGEX = Regex("(?is)<link\\b[^>]*>")
    private val ATTR_REGEX = Regex("""(?is)([a-z_:][-a-z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
}
