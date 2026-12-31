package io.github.artcraftandroid.procraft.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.TextRenderer
import io.github.artcraftandroid.procraft.core.TextStyleChange
import io.github.artcraftandroid.procraft.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import java.io.File
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

internal enum class FontSource(val label: String, val siteUrl: String) {
    DAFONT("DaFont", "https://www.dafont.com"),
    GOOGLE("Google Fonts", "https://fonts.google.com"),
    FONTS1001("1001Fonts", "https://www.1001fonts.com"),
}

internal enum class FontCategory(
    val label: String,
    val dafontCat: Int?,
    val googleCat: String?,
    val f1001Slug: String?,
    val fsqKeywords: List<String>,
) {
    ALL("Popular", null, null, null, emptyList()),
    SANS_SERIF("Sans Serif", 501, "SANS_SERIF", "sans-serif", listOf("sans")),
    SERIF("Serif", 502, "SERIF", "serif", listOf("serif")),
    DISPLAY("Display", 118, "DISPLAY", "display", listOf("display", "novelty", "slab")),
    HANDWRITING("Handwriting", 603, "HANDWRITING", "handwritten", listOf("handdrawn", "hand")),
    CALLIGRAPHY("Calligraphy", 601, null, "calligraphy", listOf("calligraphic", "script")),
    BRUSH("Brush", 604, null, "brush", listOf("brush", "script")),
    MONOSPACE("Monospace", 503, "MONOSPACE", "monospaced", listOf("monospaced", "typewriter")),
    COMIC("Comic", 102, null, "comic", listOf("comic")),
    CARTOON("Cartoon", 101, null, "cartoon", listOf("comic", "novelty")),
    RETRO("Retro", 115, null, "retro", listOf("retro")),
    GOTHIC("Gothic", 401, null, "blackletter", listOf("blackletter", "gothic")),
    HORROR("Horror", 110, null, "horror", listOf("horror", "grunge")),
    SCIFI("Sci-Fi", 303, null, "sci-fi", listOf("techno", "pixel")),
    DECORATIVE("Decorative", 118, null, "decorative", listOf("decorative", "ornamental")),
}

private fun FontSource.supportedCategories(): List<FontCategory> = when (this) {
    FontSource.GOOGLE -> listOf(
        FontCategory.ALL,
        FontCategory.SANS_SERIF,
        FontCategory.SERIF,
        FontCategory.DISPLAY,
        FontCategory.HANDWRITING,
        FontCategory.MONOSPACE,
    )
    FontSource.DAFONT, FontSource.FONTS1001 -> FontCategory.entries
}

internal data class RemoteFontItem(
    val id: String,
    val name: String,
    val author: String,
    val license: String,
    val previewUrl: String?,
    val downloadUrl: String,
    val source: FontSource,
    val categoryTag: String = "",
)

internal data class FontPageResult(
    val items: List<RemoteFontItem>,
    val hasNext: Boolean,
    val totalPages: Int? = null,
)

private object FontBrowserNetwork {
    private const val PAGE_SIZE = 24
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private val previewCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > 300
    })
    private val cachedFullFonts = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Pair<String, File>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, File>>?): Boolean = size > 64
    })
    private val pageCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, FontPageResult>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FontPageResult>?): Boolean = size > 48
    })
    private val googlePreviewUrlCache = ConcurrentHashMap<String, String>()
    private val previewSemaphore = Semaphore(12)
    @Volatile
    private var cachedGoogleFonts: List<RemoteFontItem>? = null
    @Volatile
    private var cachedFontSquirrel: List<RemoteFontItem>? = null
    @Volatile
    private var skip1001Scrape: Boolean = false

    private fun httpGetBytes(urlStr: String, ua: String = UA, referer: String? = null): ByteArray {
        var current = urlStr
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 10000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json,image/*,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                if (referer != null) setRequestProperty("Referer", referer)
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: break
                current = if (loc.startsWith("http")) loc else URL(URL(current), loc).toString()
                conn.disconnect()
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("HTTP $code")
            }
            return conn.inputStream.use { it.readBytes() }.also { conn.disconnect() }
        }
        error("Too many redirects")
    }

    private fun httpGetText(urlStr: String, ua: String = UA, charset: Charset = Charsets.UTF_8): String =
        String(httpGetBytes(urlStr, ua), charset)

    private fun unescapeHtml(s: String): String {
        val basic = s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&rsquo;", "'")
            .replace("&lsquo;", "'")
            .replace("&ndash;", "-")
            .replace("&mdash;", "-")
            .replace("&trade;", "™")
            .replace("&copy;", "©")
            .replace("&reg;", "®")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        val decNum = Regex("""&#(\d+);""").replace(basic) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }
        return Regex("""&#x([0-9a-fA-F]+);""").replace(decNum) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }.trim()
    }

    fun fetchPreviewBitmap(url: String): ImageBitmap? {
        previewCache[url]?.let { return it }
        return runCatching {
            val ref = when {
                url.contains("1001fonts.com") -> "https://www.1001fonts.com/"
                url.contains("dafont.com") -> "https://www.dafont.com/"
                else -> null
            }
            val bytes = httpGetBytes(url, referer = ref)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            bmp.asImageBitmap().also { previewCache[url] = it }
        }.getOrNull()
    }

    suspend fun fetchItemPreview(item: RemoteFontItem, cacheDir: File): ImageBitmap? {
        val cacheKey = item.previewUrl ?: "tf:${item.id}"
        previewCache[cacheKey]?.let { return it }
        return previewSemaphore.withPermit {
            previewCache[cacheKey]?.let { return@withPermit it }
            withContext(Dispatchers.IO) {
                item.previewUrl?.let { url ->
                    fetchPreviewBitmap(url)?.let { return@withContext it }
                }
                val rendered = fetchRenderedTypefacePreview(item, cacheDir)
                if (rendered != null) previewCache[cacheKey] = rendered
                rendered
            }
        }
    }

    private fun fetchRenderedTypefacePreview(item: RemoteFontItem, cacheDir: File): ImageBitmap? = runCatching {
        val dir = File(cacheDir, "font_browser_previews").apply { mkdirs() }
        val safeKey = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        val ext = if (item.source == FontSource.GOOGLE) "subset.ttf" else "full.ttf"
        val file = File(dir, "${safeKey}_$ext")
        if (!file.exists() || file.length() < 128L) {
            val pair: Pair<String, ByteArray>? = if (item.source == FontSource.GOOGLE) {
                downloadGoogleSubsetTtf(item)
            } else {
                downloadFontFile(item)
            }
            if (pair == null || pair.second.size < 128) return null
            val tmp = File(dir, "${safeKey}_$ext.tmp")
            tmp.writeBytes(pair.second)
            if (file.exists()) file.delete()
            tmp.renameTo(file)
            if (item.source != FontSource.GOOGLE) {
                cachedFullFonts[item.id] = pair.first to file
            }
        } else if (item.source != FontSource.GOOGLE && !cachedFullFonts.containsKey(item.id)) {
            val fallbackName = item.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".ttf"
            cachedFullFonts[item.id] = fallbackName to file
        }
        val tf = Typeface.createFromFile(file) ?: return null
        renderTypefacePreview(item.name, tf)
    }.getOrNull()

    private fun isValidFontBytes(b: ByteArray): Boolean {
        if (b.size < 64) return false
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        val isTtf = b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00
        val isOtto = b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code
        val isTrue = b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code
        val isTtcf = b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code
        return isTtf || isOtto || isTrue || isTtcf
    }

    private fun extractGoogleTtfUrl(css: String): String? {
        val explicit = Regex(
            """url\(['"]?(https://fonts\.gstatic\.com/[^)'"\s]+)['"]?\)\s*format\(['"]?(?:truetype|opentype)['"]?\)""",
            RegexOption.IGNORE_CASE,
        ).find(css)?.groupValues?.get(1)
        if (explicit != null) return explicit
        val withExt = Regex(
            """url\(['"]?(https://fonts\.gstatic\.com/[^)'"\s]+\.(?:ttf|otf)(?:\?[^)'"\s]*)?)['"]?\)""",
            RegexOption.IGNORE_CASE,
        ).find(css)?.groupValues?.get(1)
        if (withExt != null) return withExt
        val subset = Regex(
            """url\(['"]?(https://fonts\.gstatic\.com/l/font\?[^)'"\s]+)['"]?\)""",
            RegexOption.IGNORE_CASE,
        ).find(css)?.groupValues?.get(1)
        if (subset != null) return subset
        return Regex("""url\(['"]?(https://fonts\.gstatic\.com/[^)'"\s]+)['"]?\)""")
            .find(css)?.groupValues?.get(1)
    }

    private fun fetchGoogleFontBytes(family: String, subsetText: String?): ByteArray? {
        val encFam = URLEncoder.encode(family, "UTF-8")
        val encTxt = subsetText?.takeIf { it.isNotBlank() }?.let { URLEncoder.encode(it, "UTF-8") }
        val ttfUa = "Mozilla/5.0 (Linux; U; Android 4.1.1; en-us)"
        val candidates = buildList {
            if (encTxt != null) {
                add("https://fonts.googleapis.com/css2?family=$encFam&text=$encTxt" to ttfUa)
                add("https://fonts.googleapis.com/css?family=$encFam&text=$encTxt" to ttfUa)
            }
            add("https://fonts.googleapis.com/css2?family=$encFam" to ttfUa)
            add("https://fonts.googleapis.com/css?family=$encFam" to ttfUa)
            add("https://fonts.googleapis.com/css?family=$encFam" to "Java/1.8.0")
        }
        for ((url, ua) in candidates) {
            val css = runCatching { httpGetText(url, ua = ua) }.getOrNull() ?: continue
            val fontUrl = extractGoogleTtfUrl(css) ?: continue
            val bytes = runCatching { httpGetBytes(fontUrl, ua = ua) }.getOrNull() ?: continue
            if (isValidFontBytes(bytes)) return bytes
        }
        return null
    }

    private fun downloadGoogleSubsetTtf(item: RemoteFontItem): Pair<String, ByteArray>? {
        val ttfUa = "Mozilla/5.0 (Linux; U; Android 4.1.1; en-us)"
        googlePreviewUrlCache[item.name]?.let { directUrl ->
            val directBytes = runCatching { httpGetBytes(directUrl, ua = ttfUa) }.getOrNull()
            if (directBytes != null && isValidFontBytes(directBytes)) {
                val safeName = item.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".ttf"
                return safeName to directBytes
            }
        }
        val bytes = fetchGoogleFontBytes(item.name, item.name) ?: return null
        val safeName = item.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".ttf"
        return safeName to bytes
    }

    private fun renderTypefacePreview(text: String, typeface: Typeface): ImageBitmap? {
        val sample = text.trim().ifEmpty { return null }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = 0xFF141518.toInt()
            this.typeface = typeface
            textSize = 56f
        }
        val maxW = 420f
        val measured = paint.measureText(sample).coerceAtLeast(1f)
        if (measured > maxW) {
            paint.textSize = (56f * maxW / measured).coerceIn(22f, 56f)
        }
        val bounds = Rect()
        paint.getTextBounds(sample, 0, sample.length, bounds)
        val fm = paint.fontMetrics
        val contentW = maxOf(bounds.width(), paint.measureText(sample).toInt())
        val contentH = maxOf(bounds.height(), (fm.descent - fm.ascent).toInt())
        if (contentW <= 0 || contentH <= 0) return null
        val w = (contentW + 24).coerceIn(96, 460)
        val h = (contentH + 22).coerceIn(68, 136)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val x = (12f - bounds.left.coerceAtMost(0)).coerceAtLeast(6f)
        val baseline = h / 2f - (bounds.top + bounds.bottom) / 2f
        canvas.drawText(sample, x, baseline, paint)
        return bmp.asImageBitmap()
    }

    private fun prefetchGoogleCssBatch(items: List<RemoteFontItem>) {
        val missing = items.filter { !googlePreviewUrlCache.containsKey(it.name) }
        if (missing.isEmpty()) return
        val ttfUa = "Mozilla/5.0 (Linux; U; Android 4.1.1; en-us)"
        val faceRegex = Regex(
            """@font-face\s*\{[^}]*font-family:\s*['"]([^'"]+)['"][^}]*url\(['"]?(https://fonts\.gstatic\.com/[^)'"\s]+)['"]?\)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        for (chunk in missing.chunked(12)) {
            runCatching {
                val famParams = chunk.joinToString("&") { "family=${URLEncoder.encode(it.name, "UTF-8")}" }
                val chars = chunk.joinToString("") { it.name }.toSet().joinToString("")
                val textParam = URLEncoder.encode(chars, "UTF-8")
                val css = httpGetText("https://fonts.googleapis.com/css2?$famParams&text=$textParam", ua = ttfUa)
                for (m in faceRegex.findAll(css)) {
                    val fam = m.groupValues[1].trim()
                    val url = m.groupValues[2].trim()
                    if (fam.isNotEmpty() && url.isNotEmpty()) {
                        googlePreviewUrlCache[fam] = url
                    }
                }
            }
        }
    }

    fun search(source: FontSource, category: FontCategory, query: String, page: Int): FontPageResult {
        val safePage = page.coerceAtLeast(1)
        val cacheKey = "${source.name}:${category.name}:${query.trim().lowercase()}:$safePage"
        pageCache[cacheKey]?.let { return it }
        val result = when (source) {
            FontSource.DAFONT -> fetchDaFont(category, query, safePage)
            FontSource.GOOGLE -> fetchGoogleFonts(category, query, safePage).also {
                prefetchGoogleCssBatch(it.items)
            }
            FontSource.FONTS1001 -> {
                if (skip1001Scrape) {
                    fetchFontSquirrelFallback(category, query, safePage)
                } else {
                    val scraped = runCatching { fetch1001Fonts(category, query, safePage) }
                        .getOrNull()
                        ?.takeIf { it.items.isNotEmpty() || safePage > 1 }
                    if (scraped != null) {
                        scraped
                    } else {
                        skip1001Scrape = true
                        fetchFontSquirrelFallback(category, query, safePage)
                    }
                }
            }
        }
        if (result.items.isNotEmpty()) {
            pageCache[cacheKey] = result
        }
        return result
    }

    private fun fetchDaFont(category: FontCategory, query: String, page: Int): FontPageResult {
        val q = query.trim()
        val url = when {
            q.isNotEmpty() -> "https://www.dafont.com/search.php?q=${URLEncoder.encode(q, "UTF-8")}&fpp=$PAGE_SIZE&page=$page"
            category.dafontCat != null -> "https://www.dafont.com/theme.php?cat=${category.dafontCat}&fpp=$PAGE_SIZE&page=$page"
            else -> "https://www.dafont.com/top.php?fpp=$PAGE_SIZE&page=$page"
        }
        val win1252 = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
        val html = httpGetText(url, charset = win1252)
        val out = ArrayList<RemoteFontItem>()
        val dlRegex = Regex("""href="(//dl\.dafont\.com/dl/\?f=([^"]+))"""")
        val lv1Regex = Regex("""<div[^>]*class="lv1left[^"]*"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val byLinkRegex = Regex("""(?:<span[^>]*>\s*)?\bby\b\s*(?:</span>\s*)?<a[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val byPlainRegex = Regex("""(?:<span[^>]*>\s*)?\bby\b\s*(?:</span>\s*)?([^<]+)""", RegexOption.IGNORE_CASE)
        val lv2Regex = Regex("""<div[^>]*class="lv2right[^"]*"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val anchorRegex = Regex("""<a[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val commentRegex = Regex("""\bcomments?\b""", RegexOption.IGNORE_CASE)
        val bgUrlRegex = Regex("""background-image\s*:\s*url\(\s*['"]?([^)'"\s]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
        val imgPreviewRegex = Regex("""<img[^>]+src=['"]([^'"]*(?:/img/preview|preview)[^'"]*)['"]""", RegexOption.IGNORE_CASE)
        val tagStripRegex = Regex("""<[^>]+>""")
        val multiSpaceRegex = Regex("""\s+""")

        fun cleanText(raw: String): String =
            unescapeHtml(raw.replace(tagStripRegex, " ")).replace(multiSpaceRegex, " ").trim()

        val allMatches = dlRegex.findAll(html).toList()
        val seen = HashSet<String>()
        for ((idx, m) in allMatches.withIndex()) {
            val dlUrl = "https:" + m.groupValues[1]
            val slug = m.groupValues[2]
            if (!seen.add(slug)) continue

            val prevEnd = if (idx > 0) allMatches[idx - 1].range.last + 1 else 0
            val nextStart = if (idx + 1 < allMatches.size) allMatches[idx + 1].range.first else html.length

            // Batasi blok persis dari <div class="lv1left" milik font ini sampai sebelum <div class="lv1left" font berikutnya
            val lv1Marker = html.lastIndexOf("class=\"lv1left", m.range.first)
            val blockStart = if (lv1Marker >= prevEnd) {
                html.lastIndexOf('<', lv1Marker).takeIf { it >= prevEnd } ?: lv1Marker
            } else {
                maxOf(prevEnd, m.range.first - 600)
            }
            val nextLv1Marker = html.indexOf("class=\"lv1left", m.range.last)
            val blockEnd = if (nextLv1Marker in m.range.last..nextStart) {
                html.lastIndexOf('<', nextLv1Marker).takeIf { it >= m.range.last } ?: nextLv1Marker
            } else {
                minOf(nextStart, m.range.last + 1400)
            }

            val beforeDl = html.substring(blockStart, m.range.first)
            val afterDl = html.substring(m.range.last + 1, blockEnd)

            // Nama font = teks sebelum "by <a>Author</a>" di dalam lv1left (bukan <a> pertama!)
            val lv1Html = lv1Regex.find(beforeDl)?.groupValues?.get(1)
            val byMatch = lv1Html?.let { byLinkRegex.find(it) }
            val byPlain = if (byMatch == null) lv1Html?.let { byPlainRegex.find(it) } else null
            val rawNameHtml = when {
                lv1Html == null -> null
                byMatch != null -> lv1Html.substring(0, byMatch.range.first)
                byPlain != null -> lv1Html.substring(0, byPlain.range.first)
                else -> lv1Html
            }
            val parsedName = rawNameHtml?.let(::cleanText)
                ?.replace(Regex("""^\d+\.\s*"""), "")
                ?.replace(Regex("""\s*(?:&agrave;|&euro;|à|€)+\s*$""", RegexOption.IGNORE_CASE), "")
                ?.replace(Regex("""\s+(?:&agrave;|&euro;|à|€)(?=\s|$)""", RegexOption.IGNORE_CASE), "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            val name = parsedName
                ?: slug.replace('_', ' ').split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w ->
                    w.replaceFirstChar { it.uppercase() }
                }

            val authorName = (byMatch?.groupValues?.get(1) ?: byPlain?.groupValues?.get(1))
                ?.let(::cleanText)
                ?.takeIf { it.isNotBlank() }
            val author = if (authorName != null) "by $authorName" else "DaFont"

            // Lisensi: ambil link di lv2right yang BUKAN jumlah komentar ("176 comments")
            val lv2Html = lv2Regex.find(afterDl)?.groupValues?.get(1)
                ?: lv2Regex.find(beforeDl)?.groupValues?.get(1)
            val license = lv2Html?.let { h ->
                anchorRegex.findAll(h)
                    .map { cleanText(it.groupValues[1]) }
                    .firstOrNull { txt -> txt.isNotBlank() && !commentRegex.containsMatchIn(txt) }
            } ?: "Check license on DaFont"

            // Preview: HANYA cari sesudah link download di blok font ini (mustahil nyasar ke font sebelumnya!)
            val previewPath = bgUrlRegex.find(afterDl)?.groupValues?.get(1)?.trim('\'', '"')
                ?: imgPreviewRegex.find(afterDl)?.groupValues?.get(1)?.trim('\'', '"')
            val previewUrl = when {
                previewPath == null -> null
                previewPath.startsWith("//") -> "https:$previewPath"
                previewPath.startsWith("/") -> "https://www.dafont.com$previewPath"
                previewPath.startsWith("http") -> previewPath
                else -> "https://www.dafont.com/$previewPath"
            }

            out.add(
                RemoteFontItem(
                    id = "dafont:$slug:p$page",
                    name = name,
                    author = author,
                    license = license,
                    previewUrl = previewUrl,
                    downloadUrl = dlUrl,
                    source = FontSource.DAFONT,
                ),
            )
        }
        val hasNextLink = Regex("""(?:&amp;|&|\?)page=${page + 1}(?:&|"|')""").containsMatchIn(html)
        return FontPageResult(items = out, hasNext = hasNextLink || out.size >= PAGE_SIZE)
    }

    private fun fetchGoogleFonts(category: FontCategory, query: String, page: Int): FontPageResult {
        val all = cachedGoogleFonts ?: run {
            val fromMetadata = runCatching {
                val raw = httpGetText("https://fonts.google.com/metadata/fonts")
                val brace = raw.indexOf('{')
                if (brace < 0) error("Invalid metadata")
                val arr = JSONObject(raw.substring(brace)).getJSONArray("familyMetadataList")
                val list = ArrayList<RemoteFontItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val family = obj.optString("family").takeIf { it.isNotBlank() } ?: continue
                    val designers = obj.optJSONArray("designers")?.let { d ->
                        (0 until d.length()).mapNotNull { d.optString(it).takeIf { s -> s.isNotBlank() } }.joinToString(", ")
                    }.orEmpty()
                    val catRaw = obj.optString("category", "Open Source")
                    val catNorm = catRaw.uppercase().replace(' ', '_').replace('-', '_')
                    list.add(
                        RemoteFontItem(
                            id = "gfonts:$family",
                            name = family,
                            author = if (designers.isNotBlank()) "by $designers" else "Google Fonts",
                            license = "$catRaw · Open Source",
                            previewUrl = null,
                            downloadUrl = "https://fonts.googleapis.com/css2?family=${URLEncoder.encode(family, "UTF-8")}",
                            source = FontSource.GOOGLE,
                            categoryTag = catNorm,
                        ),
                    )
                }
                list
            }.getOrNull()

            val list = if (!fromMetadata.isNullOrEmpty()) {
                fromMetadata
            } else {
                val raw = httpGetText("https://api.fontsource.org/v1/fonts")
                val arr = org.json.JSONArray(raw.trim())
                val out = ArrayList<RemoteFontItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val family = obj.optString("family").takeIf { it.isNotBlank() } ?: continue
                    val catRaw = obj.optString("category", "Open Source")
                    val catNorm = catRaw.uppercase().replace(' ', '_').replace('-', '_')
                    out.add(
                        RemoteFontItem(
                            id = "gfonts:$family",
                            name = family,
                            author = "Google Fonts",
                            license = "$catRaw · Open Source",
                            previewUrl = null,
                            downloadUrl = "https://fonts.googleapis.com/css2?family=${URLEncoder.encode(family, "UTF-8")}",
                            source = FontSource.GOOGLE,
                            categoryTag = catNorm,
                        ),
                    )
                }
                out
            }
            cachedGoogleFonts = list
            list
        }
        val q = query.trim().lowercase()
        val wantedCat = category.googleCat
        val filtered = all.filter { item ->
            val catOk = wantedCat == null || item.categoryTag == wantedCat
            val qOk = q.isEmpty() || item.name.lowercase().contains(q)
            catOk && qOk
        }
        val totalPages = ((filtered.size + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)
        val from = ((page - 1) * PAGE_SIZE).coerceAtMost(filtered.size)
        val to = (from + PAGE_SIZE).coerceAtMost(filtered.size)
        return FontPageResult(
            items = filtered.subList(from, to),
            hasNext = page < totalPages,
            totalPages = totalPages,
        )
    }

    private fun fetch1001Fonts(category: FontCategory, query: String, page: Int): FontPageResult {
        val q = query.trim()
        val url = when {
            q.isNotEmpty() -> "https://www.1001fonts.com/search.html?search=${URLEncoder.encode(q, "UTF-8")}&page=$page"
            category.f1001Slug != null -> "https://www.1001fonts.com/${category.f1001Slug}-fonts.html?page=$page"
            else -> "https://www.1001fonts.com/popular-fonts.html?page=$page"
        }
        val html = httpGetText(url)
        val out = ArrayList<RemoteFontItem>()
        val dlRegex = Regex("""href="(https?://[^"]*1001fonts\.com)?(/download/[^"]+)"""")
        val seen = HashSet<String>()
        for (m in dlRegex.findAll(html)) {
            val host = m.groupValues[1].ifEmpty { "https://www.1001fonts.com" }
            val dlPath = m.groupValues[2]
            val slug = dlPath.substringAfterLast('/').removeSuffix(".zip").ifBlank { continue }
            if (!seen.add(slug)) continue
            val start = (m.range.first - 2200).coerceAtLeast(0)
            val end = (m.range.last + 800).coerceAtMost(html.length)
            val chunk = html.substring(start, end)

            val name = Regex("""(?:class="[^"]*font-title[^"]*"[^>]*>|title=")([^"<]+)[<"]""")
                .find(chunk)?.groupValues?.get(1)?.let(::unescapeHtml)?.takeIf { it.isNotBlank() && !it.startsWith("Download", ignoreCase = true) }
                ?: slug.replace('-', ' ').split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

            val previewRaw = Regex("""(?:data-src|src)="(https?://[^"]*1001fonts\.com/[^"]+\.(?:png|webp|jpg|gif)[^"]*)"|(?:data-src|src)="(/img/[^"]+)"""")
                .find(chunk)?.let { it.groupValues[1].ifEmpty { "https://www.1001fonts.com" + it.groupValues[2] } }

            out.add(
                RemoteFontItem(
                    id = "1001:$slug:p$page",
                    name = name,
                    author = "1001Fonts",
                    license = "Check license on 1001Fonts",
                    previewUrl = previewRaw,
                    downloadUrl = "$host$dlPath",
                    source = FontSource.FONTS1001,
                ),
            )
        }
        val hasNextLink = Regex("""(?:&amp;|&|\?)page=${page + 1}(?:&|"|')""").containsMatchIn(html)
        return FontPageResult(items = out, hasNext = hasNextLink || out.size >= 10)
    }

    private fun fetchFontSquirrelFallback(category: FontCategory, query: String, page: Int): FontPageResult {
        val all = cachedFontSquirrel ?: run {
            val raw = httpGetText("https://www.fontsquirrel.com/api/fontlist/all")
            val arr = org.json.JSONArray(raw.trim())
            val list = ArrayList<RemoteFontItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val name = obj.optString("family_name").takeIf { it.isNotBlank() } ?: continue
                val urlName = obj.optString("family_urlname").takeIf { it.isNotBlank() } ?: continue
                val foundry = obj.optString("foundry_name", "Font Squirrel")
                val cls = obj.optString("classification", "Free Commercial")
                list.add(
                    RemoteFontItem(
                        id = "fsq:$urlName",
                        name = name,
                        author = "by $foundry",
                        license = "$cls · Free",
                        previewUrl = null,
                        downloadUrl = "https://www.fontsquirrel.com/fonts/download/$urlName",
                        source = FontSource.FONTS1001,
                        categoryTag = cls.lowercase(),
                    ),
                )
            }
            cachedFontSquirrel = list
            list
        }
        val q = query.trim().lowercase()
        val kws = category.fsqKeywords
        val filtered = all.filter { item ->
            val catOk = kws.isEmpty() || kws.any { kw -> item.categoryTag.contains(kw) }
            val qOk = q.isEmpty() || item.name.lowercase().contains(q)
            catOk && qOk
        }
        val totalPages = ((filtered.size + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)
        val from = ((page - 1) * PAGE_SIZE).coerceAtMost(filtered.size)
        val to = (from + PAGE_SIZE).coerceAtMost(filtered.size)
        return FontPageResult(
            items = filtered.subList(from, to),
            hasNext = page < totalPages,
            totalPages = totalPages,
        )
    }

    /** Downloads a font (.ttf/.otf directly or extracted from .zip) and returns (fileName, bytes). */
    fun downloadFontFile(item: RemoteFontItem): Pair<String, ByteArray>? {
        if (item.source != FontSource.GOOGLE) {
            cachedFullFonts[item.id]?.let { (fname, f) ->
                if (f.exists() && f.length() >= 128L) {
                    return runCatching { fname to f.readBytes() }.getOrNull()
                }
            }
        }
        if (item.source == FontSource.GOOGLE) {
            val bytes = fetchGoogleFontBytes(item.name, null) ?: return null
            val safeName = item.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".ttf"
            return safeName to bytes
        }

        val raw = httpGetBytes(item.downloadUrl, referer = item.source.siteUrl)
        if (raw.size > 4 && raw[0] == 0x50.toByte() && raw[1] == 0x4B.toByte()) {
            var bestName: String? = null
            var bestBytes: ByteArray? = null
            ZipInputStream(ByteArrayInputStream(raw)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val lower = entry.name.lowercase()
                    if (!entry.isDirectory && !lower.contains("__macosx") && (lower.endsWith(".ttf") || lower.endsWith(".otf"))) {
                        val b = zis.readBytes()
                        if (bestBytes == null || lower.contains("regular")) {
                            bestName = entry.name.substringAfterLast('/')
                            bestBytes = b
                        }
                    }
                    zis.closeEntry()
                }
            }
            if (bestName != null && bestBytes != null) {
                return bestName!! to bestBytes!!
            }
            return null
        }
        val safeName = item.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".ttf"
        return safeName to raw
    }
}

@Composable
internal fun FontBrowserDialog(vm: CanvasViewModel, open: Boolean = true, onClose: () -> Unit) {
    MenuLayerContent {
        RustGlassModalOverlay(open = open, onDismiss = onClose, triggerKey = "font_browser", corner = 26.dp) { modalMod ->
            FontBrowserDialogBody(vm, modalMod, onClose)
        }
    }
}

@Composable
private fun FontBrowserDialogBody(vm: CanvasViewModel, modalMod: Modifier, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf(FontSource.DAFONT) }
    var category by remember { mutableStateOf(FontCategory.ALL) }
    var query by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(1) }
    var items by remember { mutableStateOf<List<RemoteFontItem>>(emptyList()) }
    var hasNext by remember { mutableStateOf(false) }
    var totalPages by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val downloadingIds = remember { mutableStateMapOf<String, Boolean>() }
    val addedIds = remember { mutableStateMapOf<String, Boolean>() }

    val categories = remember(source) { source.supportedCategories() }

    LaunchedEffect(source, category, query, page) {
        if (query.isNotEmpty() && page == 1) delay(320L)
        loading = true
        errorMsg = null
        hasNext = false
        if (page == 1) totalPages = null
        val res = withContext(Dispatchers.IO) {
            runCatching { FontBrowserNetwork.search(source, category, query, page) }
        }
        res.onSuccess { result ->
            items = result.items
            hasNext = result.hasNext
            totalPages = result.totalPages
            if (result.items.isEmpty()) errorMsg = "No fonts found."
        }.onFailure {
            items = emptyList()
            hasNext = false
            totalPages = null
            errorMsg = "Could not load ${source.label} (${it.message ?: "network error"})."
        }
        loading = false
    }

    val isLight = Pc.light
    val glassOn = !Pc.disableLiquidGlass
    val cardBg = when {
        !glassOn -> if (isLight) Color(0xE8FFFFFF) else Color(0xCC2A2B30)
        isLight -> Color(0x88FFFFFF)
        else -> Color(0x4A262830)
    }
    val cardEdge = if (isLight) Color(0xA6FFFFFF) else Color(0x2CFFFFFF)
    val ink = if (isLight) Color(0xFF141518) else Color(0xFFF2F3F5)
    val subInk = if (isLight) Color(0xFF565A64) else Color(0xFFB0B4BE)
    val accent = Pc.Accent
    val dialogShape = SmoothRoundedCornerShape(26.dp)
    val paneShape = SmoothRoundedCornerShape(18.dp)

    BoxWithConstraints(
                Modifier
                    .fillMaxWidth(0.90f)
                    .fillMaxHeight(0.88f)
                    .then(modalMod)
                    .liquidGlassMenu(corner = 26.dp, overPanel = true)
                    .takingItsPresses()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                val wide = maxWidth >= 640.dp
                Column(Modifier.fillMaxSize()) {
                    // Header
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Show All Fonts"), color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (src in FontSource.entries) {
                                val active = src == source
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (active) accent else cardBg)
                                        .clickable {
                                            if (source != src) {
                                                source = src
                                                if (category !in src.supportedCategories()) {
                                                    category = FontCategory.ALL
                                                }
                                                page = 1
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                ) {
                                    Text(src.label, color = if (active) Color.White else ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(cardBg)
                                    .clickable(onClick = onClose),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("✕", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Compact horizontal category strip on narrow/portrait screens
                    if (!wide) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (cat in categories) {
                                val selected = cat == category && (query.isEmpty() || source == FontSource.GOOGLE)
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) accent else cardBg)
                                        .clickable {
                                            category = cat
                                            if (source != FontSource.GOOGLE && query.isNotEmpty()) query = ""
                                            page = 1
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        cat.label,
                                        color = if (selected) Color.White else ink,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    // Body: Left Category Sidebar (on wide) + Right Search/Grid/Pagination
                    Row(
                        Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (wide) {
                            Column(
                                Modifier
                                    .width(178.dp)
                                    .fillMaxHeight()
                                    .clip(paneShape)
                                    .background(cardBg)
                                    .padding(vertical = 10.dp),
                            ) {
                                Text(
                                    tr("Categories"),
                                    color = subInk,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 14.dp, bottom = 6.dp),
                                )
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .kineticVerticalScroll(rememberScrollState())
                                        .padding(horizontal = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    for (cat in categories) {
                                        val selected = cat == category && (query.isEmpty() || source == FontSource.GOOGLE)
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(38.dp)
                                                .clip(SmoothRoundedCornerShape(12.dp))
                                                .background(if (selected) accent else Color.Transparent)
                                                .clickable {
                                                    category = cat
                                                    if (source != FontSource.GOOGLE && query.isNotEmpty()) query = ""
                                                    page = 1
                                                }
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                cat.label,
                                                color = if (selected) Color.White else ink,
                                                fontSize = 13.5.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Right column: Search bar + Font Grid + Pagination bar
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(SmoothRoundedCornerShape(14.dp))
                                    .background(cardBg)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f)) {
                                    if (query.isEmpty()) {
                                        Text("Type here to search ${source.label}...", color = subInk, fontSize = 14.sp)
                                    }
                                    BasicTextField(
                                        value = query,
                                        onValueChange = {
                                            query = it
                                            page = 1
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = ink, fontSize = 14.sp),
                                        cursorBrush = SolidColor(accent),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (query.isNotEmpty()) {
                                    Text(
                                        "Clear",
                                        color = subInk,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable {
                                            query = ""
                                            page = 1
                                        }.padding(horizontal = 8.dp),
                                    )
                                }
                                Text(
                                    "Open on ${source.label}",
                                    color = accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clickable {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.siteUrl))) }
                                    }.padding(start = 8.dp),
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            // Content Grid
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                when {
                                    loading -> {
                                        FontBrowserSkeletonGrid(
                                            cardBg = cardBg,
                                            cardEdge = cardEdge,
                                            isLight = isLight,
                                        )
                                    }
                                    errorMsg != null -> {
                                        Text(errorMsg!!, color = subInk, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
                                    }
                                    else -> {
                                        LazyVerticalGrid(
                                            columns = GridCells.Adaptive(minSize = 225.dp),
                                            contentPadding = PaddingValues(bottom = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            items(items, key = { it.id }) { item ->
                                                val isBusy = downloadingIds[item.id] == true
                                                val isAdded = addedIds[item.id] == true
                                                FontBrowserCard(
                                                    item = item,
                                                    cardBg = cardBg,
                                                    ink = ink,
                                                    subInk = subInk,
                                                    accent = accent,
                                                    busy = isBusy,
                                                    added = isAdded,
                                                    onAdd = {
                                                        if (isBusy) return@FontBrowserCard
                                                        downloadingIds[item.id] = true
                                                        scope.launch {
                                                            val family = withContext(Dispatchers.IO) {
                                                                runCatching {
                                                                    val (fname, bytes) = FontBrowserNetwork.downloadFontFile(item) ?: return@runCatching null
                                                                    TextRenderer.importFont(bytes, fname)
                                                                }.getOrNull()
                                                            }
                                                            downloadingIds[item.id] = false
                                                            if (family != null) {
                                                                addedIds[item.id] = true
                                                                vm.restyleText(TextStyleChange.Font(family))
                                                            }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            // Pagination Bar (Previous | Page X | Next)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(SmoothRoundedCornerShape(14.dp))
                                    .background(cardBg)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val canPrev = page > 1 && !loading
                                val canNext = hasNext && !loading
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (canPrev) accent.copy(alpha = 0.16f) else Color.Transparent)
                                        .clickable(enabled = canPrev) { page = (page - 1).coerceAtLeast(1) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        PcIcons.ChevronLeft,
                                        contentDescription = tr("Previous"),
                                        tint = if (canPrev) accent else subInk.copy(alpha = 0.45f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        tr("Previous"),
                                        color = if (canPrev) accent else subInk.copy(alpha = 0.45f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }

                                val pageText = totalPages?.let { "Page $page / $it" } ?: "Page $page"
                                val subtitle = if (query.isEmpty()) "${category.label} · $pageText" else pageText
                                Text(
                                    subtitle,
                                    color = ink,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (canNext) accent else Color.Transparent)
                                        .clickable(enabled = canNext) { page += 1 }
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        tr("Next"),
                                        color = if (canNext) Color.White else subInk.copy(alpha = 0.45f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Icon(
                                        PcIcons.ChevronRight,
                                        contentDescription = tr("Next"),
                                        tint = if (canNext) Color.White else subInk.copy(alpha = 0.45f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        
}

@Composable
private fun FontBrowserCard(
    item: RemoteFontItem,
    cardBg: Color,
    ink: Color,
    subInk: Color,
    accent: Color,
    busy: Boolean,
    added: Boolean,
    onAdd: () -> Unit,
) {
    val cacheDir = LocalContext.current.cacheDir
    var preview by remember(item.id, item.previewUrl) { mutableStateOf<ImageBitmap?>(null) }
    var previewLoading by remember(item.id, item.previewUrl) { mutableStateOf(true) }
    LaunchedEffect(item.id, item.previewUrl) {
        previewLoading = true
        preview = FontBrowserNetwork.fetchItemPreview(item, cacheDir)
        previewLoading = false
    }

    val cardEdge = if (Pc.light) Color(0xA6FFFFFF) else Color(0x2CFFFFFF)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(SmoothRoundedCornerShape(16.dp))
            .background(cardBg)
            .padding(10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(SmoothRoundedCornerShape(8.dp))
                .background(Color.White)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val bmp = preview
            when {
                bmp != null -> {
                    Image(
                        bitmap = bmp,
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                previewLoading -> {
                    val shimmer = rememberSkeletonShimmerBrush(isLight = true)
                    Box(
                        Modifier
                            .fillMaxWidth(0.74f)
                            .height(24.dp)
                            .clip(SmoothRoundedCornerShape(8.dp))
                            .background(shimmer),
                    )
                }
                else -> {
                    Text(
                        item.name,
                        color = Color(0xFF141518),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(item.name, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.author, color = subInk, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.license, color = subInk.copy(alpha = 0.8f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (added) Color(0xFF2ECC71) else accent)
                    .clickable(enabled = !busy, onClick = onAdd)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when {
                        busy -> "..."
                        added -> "Added"
                        else -> "Add"
                    },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun rememberSkeletonShimmerBrush(isLight: Boolean): Brush {
    val transition = rememberInfiniteTransition(label = "fontSkeleton")
    val shift by transition.animateFloat(
        initialValue = -360f,
        targetValue = 1080f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "fontSkeletonShift",
    )
    val colors = if (isLight) {
        listOf(Color(0x1C000000), Color(0x0A000000), Color(0x1C000000))
    } else {
        listOf(Color(0x1EFFFFFF), Color(0x3AFFFFFF), Color(0x1EFFFFFF))
    }
    return Brush.linearGradient(
        colors = colors,
        start = Offset(shift, 0f),
        end = Offset(shift + 320f, 180f),
    )
}

@Composable
private fun FontBrowserSkeletonGrid(
    cardBg: Color,
    cardEdge: Color,
    isLight: Boolean,
) {
    val shimmer = rememberSkeletonShimmerBrush(isLight)
    val previewShimmer = rememberSkeletonShimmerBrush(isLight = true)
    val titleFractions = listOf(0.72f, 0.58f, 0.80f, 0.64f)
    val authorFractions = listOf(0.52f, 0.44f, 0.60f, 0.48f)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 225.dp),
        userScrollEnabled = false,
        contentPadding = PaddingValues(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(12) { idx ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(SmoothRoundedCornerShape(16.dp))
                    .background(cardBg)
                    .padding(10.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                        .clip(SmoothRoundedCornerShape(8.dp))
                        .background(if (isLight) Color(0xD8FFFFFF) else Color(0xCCEEF0F4))
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(titleFractions[idx % titleFractions.size])
                            .height(22.dp)
                            .clip(SmoothRoundedCornerShape(7.dp))
                            .background(previewShimmer),
                    )
                }
                Spacer(Modifier.height(9.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.weight(1f).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(titleFractions[(idx + 1) % titleFractions.size])
                                .height(12.dp)
                                .clip(SmoothRoundedCornerShape(6.dp))
                                .background(shimmer),
                        )
                        Box(
                            Modifier
                                .fillMaxWidth(authorFractions[idx % authorFractions.size])
                                .height(9.dp)
                                .clip(SmoothRoundedCornerShape(5.dp))
                                .background(shimmer),
                        )
                        Box(
                            Modifier
                                .fillMaxWidth(0.38f)
                                .height(8.dp)
                                .clip(SmoothRoundedCornerShape(4.dp))
                                .background(shimmer),
                        )
                    }
                    Box(
                        Modifier
                            .size(56.dp, 28.dp)
                            .clip(CircleShape)
                            .background(shimmer),
                    )
                }
            }
        }
    }
}
