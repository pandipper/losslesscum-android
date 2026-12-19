package com.tazztone.losslesscut.data

import com.tazztone.losslesscut.domain.model.SubtitleNameParser
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * Looks a number up on SubtitleCat and downloads its Simplified Chinese subtitle.
 *
 * Only the `download_zh-CN` link is accepted; a missing result, a missing Simplified Chinese
 * translation or a failed request all read as "no subtitle" and return null. The caller keeps the
 * scan silent, as required by the batch flow.
 */
@Singleton
class SubtitleCatClient @Inject constructor() {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private val baseUrl = "https://www.subtitlecat.com"

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Mobile Safari/537.36"

    suspend fun downloadSimplifiedChinese(code: String, rules: List<String>): String? =
        withContext(Dispatchers.IO) {
            if (code.isBlank()) return@withContext null
            val detailUrl = findDetailUrl(code, rules) ?: return@withContext null
            val srtUrl = findSimplifiedChineseUrl(detailUrl) ?: return@withContext null
            val text = fetchText(srtUrl, referer = "$baseUrl/") ?: return@withContext null
            val cleaned = text.removePrefix("\uFEFF").replace("\r\n", "\n")
            if (cleaned.isBlank() || !cleaned.contains("-->")) return@withContext null
            cleaned
        }

    private fun findDetailUrl(code: String, rules: List<String>): String? {
        val encoded = URLEncoder.encode(code, "UTF-8")
        val html = fetchText("$baseUrl/index.php?search=$encoded") ?: return null
        val doc = Jsoup.parse(html, baseUrl)
        return doc.select("a[href^=subs/]")
            .asSequence()
            .mapNotNull { element ->
                val title = element.text().trim().ifEmpty { element.attr("title").trim() }
                val detailUrl = element.absUrl("href")
                if (title.isEmpty() || detailUrl.isEmpty()) return@mapNotNull null
                val key = SubtitleNameParser.parse(title, rules).normalizedKey
                if (key != null && key.equals(code, ignoreCase = true)) detailUrl else null
            }
            .distinct()
            .firstOrNull()
    }

    private fun findSimplifiedChineseUrl(detailUrl: String): String? {
        val html = fetchText(detailUrl, referer = "$baseUrl/") ?: return null
        val doc = Jsoup.parse(html, baseUrl)
        return doc.select("a[id^=download_][href$=.srt]")
            .asSequence()
            .firstOrNull { element ->
                element.id().removePrefix("download_").equals("zh-CN", ignoreCase = true)
            }
            ?.absUrl("href")
            ?.takeIf { it.isNotEmpty() }
    }

    private fun fetchText(url: String, referer: String? = null): String? =
        fetchBytes(url, referer)?.toString(Charsets.UTF_8)

    private fun fetchBytes(url: String, referer: String? = null): ByteArray? =
        runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            if (!referer.isNullOrEmpty()) builder.header("Referer", referer)
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.bytes()
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            null
        }
}
