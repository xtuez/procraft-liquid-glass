package io.github.artcraftandroid.procraft.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import android.graphics.RuntimeShader
import android.graphics.RenderEffect
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.util.Size as AndroidSize
import android.view.ViewTreeObserver
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.core.content.ContextCompat
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.gallery.Artwork
import io.github.artcraftandroid.procraft.gallery.GalleryEntry
import io.github.artcraftandroid.procraft.gallery.Stack
import io.github.artcraftandroid.procraft.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

internal val PRO6_SIDEBAR_WIDTH: Dp = 308.dp

@Stable
internal data class GalleryTag(
    val id: String,
    val label: String,
    val colorArgb: Long,
    val isCustom: Boolean = false,
) {
    val color: Color get() = Color(colorArgb)
}

internal val DEFAULT_GALLERY_TAGS: List<GalleryTag> = listOf(
    GalleryTag("red", "Red", 0xFFFF453AL),
    GalleryTag("orange", "Orange", 0xFFFF9F0AL),
    GalleryTag("yellow", "Yellow", 0xFFFFD60AL),
    GalleryTag("green", "Green", 0xFF30D158L),
    GalleryTag("blue", "Blue", 0xFF0A84FFL),
    GalleryTag("purple", "Purple", 0xFFBF5AF2L),
)

internal enum class GallerySortMode(val label: String) {
    CUSTOM("Default"),
    DATE_DESC("Newest"),
    DATE_ASC("Oldest"),
    NAME_ASC("Name (A–Z)"),
    SIZE_DESC("Largest Size"),
}

internal sealed interface GallerySection {
    data object OnDevice : GallerySection
    data object PhotosGallery : GallerySection
    data object AppStorage : GallerySection
    data class Tag(val tag: GalleryTag) : GallerySection
}

@Stable
internal class GalleryTagStore(context: Context) {
    private val prefs = context.getSharedPreferences("gallery_pro6_tags", Context.MODE_PRIVATE)
    private val customTags = mutableStateListOf<GalleryTag>()
    private val map = mutableStateMapOf<String, String>()
    var version by mutableIntStateOf(0)
        private set

    val allTags: List<GalleryTag>
        get() = DEFAULT_GALLERY_TAGS + customTags

    init {
        val rawCustom = prefs.getString("custom_tags_json", null)
        if (!rawCustom.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(rawCustom)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val label = o.optString("label").trim()
                    val color = o.optLong("color", 0xFF0A84FFL)
                    if (id.isNotEmpty() && label.isNotEmpty()) {
                        customTags.add(GalleryTag(id, label, color, isCustom = true))
                    }
                }
            }
        }
        val raw = prefs.getString("tags_json", null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val tid = obj.optString(k)
                    if (tagById(tid) != null) map[k] = tid
                }
            }
        }
    }

    fun tagById(id: String?): GalleryTag? =
        if (id.isNullOrBlank()) null else allTags.firstOrNull { it.id == id }

    fun tagOf(folderName: String): GalleryTag? = tagById(map[folderName])

    private fun persistMap() {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        prefs.edit().putString("tags_json", obj.toString()).apply()
        version++
    }

    private fun persistCustomTags() {
        val arr = JSONArray()
        for (t in customTags) {
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("label", t.label)
                    put("color", t.colorArgb)
                },
            )
        }
        prefs.edit().putString("custom_tags_json", arr.toString()).apply()
        version++
    }

    fun addCustomTag(label: String, colorArgb: Long): GalleryTag {
        val clean = label.trim().take(28).ifEmpty { "Tag" }
        val tag = GalleryTag(
            id = "custom_${System.currentTimeMillis()}_${customTags.size}",
            label = clean,
            colorArgb = colorArgb or 0xFF000000L,
            isCustom = true,
        )
        customTags.add(tag)
        persistCustomTags()
        return tag
    }

    fun deleteCustomTag(tagId: String) {
        if (!customTags.removeAll { it.id == tagId }) return
        val toRemove = map.entries.filter { it.value == tagId }.map { it.key }
        toRemove.forEach { map.remove(it) }
        persistCustomTags()
        persistMap()
    }

    fun setTag(folderName: String, tag: GalleryTag?) {
        if (tag == null) map.remove(folderName) else map[folderName] = tag.id
        persistMap()
    }

    fun setTagsForMany(folderNames: Collection<String>, tag: GalleryTag?) {
        if (folderNames.isEmpty()) return
        for (name in folderNames) {
            if (tag == null) map.remove(name) else map[name] = tag.id
        }
        persistMap()
    }

    fun toggleTag(folderName: String, tag: GalleryTag) {
        setTag(folderName, if (map[folderName] == tag.id) null else tag)
    }

    fun countOf(tag: GalleryTag, validFolders: Set<String>): Int =
        map.count { (k, v) -> v == tag.id && k in validFolders }

    fun exportBackupJson(): JSONObject {
        val customArr = JSONArray()
        for (t in customTags) {
            customArr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("label", t.label)
                    put("color", t.colorArgb)
                },
            )
        }
        val mapObj = JSONObject()
        for ((k, v) in map) mapObj.put(k, v)
        return JSONObject().apply {
            put("custom_tags", customArr)
            put("map", mapObj)
        }
    }

    fun importBackupJson(obj: JSONObject) {
        var customChanged = false
        val arr = obj.optJSONArray("custom_tags")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val label = o.optString("label").trim()
                val color = o.optLong("color", 0xFF0A84FFL) or 0xFF000000L
                if (id.isNotEmpty() && label.isNotEmpty() && tagById(id) == null) {
                    customTags.add(GalleryTag(id, label, color, isCustom = true))
                    customChanged = true
                }
            }
        }
        if (customChanged) persistCustomTags()

        var mapChanged = false
        val mapObj = obj.optJSONObject("map")
        if (mapObj != null) {
            val keys = mapObj.keys()
            while (keys.hasNext()) {
                val folder = keys.next()
                val tid = mapObj.optString(folder)
                if (tagById(tid) != null) {
                    map[folder] = tid
                    mapChanged = true
                }
            }
        }
        if (mapChanged) persistMap()
    }

    fun ensureTag(id: String?, label: String, colorArgb: Long): GalleryTag {
        tagById(id)?.let { return it }
        allTags.firstOrNull { it.label.equals(label, ignoreCase = true) && it.colorArgb == (colorArgb or 0xFF000000L) }
            ?.let { return it }
        return addCustomTag(label, colorArgb)
    }
}

/**
 * Builds "On My Xiaomi Pad", "On My Huawei Pad", "On My Samsung", etc. from Android Build info.
 */
internal fun detectDeviceLocationLabel(isTablet: Boolean): String {
    val rawMan = (Build.MANUFACTURER ?: "").trim()
    val rawBrand = (Build.BRAND ?: "").trim()
    val rawModel = (Build.MODEL ?: "").trim()
    val lowMan = rawMan.lowercase(Locale.US)
    val lowBrand = rawBrand.lowercase(Locale.US)
    val lowModel = rawModel.lowercase(Locale.US)

    val brand = when {
        lowBrand == "redmi" || lowModel.contains("redmi") -> "Redmi"
        lowBrand == "poco" || lowModel.contains("poco") -> "POCO"
        lowMan.contains("xiaomi") || lowBrand.contains("xiaomi") -> "Xiaomi"
        lowMan.contains("huawei") || lowBrand.contains("huawei") -> "Huawei"
        lowMan.contains("honor") || lowBrand.contains("honor") -> "Honor"
        lowMan.contains("samsung") || lowBrand.contains("samsung") -> "Samsung"
        lowMan.contains("google") || lowModel.contains("pixel") -> "Pixel"
        lowMan.contains("lenovo") -> "Lenovo"
        lowMan.contains("oneplus") -> "OnePlus"
        lowMan.contains("oppo") -> "OPPO"
        lowMan.contains("vivo") -> "vivo"
        lowMan.contains("realme") -> "realme"
        lowMan.contains("asus") -> "ASUS"
        rawMan.isNotBlank() -> rawMan.replaceFirstChar { it.titlecase(Locale.US) }
        else -> "Device"
    }

    val isPad = isTablet || lowModel.contains("pad") || lowModel.contains("tab")
    val suffix = when {
        !isPad -> ""
        brand == "Samsung" -> " Tab"
        brand == "Pixel" -> " Tablet"
        else -> " Pad"
    }
    return "On My $brand$suffix"
}

internal fun formatPro6Bytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L)
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        b >= gb -> String.format(Locale.US, "%.2f GB", b / gb)
        b >= mb -> String.format(Locale.US, "%.1f MB", b / mb)
        b >= kb -> String.format(Locale.US, "%.0f KB", b / kb)
        else -> "$b B"
    }
}

internal data class ProjectStorageItem(
    val artwork: Artwork,
    val stackName: String?,
    val artworkBytes: Long,
    val timelapseBytes: Long,
    val cacheBytes: Long,
    val cacheFiles: List<File>,
) {
    val totalBytes: Long get() = artworkBytes + timelapseBytes + cacheBytes
}

private fun dirBytes(f: File): Long {
    if (!f.exists()) return 0L
    if (f.isFile) return f.length()
    var sum = 0L
    f.listFiles()?.forEach { sum += dirBytes(it) }
    return sum
}

private fun diskCacheArtworkKey(dir: File): String {
    var h = 0xcbf29ce484222325UL
    for (b in dir.path.toByteArray(Charsets.UTF_8)) {
        h = h xor b.toUByte().toULong()
        h *= 0x1000000001b3UL
    }
    return "%016x".format(java.util.Locale.US, h.toLong())
}

internal fun scanProjectStorage(
    entries: List<GalleryEntry>,
    diskCacheDir: File,
): List<ProjectStorageItem> {
    val flat = mutableListOf<Pair<Artwork, String?>>()
    val seen = HashSet<String>()
    for (e in entries) {
        when (e) {
            is Artwork -> if (seen.add(e.dir.path)) flat.add(e to null)
            is Stack -> e.artworks.forEach { art ->
                if (seen.add(art.dir.path)) flat.add(art to e.name)
            }
        }
    }
    if (flat.isEmpty()) return emptyList()

    val scanned = runCatching {
        io.github.artcraftandroid.procraft.core.scanProjectsStorage(
            flat.map { it.first.dir.path },
            diskCacheDir.path,
        )
    }.getOrNull()

    if (scanned != null && scanned.size == flat.size) {
        return flat.indices.map { i ->
            val (art, stackName) = flat[i]
            val r = scanned[i]
            ProjectStorageItem(
                artwork = art,
                stackName = stackName,
                artworkBytes = r.artworkBytes.toLong(),
                timelapseBytes = r.timelapseBytes.toLong(),
                cacheBytes = r.cacheBytes.toLong(),
                cacheFiles = r.cachePaths.map(::File),
            )
        }.sortedByDescending { it.totalBytes }
    }

    return flat.map { (art, stackName) ->
        val tlBytes = dirBytes(File(art.dir, "timelapse"))
        val totalDir = dirBytes(art.dir)
        ProjectStorageItem(
            artwork = art,
            stackName = stackName,
            artworkBytes = (totalDir - tlBytes).coerceAtLeast(0L),
            timelapseBytes = tlBytes,
            cacheBytes = 0L,
            cacheFiles = emptyList(),
        )
    }.sortedByDescending { it.totalBytes }
}

internal data class StackTreeNode(
    val stack: Stack,
    val depth: Int,
)

internal fun scanAllStacksTree(
    store: io.github.artcraftandroid.procraft.gallery.ArtworkStore,
    at: File = store.root,
    depth: Int = 0,
    out: MutableList<StackTreeNode> = mutableListOf(),
): List<StackTreeNode> {
    if (depth >= 12) return out
    for (e in store.list(at)) {
        if (e is Stack) {
            out.add(StackTreeNode(e, depth))
            scanAllStacksTree(store, e.dir, depth + 1, out)
        }
    }
    return out
}

internal fun filterAndSortGalleryEntries(
    entries: List<GalleryEntry>,
    inStack: Boolean,
    section: GallerySection,
    query: String,
    sortMode: GallerySortMode,
    tagStore: GalleryTagStore,
    sizeByFolder: Map<String, Long>,
): List<GalleryEntry> {
    val q = query.trim().lowercase(Locale.US)
    val filterTag = (section as? GallerySection.Tag)?.tag

    val filtered: List<GalleryEntry> = if (filterTag != null || q.isNotEmpty()) {
        val flat = if (inStack) {
            entries
        } else {
            val out = mutableListOf<GalleryEntry>()
            for (e in entries) {
                when (e) {
                    is Artwork -> out.add(e)
                    is Stack -> {
                        if (filterTag == null && q.isNotEmpty() && e.name.lowercase(Locale.US).contains(q)) {
                            out.add(e)
                        }
                        out.addAll(e.artworks)
                    }
                }
            }
            out
        }
        val seen = HashSet<String>()
        flat.filter { e ->
            val tagOk = filterTag == null || (e is Artwork && tagStore.tagOf(e.dir.name)?.id == filterTag.id)
            val queryOk = q.isEmpty() || e.name.lowercase(Locale.US).contains(q)
            tagOk && queryOk && seen.add(e.dir.path)
        }
    } else {
        entries
    }

    fun entryBytes(e: GalleryEntry): Long = when (e) {
        is Artwork -> sizeByFolder[e.dir.name] ?: 0L
        is Stack -> e.artworks.sumOf { sizeByFolder[it.dir.name] ?: 0L }
    }

    return when (sortMode) {
        GallerySortMode.CUSTOM -> filtered
        GallerySortMode.DATE_DESC -> filtered.sortedByDescending { it.modified }
        GallerySortMode.DATE_ASC -> filtered.sortedBy { it.modified }
        GallerySortMode.NAME_ASC -> filtered.sortedBy { it.name.lowercase(Locale.US) }
        GallerySortMode.SIZE_DESC -> filtered.sortedByDescending { entryBytes(it) }
    }
}

// =========================================================================
// Crisp Vector-Style Canvas Icons
// =========================================================================

@Composable
internal fun SidebarToggleGlyph(tint: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        val sw = 1.7.dp.toPx()
        val pad = 2.dp.toPx()
        val w = size.width - pad * 2
        val h = size.height - pad * 2
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(w, h),
            cornerRadius = CornerRadius(4.dp.toPx()),
            style = Stroke(width = sw),
        )
        val splitX = pad + w * 0.34f
        drawLine(tint, Offset(splitX, pad), Offset(splitX, pad + h), strokeWidth = sw)
        val lx0 = pad + w * 0.11f
        val lx1 = pad + w * 0.23f
        for (i in 0..2) {
            val ly = pad + h * (0.28f + i * 0.22f)
            drawLine(tint, Offset(lx0, ly), Offset(lx1, ly), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun SearchGlyph(tint: Color, modifier: Modifier = Modifier.size(17.dp)) {
    Canvas(modifier) {
        val sw = 1.8.dp.toPx()
        val r = size.minDimension * 0.31f
        val c = Offset(size.width * 0.42f, size.height * 0.42f)
        drawCircle(tint, radius = r, center = c, style = Stroke(width = sw))
        drawLine(
            tint,
            start = Offset(c.x + r * 0.72f, c.y + r * 0.72f),
            end = Offset(size.width * 0.86f, size.height * 0.86f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun PhotosGlyph(tint: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier) {
        val sw = 1.6.dp.toPx()
        val pad = 1.8.dp.toPx()
        val w = size.width - pad * 2
        val h = size.height - pad * 2
        drawRoundRect(tint, Offset(pad, pad), Size(w, h), CornerRadius(3.8.dp.toPx()), style = Stroke(sw))
        drawCircle(tint, radius = 1.7.dp.toPx(), center = Offset(pad + w * 0.30f, pad + h * 0.32f))
        val p = Path().apply {
            moveTo(pad + w * 0.10f, pad + h * 0.84f)
            lineTo(pad + w * 0.42f, pad + h * 0.50f)
            lineTo(pad + w * 0.62f, pad + h * 0.68f)
            lineTo(pad + w * 0.76f, pad + h * 0.52f)
            lineTo(pad + w * 0.92f, pad + h * 0.84f)
        }
        drawPath(p, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun DevicePadGlyph(tint: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier) {
        val sw = 1.6.dp.toPx()
        val padX = 2.6.dp.toPx()
        val padY = 1.4.dp.toPx()
        val w = size.width - padX * 2
        val h = size.height - padY * 2
        drawRoundRect(tint, Offset(padX, padY), Size(w, h), CornerRadius(3.dp.toPx()), style = Stroke(sw))
        drawLine(
            tint,
            Offset(size.width * 0.40f, padY + h - 2.6.dp.toPx()),
            Offset(size.width * 0.60f, padY + h - 2.6.dp.toPx()),
            strokeWidth = 1.4.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun StorageFolderGlyph(tint: Color, modifier: Modifier = Modifier.size(19.dp)) {
    Canvas(modifier) {
        val sw = 1.6.dp.toPx()
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.10f, h * 0.28f)
            lineTo(w * 0.10f, h * 0.80f)
            lineTo(w * 0.90f, h * 0.80f)
            lineTo(w * 0.90f, h * 0.34f)
            lineTo(w * 0.50f, h * 0.34f)
            lineTo(w * 0.40f, h * 0.22f)
            lineTo(w * 0.16f, h * 0.22f)
            close()
        }
        drawPath(p, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
    }
}

// =========================================================================
// Fake Liquid Glass Rounded Capsule (matching top-right header pills)
// =========================================================================

@Composable
private fun FakeGlassCapsule(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val isLight = Pc.light
    if (Pc.disableLiquidGlass) {
        Box(
            modifier
                .clip(CircleShape)
                .background(Pc.Capsule)
                .border(1.dp, Pc.CapsuleEdge, CircleShape),
            contentAlignment = Alignment.CenterStart,
        ) {
            content()
        }
        return
    }
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(GALLERY_HEADER_LIQUID_GLASS_AGSL) else null
    }
    // Feed the exact same shader as Sort/Select/Import/+ over a matching sidebar backdrop
    val glassSourceBg = if (isLight) Color(0xFFE7E8EC) else Color(0xFF060608)
    val shadowAmbient = if (isLight) Color(0x1C000000) else Color(0x44000000)
    val shadowSpot = if (isLight) Color(0x28000000) else Color(0x66000000)
    val specularEdge = if (isLight) Color(0xB0FFFFFF) else Color(0x42FFFFFF)

    Box(
        modifier
            .clip(CircleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val w = size.width
                        val h = size.height
                        if (w > 1f && h > 1f) {
                            runtimeShader.setFloatUniform("uSize", w, h)
                            runtimeShader.setFloatUniform("uRadius", h * 0.5f)
                            runtimeShader.setFloatUniform("uDensity", density)
                            runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                            renderEffect = RenderEffect
                                .createRuntimeShaderEffect(runtimeShader, "content")
                                .asComposeRenderEffect()
                        }
                    }
                    .drawBehind { drawRect(glassSourceBg) },
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(if (isLight) Color(0xCCFFFFFF) else Color(0xCC0D0E12)),
            )
        }
        content()
    }
}

// =========================================================================
// Procreate 6 Style Left Sidebar (wider 296dp, bigger logo, glassy rounded search)
// =========================================================================

@Composable
internal fun GalleryPro6Sidebar(
    deviceLabel: String,
    section: GallerySection,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onSelectSection: (GallerySection) -> Unit,
    onToggleSidebar: () -> Unit,
    onAbout: () -> Unit,
    onCreateTag: () -> Unit,
    onDeleteTag: (GalleryTag) -> Unit,
    tagStore: GalleryTagStore,
    allArtworkFolders: Set<String>,
    totalProjectBytes: Long,
    diskCacheBytes: Long,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val isLight = Pc.light
    val sidebarBg = if (isLight) Color(0xFFE7E8EC) else Color(0xFF141518)
    val cardBorder = if (isLight) Color(0xFFDADADA) else Color(0xFF2E3036)
    val cardShape = SmoothRoundedCornerShape(20.dp)
    val mutedInk = Pc.GallerySize
    val mainInk = Pc.GalleryText

    Box(
        modifier
            .fillMaxHeight()
            .padding(start = 10.dp, top = topPadding + 10.dp, bottom = 10.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(cardShape)
                .background(sidebarBg)
                .padding(top = 14.dp, start = 12.dp, end = 12.dp, bottom = 14.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            // Top Brand Row: Sidebar Toggle + Bigger ProCraft Liquid Glass Edition Logo
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FakeGlassCapsule(
                    Modifier
                        .size(38.dp)
                        .clickable(onClick = onToggleSidebar),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        SidebarToggleGlyph(mainInk)
                    }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onAbout,
                        ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Liquid Glass ",
                            color = Pc.GalleryTitle,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            "EDITION",
                            color = Color(0xFFFFD700),
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                    Text(
                        "ProCraft",
                        color = Pc.GalleryTitle,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.offset(y = (-4).dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Rounded Glassy Search Bar (matching Sort/Select/Import capsule aesthetic)
            FakeGlassCapsule(
                Modifier
                    .fillMaxWidth()
                    .height(42.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    SearchGlyph(mutedInk)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                if (section == GallerySection.PhotosGallery) "Search photos & albums" else tr("Search"),
                                color = mutedInk,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = {
                                onSearchChange(it)
                                if (it.isNotEmpty() && section == GallerySection.AppStorage) {
                                    onSelectSection(GallerySection.OnDevice)
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = mainInk, fontSize = 15.sp),
                            cursorBrush = SolidColor(Pc.Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(mutedInk.copy(alpha = 0.35f))
                                .clickable { onSearchChange("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("×", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            // Locations Section
            Text(
                tr("Locations"),
                color = mutedInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(4.dp))

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // 1. Photos & Gallery
                val photosSel = section == GallerySection.PhotosGallery
                SidebarRow(
                    label = "Photos & Gallery",
                    selected = photosSel,
                    ink = mainInk,
                    trailing = "Media",
                    mutedInk = mutedInk,
                    onClick = { onSelectSection(GallerySection.PhotosGallery) },
                ) {
                    PhotosGlyph(if (photosSel) Color.White else mainInk)
                }

                // 2. On My <Device>
                val devSel = section == GallerySection.OnDevice
                SidebarRow(
                    label = deviceLabel,
                    selected = devSel,
                    ink = mainInk,
                    trailing = allArtworkFolders.size.toString(),
                    mutedInk = mutedInk,
                    onClick = { onSelectSection(GallerySection.OnDevice) },
                ) {
                    DevicePadGlyph(if (devSel) Color.White else mainInk)
                }

                // 3. App Storage
                val storageSel = section == GallerySection.AppStorage
                SidebarRow(
                    label = "App Storage",
                    selected = storageSel,
                    ink = mainInk,
                    trailing = formatPro6Bytes(totalProjectBytes + diskCacheBytes),
                    mutedInk = mutedInk,
                    onClick = { onSelectSection(GallerySection.AppStorage) },
                ) {
                    StorageFolderGlyph(if (storageSel) Color.White else mainInk)
                }
            }

            Spacer(Modifier.height(20.dp))

            // Tags Section (with "+" button to create custom tags)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Tags"), color = mutedInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (section is GallerySection.Tag) {
                        Text(
                            "Clear",
                            color = Pc.Accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onSelectSection(GallerySection.OnDevice) },
                        )
                    }
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(if (isLight) Color(0x16000000) else Color(0x1EFFFFFF))
                            .clickable(onClick = onCreateTag),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+", color = mainInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (tag in tagStore.allTags) {
                    val selected = (section as? GallerySection.Tag)?.tag?.id == tag.id
                    val cnt = tagStore.countOf(tag, allArtworkFolders)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .clip(CircleShape)
                            .background(if (selected) Pc.Accent else Color.Transparent)
                            .clickable {
                                onSelectSection(if (selected) GallerySection.OnDevice else GallerySection.Tag(tag))
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(tag.color)
                                    .then(if (selected) Modifier.border(1.75.dp, Color.White, CircleShape) else Modifier),
                            )
                        }
                        Text(
                            tag.label,
                            color = if (selected) Color.White else mainInk,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (cnt > 0) {
                            Text(
                                cnt.toString(),
                                color = if (selected) Color.White.copy(alpha = 0.86f) else mutedInk,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                            )
                        }
                        if (tag.isCustom) {
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) Color(0x33FFFFFF) else Color(0x16808088))
                                    .clickable { onDeleteTag(tag) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "×",
                                    color = if (selected) Color.White else mutedInk,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarRow(
    label: String,
    selected: Boolean,
    ink: Color,
    trailing: String?,
    mutedInk: Color,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(CircleShape)
            .background(if (selected) Pc.Accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { leading() }
        Text(
            label,
            color = if (selected) Color.White else ink,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                trailing,
                color = if (selected) Color.White.copy(alpha = 0.86f) else mutedInk,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}

// =========================================================================
// In-App Device Media Browser (TikTok / Alight Motion style)
// =========================================================================

private const val PERM_READ_MEDIA_IMAGES = "android.permission.READ_MEDIA_IMAGES"
private const val PERM_READ_VISUAL_SELECTED = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
private const val PERM_READ_EXTERNAL = "android.permission.READ_EXTERNAL_STORAGE"

private enum class MediaAccessLevel { NONE, PARTIAL, FULL }

private fun checkMediaAccess(context: Context): MediaAccessLevel {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 34 -> when {
            granted(PERM_READ_MEDIA_IMAGES) -> MediaAccessLevel.FULL
            granted(PERM_READ_VISUAL_SELECTED) -> MediaAccessLevel.PARTIAL
            else -> MediaAccessLevel.NONE
        }
        Build.VERSION.SDK_INT == 33 -> if (granted(PERM_READ_MEDIA_IMAGES)) MediaAccessLevel.FULL else MediaAccessLevel.NONE
        else -> if (granted(PERM_READ_EXTERNAL)) MediaAccessLevel.FULL else MediaAccessLevel.NONE
    }
}

private fun requiredMediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(PERM_READ_MEDIA_IMAGES, PERM_READ_VISUAL_SELECTED)
    Build.VERSION.SDK_INT == 33 -> arrayOf(PERM_READ_MEDIA_IMAGES)
    else -> arrayOf(PERM_READ_EXTERNAL)
}

internal data class DeviceMediaPhoto(
    val id: Long,
    val uri: Uri,
    val name: String,
    val bucket: String,
    val width: Int,
    val height: Int,
)

private object MediaThumbCache {
    private val cache = object : LruCache<Long, ImageBitmap>(180) {}

    fun get(id: Long): ImageBitmap? = synchronized(cache) { cache.get(id) }

    fun put(id: Long, bmp: ImageBitmap) = synchronized(cache) { cache.put(id, bmp) }
}

private fun queryDevicePhotos(context: Context): List<DeviceMediaPhoto> {
    val out = mutableListOf<DeviceMediaPhoto>()
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Images.Media.WIDTH,
        MediaStore.Images.Media.HEIGHT,
    )
    runCatching {
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val wCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
            val hCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                val bucket = (if (bucketCol >= 0) cursor.getString(bucketCol) else null)?.takeIf { it.isNotBlank() } ?: "Other"
                val w = if (wCol >= 0) cursor.getInt(wCol) else 0
                val h = if (hCol >= 0) cursor.getInt(hCol) else 0
                out.add(DeviceMediaPhoto(id, uri, name, bucket, w, h))
            }
        }
    }
    return out
}

private fun loadDevicePhotoThumb(context: Context, item: DeviceMediaPhoto): ImageBitmap? {
    MediaThumbCache.get(item.id)?.let { return it }
    val bmp = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(item.uri, AndroidSize(320, 320), null)
        } else {
            null
        }
    }.getOrNull() ?: runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val maxSide = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
        val sample = (maxSide / 300).coerceAtLeast(1)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }.getOrNull()
    val img = bmp?.asImageBitmap()
    if (img != null) MediaThumbCache.put(item.id, img)
    return img
}

private fun loadDevicePhotoPreview(context: Context, uri: Uri): ImageBitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    val maxSide = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
    var sample = 1
    while (maxSide / (sample * 2) >= 1600) sample *= 2
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }?.asImageBitmap()
}.getOrNull()

@Composable
private fun DeviceMediaTile(
    item: DeviceMediaPhoto,
    selecting: Boolean = false,
    selectedOrder: Int = 0,
    onThumbReady: () -> Unit = {},
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val thumb by produceState<ImageBitmap?>(MediaThumbCache.get(item.id), item.id) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) { loadDevicePhotoThumb(context, item) }
            value = loaded
            if (loaded != null) onThumbReady()
        }
    }
    val chosen = selectedOrder > 0
    val tileBg = if (Pc.light) Color(0x14000000) else Color(0x1AFFFFFF)
    val shape = SmoothRoundedCornerShape(10.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(tileBg)
            .then(if (chosen) Modifier.border(2.5.dp, Pc.Accent, shape) else Modifier)
            .pointerInput(item.id, selecting, selectedOrder) {
                detectTapGestures(
                    onTap = { onTap() },
                    onLongPress = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onLongPress()
                    },
                )
            },
    ) {
        val img = thumb
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (chosen) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.22f)))
        }
        if (selecting) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (chosen) Pc.Accent else Color(0x66000000))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) {
                    Text(
                        text = selectedOrder.toString(),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
        if (item.width > 0 && item.height > 0) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .clip(SmoothRoundedCornerShape(5.dp))
                    .background(Color(0x88000000))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text("${item.width}×${item.height}", color = Color.White, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun GalleryMediaBrowserView(
    searchQuery: String,
    topPadding: Dp,
    screenWidth: Dp,
    onPickPhoto: (Uri) -> Unit,
    onPickPhotos: ((List<Uri>) -> Unit)? = null,
    onOpenSystemPicker: () -> Unit,
    onGridReady: ((LazyGridState) -> Unit)? = null,
    previewTopPadding: Dp = topPadding,
    onPreviewChanged: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    var permTick by remember { mutableIntStateOf(0) }
    var askedOnce by remember { mutableStateOf(false) }

    // Re-check permission automatically when user returns from Android App Settings
    DisposableEffect(view) {
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) permTick++
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        onDispose { view.viewTreeObserver.removeOnWindowFocusChangeListener(listener) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permTick++
    }

    val access = remember(permTick) { checkMediaAccess(context) }

    // Automatically request media access on first open (like TikTok / Alight Motion)
    LaunchedEffect(access) {
        if (access == MediaAccessLevel.NONE && !askedOnce) {
            askedOnce = true
            permLauncher.launch(requiredMediaPermissions())
        }
    }

    val isLight = Pc.light
    val cardBg = if (isLight) Color(0xFFFFFFFF) else Color(0xFF1C1C1C)
    val cardBorder = if (isLight) Color(0x14000000) else Color(0x1AFFFFFF)

    if (access == MediaAccessLevel.NONE) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = topPadding, start = 24.dp, end = 24.dp, bottom = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .width(380.dp)
                    .clip(SmoothRoundedCornerShape(24.dp))
                    .background(cardBg)
                    .border(0.75.dp, cardBorder, SmoothRoundedCornerShape(24.dp))
                    .padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Pc.Accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    PhotosGlyph(Pc.Accent, Modifier.size(28.dp))
                }
                Text(
                    "Allow Full Media Access",
                    color = Pc.GalleryTitle,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Allow media access so your device photos and albums appear directly here for instant canvas import.",
                    color = Pc.GallerySize,
                    fontSize = 13.5.sp,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(Pc.Accent)
                        .clickable { permLauncher.launch(requiredMediaPermissions()) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Allow Media Access", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    TextButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                )
                                context.startActivity(intent)
                            }
                        },
                    ) {
                        Text("Open Settings", color = Pc.GalleryText, fontSize = 13.5.sp)
                    }
                    TextButton(onClick = onOpenSystemPicker) {
                        Text("System Picker", color = Pc.Accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        return
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    val allPhotos by produceState<List<DeviceMediaPhoto>>(emptyList(), access, permTick, refreshTick) {
        value = withContext(Dispatchers.IO) { queryDevicePhotos(context) }
    }

    val albums = remember(allPhotos) {
        val counts = LinkedHashMap<String, Int>()
        for (p in allPhotos) counts[p.bucket] = (counts[p.bucket] ?: 0) + 1
        listOf("All Photos" to allPhotos.size) + counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
    var selectedAlbum by remember { mutableStateOf("All Photos") }
    if (albums.none { it.first == selectedAlbum }) {
        selectedAlbum = "All Photos"
    }

    val shownPhotos = remember(allPhotos, selectedAlbum, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        allPhotos.filter { item ->
            val albumOk = selectedAlbum == "All Photos" || item.bucket == selectedAlbum
            val qOk = q.isEmpty() || item.name.lowercase(Locale.US).contains(q) || item.bucket.lowercase(Locale.US).contains(q)
            albumOk && qOk
        }
    }

    val cols = when {
        screenWidth >= 980.dp -> 6
        screenWidth >= 720.dp -> 5
        screenWidth >= 500.dp -> 4
        else -> 3
    }

    val mediaGrid = rememberLazyGridState()
    val mediaLayer = rememberGraphicsLayer()
    val mediaCoordsRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    var mediaOrigin by remember { mutableStateOf(Offset.Zero) }
    val liveMediaOrigin: () -> Offset = {
        mediaCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: mediaOrigin
    }
    var thumbLoadedTick by remember { mutableIntStateOf(0) }
    SideEffect { onGridReady?.invoke(mediaGrid) }
    val mediaScrollTick: () -> Int = {
        (mediaGrid.firstVisibleItemIndex * 100_000) +
            mediaGrid.firstVisibleItemScrollOffset +
            (refreshTick * 7) +
            (thumbLoadedTick * 3) +
            (shownPhotos.size * 13) +
            (selectedAlbum.hashCode() and 0xFF)
    }
    val mediaBg = Pc.GalleryBackground
    val gridContentTop = topPadding + (if (access == MediaAccessLevel.PARTIAL) 104.dp else 56.dp)

    // Preview on tap + Hold for multi-select import (works across BOTH Full and IbisCraft modes)
    var selecting by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Long>() }
    var previewIndex by remember { mutableStateOf<Int?>(null) }

    fun toggleSelectPhoto(id: Long) {
        if (id in selectedIds) {
            selectedIds.remove(id)
            if (selectedIds.isEmpty()) selecting = false
        } else {
            selectedIds.add(id)
            selecting = true
        }
    }

    fun commitMultiImport() {
        val idSet = selectedIds.toList()
        val byId = allPhotos.associateBy { it.id }
        val uris = idSet.mapNotNull { byId[it]?.uri }
        selectedIds.clear()
        selecting = false
        previewIndex = null
        if (uris.isEmpty()) return
        if (onPickPhotos != null) {
            onPickPhotos(uris)
        } else if (uris.size == 1) {
            onPickPhoto(uris[0])
        } else {
            uris.forEach(onPickPhoto)
        }
    }

    val isPreviewing = previewIndex != null
    LaunchedEffect(isPreviewing) {
        onPreviewChanged?.invoke(isPreviewing)
    }
    DisposableEffect(Unit) {
        onDispose { onPreviewChanged?.invoke(false) }
    }

    BackHandler(enabled = previewIndex != null || selecting) {
        when {
            previewIndex != null -> previewIndex = null
            selecting -> {
                selectedIds.clear()
                selecting = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Fullscreen photo grid recorded into mediaLayer so photos scroll seamlessly behind the floating category pills
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (previewIndex != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val bPx = 18f * this.density
                        renderEffect = RenderEffect.createBlurEffect(bPx, bPx, android.graphics.Shader.TileMode.CLAMP).asComposeRenderEffect()
                    } else {
                        renderEffect = null
                    }
                }
                .onGloballyPositioned { mediaCoordsRef[0] = it; mediaOrigin = it.positionInWindow() }
                .drawWithContent {
                    if (!Pc.disableLiquidGlass) {
                        mediaLayer.record {
                            drawRect(mediaBg)
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(mediaLayer)
                    } else {
                        drawContent()
                    }
                },
        ) {
            if (shownPhotos.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(top = gridContentTop), contentAlignment = Alignment.Center) {
                    Text(
                        if (searchQuery.isNotBlank()) "No photos match '$searchQuery'" else "No photos in this album",
                        color = Pc.GallerySize,
                        fontSize = 15.sp,
                    )
                }
            } else {
                LazyVerticalGrid(
                    state = mediaGrid,
                    columns = GridCells.Fixed(cols),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = gridContentTop,
                        start = 18.dp,
                        end = 18.dp,
                        bottom = if (selecting) 96.dp else 28.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    gridItemsIndexed(shownPhotos, key = { _, it -> it.id }) { idx, item ->
                        val order = selectedIds.indexOf(item.id).let { if (it >= 0) it + 1 else 0 }
                        DeviceMediaTile(
                            item = item,
                            selecting = selecting,
                            selectedOrder = order,
                            onThumbReady = { thumbLoadedTick++ },
                            onTap = {
                                if (selecting) {
                                    toggleSelectPhoto(item.id)
                                } else {
                                    previewIndex = idx
                                }
                            },
                            onLongPress = {
                                if (!selecting) {
                                    selecting = true
                                    if (item.id !in selectedIds) selectedIds.add(item.id)
                                } else {
                                    toggleSelectPhoto(item.id)
                                }
                            },
                        )
                    }
                }
            }
        }

        // Floating Liquid Glass Category Bar & optional Partial-Access Banner (blurs behind Photo Preview)
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = topPadding)
                .graphicsLayer {
                    if (previewIndex != null) {
                        alpha = 0.42f
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val bPx = 18f * this.density
                            renderEffect = RenderEffect.createBlurEffect(bPx, bPx, android.graphics.Shader.TileMode.CLAMP).asComposeRenderEffect()
                        }
                    } else {
                        alpha = 1f
                        renderEffect = null
                    }
                },
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 18.dp, end = 10.dp, top = 6.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item(key = "__system_gallery_more__") {
                        GalleryLiquidGlassPill(
                            galleryLayer = mediaLayer,
                            galleryOrigin = liveMediaOrigin,
                            scrollTick = mediaScrollTick,
                            modifier = Modifier.height(36.dp),
                            onClick = onOpenSystemPicker,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PhotosGlyph(Pc.Accent, Modifier.size(15.dp))
                                Text(
                                    tr("More"),
                                    color = Pc.GalleryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    items(albums, key = { it.first }) { (albumName, count) ->
                        val chosen = albumName == selectedAlbum
                        val chipInk = if (chosen) Color.White else Pc.GalleryText
                        GalleryLiquidGlassPill(
                            galleryLayer = mediaLayer,
                            galleryOrigin = liveMediaOrigin,
                            scrollTick = mediaScrollTick,
                            modifier = Modifier.height(36.dp),
                            onClick = { selectedAlbum = albumName },
                        ) {
                            if (chosen) {
                                Box(
                                    Modifier
                                        .matchParentSize()
                                        .background(Pc.Accent.copy(alpha = if (Pc.disableLiquidGlass) 1f else 0.74f))
                                        .border(0.75.dp, Color(0x66FFFFFF), CircleShape),
                                )
                            }
                            Row(
                                Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    albumName,
                                    color = chipInk,
                                    fontSize = 13.sp,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                                Text(
                                    count.toString(),
                                    color = chipInk.copy(alpha = if (chosen) 0.86f else 0.72f),
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Box(Modifier.padding(end = 18.dp, top = 6.dp, bottom = 8.dp)) {
                    GalleryLiquidGlassPill(
                        galleryLayer = mediaLayer,
                        galleryOrigin = liveMediaOrigin,
                        scrollTick = mediaScrollTick,
                        modifier = Modifier.height(36.dp),
                        onClick = { refreshTick++ },
                    ) {
                        Text(
                            "Refresh",
                            color = Pc.GalleryText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 13.dp),
                        )
                    }
                }
            }

            if (access == MediaAccessLevel.PARTIAL) {
                Box(Modifier.padding(horizontal = 18.dp, vertical = 2.dp)) {
                    GalleryLiquidGlassSurface(
                        corner = 14.dp,
                        galleryLayer = mediaLayer,
                        galleryOrigin = liveMediaOrigin,
                        scrollTick = mediaScrollTick,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Pc.Accent.copy(alpha = 0.14f))
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Only selected photos are accessible.",
                                color = Pc.GalleryText,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "Allow All",
                                color = Pc.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { permLauncher.launch(requiredMediaPermissions()) },
                            )
                        }
                    }
                }
            }
        }

        // Floating Liquid Glass Multi-Select Import Bar
        if (selecting && selectedIds.isNotEmpty() && previewIndex == null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 18.dp, vertical = 18.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(),
            ) {
                GalleryLiquidGlassSurface(
                    corner = 24.dp,
                    galleryLayer = mediaLayer,
                    galleryOrigin = liveMediaOrigin,
                    scrollTick = mediaScrollTick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (isLight) Color(0x14000000) else Color(0x1FFFFFFF))
                                    .clickable {
                                        selectedIds.clear()
                                        selecting = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text(tr("Cancel"), color = Pc.GalleryTitle, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                text = "${selectedIds.size} ${tr("Selected")}",
                                color = Pc.GalleryTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Pc.Accent)
                                .clickable { commitMultiImport() }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = "${tr("Import")} (${selectedIds.size})",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // Fullscreen Photo Preview Overlay (tap photo to preview, swipe left/right, explicit Import button)
        val pIdx = previewIndex?.takeIf { it in shownPhotos.indices }
        if (pIdx != null) {
            val photo = shownPhotos[pIdx]
            val cachedThumb = remember(photo.id) { MediaThumbCache.get(photo.id) }
            val sharpPhoto by produceState<ImageBitmap?>(cachedThumb, photo.id) {
                value = cachedThumb
                val loaded = withContext(Dispatchers.IO) { loadDevicePhotoPreview(context, photo.uri) }
                if (loaded != null) value = loaded
            }
            var dragX by remember(photo.id) { mutableFloatStateOf(0f) }
            val isChosen = photo.id in selectedIds
            val densityNow = LocalDensity.current

            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (isLight) Color(0xCCECECEC) else Color(0xC8000000))
                    .pointerInput(pIdx, shownPhotos.size) {
                        detectTapGestures { previewIndex = null }
                    }
                    .pointerInput(pIdx, shownPhotos.size) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val thresh = with(densityNow) { 64.dp.toPx() }
                                if (dragX < -thresh && pIdx < shownPhotos.lastIndex) {
                                    previewIndex = pIdx + 1
                                } else if (dragX > thresh && pIdx > 0) {
                                    previewIndex = pIdx - 1
                                }
                                dragX = 0f
                            },
                            onDragCancel = { dragX = 0f },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                val resist = if ((dragX + amount > 0f && pIdx == 0) || (dragX + amount < 0f && pIdx == shownPhotos.lastIndex)) 0.25f else 1f
                                dragX += amount * resist
                            },
                        )
                    },
            ) {
                // Main Preview Image
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(top = previewTopPadding + 62.dp, bottom = 92.dp, start = 20.dp, end = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val img = sharpPhoto
                    if (img != null) {
                        Image(
                            bitmap = img,
                            contentDescription = photo.name,
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.Medium,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = dragX
                                }
                                .clip(SmoothRoundedCornerShape(16.dp))
                                .pointerInput(Unit) { detectTapGestures { } },
                        )
                    }
                }

                // Top Preview Bar
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = previewTopPadding + 10.dp, start = 16.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GalleryLiquidGlassPill(
                        galleryLayer = mediaLayer,
                        galleryOrigin = liveMediaOrigin,
                        scrollTick = mediaScrollTick,
                        modifier = Modifier.height(40.dp),
                        onClick = { previewIndex = null },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(PcIcons.ChevronLeft, contentDescription = tr("Back"), tint = Pc.GalleryTitle, modifier = Modifier.size(16.dp))
                            Text(tr("Back"), color = Pc.GalleryTitle, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    GalleryLiquidGlassPill(
                        galleryLayer = mediaLayer,
                        galleryOrigin = liveMediaOrigin,
                        scrollTick = mediaScrollTick,
                        modifier = Modifier.height(38.dp).widthIn(max = 260.dp),
                    ) {
                        Text(
                            text = photo.name.ifBlank { "${pIdx + 1} / ${shownPhotos.size}" },
                            color = Pc.GalleryTitle,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }

                    GalleryLiquidGlassPill(
                        galleryLayer = mediaLayer,
                        galleryOrigin = liveMediaOrigin,
                        scrollTick = mediaScrollTick,
                        modifier = Modifier.height(40.dp),
                        onClick = {
                            toggleSelectPhoto(photo.id)
                            previewIndex = null
                        },
                    ) {
                        Text(
                            text = if (isChosen) tr("Selected") else tr("Select"),
                            color = if (isChosen) Pc.Accent else Pc.GalleryTitle,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }
                }

                // Bottom Preview Action Bar (Resolution + Import button)
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 18.dp, vertical = 18.dp)
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    GalleryLiquidGlassSurface(
                        corner = 22.dp,
                        galleryLayer = mediaLayer,
                        galleryOrigin = liveMediaOrigin,
                        scrollTick = mediaScrollTick,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = photo.bucket,
                                    color = Pc.GalleryTitle,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val dim = if (photo.width > 0 && photo.height > 0) "${photo.width} × ${photo.height} px  ·  " else ""
                                Text(
                                    text = "$dim${pIdx + 1} / ${shownPhotos.size}",
                                    color = Pc.GallerySize,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                )
                            }
                            Box(
                                Modifier
                                    .clip(SmoothRoundedCornerShape(14.dp))
                                    .background(Pc.Accent)
                                    .clickable {
                                        previewIndex = null
                                        onPickPhoto(photo.uri)
                                    }
                                    .padding(horizontal = 22.dp, vertical = 10.dp),
                            ) {
                                Text(tr("Import"), color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// Sort Dropdown (Live Liquid Glass + Morph)
// =========================================================================

@Composable
internal fun GallerySortMenu(
    current: GallerySortMode,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    modifier: Modifier = Modifier,
    onPick: (GallerySortMode) -> Unit,
) {
    val content: @Composable () -> Unit = {
        Column(
            Modifier.width(214.dp).padding(vertical = 8.dp).takingItsPresses(),
        ) {
            Text(
                "Sort By",
                color = if (Pc.light) Color(0xFF5E5E5E) else Color(0xFFD0D0D0),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            val holdDrag = LocalHoldDragMenu.current
            for (mode in GallerySortMode.entries) {
                val chosen = mode == current
                val itemId = "gallery_sort_${mode.name}"
                val hovered = holdDrag?.isHovered(itemId) == true
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .height(40.dp)
                        .clip(SmoothRoundedCornerShape(12.dp))
                        .background(if (hovered) Pc.Accent.copy(alpha = 0.34f) else Color.Transparent)
                        .holdDragItem(id = itemId, groupId = "gallery_sort", closeOnCommit = true, onSelect = { onPick(mode) })
                        .clickable { onPick(mode) }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        mode.label,
                        color = if (chosen || hovered) Pc.Accent else if (Pc.light) Color(0xFF1C1C1C) else Color.White,
                        fontSize = 15.sp,
                        fontWeight = if (chosen || hovered) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (chosen) {
                        Icon(PcIcons.MenuTick, contentDescription = null, tint = Pc.Accent, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    if (Pc.disableLiquidGlass) {
        Box(
            modifier
                .clip(SmoothRoundedCornerShape(22.dp))
                .background(Pc.LightPanel)
                .border(1.dp, Pc.CapsuleEdge, SmoothRoundedCornerShape(22.dp)),
        ) { content() }
    } else {
        GalleryLiquidGlassSurface(
            corner = 22.dp,
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            modifier = modifier,
        ) { content() }
    }
}

// =========================================================================
// Quick Tag Color Bar shown inside Artwork SwipeActions
// =========================================================================

@Composable
internal fun SwipeTagDotsBar(
    tags: List<GalleryTag>,
    currentTag: GalleryTag?,
    onPickTag: (GalleryTag?) -> Unit,
    backdropLayer: GraphicsLayer? = null,
    backdropOrigin: () -> Offset = { Offset.Zero },
    scrollTick: () -> Int = { 0 },
) {
    val dotsRow: @Composable () -> Unit = {
        LazyRow(
            Modifier.widthIn(max = 264.dp),
            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(tags, key = { it.id }) { tag ->
                val active = currentTag?.id == tag.id
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(tag.color)
                        .then(
                            if (active) {
                                Modifier.border(2.2.dp, if (Pc.light) Color.Black else Color.White, CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onPickTag(if (active) null else tag) },
                )
            }
        }
    }
    if (!Pc.disableLiquidGlass && backdropLayer != null) {
        GalleryLiquidGlassPill(
            galleryLayer = backdropLayer,
            galleryOrigin = backdropOrigin,
            scrollTick = scrollTick,
        ) {
            dotsRow()
        }
    } else {
        val bg = if (Pc.light) Color(0xEBFFFFFF) else Color(0xCC1C1C1C)
        val rim = if (Pc.light) Color(0x28000000) else Color(0x36FFFFFF)
        Box(
            Modifier
                .clip(CircleShape)
                .background(bg)
                .border(0.75.dp, rim, CircleShape),
        ) {
            dotsRow()
        }
    }
}

// =========================================================================
// App Storage Page (Disk Cache + Per-Project Usage Bars like App Details)
// =========================================================================

private object StorageThumbCache {
    private val cache = object : LruCache<String, ImageBitmap>(180) {}
    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }
    fun put(key: String, bmp: ImageBitmap) = synchronized(cache) { cache.put(key, bmp) }
}

@Composable
private fun Pro6StorageThumb(file: File, modifier: Modifier = Modifier) {
    val cacheKey = file.path
    val initial = remember(cacheKey) {
        StorageThumbCache.get(cacheKey) ?: peekShownThumbnail(cacheKey)
    }
    val bmp by produceState<ImageBitmap?>(initial, cacheKey) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    if (!file.exists()) return@runCatching null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, bounds)
                    val maxSide = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = (maxSide / 160).coerceAtLeast(1)
                    }
                    BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()
                }.getOrNull()
            }
            if (loaded != null) {
                StorageThumbCache.put(cacheKey, loaded)
                value = loaded
            }
        }
    }
    Box(
        modifier
            .clip(SmoothRoundedCornerShape(11.dp))
            .background(if (Pc.light) Color(0x16000000) else Color(0x1AFFFFFF)),
        contentAlignment = Alignment.Center,
    ) {
        val img = bmp
        if (img != null) {
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun GalleryAppStorageView(
    vm: CanvasViewModel,
    items: List<ProjectStorageItem>,
    tagStore: GalleryTagStore,
    topPadding: Dp,
    onOpenArtwork: (Artwork) -> Unit,
    onDeleteArtwork: (Artwork) -> Unit,
    onOpenGestureControls: () -> Unit,
    onOpenDefaultSignature: () -> Unit,
    onRefreshStorage: () -> Unit,
) {
    val isLight = Pc.light
    val cardBg = if (isLight) Color(0xFFFFFFFF) else Color(0xFF1C1C1C)
    val cardBorder = if (isLight) Color(0x14000000) else Color(0x18FFFFFF)
    val barTrack = if (isLight) Color(0x14000000) else Color(0x1CFFFFFF)
    val divider = if (isLight) Color(0x12000000) else Color(0x14FFFFFF)

    val limitBytes = remember(vm.diskCacheUsedBytes) { vm.diskCacheLimitBytesCached() }
    var enabled by remember(vm.diskCacheEnabled) { mutableStateOf(vm.diskCacheEnabled) }
    var sliderMb by remember(vm.diskCacheMaxBytes, limitBytes) {
        mutableStateOf((vm.diskCacheMaxBytes.toFloat() / (1024f * 1024f)).coerceIn(0f, (limitBytes.toFloat() / (1024f * 1024f))))
    }
    val maxMb = (limitBytes.toFloat() / (1024f * 1024f)).coerceAtLeast(128f)
    val chosenBytes = (sliderMb.toLong() * 1024L * 1024L).coerceIn(0L, limitBytes)

    val totalProjectsBytes = remember(items) { items.sumOf { it.totalBytes } }
    val maxProjectBytes = remember(items) { items.maxOfOrNull { it.totalBytes }?.coerceAtLeast(1L) ?: 1L }
    var inspecting by remember { mutableStateOf<ProjectStorageItem?>(null) }
    val backupController = rememberBackupRestoreController(vm, tagStore, onRefreshStorage)
    val listState = rememberLazyListState()
    val storageLayer = rememberGraphicsLayer()
    val storageCoordsRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    var storageOrigin by remember { mutableStateOf(Offset.Zero) }
    val liveStorageOrigin: () -> Offset = {
        storageCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: storageOrigin
    }
    val storageScrollTick: () -> Int = {
        (listState.firstVisibleItemIndex * 100_000) +
            listState.firstVisibleItemScrollOffset +
            (items.size * 13) +
            (vm.diskCacheUsedBytes.toInt() and 0xFFFF)
    }
    val storageBg = Pc.GalleryBackground

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { storageCoordsRef[0] = it; storageOrigin = it.positionInWindow() }
                .drawWithContent {
                    if (!Pc.disableLiquidGlass && inspecting != null) {
                        storageLayer.record {
                            drawRect(storageBg)
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(storageLayer)
                    } else {
                        drawContent()
                    }
                },
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topPadding + 10.dp, start = 20.dp, end = 20.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "disk_cache_card") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(SmoothRoundedCornerShape(20.dp))
                        .background(cardBg)
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Disk Cache & Storage", color = Pc.GalleryTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "Projects: ${formatPro6Bytes(totalProjectsBytes)}  •  Cache: ${formatPro6Bytes(vm.diskCacheUsedBytes)}",
                                color = Pc.GallerySize,
                                fontSize = 13.sp,
                            )
                        }
                        Box(
                            Modifier
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    val next = !enabled
                                    enabled = next
                                    vm.updateDiskCache(next, chosenBytes)
                                },
                        ) {
                            Switch(checked = enabled, enabled = true)
                        }
                    }

                    val combined = (totalProjectsBytes + vm.diskCacheUsedBytes).coerceAtLeast(1L)
                    val projShare = (totalProjectsBytes.toFloat() / combined.toFloat()).coerceIn(0f, 1f)
                    val cacheShare = (vm.diskCacheUsedBytes.toFloat() / combined.toFloat()).coerceIn(0f, 1f)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(barTrack),
                    ) {
                        if (projShare > 0.005f) {
                            Box(Modifier.weight(projShare).fillMaxHeight().background(Pc.Accent))
                        }
                        if (cacheShare > 0.005f) {
                            Box(Modifier.weight(cacheShare).fillMaxHeight().background(Color(0xFFFF9F0A)))
                        }
                    }

                    Text(
                        "Render from cache when reopening projects for faster loading.",
                        color = Pc.GallerySize,
                        fontSize = 13.sp,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Cache Limit", color = Pc.GalleryText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(formatPro6Bytes(chosenBytes), color = Pc.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Pro6IosSlider(
                            value = sliderMb,
                            onValueChange = { sliderMb = it },
                            onValueChangeFinished = { vm.updateDiskCache(enabled, (sliderMb.toLong() * 1024L * 1024L)) },
                            valueRange = 0f..maxMb,
                            enabled = enabled,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("0 MB", color = Pc.GallerySize, fontSize = 11.sp)
                            Text("Max: ${formatPro6Bytes(limitBytes)} (50% of free storage)", color = Pc.GallerySize, fontSize = 11.sp)
                        }
                    }

                    var optimizingAll by remember { mutableStateOf(false) }
                    androidx.compose.runtime.LaunchedEffect(optimizingAll) {
                        if (!optimizingAll) return@LaunchedEffect
                        try {
                            val snapshot = items.toList()
                            val totalSaved = withContext(Dispatchers.IO) {
                                var sum = 0L
                                for (it in snapshot) {
                                    sum += runCatching {
                                        io.github.artcraftandroid.procraft.core.optimizeArtworkStorage(it.artwork.dir.path).toLong()
                                    }.getOrDefault(0L)
                                }
                                sum
                            }
                            onRefreshStorage()
                            if (totalSaved > 0L) {
                                vm.showNotice("Optimized ${snapshot.size} projects • Saved ${formatPro6Bytes(totalSaved)}")
                            } else {
                                vm.showNotice("All projects are already optimized")
                            }
                        } finally {
                            optimizingAll = false
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Used: ${formatPro6Bytes(vm.diskCacheUsedBytes)}", color = Pc.GalleryText, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = !optimizingAll && items.isNotEmpty(),
                                onClick = { optimizingAll = true },
                            ) {
                                Text(
                                    if (optimizingAll) "Optimizing..." else "Optimize All",
                                    color = Color(0xFF34C759),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            TextButton(
                                onClick = {
                                    vm.clearDiskCacheNow()
                                    onRefreshStorage()
                                },
                            ) {
                                Text("Clear Cache", color = Color(0xFFFF453A), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    BackupRestoreActionRow(
                        controller = backupController,
                        hasProjects = items.isNotEmpty(),
                    )

                    Spacer(Modifier.height(2.dp))

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(SmoothRoundedCornerShape(12.dp))
                            .clickable {
                                vm.updateDiskCache(enabled, chosenBytes)
                                onOpenGestureControls()
                            }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tr("Gesture Controls"), color = Pc.GalleryText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(tr("Shortcut & touch gesture settings"), color = Pc.GallerySize, fontSize = 12.sp)
                        }
                        Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.GallerySize, modifier = Modifier.size(16.dp))
                    }

                    Spacer(Modifier.height(2.dp))

                    val sigSummary = when {
                        vm.defaultAuthor.isNotBlank() && vm.hasDefaultSignature -> "${vm.defaultAuthor} • ${tr("Signed")}"
                        vm.defaultAuthor.isNotBlank() -> vm.defaultAuthor
                        vm.hasDefaultSignature -> tr("Signed")
                        else -> tr("Auto-apply on new artworks")
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(SmoothRoundedCornerShape(12.dp))
                            .clickable {
                                vm.updateDiskCache(enabled, chosenBytes)
                                onOpenDefaultSignature()
                            }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tr("Default Signature"), color = Pc.GalleryText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(sigSummary, color = Pc.GallerySize, fontSize = 12.sp)
                        }
                        Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.GallerySize, modifier = Modifier.size(16.dp))
                    }
                }
            }

            item(key = "projects_header") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Projects (${items.size})",
                        color = Pc.GalleryTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Sorted by size • ${formatPro6Bytes(totalProjectsBytes)}",
                        color = Pc.GallerySize,
                        fontSize = 12.sp,
                    )
                }
            }

            if (items.isEmpty()) {
                item(key = "empty_storage") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(SmoothRoundedCornerShape(18.dp))
                            .background(cardBg)
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("No saved projects yet", color = Pc.GallerySize, fontSize = 14.sp)
                    }
                }
            } else {
                items(items, key = { it.artwork.dir.path }) { item ->
                    val ratio = (item.totalBytes.toFloat() / maxProjectBytes.toFloat()).coerceIn(0.03f, 1f)
                    val tag = tagStore.tagOf(item.artwork.dir.name)
                    val barColor = when {
                        ratio >= 0.75f -> Color(0xFFFF453A)
                        ratio >= 0.42f -> Color(0xFFFF9F0A)
                        else -> Pc.Accent
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(SmoothRoundedCornerShape(16.dp))
                            .background(cardBg)
                            .clickable { inspecting = item }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Pro6StorageThumb(item.artwork.thumbnail, Modifier.size(48.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (tag != null) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(tag.color))
                                    }
                                    Text(
                                        item.artwork.name,
                                        color = Pc.GalleryText,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    formatPro6Bytes(item.totalBytes),
                                    color = Pc.GalleryTitle,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            val sub = buildString {
                                append("Occupied space: ")
                                append(formatPro6Bytes(item.totalBytes))
                                append("  •  ")
                                append("${item.artwork.width} × ${item.artwork.height}px")
                                if (!item.stackName.isNullOrBlank()) {
                                    append("  •  ")
                                    append(item.stackName)
                                }
                            }
                            Text(sub, color = Pc.GallerySize, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(barTrack),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(ratio)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(barColor.copy(alpha = 0.78f), barColor),
                                            ),
                                        ),
                                )
                            }
                        }
                        Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.GallerySize, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        }

        inspecting?.let { detail ->
            StorageProjectDetailDialog(
                item = detail,
                allTags = tagStore.allTags,
                currentTag = tagStore.tagOf(detail.artwork.dir.name),
                galleryLayer = storageLayer,
                galleryOrigin = liveStorageOrigin,
                scrollTick = storageScrollTick,
                onPickTag = { tagStore.setTag(detail.artwork.dir.name, it) },
                onOpen = {
                    inspecting = null
                    onOpenArtwork(detail.artwork)
                },
                onClearProjectCache = {
                    val paths = detail.cacheFiles.map { it.path }
                    runCatching { io.github.artcraftandroid.procraft.core.deletePathsNative(paths) }
                    vm.syncDiskCacheAsync()
                    onRefreshStorage()
                    inspecting = null
                },
                onOptimizeStorage = {
                    val saved = withContext(Dispatchers.IO) {
                        runCatching { io.github.artcraftandroid.procraft.core.optimizeArtworkStorage(detail.artwork.dir.path).toLong() }.getOrDefault(0L)
                    }
                    onRefreshStorage()
                    if (saved > 0L) {
                        vm.showNotice("Saved ${formatPro6Bytes(saved)} on ${detail.artwork.name}")
                    } else {
                        vm.showNotice("${detail.artwork.name} is already optimized")
                    }
                    inspecting = null
                },
                onDelete = {
                    inspecting = null
                    onDeleteArtwork(detail.artwork)
                },
                onDismiss = { inspecting = null },
            )
        }

        BackupRestoreDialogsHost(
            controller = backupController,
            galleryLayer = storageLayer,
            galleryOrigin = liveStorageOrigin,
            scrollTick = storageScrollTick,
        )
    }
}

@Composable
private fun StorageProjectDetailDialog(
    item: ProjectStorageItem,
    allTags: List<GalleryTag>,
    currentTag: GalleryTag?,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    onPickTag: (GalleryTag?) -> Unit,
    onOpen: () -> Unit,
    onClearProjectCache: () -> Unit,
    onOptimizeStorage: suspend () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val total = item.totalBytes.coerceAtLeast(1L)
    val track = if (Pc.light) Color(0x1E000000) else Color(0x28FFFFFF)

    GlassSheetPopup(
        title = item.artwork.name,
        galleryLayer = galleryLayer,
        galleryOrigin = galleryOrigin,
        scrollTick = scrollTick,
        width = 368.dp,
        onDismiss = onDismiss,
    ) {
        // Summary pill (thumbnail + resolution + total size chip)
        GlassSheetGroup {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Pro6StorageThumb(item.artwork.thumbnail, Modifier.size(48.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassSheetChip("${item.artwork.width} × ${item.artwork.height}px")
                        GlassSheetChip(formatPro6Bytes(item.totalBytes), accent = true)
                    }
                    if (!item.stackName.isNullOrBlank()) {
                        Text(item.stackName, color = Pc.GallerySize, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Breakdown group with clean hairline separation
        GlassSheetSectionLabel("Storage Breakdown")
        GlassSheetGroup {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StorageBreakdownBar("Artwork & Layers", item.artworkBytes, total, Pc.Accent, track)
                StorageBreakdownBar("Time-lapse Video", item.timelapseBytes, total, Color(0xFFBF5AF2), track)
                StorageBreakdownBar("Disk Cache", item.cacheBytes, total, Color(0xFFFF9F0A), track)
            }
        }

        // Tag group
        GlassSheetSectionLabel("Tag Color")
        GlassSheetGroup {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                SwipeTagDotsBar(tags = allTags, currentTag = currentTag, onPickTag = onPickTag)
            }
        }

        // Primary action + grouped secondary actions
        GlassSheetPillRow(
            label = "Open Project",
            inkOverride = Pc.Accent,
            onClick = onOpen,
        )
        var optimizing by remember(item.artwork.dir.path) { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(optimizing) {
            if (!optimizing) return@LaunchedEffect
            try {
                onOptimizeStorage()
            } finally {
                optimizing = false
            }
        }
        GlassSheetGroup {
            GlassSheetRow(
                label = if (optimizing) "Optimizing Layers..." else "Optimize Storage",
                chips = if (optimizing) emptyList() else listOf("Lossless"),
                inkOverride = Color(0xFF34C759),
                onClick = {
                    if (!optimizing) optimizing = true
                },
            )
            GlassSheetHairline()
            if (item.cacheBytes > 0L) {
                GlassSheetRow(
                    label = "Clear Project Cache",
                    chips = listOf(formatPro6Bytes(item.cacheBytes)),
                    inkOverride = Color(0xFFFF9F0A),
                    onClick = onClearProjectCache,
                )
                GlassSheetHairline()
            }
            GlassSheetRow(
                label = "Delete Project",
                inkOverride = Color(0xFFFF453A),
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun StorageBreakdownBar(label: String, bytes: Long, total: Long, color: Color, track: Color) {
    val share = (bytes.toFloat() / total.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Pc.PanelTitle, fontSize = 13.sp)
            Text(formatPro6Bytes(bytes), color = Pc.GallerySize, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(track)) {
            if (bytes > 0L) {
                Box(Modifier.fillMaxWidth(share.coerceAtLeast(0.03f)).fillMaxHeight().clip(CircleShape).background(color))
            }
        }
    }
}

@Composable
internal fun Pro6IosSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val isLight = Pc.light
    val trackBg = if (!enabled) {
        if (isLight) Color(0xFFE9E9EB) else Color(0xFF232327)
    } else {
        if (isLight) Color(0xFFDCDCE0) else Color(0xFF3E3E44)
    }
    val fillColor = if (enabled) Pc.Accent else if (isLight) Color(0xFFB8B8BE) else Color(0xFF4A4A50)
    val knobColor = if (enabled) Color.White else if (isLight) Color(0xFFDCDCE0) else Color(0xFF55555B)

    val latestEnabled by rememberUpdatedState(enabled)
    val latestRange by rememberUpdatedState(valueRange)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnDone by rememberUpdatedState(onValueChangeFinished)
    var pressed by remember { mutableStateOf(false) }
    val glass = rememberIos26Glass(pressed && enabled)

    fun updateFromX(x: Float, w: Float, padPx: Float) {
        if (!latestEnabled) return
        val usable = (w - padPx * 2f).coerceAtLeast(1f)
        val f = ((x - padPx) / usable).coerceIn(0f, 1f)
        val r = latestRange
        latestOnChange(r.start + (r.endInclusive - r.start) * f)
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .trackGlassPress(enabled) { pressed = it }
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    if (!latestEnabled) return@detectTapGestures
                    updateFromX(pos.x, size.width.toFloat(), 10.dp.toPx())
                    latestOnDone()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { pos ->
                        if (latestEnabled) updateFromX(pos.x, size.width.toFloat(), 10.dp.toPx())
                    },
                    onDragEnd = { if (latestEnabled) latestOnDone() },
                    onDragCancel = { if (latestEnabled) latestOnDone() },
                ) { change, _ ->
                    if (!latestEnabled) return@detectHorizontalDragGestures
                    change.consume()
                    updateFromX(change.position.x, size.width.toFloat(), 10.dp.toPx())
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val thumbR = 10.dp.toPx()
            val trackH = 4.dp.toPx()
            val startX = thumbR
            val endX = (size.width - thumbR).coerceAtLeast(startX + 1f)
            val cy = size.height * 0.5f
            val knobX = startX + (endX - startX) * fraction

            drawRoundRect(
                color = trackBg,
                topLeft = Offset(startX, cy - trackH * 0.5f),
                size = Size(endX - startX, trackH),
                cornerRadius = CornerRadius(trackH * 0.5f),
            )
            if (knobX > startX) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(startX, cy - trackH * 0.5f),
                    size = Size(knobX - startX, trackH),
                    cornerRadius = CornerRadius(trackH * 0.5f),
                )
            }
            drawIos26GlassSliderKnob(
                center = Offset(knobX, cy),
                baseWidth = 24.dp.toPx(),
                baseHeight = 15.dp.toPx(),
                glass = glass,
                accentColor = fillColor,
                trackColor = trackBg,
                idleKnobColor = knobColor,
                trackHeight = trackH,
                enabled = enabled,
            )
        }
    }
}

@Composable
internal fun Pro6InAppPhotoPickerDialog(
    title: String,
    onPickPhoto: (Uri) -> Unit,
    onOpenSystemPicker: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isLight = Pc.light
    val sheetBg = if (isLight) Color(0xFFF3F4F7) else Color(0xFF141518)
    val sheetBorder = if (isLight) Color(0x22000000) else Color(0x26FFFFFF)
    var query by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color(0x88000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .padding(horizontal = 18.dp, vertical = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            val modalW = minOf(maxWidth, 980.dp)
            val modalH = minOf(maxHeight, 760.dp)
            Column(
                Modifier
                    .size(modalW, modalH)
                    .clip(SmoothRoundedCornerShape(26.dp))
                    .background(sheetBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        title,
                        color = Pc.GalleryTitle,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.weight(1f))
                    FakeGlassCapsule(
                        Modifier
                            .width(minOf(240.dp, modalW * 0.42f))
                            .height(38.dp),
                    ) {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            SearchGlyph(Pc.GallerySize, Modifier.size(15.dp))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(tr("Search"), color = Pc.GallerySize, fontSize = 14.sp, maxLines = 1)
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Pc.GalleryText, fontSize = 14.sp),
                                    cursorBrush = SolidColor(Pc.Accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (query.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Pc.GallerySize.copy(alpha = 0.35f))
                                        .clickable { query = "" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("×", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    FakeGlassCapsule(
                        Modifier
                            .height(38.dp)
                            .clickable(onClick = onDismiss),
                    ) {
                        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                            Text(tr("Cancel"), color = Pc.GalleryText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    GalleryMediaBrowserView(
                        searchQuery = query,
                        topPadding = 0.dp,
                        screenWidth = modalW,
                        onPickPhoto = onPickPhoto,
                        onOpenSystemPicker = onOpenSystemPicker,
                    )
                }
            }
        }
    }
}


// =========================================================================
// Custom Tag Creator Dialog (Name + HSV Color Picker)
// =========================================================================

@Composable
internal fun CreateCustomTagDialog(
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    onCreate: (String, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var hue by remember { mutableFloatStateOf(205f) }
    var sat by remember { mutableFloatStateOf(0.85f) }
    var value by remember { mutableFloatStateOf(0.95f) }

    val selectedArgb = remember(hue, sat, value) {
        (android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)).toLong() and 0xFFFFFFFFL) or 0xFF000000L
    }
    val selectedColor = Color(selectedArgb)
    val rimBorder = if (Pc.light) Color(0x22000000) else Color(0x2EFFFFFF)
    val quickColors = remember {
        listOf(
            0xFFFF453AL, 0xFFFF6B81L, 0xFFFF9F0AL, 0xFFFFD60AL,
            0xFF30D158L, 0xFF00C7BEL, 0xFF0A84FFL, 0xFFBF5AF2L,
        )
    }

    GlassSheetPopup(
        title = "New Tag",
        galleryLayer = galleryLayer,
        galleryOrigin = galleryOrigin,
        scrollTick = scrollTick,
        width = 356.dp,
        onDismiss = onDismiss,
        headerEnd = {
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(selectedColor.copy(alpha = 0.22f))
                    .border(0.8.dp, selectedColor.copy(alpha = 0.55f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(selectedColor))
                Text(
                    name.trim().ifEmpty { "Preview" },
                    color = Pc.GalleryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        },
    ) {
        // Name input pill
        val strongFill = if (Pc.disableLiquidGlass) Pc.LightRowStrong else if (Pc.light) Color(0x62FFFFFF) else Color(0x38FFFFFF)
        Row(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(CircleShape)
                .background(strongFill)
                .padding(horizontal = 17.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (name.isEmpty()) {
                    Text("Tag name", color = Pc.GallerySize, fontSize = 16.sp)
                }
                BasicTextField(
                    value = name,
                    onValueChange = { if (it.length <= 28) name = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Pc.GalleryText, fontSize = 16.sp),
                    cursorBrush = SolidColor(Pc.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Color picker group
        GlassSheetSectionLabel("Color")
        GlassSheetGroup {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val pureHueColor = remember(hue) {
                    Color((android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)).toLong() and 0xFFFFFFFFL) or 0xFF000000L)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(146.dp)
                        .clip(SmoothRoundedCornerShape(16.dp))
                        .border(0.8.dp, rimBorder, SmoothRoundedCornerShape(16.dp))
                        .pointerInput(Unit) {
                            detectTapGestures { pos ->
                                sat = (pos.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                value = (1f - pos.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                sat = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                value = (1f - change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor)))
                        drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        val cx = sat * size.width
                        val cy = (1f - value) * size.height
                        drawCircle(Color.Black.copy(alpha = 0.45f), radius = 10.dp.toPx(), center = Offset(cx, cy), style = Stroke(3.dp.toPx()))
                        drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.2.dp.toPx()))
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clip(CircleShape)
                        .border(0.8.dp, rimBorder, CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures { pos ->
                                hue = ((pos.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)) * 360f
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                hue = ((change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)) * 360f
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color(0xFFFF0000),
                                    Color(0xFFFFFF00),
                                    Color(0xFF00FF00),
                                    Color(0xFF00FFFF),
                                    Color(0xFF0000FF),
                                    Color(0xFFFF00FF),
                                    Color(0xFFFF0000),
                                ),
                            ),
                        )
                        val hx = (hue / 360f).coerceIn(0f, 1f) * size.width
                        drawCircle(Color.White, radius = 9.5.dp.toPx(), center = Offset(hx, size.height * 0.5f), style = Stroke(2.4.dp.toPx()))
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (argb in quickColors) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(1.2.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                                .clickable {
                                    val hsv = FloatArray(3)
                                    android.graphics.Color.colorToHSV(argb.toInt(), hsv)
                                    hue = hsv[0]
                                    sat = hsv[1]
                                    value = hsv[2]
                                },
                        )
                    }
                }
            }
        }

        val canSave = name.trim().isNotEmpty()
        GlassSheetPillRow(
            label = "Add Tag",
            chips = listOf(if (canSave) "Ready" else "Enter Name"),
            accentChipIndex = if (canSave) 0 else -1,
            inkOverride = if (canSave) Pc.Accent else Pc.GallerySize,
            enabled = canSave,
            onClick = { onCreate(name.trim(), selectedArgb) },
        )
    }
}

// =========================================================================
// Nested Stack Tree Menu (Procreate 6 style: Sketches -> Concepts -> Home)
// =========================================================================

@Composable
internal fun StackBreadcrumbTreeMenu(
    stackPath: List<Stack>,
    homeLabel: String,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    modifier: Modifier = Modifier,
    onSelectDepth: (Int) -> Unit,
) {
    val content: @Composable () -> Unit = {
        Column(
            Modifier.width(214.dp).padding(vertical = 8.dp).takingItsPresses(),
        ) {
            // Current stack at top, walking back down to Home at the bottom
            for (depth in stackPath.size downTo 0) {
                val isCurrent = depth == stackPath.size
                val label = if (depth == 0) homeLabel else stackPath[depth - 1].name
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clickable { onSelectDepth(depth) }
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        label,
                        color = if (isCurrent) Pc.GalleryTitle else Pc.GalleryText.copy(alpha = 0.78f),
                        fontSize = 16.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isCurrent) {
                        Icon(PcIcons.MenuTick, contentDescription = null, tint = Pc.Accent, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    if (Pc.disableLiquidGlass) {
        Box(
            modifier
                .clip(SmoothRoundedCornerShape(22.dp))
                .background(Pc.LightPanel)
                .border(1.dp, Pc.CapsuleEdge, SmoothRoundedCornerShape(22.dp)),
        ) { content() }
    } else {
        GalleryLiquidGlassSurface(
            corner = 22.dp,
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            modifier = modifier,
        ) { content() }
    }
}

// =========================================================================
// Select Mode: Batch Tag Picker Popup (Live Liquid Glass)
// =========================================================================

@Composable
internal fun BatchTagMenu(
    tags: List<GalleryTag>,
    selectedCount: Int,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    modifier: Modifier = Modifier,
    onPickTag: (GalleryTag?) -> Unit,
    onCreateTag: () -> Unit,
) {
    val sep = if (Pc.light) Color(0x18000000) else Color(0x20FFFFFF)
    val content: @Composable () -> Unit = {
        Column(
            Modifier.width(232.dp).heightIn(max = 390.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp).takingItsPresses(),
        ) {
            Text(
                "Tag $selectedCount selected",
                color = Pc.GallerySize,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            for (tag in tags) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clickable { onPickTag(tag) }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Box(Modifier.size(13.dp).clip(CircleShape).background(tag.color))
                    Text(
                        tag.label,
                        color = Pc.GalleryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(sep))
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clickable(onClick = onCreateTag)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("+", color = Pc.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("New Tag…", color = Pc.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clickable { onPickTag(null) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Remove Tag", color = Color(0xFFFF453A), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    if (Pc.disableLiquidGlass) {
        Box(
            modifier
                .clip(SmoothRoundedCornerShape(22.dp))
                .background(Pc.LightPanel)
                .border(1.dp, Pc.CapsuleEdge, SmoothRoundedCornerShape(22.dp)),
        ) { content() }
    } else {
        GalleryLiquidGlassSurface(
            corner = 22.dp,
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            modifier = modifier,
        ) { content() }
    }
}

// =========================================================================
// Select Mode: Move to Existing Stacked Folder Menu (Live Liquid Glass)
// =========================================================================

@Composable
internal fun MoveToStackMenu(
    rootDir: File,
    homeLabel: String,
    currentDir: File,
    selectedDirs: Set<String>,
    stacks: List<StackTreeNode>,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    modifier: Modifier = Modifier,
    onMoveTo: (File) -> Unit,
) {
    val sep = if (Pc.light) Color(0x18000000) else Color(0x20FFFFFF)
    val currentCanon = remember(currentDir.path) { runCatching { currentDir.canonicalPath }.getOrDefault(currentDir.path) }
    val rootCanon = remember(rootDir.path) { runCatching { rootDir.canonicalPath }.getOrDefault(rootDir.path) }

    val content: @Composable () -> Unit = {
        Column(
            Modifier.width(276.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp).takingItsPresses(),
        ) {
            Text(
                "Move To Folder",
                color = Pc.GallerySize,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            // Home / Root option
            val homeDisabled = currentCanon == rootCanon
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clickable(enabled = !homeDisabled) { onMoveTo(rootDir) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DevicePadGlyph(if (homeDisabled) Pc.GallerySize else Pc.Accent, Modifier.size(18.dp))
                Text(
                    homeLabel,
                    color = if (homeDisabled) Pc.GallerySize else Pc.GalleryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (homeDisabled) {
                    Text("Here", color = Pc.GallerySize, fontSize = 11.sp)
                }
            }

            if (stacks.isNotEmpty()) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(sep))
            } else {
                Text(
                    "No stacked folders yet",
                    color = Pc.GallerySize,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            for (node in stacks) {
                val stackCanon = runCatching { node.stack.dir.canonicalPath }.getOrDefault(node.stack.dir.path)
                val isCurrent = stackCanon == currentCanon
                val isBlocked = isCurrent || selectedDirs.any { sel ->
                    stackCanon == sel || stackCanon.startsWith(sel + File.separator)
                }
                val indent = (16 + node.depth * 16).coerceAtMost(80).dp
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clickable(enabled = !isBlocked) { onMoveTo(node.stack.dir) }
                        .padding(start = indent, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StorageFolderGlyph(if (isBlocked) Pc.GallerySize else Pc.GalleryText, Modifier.size(18.dp))
                    Text(
                        node.stack.name,
                        color = if (isBlocked) Pc.GallerySize else Pc.GalleryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        when {
                            isCurrent -> "Here"
                            isBlocked -> "Selected"
                            else -> node.stack.artworks.size.toString()
                        },
                        color = Pc.GallerySize,
                        fontSize = 11.5.sp,
                    )
                }
            }
        }
    }

    if (Pc.disableLiquidGlass) {
        Box(
            modifier
                .clip(SmoothRoundedCornerShape(22.dp))
                .background(Pc.LightPanel)
                .border(1.dp, Pc.CapsuleEdge, SmoothRoundedCornerShape(22.dp)),
        ) { content() }
    } else {
        GalleryLiquidGlassSurface(
            corner = 22.dp,
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            modifier = modifier,
        ) { content() }
    }
}
