package io.github.artcraftandroid.procraft.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import java.util.zip.ZipInputStream

internal enum class FontSource(val label: String, val siteUrl: String) {
    DAFONT("DaFont", "https://www.dafont.com"),
    GOOGLE("Google Fonts", "https://fonts.google.com"),
    FONTS1001("1001Fonts", "https://www.1001fonts.com"),
}

internal data class RemoteFontItem(
    val id: String,
    val name: String,
    val author: String,
    val license: String,
    val previewUrl: String?,
    val downloadUrl: String,
    val source: FontSource,
)

private object FontBrowserNetwork {
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private val previewCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > 120
    })
    @Volatile
    private var cachedGoogleFonts: List<RemoteFontItem>? = null
    @Volatile
    private var cachedFontSquirrel: List<RemoteFontItem>? = null

    private fun httpGetBytes(urlStr: String, ua: String = UA, referer: String? = null): ByteArray {
        var current = urlStr
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 18000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json,image/*,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                setRequestProperty("Connection", "close")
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

    private fun httpGetText(urlStr: String, ua: String = UA): String =
        String(httpGetBytes(urlStr, ua), Charsets.UTF_8)

    private fun unescapeHtml(s: String): String = s
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .trim()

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

    fun search(source: FontSource, query: String): List<RemoteFontItem> = when (source) {
        FontSource.DAFONT -> fetchDaFont(query)
        FontSource.GOOGLE -> fetchGoogleFonts(query)
        FontSource.FONTS1001 -> runCatching { fetch1001Fonts(query) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: fetchFontSquirrelFallback(query)
    }

    private fun fetchDaFont(query: String): List<RemoteFontItem> {
        val q = query.trim()
        val url = if (q.isEmpty()) {
            "https://www.dafont.com/top.php?fpp=30"
        } else {
            "https://www.dafont.com/search.php?q=${URLEncoder.encode(q, "UTF-8")}&fpp=30"
        }
        val html = httpGetText(url)
        val out = ArrayList<RemoteFontItem>()
        val dlRegex = Regex("""href="(//dl\.dafont\.com/dl/\?f=([^"]+))"""")
        val seen = HashSet<String>()
        for (m in dlRegex.findAll(html)) {
            val dlUrl = "https:" + m.groupValues[1]
            val slug = m.groupValues[2]
            if (!seen.add(slug)) continue
            val start = (m.range.first - 1400).coerceAtLeast(0)
            val end = (m.range.last + 1400).coerceAtMost(html.length)
            val chunk = html.substring(start, end)

            val name = Regex("""class="lv1left[^"]*"[^>]*>.*?<a[^>]*>([^<]+)</a>""", RegexOption.DOT_MATCHES_ALL)
                .find(chunk)?.groupValues?.get(1)?.let(::unescapeHtml)
                ?: slug.replace('_', ' ').replaceFirstChar { it.uppercase() }

            val author = Regex("""by\s*<a[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE)
                .find(chunk)?.groupValues?.get(1)?.let { "by ${unescapeHtml(it)}" }
                ?: "DaFont"

            val license = Regex("""class="lv2right[^"]*"[^>]*>.*?<a[^>]*>([^<]+)</a>""", RegexOption.DOT_MATCHES_ALL)
                .find(chunk)?.groupValues?.get(1)?.let(::unescapeHtml)
                ?: "Check license on DaFont"

            val previewPath = Regex("""background-image:url\(([^)]+)\)""")
                .find(chunk)?.groupValues?.get(1)?.trim('\'', '"')
            val previewUrl = when {
                previewPath == null -> null
                previewPath.startsWith("//") -> "https:$previewPath"
                previewPath.startsWith("/") -> "https://www.dafont.com$previewPath"
                previewPath.startsWith("http") -> previewPath
                else -> "https://www.dafont.com/$previewPath"
            }

            out.add(
                RemoteFontItem(
                    id = "dafont:$slug",
                    name = name,
                    author = author,
                    license = license,
                    previewUrl = previewUrl,
                    downloadUrl = dlUrl,
                    source = FontSource.DAFONT,
                ),
            )
        }
        return out
    }

    private fun fetchGoogleFonts(query: String): List<RemoteFontItem> {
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
                    val category = obj.optString("category", "Open Source")
                    list.add(
                        RemoteFontItem(
                            id = "gfonts:$family",
                            name = family,
                            author = if (designers.isNotBlank()) "by $designers" else "Google Fonts",
                            license = "$category · Open Source",
                            previewUrl = null,
                            downloadUrl = "https://fonts.googleapis.com/css2?family=${URLEncoder.encode(family, "UTF-8")}",
                            source = FontSource.GOOGLE,
                        ),
                    )
                }
                list
            }.getOrNull()

            val list = if (!fromMetadata.isNullOrEmpty()) {
                fromMetadata
            } else {
                // Fallback: Fontsource public JSON mirror of all Google Fonts
                val raw = httpGetText("https://api.fontsource.org/v1/fonts")
                val arr = org.json.JSONArray(raw.trim())
                val out = ArrayList<RemoteFontItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val family = obj.optString("family").takeIf { it.isNotBlank() } ?: continue
                    val category = obj.optString("category", "Open Source")
                    out.add(
                        RemoteFontItem(
                            id = "gfonts:$family",
                            name = family,
                            author = "Google Fonts",
                            license = "$category · Open Source",
                            previewUrl = null,
                            downloadUrl = "https://fonts.googleapis.com/css2?family=${URLEncoder.encode(family, "UTF-8")}",
                            source = FontSource.GOOGLE,
                        ),
                    )
                }
                out
            }
            cachedGoogleFonts = list
            list
        }
        val q = query.trim().lowercase()
        return if (q.isEmpty()) all.take(60) else all.filter { it.name.lowercase().contains(q) }.take(60)
    }

    private fun fetch1001Fonts(query: String): List<RemoteFontItem> {
        val q = query.trim()
        val url = if (q.isEmpty()) {
            "https://www.1001fonts.com/popular-fonts.html"
        } else {
            "https://www.1001fonts.com/search.html?search=${URLEncoder.encode(q, "UTF-8")}"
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
                    id = "1001:$slug",
                    name = name,
                    author = "1001Fonts",
                    license = "Check license on 1001Fonts",
                    previewUrl = previewRaw,
                    downloadUrl = "$host$dlPath",
                    source = FontSource.FONTS1001,
                ),
            )
        }
        return out
    }

    private fun fetchFontSquirrelFallback(query: String): List<RemoteFontItem> {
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
                    ),
                )
            }
            cachedFontSquirrel = list
            list
        }
        val q = query.trim().lowercase()
        return if (q.isEmpty()) all.take(60) else all.filter { it.name.lowercase().contains(q) }.take(60)
    }

    /** Downloads a font (.ttf/.otf directly or extracted from .zip) and returns (fileName, bytes). */
    fun downloadFontFile(item: RemoteFontItem): Pair<String, ByteArray>? {
        if (item.source == FontSource.GOOGLE) {
            val css = runCatching { httpGetText(item.downloadUrl, ua = "Java/17") }.getOrNull()
                ?: httpGetText("https://fonts.googleapis.com/css?family=${URLEncoder.encode(item.name, "UTF-8")}", ua = "Mozilla/4.0")
            val ttfUrl = Regex("""url\((https://fonts\.gstatic\.com/[^)]+\.(?:ttf|otf))\)""")
                .find(css)?.groupValues?.get(1) ?: return null
            val bytes = httpGetBytes(ttfUrl)
            val safeName = item.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".ttf"
            return safeName to bytes
        }

        val raw = httpGetBytes(item.downloadUrl, referer = item.source.siteUrl)
        // Check if ZIP (PK header)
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
internal fun FontBrowserDialog(vm: CanvasViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf(FontSource.DAFONT) }
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<RemoteFontItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val downloadingIds = remember { mutableStateMapOf<String, Boolean>() }
    val addedIds = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(source, query) {
        if (query.isNotEmpty()) delay(320L)
        loading = true
        errorMsg = null
        val res = withContext(Dispatchers.IO) { runCatching { FontBrowserNetwork.search(source, query) } }
        res.onSuccess {
            items = it
            if (it.isEmpty()) errorMsg = "No fonts found."
        }.onFailure {
            items = emptyList()
            errorMsg = "Could not load ${source.label} (${it.message ?: "network error"})." 
        }
        loading = false
    }

    val isLight = Pc.light
    val sheetBg = if (isLight) Color(0xF0F4F6F8) else Color(0xEC1E1F23)
    val cardBg = if (isLight) Color(0xE8FFFFFF) else Color(0xCC2A2B30)
    val ink = if (isLight) Color(0xFF141518) else Color(0xFFF2F3F5)
    val subInk = if (isLight) Color(0xFF666A73) else Color(0xFF9EA2AB)
    val accent = Pc.Accent

    val atOrigin = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
        }
    }

    PcPopup(atOrigin, onDismissRequest = onClose, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x88000000))
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth(0.86f)
                    .fillMaxHeight(0.86f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(sheetBg)
                    .border(1.dp, if (isLight) Color(0x40FFFFFF) else Color(0x28FFFFFF), RoundedCornerShape(24.dp))
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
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
                                    .clickable { source = src }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Text(src.label, color = if (active) Color.White else ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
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

                // Search bar + open site link
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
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
                            onValueChange = { query = it },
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
                            modifier = Modifier.clickable { query = "" }.padding(horizontal = 8.dp),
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

                Spacer(Modifier.height(12.dp))

                // Content Grid
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when {
                        loading -> {
                            CircularProgressIndicator(color = accent, modifier = Modifier.align(Alignment.Center))
                        }
                        errorMsg != null -> {
                            Text(errorMsg!!, color = subInk, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
                        }
                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 240.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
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
    var preview by remember(item.previewUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(item.previewUrl) {
        val url = item.previewUrl ?: return@LaunchedEffect
        preview = withContext(Dispatchers.IO) { FontBrowserNetwork.fetchPreviewBitmap(url) }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .padding(10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val bmp = preview
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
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
