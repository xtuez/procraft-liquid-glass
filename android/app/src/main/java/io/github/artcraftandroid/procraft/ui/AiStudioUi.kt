package io.github.artcraftandroid.procraft.ui

import kotlin.math.roundToInt
import io.github.artcraftandroid.procraft.canvas.AiUpscaleTarget
import io.github.artcraftandroid.procraft.ai.BgRefineDot
import androidx.compose.ui.graphics.Brush
import kotlin.math.abs
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import android.os.Looper
import android.os.Handler
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.artcraftandroid.procraft.ai.AiModelSpec
import io.github.artcraftandroid.procraft.ai.EnhanceMode
import io.github.artcraftandroid.procraft.ai.EnhanceStyle
import io.github.artcraftandroid.procraft.ai.LocalAiEngine
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot

private val AiAccent = Color(0xFFFF8F52)

private fun Drawable.toImageBitmap(sizePx: Int = 96): ImageBitmap {
    if (this is BitmapDrawable && bitmap != null) return bitmap.asImageBitmap()
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    setBounds(0, 0, sizePx, sizePx)
    draw(c)
    return bmp.asImageBitmap()
}

private fun savePngToDefaultFolder(context: Context, file: File): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ProCraft")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: return false
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "ProCraft").apply { mkdirs() }
            val dst = File(dir, file.name)
            file.copyTo(dst, overwrite = true)
            true
        }
    } catch (_: Throwable) {
        false
    }
}

private data class ShareAppTarget(
    val label: String,
    val packageName: String,
    val activityName: String,
    val icon: ImageBitmap,
)

private fun queryShareTargets(context: Context): List<ShareAppTarget> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_SEND).setType("image/png")
    val list: List<ResolveInfo> = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
    return list
        .filter { it.activityInfo.packageName != context.packageName }
        .distinctBy { it.activityInfo.packageName + "/" + it.activityInfo.name }
        .take(11)
        .map { ri ->
            ShareAppTarget(
                label = ri.loadLabel(pm).toString(),
                packageName = ri.activityInfo.packageName,
                activityName = ri.activityInfo.name,
                icon = ri.loadIcon(pm).toImageBitmap(96),
            )
        }
}

/** Dialog Remove Background 2.0 ala Absent Motion dengan tap dot selector. */
/**
 * Remove Background 2.0 Studio matching the Upscaler / Browse-All-Fonts Liquid Glass UI:
 * - BrushStudio slide-up animation via RustGlassModalOverlay + rustModalGlassSurface(26.dp)
 * - Automatic realtime AI/Standard mask detection with dimmed gray overlay on removed areas
 * - Positive (+ Keep, pastel blue glassy) & Negative (- Remove, pastel red glassy) dot triggers
 * - Full pinch-to-zoom (1x–8x), pan, and double-tap zoom
 */
@Composable
fun RemoveBackgroundDialog(vm: CanvasViewModel) {
    val open = vm.removeBgLayerId != null
    var latchedLayerId by remember { mutableStateOf<ULong?>(null) }
    vm.removeBgLayerId?.let { latchedLayerId = it }
    val layerId = latchedLayerId ?: return

    RustGlassModalOverlay(
        open = open,
        onDismiss = { vm.removeBgLayerId = null },
        triggerKey = "rmbg_$layerId",
        corner = 26.dp,
    ) { modalMod ->
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val mainHandler = remember { Handler(Looper.getMainLooper()) }
        val density = LocalDensity.current

        var fullSrcBmp by remember(layerId) { mutableStateOf<Bitmap?>(null) }
        var previewSrcBmp by remember(layerId) { mutableStateOf<Bitmap?>(null) }
        var previewSrcPixels by remember(layerId) { mutableStateOf<IntArray?>(null) }
        var boundsInfo by remember(layerId) { mutableStateOf<IntArray?>(null) } // x, y, w, h

        var useAi20 by remember(layerId) { mutableStateOf(true) }
        var baseMaskPreview by remember(layerId, useAi20) { mutableStateOf<FloatArray?>(null) }
        var displayBmp by remember(layerId) { mutableStateOf<Bitmap?>(null) }
        var detectBusy by remember(layerId) { mutableStateOf(false) }
        var detectStatus by remember(layerId) { mutableStateOf("") }

        var positiveMode by remember(layerId) { mutableStateOf(true) } // true = + Keep (Blue), false = - Remove (Red)
        val dots = remember(layerId) { mutableStateListOf<BgRefineDot>() }
        var applyBusy by remember(layerId) { mutableStateOf(false) }
        var progress by remember(layerId) { mutableFloatStateOf(0f) }
        var status by remember(layerId) { mutableStateOf("") }

        var zoom by remember(layerId) { mutableFloatStateOf(1f) }
        var pan by remember(layerId) { mutableStateOf(Offset.Zero) }
        var vpSize by remember { mutableStateOf(IntSize.Zero) }
        val downloaded = remember(layerId, applyBusy) { LocalAiEngine.isDownloaded(context, AiModelSpec.RMBG_20) }

        // 1. Load layer bitmap & prepare ~512px realtime preview copy
        LaunchedEffect(layerId) {
            val loaded = withContext(Dispatchers.IO) { vm.readLayerBitmapForAi(layerId) }
            if (loaded == null) {
                vm.showNotice(tr("Layer is empty or cannot be processed"), warning = true)
                vm.removeBgLayerId = null
            } else {
                val src = loaded.first
                fullSrcBmp = src
                boundsInfo = loaded.second
                val longest = maxOf(src.width, src.height)
                val maxPrev = 540
                val prev = if (longest <= maxPrev) {
                    src.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    val sc = maxPrev.toFloat() / longest.toFloat()
                    Bitmap.createScaledBitmap(
                        src,
                        (src.width * sc).roundToInt().coerceAtLeast(16),
                        (src.height * sc).roundToInt().coerceAtLeast(16),
                        true,
                    )
                }
                val ppx = IntArray(prev.width * prev.height)
                prev.getPixels(ppx, 0, prev.width, 0, 0, prev.width, prev.height)
                previewSrcBmp = prev
                previewSrcPixels = ppx
                displayBmp = prev
            }
        }

        // 2. Automatically run realtime base detector on open & when switching AI 2.0 / Standard
        LaunchedEffect(previewSrcBmp, useAi20) {
            val prev = previewSrcBmp ?: return@LaunchedEffect
            detectBusy = true
            detectStatus = if (useAi20) tr("Detecting subject (AI 2.0)...") else tr("Detecting subject...")
            val mask = runCatching {
                LocalAiEngine.computeBaseMask(context, prev, useAi20) { _, msg ->
                    mainHandler.post { detectStatus = msg }
                }
            }.getOrNull()
            baseMaskPreview = mask
            detectBusy = false
            detectStatus = ""
        }

        // 3. Realtime mask refinement (<10ms) whenever base mask or positive/negative dots change
        val dotsSnap = dots.toList()
        LaunchedEffect(baseMaskPreview, dotsSnap) {
            val prev = previewSrcBmp ?: return@LaunchedEffect
            val ppx = previewSrcPixels ?: return@LaunchedEffect
            val base = baseMaskPreview ?: return@LaunchedEffect
            val rendered = withContext(Dispatchers.Default) {
                val refined = LocalAiEngine.applyRefineDots(base, ppx, prev.width, prev.height, dotsSnap)
                LocalAiEngine.renderGrayMaskPreview(ppx, refined, prev.width, prev.height)
            }
            displayBmp = rendered
        }

        val isLight = Pc.light
        val glassOn = !Pc.disableLiquidGlass
        val cardBg = when {
            !glassOn -> if (isLight) Color(0xFFEBEBEB) else Color(0xFF272727)
            isLight -> Color(0x48FFFFFF)
            else -> Color(0x281E2028)
        }
        val tileBg = when {
            !glassOn -> if (isLight) Color(0xFFFFFFFF) else Color(0xFF2E3038)
            isLight -> Color(0x6EFFFFFF)
            else -> Color(0x3A282B34)
        }
        val cardEdge = if (!glassOn) {
            if (isLight) Color(0xFFDADADA) else Color(0xFF373737)
        } else if (isLight) {
            Color(0x80FFFFFF)
        } else {
            Color(0x24FFFFFF)
        }
        val ink = if (isLight) Color(0xFF141518) else Color(0xFFF2F3F5)
        val subInk = if (isLight) Color(0xFF565A64) else Color(0xFFB0B4BE)
        val accent = Pc.Accent
        val paneShape = SmoothRoundedCornerShape(18.dp)

        // Pastel glassy colors for Positive (+ Keep) & Negative (- Remove) triggers & dots
        val posPastel = Color(0xFF7CB9FF)
        val negPastel = Color(0xFFFF8E99)

        val anyBusy = applyBusy

        fun clampPan(p: Offset, z: Float, vp: IntSize): Offset {
            if (z <= 1.01f || vp.width <= 0 || vp.height <= 0) return Offset.Zero
            val maxX = (vp.width * (z - 1f) * 0.52f).coerceAtLeast(0f)
            val maxY = (vp.height * (z - 1f) * 0.52f).coerceAtLeast(0f)
            return Offset(p.x.coerceIn(-maxX, maxX), p.y.coerceIn(-maxY, maxY))
        }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.88f)
                .then(modalMod)
                .rustModalGlassSurface(26.dp)
                .takingItsPresses()
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            val wide = maxWidth >= 680.dp
            Column(Modifier.fillMaxSize()) {
                // Header bar matching Export PNG / Browse All Fonts
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(tr("Remove Background"), color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        val infoArr = boundsInfo
                        if (infoArr != null) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    if (detectBusy) tr("Detecting...")
                                    else "${infoArr[2]} × ${infoArr[3]} px · ${if (dots.isEmpty()) tr("Auto mask") else tr("${dots.size} dots")}",
                                    color = if (detectBusy) accent else subInk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(cardBg)
                                .border(0.85.dp, cardEdge, CircleShape)
                                .clickable(enabled = !anyBusy) { vm.removeBgLayerId = null },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("✕", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Left Sidebar Card
                val sidebarCard: @Composable (Modifier) -> Unit = { mod ->
                    Column(
                        mod
                            .clip(paneShape)
                            .background(cardBg)
                            .border(0.85.dp, cardEdge, paneShape)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(tr("Detection Engine"), color = subInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)

                            val engines = listOf(
                                Triple(
                                    true,
                                    tr("AI background removal 2.0"),
                                    if (downloaded) tr("Cleaner hair & fine edges · Model ready")
                                    else tr("Downloads ${AiModelSpec.RMBG_20.sizeMbLabel} once"),
                                ),
                                Triple(
                                    false,
                                    tr("Standard"),
                                    tr("Fast border matting for flat backgrounds"),
                                ),
                            )
                            for ((aiFlag, title, desc) in engines) {
                                val selected = useAi20 == aiFlag
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(SmoothRoundedCornerShape(14.dp))
                                        .background(if (selected) accent.copy(alpha = 0.16f) else tileBg)
                                        .border(1.dp, if (selected) accent else cardEdge, SmoothRoundedCornerShape(14.dp))
                                        .clickable(enabled = !anyBusy) { useAi20 = aiFlag }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    RadioDot(selected = selected, accent = accent)
                                    Column(Modifier.weight(1f)) {
                                        Text(title, color = if (selected) accent else ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text(desc, color = subInk, fontSize = 11.5.sp)
                                    }
                                }
                            }

                            Text(tr("Realtime Dot Refine"), color = subInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)

                            // Positive (+ Keep) & Negative (- Remove) pastel glass triggers
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val posActive = positiveMode
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(SmoothRoundedCornerShape(13.dp))
                                        .background(if (posActive) posPastel.copy(alpha = 0.28f) else tileBg)
                                        .border(1.2.dp, if (posActive) posPastel else cardEdge, SmoothRoundedCornerShape(13.dp))
                                        .clickable(enabled = !anyBusy) { positiveMode = true },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        tr("+ Keep"),
                                        color = if (posActive) (if (isLight) Color(0xFF1D62B8) else Color(0xFFB8DCFF)) else ink,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                val negActive = !positiveMode
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(SmoothRoundedCornerShape(13.dp))
                                        .background(if (negActive) negPastel.copy(alpha = 0.28f) else tileBg)
                                        .border(1.2.dp, if (negActive) negPastel else cardEdge, SmoothRoundedCornerShape(13.dp))
                                        .clickable(enabled = !anyBusy) { positiveMode = false },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        tr("− Remove"),
                                        color = if (negActive) (if (isLight) Color(0xFFC03848) else Color(0xFFFFC2C8)) else ink,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }

                            Text(
                                tr("Gray areas will be removed. Tap preview to add a dot, or tap an existing dot to delete it."),
                                color = subInk,
                                fontSize = 11.5.sp,
                            )

                            if (dots.isNotEmpty()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(36.dp)
                                            .clip(SmoothRoundedCornerShape(11.dp))
                                            .background(tileBg)
                                            .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(11.dp))
                                            .clickable(enabled = !anyBusy) {
                                                if (dots.isNotEmpty()) dots.removeAt(dots.lastIndex)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(tr("Undo Dot"), color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(36.dp)
                                            .clip(SmoothRoundedCornerShape(11.dp))
                                            .background(tileBg)
                                            .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(11.dp))
                                            .clickable(enabled = !anyBusy) { dots.clear() },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(tr("Clear (${dots.size})"), color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }

                            if (detectBusy || applyBusy) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(SmoothRoundedCornerShape(12.dp))
                                        .background(tileBg)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (applyBusy) {
                                        LinearProgressIndicator(
                                            progress = { progress.coerceIn(0f, 1f) },
                                            color = accent,
                                            trackColor = cardBg,
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            color = accent,
                                            trackColor = cardBg,
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                        )
                                    }
                                    Text(if (applyBusy) status else detectStatus, color = subInk, fontSize = 11.5.sp)
                                }
                            }
                        }

                        // Sticky bottom actions
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .weight(0.72f)
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, CircleShape)
                                    .clickable(enabled = !anyBusy) { vm.removeBgLayerId = null },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(tr("Cancel"), color = ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                Modifier
                                    .weight(1.28f)
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(if (anyBusy || detectBusy || fullSrcBmp == null) accent.copy(alpha = 0.45f) else accent)
                                    .clickable(enabled = !anyBusy && !detectBusy && fullSrcBmp != null && boundsInfo != null) {
                                        val src = fullSrcBmp ?: return@clickable
                                        val prev = previewSrcBmp ?: return@clickable
                                        val basePrev = baseMaskPreview
                                        val infoArr = boundsInfo ?: return@clickable
                                        val appliedDots = dots.toList()
                                        applyBusy = true
                                        progress = 0.1f
                                        status = tr("Refining full-resolution mask...")
                                        scope.launch {
                                            try {
                                                val cutoutRes = runCatching {
                                                    withContext(Dispatchers.Default) {
                                                        val fullBase = if (basePrev != null && useAi20) {
                                                            // Reuse already computed RMBG mask & resize to full layer resolution
                                                            mainHandler.post { progress = 0.45f }
                                                            LocalAiEngine.resizeMask(basePrev, prev.width, prev.height, src.width, src.height)
                                                        } else {
                                                            LocalAiEngine.computeBaseMask(context, src, useAi20) { p, msg ->
                                                                mainHandler.post { progress = p * 0.65f; status = msg }
                                                            }
                                                        }
                                                        mainHandler.post { progress = 0.72f; status = tr("Applying cutout...") }
                                                        val finalMask = if (appliedDots.isNotEmpty()) {
                                                            val fullPx = IntArray(src.width * src.height)
                                                            src.getPixels(fullPx, 0, src.width, 0, 0, src.width, src.height)
                                                            LocalAiEngine.applyRefineDots(fullBase, fullPx, src.width, src.height, appliedDots)
                                                        } else {
                                                            fullBase
                                                        }
                                                        mainHandler.post { progress = 0.90f }
                                                        LocalAiEngine.buildCutoutBitmap(src, finalMask)
                                                    }
                                                }
                                                cutoutRes.onSuccess { cutout ->
                                                    vm.applyRemoveBackgroundCutout(layerId, infoArr[0], infoArr[1], cutout)
                                                    cutout.recycle()
                                                    vm.removeBgLayerId = null
                                                }.onFailure { err ->
                                                    vm.showNotice(tr("Remove Background failed: ${err.message ?: "error"}"), warning = true)
                                                }
                                            } finally {
                                                applyBusy = false
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (applyBusy) tr("Applying...") else tr("Apply Cutout"),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                // Right Interactive Preview Pane (realtime gray mask + glassy pastel dots + pinch-zoom/pan)
                val previewCard: @Composable (Modifier) -> Unit = { mod ->
                    val shownBmp = displayBmp
                    Box(
                        mod
                            .clip(paneShape)
                            .background(cardBg)
                            .border(0.85.dp, cardEdge, paneShape)
                            .clipToBounds()
                            .onSizeChanged { vpSize = it }
                            .pointerInput(shownBmp, anyBusy, positiveMode, vpSize) {
                                var lastTapMs = 0L
                                var lastTapPos = Offset.Zero
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val downPos = down.position
                                    val downMs = down.uptimeMillis
                                    var moved = false
                                    var pinching = false
                                    var lastSingle = downPos
                                    var prevSpan = 0f
                                    var prevCentroid = downPos

                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) {
                                            if (!moved && !pinching && !anyBusy && shownBmp != null) {
                                                val dt = downMs - lastTapMs
                                                val dd = hypot(downPos.x - lastTapPos.x, downPos.y - lastTapPos.y)
                                                if (dt in 1L..270L && dd < 70f) {
                                                    // Double-tap resets / toggles zoom
                                                    if (zoom > 1.25f) {
                                                        zoom = 1f
                                                        pan = Offset.Zero
                                                    } else {
                                                        val nz = 2.6f
                                                        val cx = size.width * 0.5f
                                                        val cy = size.height * 0.5f
                                                        zoom = nz
                                                        pan = clampPan(Offset((cx - downPos.x) * (nz - 1f), (cy - downPos.y) * (nz - 1f)), nz, IntSize(size.width, size.height))
                                                    }
                                                    lastTapMs = 0L
                                                } else {
                                                    // Map tap coordinate through current zoom & pan onto image rect
                                                    val padPx = with(density) { 18.dp.toPx() }
                                                    val availW = (size.width - padPx * 2f).coerceAtLeast(1f)
                                                    val availH = (size.height - padPx * 2f).coerceAtLeast(1f)
                                                    val imgRatio = (shownBmp.width.toFloat() / shownBmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.8f)
                                                    val boxW: Float
                                                    val boxH: Float
                                                    if (availW / availH > imgRatio) {
                                                        boxH = availH
                                                        boxW = availH * imgRatio
                                                    } else {
                                                        boxW = availW
                                                        boxH = availW / imgRatio
                                                    }
                                                    val cx = size.width * 0.5f
                                                    val cy = size.height * 0.5f
                                                    val unzoomX = (downPos.x - cx - pan.x) / zoom + cx
                                                    val unzoomY = (downPos.y - cy - pan.y) / zoom + cy
                                                    val imgLeft = cx - boxW * 0.5f
                                                    val imgTop = cy - boxH * 0.5f
                                                    if (unzoomX in imgLeft..(imgLeft + boxW) && unzoomY in imgTop..(imgTop + boxH)) {
                                                        val nx = ((unzoomX - imgLeft) / boxW).coerceIn(0f, 1f)
                                                        val ny = ((unzoomY - imgTop) / boxH).coerceIn(0f, 1f)
                                                        val hitRadiusPx = with(density) { 22.dp.toPx() } / zoom
                                                        val hitIdx = dots.indexOfFirst { d ->
                                                            hypot((d.x - nx) * boxW, (d.y - ny) * boxH) < hitRadiusPx
                                                        }
                                                        if (hitIdx >= 0) {
                                                            dots.removeAt(hitIdx)
                                                        } else {
                                                            dots.add(BgRefineDot(nx, ny, keep = positiveMode))
                                                        }
                                                    }
                                                    lastTapMs = downMs
                                                    lastTapPos = downPos
                                                }
                                            }
                                            break
                                        }

                                        if (pressed.size >= 2) {
                                            val p0 = pressed[0].position
                                            val p1 = pressed[1].position
                                            val centroid = Offset((p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)
                                            val span = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(1f)
                                            if (!pinching) {
                                                pinching = true
                                                moved = true
                                                prevSpan = span
                                                prevCentroid = centroid
                                            } else {
                                                val ratio = (span / prevSpan.coerceAtLeast(1f)).coerceIn(0.5f, 2f)
                                                val oldZ = zoom
                                                val newZ = (oldZ * ratio).coerceIn(1f, 8f)
                                                val zScale = newZ / oldZ
                                                val cx = size.width * 0.5f
                                                val cy = size.height * 0.5f
                                                val focus = Offset(centroid.x - cx, centroid.y - cy)
                                                val dPan = centroid - prevCentroid
                                                val newPan = Offset(
                                                    pan.x * zScale + focus.x * (1f - zScale) + dPan.x,
                                                    pan.y * zScale + focus.y * (1f - zScale) + dPan.y,
                                                )
                                                zoom = newZ
                                                pan = clampPan(newPan, newZ, IntSize(size.width, size.height))
                                                prevSpan = span
                                                prevCentroid = centroid
                                            }
                                            pressed.forEach { it.consume() }
                                        } else if (!pinching) {
                                            val cur = pressed[0].position
                                            val delta = cur - lastSingle
                                            if (!moved && hypot(cur.x - downPos.x, cur.y - downPos.y) > 9f) {
                                                moved = true
                                            }
                                            if (moved && zoom > 1.01f) {
                                                pan = clampPan(pan + delta, zoom, IntSize(size.width, size.height))
                                                pressed[0].consume()
                                            }
                                            lastSingle = cur
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (shownBmp != null) {
                            val ratio = (shownBmp.width.toFloat() / shownBmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.8f)
                            Box(
                                Modifier.fillMaxSize().padding(18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = zoom
                                            scaleY = zoom
                                            translationX = pan.x
                                            translationY = pan.y
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .aspectRatio(ratio)
                                            .clip(SmoothRoundedCornerShape(12.dp))
                                            .drawBehind {
                                                val cell = 10.dp.toPx()
                                                var y = 0f; var r = 0
                                                while (y < size.height) {
                                                    var x = 0f; var c = 0
                                                    while (x < size.width) {
                                                        drawRect(
                                                            if ((r + c) % 2 == 0) Color(0xFFD6DAE2) else Color(0xFFFFFFFF),
                                                            Offset(x, y),
                                                            Size(cell, cell),
                                                        )
                                                        x += cell; c++
                                                    }
                                                    y += cell; r++
                                                }
                                            },
                                    ) {
                                        Image(
                                            shownBmp.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.FillBounds,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        // Pastel Glassy Positive (Blue) & Negative (Red) dot indicators
                                        Canvas(Modifier.fillMaxSize()) {
                                            val invZ = (1f / zoom).coerceIn(0.35f, 1.0f)
                                            val rad = 13.5.dp.toPx() * invZ
                                            val rimW = 1.35.dp.toPx() * invZ
                                            val glyphHalf = 4.2.dp.toPx() * invZ
                                            val glyphW = 1.8.dp.toPx() * invZ
                                            for (dot in dots) {
                                                val c = Offset(dot.x * size.width, dot.y * size.height)
                                                val baseTop = if (dot.keep) Color(0x5CAEDBFF) else Color(0x5CFFB0B9)
                                                val baseBot = if (dot.keep) Color(0x3669AEFF) else Color(0x36FF7A89)
                                                val haloCol = if (dot.keep) Color(0x287CB9FF) else Color(0x28FF8E99)
                                                val rimTop = if (dot.keep) Color(0xD8E8F4FF) else Color(0xD8FFE8EB)
                                                val rimBot = if (dot.keep) Color(0x887CB9FF) else Color(0x88FF8E99)

                                                // Pastel aura (no drop shadow)
                                                drawCircle(haloCol, radius = rad + 3.dp.toPx() * invZ, center = c)

                                                // Thin sheer pastel glass fill
                                                drawCircle(
                                                    brush = Brush.verticalGradient(
                                                        colors = listOf(baseTop, baseBot),
                                                        startY = c.y - rad,
                                                        endY = c.y + rad,
                                                    ),
                                                    radius = rad,
                                                    center = c,
                                                )
                                                // Specular upper glass dome sheen
                                                drawCircle(
                                                    brush = Brush.radialGradient(
                                                        colors = listOf(Color(0x88FFFFFF), Color.Transparent),
                                                        center = Offset(c.x - rad * 0.25f, c.y - rad * 0.35f),
                                                        radius = rad * 0.78f,
                                                    ),
                                                    radius = rad * 0.92f,
                                                    center = c,
                                                )
                                                // Crisp glass bezel ring
                                                drawCircle(
                                                    brush = Brush.verticalGradient(
                                                        colors = listOf(rimTop, rimBot),
                                                        startY = c.y - rad,
                                                        endY = c.y + rad,
                                                    ),
                                                    radius = rad,
                                                    center = c,
                                                    style = Stroke(rimW),
                                                )
                                                // Crisp + or - icon inside dot
                                                drawLine(Color(0x55000000), Offset(c.x - glyphHalf, c.y + 0.6f), Offset(c.x + glyphHalf, c.y + 0.6f), glyphW + 1f)
                                                drawLine(Color(0xF2FFFFFF), Offset(c.x - glyphHalf, c.y), Offset(c.x + glyphHalf, c.y), glyphW)
                                                if (dot.keep) {
                                                    drawLine(Color(0x55000000), Offset(c.x, c.y - glyphHalf + 0.6f), Offset(c.x, c.y + glyphHalf + 0.6f), glyphW + 1f)
                                                    drawLine(Color(0xF2FFFFFF), Offset(c.x, c.y - glyphHalf), Offset(c.x, c.y + glyphHalf), glyphW)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Floating zoom + quick mode indicator pill
                            Row(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 12.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC14161D))
                                    .border(0.85.dp, Color(0x36FFFFFF), CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(0x26FFFFFF))
                                        .clickable {
                                            val nz = (zoom / 1.5f).coerceIn(1f, 8f)
                                            zoom = nz
                                            pan = clampPan(pan, nz, vpSize)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("−", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "${(zoom * 100f).toInt()}%",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { zoom = 1f; pan = Offset.Zero }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(0x26FFFFFF))
                                        .clickable {
                                            val nz = (zoom * 1.5f).coerceIn(1f, 8f)
                                            zoom = nz
                                            pan = clampPan(pan, nz, vpSize)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("+", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (positiveMode) posPastel.copy(alpha = 0.42f) else negPastel.copy(alpha = 0.42f))
                                        .clickable { positiveMode = !positiveMode }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        if (positiveMode) tr("+ Keep") else tr("− Remove"),
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        } else {
                            Text(tr("Loading layer..."), color = subInk, fontSize = 14.sp)
                        }
                    }
                }

                if (wide) {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        sidebarCard(Modifier.width(292.dp).fillMaxHeight())
                        previewCard(Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        previewCard(Modifier.fillMaxWidth().weight(0.50f))
                        sidebarCard(Modifier.fillMaxWidth().weight(0.50f))
                    }
                }
            }
        }
    }
}

/**
 * In-Canvas AI Upscale & Per-Layer AI Enhance Studio:
 * - NewArtboard mode (from Layers •••): upscales full canvas and creates a new Artboard with upscaled size & DPI.
 * - SingleLayer mode (from Layer context menu): raises canvas DPI/grid proportionally and adds an enhanced layer
 *   right above the original layer so toggling/zooming reveals the crisp detail difference.
 */
@Composable
fun AiEnhanceStudioOverlay(vm: CanvasViewModel) {
    val open = vm.aiUpscaleTarget != null
    var latchedTarget by remember { mutableStateOf<AiUpscaleTarget?>(null) }
    vm.aiUpscaleTarget?.let { latchedTarget = it }
    val target = latchedTarget ?: return

    RustGlassModalOverlay(
        open = open,
        onDismiss = { vm.aiUpscaleTarget = null },
        triggerKey = target.toString(),
        corner = 26.dp,
    ) { modalMod ->
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val mainHandler = remember { Handler(Looper.getMainLooper()) }
        val density = LocalDensity.current
        val isNewArtboard = target is AiUpscaleTarget.NewArtboard

        var srcBmp by remember(target) { mutableStateOf<Bitmap?>(null) }
        var layerBounds by remember(target) { mutableStateOf<IntArray?>(null) } // x, y, w, h
        var enhancedBmp by remember(target) { mutableStateOf<Bitmap?>(null) }
        var enhancedPreviewBmp by remember(target) { mutableStateOf<Bitmap?>(null) }
        var appliedScale by remember(target) { mutableFloatStateOf(1f) }
        var enhancedTag by remember(target) { mutableStateOf<String?>(null) }

        var style by remember(target) { mutableStateOf(EnhanceStyle.ANIME) }
        var mode by remember(target) { mutableStateOf(EnhanceMode.UPSCALE_2X) }
        var keepGrain by remember(target) { mutableStateOf(false) }
        var expandCanvas by remember(target) { mutableStateOf(true) }
        var addToNewArtboard by remember(target) { mutableStateOf(isNewArtboard) }
        var busy by remember(target) { mutableStateOf(false) }
        var progress by remember(target) { mutableFloatStateOf(0f) }
        var status by remember(target) { mutableStateOf("") }

        var zoom by remember(target) { mutableFloatStateOf(1f) }
        var pan by remember(target) { mutableStateOf(Offset.Zero) }
        var splitFraction by remember(target) { mutableFloatStateOf(0.5f) }
        var compareEnabled by remember(target) { mutableStateOf(true) }

        LaunchedEffect(target) {
            when (target) {
                is AiUpscaleTarget.NewArtboard -> {
                    val bmp = vm.readCompositeBitmapForAi()
                    if (bmp == null) {
                        vm.showNotice(tr("Could not read canvas"), warning = true)
                        vm.aiUpscaleTarget = null
                    } else {
                        srcBmp = bmp
                    }
                }
                is AiUpscaleTarget.SingleLayer -> {
                    val loaded = withContext(Dispatchers.IO) { vm.readLayerBitmapForAi(target.layerId) }
                    if (loaded == null) {
                        vm.showNotice(tr("Layer is empty or cannot be enhanced"), warning = true)
                        vm.aiUpscaleTarget = null
                    } else {
                        srcBmp = loaded.first
                        layerBounds = loaded.second
                    }
                }
            }
        }

        val isLight = Pc.light
        val glassOn = !Pc.disableLiquidGlass
        val cardBg = when {
            !glassOn -> if (isLight) Color(0xFFEBEBEB) else Color(0xFF272727)
            isLight -> Color(0x48FFFFFF)
            else -> Color(0x281E2028)
        }
        val tileBg = when {
            !glassOn -> if (isLight) Color(0xFFFFFFFF) else Color(0xFF2E3038)
            isLight -> Color(0x6EFFFFFF)
            else -> Color(0x3A282B34)
        }
        val cardEdge = if (!glassOn) {
            if (isLight) Color(0xFFDADADA) else Color(0xFF373737)
        } else if (isLight) {
            Color(0x80FFFFFF)
        } else {
            Color(0x24FFFFFF)
        }
        val ink = if (isLight) Color(0xFF141518) else Color(0xFFF2F3F5)
        val subInk = if (isLight) Color(0xFF565A64) else Color(0xFFB0B4BE)
        val accent = Pc.Accent
        val paneShape = SmoothRoundedCornerShape(18.dp)

        val hasEnhanced = enhancedBmp != null && enhancedPreviewBmp != null && enhancedTag != null
        val curDims = enhancedBmp?.let { it.width to it.height } ?: srcBmp?.let { it.width to it.height } ?: (0 to 0)

        BoxWithConstraints(
            Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.88f)
                .then(modalMod)
                .rustModalGlassSurface(26.dp)
                .takingItsPresses()
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            val wide = maxWidth >= 680.dp
            Column(Modifier.fillMaxSize()) {
                // Header
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            when {
                                addToNewArtboard -> tr("AI Upscale · New Artboard")
                                isNewArtboard -> tr("AI Upscale · Canvas")
                                else -> tr("AI Enhance Layer")
                            },
                            color = ink,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        if (curDims.first > 0) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    if (enhancedTag != null) "${curDims.first} × ${curDims.second} px · $enhancedTag"
                                    else "${curDims.first} × ${curDims.second} px",
                                    color = if (enhancedTag != null) accent else subInk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(cardBg)
                            .border(0.85.dp, cardEdge, CircleShape)
                            .clickable(enabled = !busy) { vm.aiUpscaleTarget = null },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("✕", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Left Sidebar
                val sidebarCard: @Composable (Modifier) -> Unit = { mod ->
                    Column(
                        mod
                            .clip(paneShape)
                            .background(cardBg)
                            .border(0.85.dp, cardEdge, paneShape)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Text(tr("Local AI Enhance"), color = subInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .clip(SmoothRoundedCornerShape(12.dp))
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(12.dp))
                                    .padding(3.dp),
                            ) {
                                for ((st, lbl) in listOf(EnhanceStyle.REALISTIC to tr("Realistic"), EnhanceStyle.ANIME to tr("Anime & cartoon"))) {
                                    val active = style == st
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(SmoothRoundedCornerShape(9.dp))
                                            .background(if (active) accent else Color.Transparent)
                                            .clickable(enabled = !busy) { style = st },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(lbl, color = if (active) Color.White else ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                            }

                            Text(
                                when {
                                    addToNewArtboard && expandCanvas -> tr("Creates a new artboard with expanded size & DPI — original artboard stays untouched.")
                                    addToNewArtboard -> tr("Creates a new artboard at original size — original artboard stays untouched.")
                                    expandCanvas -> tr("Expands canvas DPI & adds an enhanced layer right above the original.")
                                    else -> tr("Keeps original canvas size untouched and adds a supersampled layer on top.")
                                },
                                color = subInk,
                                fontSize = 11.5.sp,
                            )

                            val modeItems = listOf(
                                Triple(EnhanceMode.UPSCALE_2X, tr("Upscale 2x"), tr("2× resolution & DPI")),
                                Triple(EnhanceMode.UPSCALE_4X, tr("Upscale 4x"), tr("Up to 4× crisp resolution & DPI")),
                                Triple(EnhanceMode.SHARPEN_DETAIL, tr("Sharpen detail"), tr("More detail at the same size")),
                                Triple(EnhanceMode.SHARPEN_FACES, tr("Sharpen faces"), tr("Sharper faces, rest stays as is")),
                            )
                            for ((m, title, desc) in modeItems) {
                                val selected = mode == m
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(SmoothRoundedCornerShape(14.dp))
                                        .background(if (selected) accent.copy(alpha = 0.16f) else tileBg)
                                        .border(1.dp, if (selected) accent else cardEdge, SmoothRoundedCornerShape(14.dp))
                                        .clickable(enabled = !busy) { mode = m }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    RadioDot(selected = selected, accent = accent)
                                    Column(Modifier.weight(1f)) {
                                        Text(title, color = if (selected) accent else ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text(desc, color = subInk, fontSize = 11.5.sp)
                                    }
                                }
                            }

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(SmoothRoundedCornerShape(14.dp))
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(14.dp))
                                    .clickable(enabled = !busy) {
                                        expandCanvas = !expandCanvas
                                        enhancedBmp = null
                                        enhancedPreviewBmp = null
                                        enhancedTag = null
                                        appliedScale = 1f
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(tr("Expand canvas"), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(tr("Off keeps original resolution untouched"), color = subInk, fontSize = 10.5.sp)
                                }
                                Switch(checked = expandCanvas, enabled = !busy)
                            }

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(SmoothRoundedCornerShape(14.dp))
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(14.dp))
                                    .clickable(enabled = !busy) { addToNewArtboard = !addToNewArtboard }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(tr("Add to new artboard"), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(tr("Leaves current artboard unchanged"), color = subInk, fontSize = 10.5.sp)
                                }
                                Switch(checked = addToNewArtboard, enabled = !busy)
                            }

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(SmoothRoundedCornerShape(14.dp))
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(14.dp))
                                    .clickable(enabled = !busy) { keepGrain = !keepGrain }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(tr("Keep film grain"), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                Switch(checked = keepGrain, enabled = !busy)
                            }

                            if (busy) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(SmoothRoundedCornerShape(12.dp))
                                        .background(tileBg)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    LinearProgressIndicator(
                                        progress = { progress.coerceIn(0f, 1f) },
                                        color = accent,
                                        trackColor = cardBg,
                                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    )
                                    Text(status, color = subInk, fontSize = 11.5.sp)
                                }
                            }
                        }

                        // Sticky bottom actions
                        if (hasEnhanced) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF2ECC71))
                                    .clickable(enabled = !busy) {
                                        val resBmp = enhancedBmp ?: return@clickable
                                        val tag = enhancedTag ?: "AI"
                                        val applyScale = if (expandCanvas) appliedScale else 1f
                                        if (addToNewArtboard) {
                                            when (target) {
                                                is AiUpscaleTarget.NewArtboard -> {
                                                    vm.createArtboardFromUpscaledBitmap(resBmp, tag)
                                                    vm.aiUpscaleTarget = null
                                                }
                                                is AiUpscaleTarget.SingleLayer -> {
                                                    val b = layerBounds ?: return@clickable
                                                    vm.createArtboardFromLayerBitmap(b[0], b[1], applyScale, resBmp, tag)
                                                    vm.aiUpscaleTarget = null
                                                }
                                            }
                                        } else {
                                            when (target) {
                                                is AiUpscaleTarget.NewArtboard -> {
                                                    if (vm.applyCanvasAiEnhance(applyScale, resBmp, tag)) {
                                                        vm.aiUpscaleTarget = null
                                                    }
                                                }
                                                is AiUpscaleTarget.SingleLayer -> {
                                                    val b = layerBounds ?: return@clickable
                                                    if (vm.applyLayerAiEnhance(target.layerId, b[0], b[1], applyScale, resBmp, tag)) {
                                                        vm.aiUpscaleTarget = null
                                                    }
                                                }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (addToNewArtboard) tr("Create New Artboard") else tr("Add Enhanced Layer"),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (hasEnhanced) {
                                Box(
                                    Modifier
                                        .weight(0.75f)
                                        .height(40.dp)
                                        .clip(CircleShape)
                                        .background(tileBg)
                                        .border(0.85.dp, cardEdge, CircleShape)
                                        .clickable(enabled = !busy) {
                                            enhancedBmp = null
                                            enhancedPreviewBmp = null
                                            enhancedTag = null
                                            appliedScale = 1f
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(tr("Reset"), color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Box(
                                Modifier
                                    .weight(1.25f)
                                    .height(40.dp)
                                    .clip(CircleShape)
                                    .background(if (busy || srcBmp == null) accent.copy(alpha = 0.45f) else accent)
                                    .clickable(enabled = !busy && srcBmp != null) {
                                        val src = srcBmp ?: return@clickable
                                        busy = true
                                        progress = 0.03f
                                        status = tr("Preparing AI model...")
                                        scope.launch {
                                            try {
                                                val (cw, ch) = vm.canvasDimensions()
                                                val desiredScale = when (mode) {
                                                    EnhanceMode.UPSCALE_4X -> 4
                                                    EnhanceMode.UPSCALE_2X -> 2
                                                    else -> 1
                                                }
                                                // Keep multi-layer GPU canvas within 4096px / 16MP safe limit
                                                val maxSide = 4096
                                                val maxPx = 16_000_000L
                                                val (safeCanvasW, _) = LocalAiEngine.computeSafeOutputSize(cw, ch, desiredScale, maxSide, maxPx)
                                                val fullScale = if (desiredScale > 1) (safeCanvasW.toFloat() / cw.coerceAtLeast(1).toFloat()).coerceIn(1f, desiredScale.toFloat()) else 1f
                                                val aiRunW = (src.width * fullScale).roundToInt().coerceAtLeast(16)
                                                val aiRunH = (src.height * fullScale).roundToInt().coerceAtLeast(16)
                                                // If Expand canvas is OFF, supersample cleanly back to original size without altering canvas dimensions
                                                val canvasScale = if (expandCanvas) fullScale else 1f
                                                val layerTargetW = (src.width * canvasScale).roundToInt().coerceAtLeast(16)
                                                val layerTargetH = (src.height * canvasScale).roundToInt().coerceAtLeast(16)

                                                val res = runCatching {
                                                    val raw = LocalAiEngine.enhanceImage(
                                                        context = context,
                                                        src = src,
                                                        style = style,
                                                        mode = mode,
                                                        keepFilmGrain = keepGrain,
                                                        maxSideLimit = maxOf(aiRunW, aiRunH),
                                                        maxPixelsLimit = aiRunW.toLong() * aiRunH.toLong(),
                                                    ) { p, msg ->
                                                        mainHandler.post { progress = p; status = msg }
                                                    }
                                                    val exact = if (raw.width != layerTargetW || raw.height != layerTargetH) {
                                                        Bitmap.createScaledBitmap(raw, layerTargetW, layerTargetH, true).also {
                                                            if (it !== raw) raw.recycle()
                                                        }
                                                    } else {
                                                        raw
                                                    }
                                                    val previewMax = 2560
                                                    val longest = maxOf(exact.width, exact.height)
                                                    val prevCopy = if (longest <= previewMax) {
                                                        exact.copy(Bitmap.Config.ARGB_8888, false)
                                                    } else {
                                                        val sc = previewMax.toFloat() / longest.toFloat()
                                                        Bitmap.createScaledBitmap(
                                                            exact,
                                                            (exact.width * sc).roundToInt().coerceAtLeast(1),
                                                            (exact.height * sc).roundToInt().coerceAtLeast(1),
                                                            true,
                                                        )
                                                    }
                                                    exact to prevCopy
                                                }
                                                res.onSuccess { (exact, prevCopy) ->
                                                    enhancedBmp = exact
                                                    enhancedPreviewBmp = prevCopy
                                                    appliedScale = canvasScale
                                                    enhancedTag = when (mode) {
                                                        EnhanceMode.UPSCALE_2X -> "AI 2x"
                                                        EnhanceMode.UPSCALE_4X -> "AI 4x"
                                                        EnhanceMode.SHARPEN_DETAIL -> "AI Detail"
                                                        EnhanceMode.SHARPEN_FACES -> "AI Faces"
                                                    }
                                                    compareEnabled = true
                                                    splitFraction = 0.5f
                                                    progress = 1f
                                                    status = ""
                                                }.onFailure { err ->
                                                    vm.showNotice(tr("AI Enhance failed: ${err.message ?: "error"}"), warning = true)
                                                }
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (busy) tr("Enhancing...") else if (hasEnhanced) tr("Re-run") else tr("Start Enhance"),
                                    color = Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                // Right Interactive Zoom + Before/After Preview Pane
                val previewCard: @Composable (Modifier) -> Unit = { mod ->
                    var vpSize by remember { mutableStateOf(IntSize.Zero) }
                    val afterBmp = enhancedPreviewBmp ?: srcBmp
                    val beforeBmp = srcBmp
                    val showSplit = hasEnhanced && compareEnabled && beforeBmp != null && enhancedPreviewBmp != null

                    fun clampPan(p: Offset, z: Float, vp: IntSize): Offset {
                        if (z <= 1.01f || vp.width <= 0 || vp.height <= 0) return Offset.Zero
                        val maxX = (vp.width * (z - 1f) * 0.52f).coerceAtLeast(0f)
                        val maxY = (vp.height * (z - 1f) * 0.52f).coerceAtLeast(0f)
                        return Offset(p.x.coerceIn(-maxX, maxX), p.y.coerceIn(-maxY, maxY))
                    }

                    Box(
                        mod
                            .clip(paneShape)
                            .background(cardBg)
                            .border(0.85.dp, cardEdge, paneShape)
                            .clipToBounds()
                            .onSizeChanged { vpSize = it }
                            .pointerInput(showSplit, vpSize) {
                                val handleSlop = with(density) { 30.dp.toPx() }
                                var lastTapMs = 0L
                                var lastTapPos = Offset.Zero
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val downPos = down.position
                                    val downMs = down.uptimeMillis
                                    val grabbingSplit = showSplit &&
                                        size.width > 0 &&
                                        abs(downPos.x - splitFraction * size.width) <= handleSlop
                                    var moved = false
                                    var pinching = false
                                    var lastSingle = downPos
                                    var prevSpan = 0f
                                    var prevCentroid = downPos

                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) {
                                            if (!moved && !pinching && !grabbingSplit) {
                                                val dt = downMs - lastTapMs
                                                val dd = hypot(downPos.x - lastTapPos.x, downPos.y - lastTapPos.y)
                                                if (dt in 1L..300L && dd < 80f) {
                                                    if (zoom > 1.25f) {
                                                        zoom = 1f
                                                        pan = Offset.Zero
                                                    } else {
                                                        val nz = 3f
                                                        val cx = size.width * 0.5f
                                                        val cy = size.height * 0.5f
                                                        zoom = nz
                                                        pan = clampPan(Offset((cx - downPos.x) * (nz - 1f), (cy - downPos.y) * (nz - 1f)), nz, IntSize(size.width, size.height))
                                                    }
                                                    lastTapMs = 0L
                                                } else {
                                                    lastTapMs = downMs
                                                    lastTapPos = downPos
                                                }
                                            }
                                            break
                                        }
                                        if (pressed.size >= 2) {
                                            val p0 = pressed[0].position
                                            val p1 = pressed[1].position
                                            val centroid = Offset((p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)
                                            val span = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(1f)
                                            if (!pinching) {
                                                pinching = true; moved = true; prevSpan = span; prevCentroid = centroid
                                            } else {
                                                val ratio = (span / prevSpan.coerceAtLeast(1f)).coerceIn(0.5f, 2f)
                                                val oldZ = zoom
                                                val newZ = (oldZ * ratio).coerceIn(1f, 8f)
                                                val zScale = newZ / oldZ
                                                val cx = size.width * 0.5f
                                                val cy = size.height * 0.5f
                                                val focus = Offset(centroid.x - cx, centroid.y - cy)
                                                val dPan = centroid - prevCentroid
                                                zoom = newZ
                                                pan = clampPan(
                                                    Offset(pan.x * zScale + focus.x * (1f - zScale) + dPan.x, pan.y * zScale + focus.y * (1f - zScale) + dPan.y),
                                                    newZ,
                                                    IntSize(size.width, size.height),
                                                )
                                                prevSpan = span; prevCentroid = centroid
                                            }
                                            pressed.forEach { it.consume() }
                                        } else if (!pinching) {
                                            val cur = pressed[0].position
                                            val delta = cur - lastSingle
                                            if (!moved && hypot(cur.x - downPos.x, cur.y - downPos.y) > 8f) moved = true
                                            if (grabbingSplit && size.width > 0) {
                                                splitFraction = (cur.x / size.width.toFloat()).coerceIn(0.03f, 0.97f)
                                                pressed[0].consume()
                                            } else if (moved && zoom > 1.01f) {
                                                pan = clampPan(pan + delta, zoom, IntSize(size.width, size.height))
                                                pressed[0].consume()
                                            }
                                            lastSingle = cur
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (afterBmp != null) {
                            val ratio = (afterBmp.width.toFloat() / afterBmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.8f)

                            @Composable
                            fun ZoomBox(bmp: Bitmap, modifier: Modifier) {
                                Box(modifier.fillMaxSize().padding(18.dp), contentAlignment = Alignment.Center) {
                                    Box(
                                        Modifier.fillMaxSize().graphicsLayer {
                                            scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            Modifier.aspectRatio(ratio).clip(SmoothRoundedCornerShape(12.dp)).drawBehind {
                                                val cell = 10.dp.toPx()
                                                var y = 0f; var r = 0
                                                while (y < size.height) {
                                                    var x = 0f; var c = 0
                                                    while (x < size.width) {
                                                        drawRect(if ((r + c) % 2 == 0) Color(0xFFD6DAE2) else Color(0xFFFFFFFF), Offset(x, y), Size(cell, cell))
                                                        x += cell; c++
                                                    }
                                                    y += cell; r++
                                                }
                                            },
                                        ) {
                                            Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                                        }
                                    }
                                }
                            }

                            if (showSplit && beforeBmp != null) {
                                ZoomBox(beforeBmp, Modifier.drawWithContent {
                                    clipRect(0f, 0f, size.width * splitFraction, size.height) { this@drawWithContent.drawContent() }
                                })
                                ZoomBox(afterBmp, Modifier.drawWithContent {
                                    clipRect(size.width * splitFraction, 0f, size.width, size.height) { this@drawWithContent.drawContent() }
                                })
                                Canvas(Modifier.fillMaxSize()) {
                                    val sx = size.width * splitFraction
                                    val cy = size.height * 0.5f
                                    val r = 17.dp.toPx()
                                    drawLine(Color(0x55000000), Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 3.dp.toPx())
                                    drawLine(Color.White.copy(alpha = 0.92f), Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 1.5.dp.toPx())
                                    drawCircle(Color(0xD91A1C24), radius = r, center = Offset(sx, cy))
                                    drawCircle(Color.White.copy(alpha = 0.85f), radius = r, center = Offset(sx, cy), style = Stroke(1.5.dp.toPx()))
                                    val triW = 4.dp.toPx(); val triH = 4.5.dp.toPx(); val gap = 3.5.dp.toPx()
                                    val lTri = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(sx - gap - triW, cy); lineTo(sx - gap, cy - triH); lineTo(sx - gap, cy + triH); close()
                                    }
                                    val rTri = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(sx + gap + triW, cy); lineTo(sx + gap, cy - triH); lineTo(sx + gap, cy + triH); close()
                                    }
                                    drawPath(lTri, Color.White)
                                    drawPath(rTri, Color.White)
                                }
                                Box(Modifier.align(Alignment.TopStart).padding(12.dp).clip(CircleShape).background(Color(0xB814161D)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                    Text(tr("Before"), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Box(Modifier.align(Alignment.TopEnd).padding(12.dp).clip(CircleShape).background(accent.copy(alpha = 0.90f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                    Text(tr("After · ${enhancedTag ?: "AI"}"), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                ZoomBox(afterBmp, Modifier)
                            }

                            Row(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 12.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC14161D))
                                    .border(0.85.dp, Color(0x36FFFFFF), CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(26.dp).clip(CircleShape).background(Color(0x26FFFFFF)).clickable {
                                        val nz = (zoom / 1.5f).coerceIn(1f, 8f); zoom = nz; pan = clampPan(pan, nz, vpSize)
                                    },
                                    contentAlignment = Alignment.Center,
                                ) { Text("−", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                                Text(
                                    "${(zoom * 100f).toInt()}%",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(CircleShape).clickable { zoom = 1f; pan = Offset.Zero }.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                Box(
                                    Modifier.size(26.dp).clip(CircleShape).background(Color(0x26FFFFFF)).clickable {
                                        val nz = (zoom * 1.5f).coerceIn(1f, 8f); zoom = nz; pan = clampPan(pan, nz, vpSize)
                                    },
                                    contentAlignment = Alignment.Center,
                                ) { Text("+", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                                if (hasEnhanced) {
                                    Box(
                                        Modifier.clip(CircleShape).background(if (compareEnabled) accent else Color(0x26FFFFFF)).clickable { compareEnabled = !compareEnabled }.padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) { Text(tr("Before / After"), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
                                }
                            }
                        } else {
                            Text(tr("Loading preview..."), color = subInk, fontSize = 14.sp)
                        }
                    }
                }

                if (wide) {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        sidebarCard(Modifier.width(292.dp).fillMaxHeight())
                        previewCard(Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        previewCard(Modifier.fillMaxWidth().weight(0.50f))
                        sidebarCard(Modifier.fillMaxWidth().weight(0.50f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioDot(selected: Boolean, accent: Color) {
    Box(
        Modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(2.dp, if (selected) accent else Color(0xFF8C92A4), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
        }
    }
}

/** Fullscreen PNG Export & Share Studio dengan Sidebar Kiri: Local AI Enhance + Quick Save & Share ala Google Photos. */
private fun measureImageDimensions(file: File): Pair<Int, Int> {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, opts)
    return opts.outWidth.coerceAtLeast(1) to opts.outHeight.coerceAtLeast(1)
}

/** Decodes a crisp GPU-safe preview bitmap (max 3072px) so Android HWUI never exceeds texture/100MB limits. */
private fun decodePreviewBitmap(file: File, maxSide: Int = 3072): Bitmap? {
    val (ow, oh) = measureImageDimensions(file)
    var sample = 1
    while ((ow / sample) > maxSide * 2 || (oh / sample) > maxSide * 2) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
    val longest = maxOf(raw.width, raw.height)
    if (longest <= maxSide) return raw
    val scale = maxSide.toFloat() / longest.toFloat()
    val scaled = Bitmap.createScaledBitmap(
        raw,
        (raw.width * scale).toInt().coerceAtLeast(1),
        (raw.height * scale).toInt().coerceAtLeast(1),
        true,
    )
    if (scaled !== raw) raw.recycle()
    return scaled
}

/**
 * Floating Browse-All-Fonts-style Liquid Glass PNG Export Studio:
 * - Same pure Rust WGSL modal glass & rounded inner glass sidebar as Brush Studio / Show All Fonts
 * - Local AI Enhance (Realistic / Anime & cartoon) with safe 25MP cap & reliable save/share handoff
 * - Interactive Pinch-to-Zoom (1x–8x), Pan, Double-Tap Zoom, and synchronized Before/After split compare
 */
@Composable
fun PngExportStudioOverlay(vm: CanvasViewModel) {
    val open = vm.pngExportStudioFile != null
    var latchedFile by remember { mutableStateOf<File?>(null) }
    vm.pngExportStudioFile?.let { latchedFile = it }
    val origFile = latchedFile ?: return

    RustGlassModalOverlay(
        open = open,
        onDismiss = { vm.pngExportStudioFile = null },
        triggerKey = origFile.absolutePath,
        corner = 26.dp,
    ) { modalMod ->
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val mainHandler = remember { Handler(Looper.getMainLooper()) }
        val density = LocalDensity.current

        var currentFile by remember(origFile) { mutableStateOf(origFile) }
        var origPreviewBmp by remember(origFile) { mutableStateOf<Bitmap?>(null) }
        var enhancedPreviewBmp by remember(origFile) { mutableStateOf<Bitmap?>(null) }
        var outputDims by remember(origFile) { mutableStateOf(0 to 0) }
        var enhancedTag by remember(origFile) { mutableStateOf<String?>(null) }

        var style by remember(origFile) { mutableStateOf(EnhanceStyle.ANIME) }
        var mode by remember(origFile) { mutableStateOf(EnhanceMode.UPSCALE_2X) }
        var keepGrain by remember(origFile) { mutableStateOf(false) }
        var busy by remember(origFile) { mutableStateOf(false) }
        var progress by remember(origFile) { mutableFloatStateOf(0f) }
        var status by remember(origFile) { mutableStateOf("") }
        var sidebarTab by remember(origFile) { mutableStateOf(0) } // 0 = AI Enhance, 1 = Save & Share
        var savedDone by remember(origFile) { mutableStateOf(false) }

        // Interactive zoom, pan, and synchronized Before/After split curtain
        var zoom by remember(origFile) { mutableFloatStateOf(1f) }
        var pan by remember(origFile) { mutableStateOf(Offset.Zero) }
        var splitFraction by remember(origFile) { mutableFloatStateOf(0.5f) }
        var compareEnabled by remember(origFile) { mutableStateOf(true) }

        var shareTargets by remember { mutableStateOf<List<ShareAppTarget>>(emptyList()) }
        LaunchedEffect(Unit) {
            shareTargets = withContext(Dispatchers.IO) { queryShareTargets(context) }
        }

        LaunchedEffect(origFile) {
            val (bmp, dims) = withContext(Dispatchers.IO) {
                decodePreviewBitmap(origFile) to measureImageDimensions(origFile)
            }
            origPreviewBmp = bmp
            if (currentFile == origFile) outputDims = dims
        }

        val isLight = Pc.light
        val glassOn = !Pc.disableLiquidGlass
        val cardBg = when {
            !glassOn -> if (isLight) Color(0xFFEBEBEB) else Color(0xFF272727)
            isLight -> Color(0x48FFFFFF)
            else -> Color(0x281E2028)
        }
        val tileBg = when {
            !glassOn -> if (isLight) Color(0xFFFFFFFF) else Color(0xFF2E3038)
            isLight -> Color(0x6EFFFFFF)
            else -> Color(0x3A282B34)
        }
        val cardEdge = if (!glassOn) {
            if (isLight) Color(0xFFDADADA) else Color(0xFF373737)
        } else if (isLight) {
            Color(0x80FFFFFF)
        } else {
            Color(0x24FFFFFF)
        }
        val ink = if (isLight) Color(0xFF141518) else Color(0xFFF2F3F5)
        val subInk = if (isLight) Color(0xFF565A64) else Color(0xFFB0B4BE)
        val accent = Pc.Accent
        val paneShape = SmoothRoundedCornerShape(18.dp)

        val hasEnhanced = enhancedPreviewBmp != null && enhancedTag != null

        fun shareWithTarget(target: ShareAppTarget?) {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", currentFile)
            val send = Intent(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (target != null) {
                send.setClassName(target.packageName, target.activityName)
                runCatching { context.startActivity(send) }
                    .onFailure { shareFile(context, currentFile, "image/png") }
            } else {
                shareFile(context, currentFile, "image/png")
            }
        }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.88f)
                .then(modalMod)
                .rustModalGlassSurface(26.dp)
                .takingItsPresses()
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            val wide = maxWidth >= 680.dp
            Column(Modifier.fillMaxSize()) {
                // Header bar (Browse All Fonts style)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(tr("Export PNG"), color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        if (outputDims.first > 0) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(tileBg)
                                    .border(0.85.dp, cardEdge, CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    if (enhancedTag != null) "${outputDims.first} × ${outputDims.second} px · $enhancedTag"
                                    else "${outputDims.first} × ${outputDims.second} px",
                                    color = if (enhancedTag != null) accent else subInk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        for ((idx, lbl) in listOf(0 to tr("AI Enhance"), 1 to tr("Save & Share"))) {
                            val active = sidebarTab == idx
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (active) accent else cardBg)
                                    .border(0.85.dp, if (active) accent else cardEdge, CircleShape)
                                    .clickable(enabled = !busy) { sidebarTab = idx }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Text(lbl, color = if (active) Color.White else ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(cardBg)
                                .border(0.85.dp, cardEdge, CircleShape)
                                .clickable(enabled = !busy) { vm.pngExportStudioFile = null },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("✕", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Left Sidebar Card (matching Browse All Fonts sidebar)
                val sidebarCard: @Composable (Modifier) -> Unit = { mod ->
                    Column(
                        mod
                            .clip(paneShape)
                            .background(cardBg)
                            .border(0.85.dp, cardEdge, paneShape)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            if (sidebarTab == 0) {
                                Text(tr("Local AI Enhance"), color = subInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)

                                // Style switcher: Realistic | Anime & cartoon
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(36.dp)
                                        .clip(SmoothRoundedCornerShape(12.dp))
                                        .background(tileBg)
                                        .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(12.dp))
                                        .padding(3.dp),
                                ) {
                                    for ((st, lbl) in listOf(EnhanceStyle.REALISTIC to tr("Realistic"), EnhanceStyle.ANIME to tr("Anime & cartoon"))) {
                                        val active = style == st
                                        Box(
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .clip(SmoothRoundedCornerShape(9.dp))
                                                .background(if (active) accent else Color.Transparent)
                                                .clickable(enabled = !busy) { style = st },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                lbl,
                                                color = if (active) Color.White else ink,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }

                                val specNow = if (style == EnhanceStyle.ANIME) AiModelSpec.ENHANCE_ANIME else AiModelSpec.ENHANCE_REALISTIC
                                val readyNow = remember(style, busy) { LocalAiEngine.isDownloaded(context, specNow) }
                                Text(
                                    if (style == EnhanceStyle.REALISTIC)
                                        tr("Photos & real life · ${if (readyNow) "Model ready" else "Downloads ${specNow.sizeMbLabel} once"}")
                                    else
                                        tr("Illustrations & lineart · ${if (readyNow) "Model ready" else "Downloads ${specNow.sizeMbLabel} once"}"),
                                    color = subInk,
                                    fontSize = 11.5.sp,
                                )

                                val modeItems = listOf(
                                    Triple(EnhanceMode.UPSCALE_2X, tr("Upscale 2x"), tr("Twice the width and height")),
                                    Triple(EnhanceMode.UPSCALE_4X, tr("Upscale 4x"), tr("Ultra-crisp up to 25 MP")),
                                    Triple(EnhanceMode.SHARPEN_DETAIL, tr("Sharpen detail"), tr("More detail at the same size")),
                                    Triple(EnhanceMode.SHARPEN_FACES, tr("Sharpen faces"), tr("Sharper faces, rest stays as is")),
                                )
                                for ((m, title, desc) in modeItems) {
                                    val selected = mode == m
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(SmoothRoundedCornerShape(14.dp))
                                            .background(if (selected) accent.copy(alpha = 0.16f) else tileBg)
                                            .border(1.dp, if (selected) accent else cardEdge, SmoothRoundedCornerShape(14.dp))
                                            .clickable(enabled = !busy) { mode = m }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        RadioDot(selected = selected, accent = accent)
                                        Column(Modifier.weight(1f)) {
                                            Text(title, color = if (selected) accent else ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                            Text(desc, color = subInk, fontSize = 11.5.sp)
                                        }
                                    }
                                }

                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(SmoothRoundedCornerShape(14.dp))
                                        .background(tileBg)
                                        .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(14.dp))
                                        .clickable(enabled = !busy) { keepGrain = !keepGrain }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(tr("Keep film grain"), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Switch(checked = keepGrain, enabled = !busy)
                                }

                                if (busy) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(SmoothRoundedCornerShape(12.dp))
                                            .background(tileBg)
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        LinearProgressIndicator(
                                            progress = { progress.coerceIn(0f, 1f) },
                                            color = accent,
                                            trackColor = cardBg,
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                        )
                                        Text(status, color = subInk, fontSize = 11.5.sp)
                                    }
                                }
                            } else {
                                // --- Save & Share tab (Google Photos style: Save default on top) ---
                                Text(tr("Quick Save"), color = subInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)

                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(SmoothRoundedCornerShape(14.dp))
                                        .background(if (savedDone) Color(0xFF2ECC71) else accent)
                                        .clickable(enabled = !busy) {
                                            scope.launch {
                                                val ok = withContext(Dispatchers.IO) { savePngToDefaultFolder(context, currentFile) }
                                                savedDone = ok
                                                Toast.makeText(
                                                    context,
                                                    if (ok) tr("Saved to Pictures/ProCraft") else tr("Failed to save"),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        if (savedDone) tr("✓ Saved to Pictures/ProCraft") else tr("Save to ProCraft"),
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(SmoothRoundedCornerShape(12.dp))
                                            .background(tileBg)
                                            .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(12.dp))
                                            .clickable {
                                                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", currentFile)
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newUri(context.contentResolver, "PNG", uri))
                                                Toast.makeText(context, tr("Copied image"), Toast.LENGTH_SHORT).show()
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(tr("Copy"), color = ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(SmoothRoundedCornerShape(12.dp))
                                            .background(tileBg)
                                            .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(12.dp))
                                            .clickable {
                                                context.startActivity(
                                                    io.github.artcraftandroid.procraft.SaveToDeviceActivity.intent(
                                                        context,
                                                        listOf(currentFile),
                                                        "image/png",
                                                    ),
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(tr("Save As"), color = ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }

                                Text(tr("Share to"), color = subInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)

                                val allCells: List<ShareAppTarget?> = shareTargets + listOf(null)
                                for (row in allCells.chunked(3)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        for (item in row) {
                                            Column(
                                                Modifier
                                                    .weight(1f)
                                                    .clip(SmoothRoundedCornerShape(12.dp))
                                                    .background(tileBg)
                                                    .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(12.dp))
                                                    .clickable { shareWithTarget(item) }
                                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                if (item != null) {
                                                    Image(
                                                        item.icon,
                                                        contentDescription = item.label,
                                                        modifier = Modifier.size(36.dp).clip(SmoothRoundedCornerShape(10.dp)),
                                                    )
                                                    Text(item.label, color = ink, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                } else {
                                                    Box(
                                                        Modifier.size(36.dp).clip(CircleShape).background(cardBg),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(PcIcons.More, contentDescription = tr("More"), tint = ink, modifier = Modifier.size(18.dp))
                                                    }
                                                    Text(tr("More"), color = ink, fontSize = 10.5.sp, maxLines = 1)
                                                }
                                            }
                                        }
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }

                        // Sticky bottom action bar inside AI Enhance tab
                        if (sidebarTab == 0) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (hasEnhanced) {
                                    Box(
                                        Modifier
                                            .weight(0.75f)
                                            .height(42.dp)
                                            .clip(CircleShape)
                                            .background(tileBg)
                                            .border(0.85.dp, cardEdge, CircleShape)
                                            .clickable(enabled = !busy) {
                                                currentFile = origFile
                                                enhancedPreviewBmp = null
                                                enhancedTag = null
                                                outputDims = measureImageDimensions(origFile)
                                                savedDone = false
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(tr("Reset"), color = ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Box(
                                    Modifier
                                        .weight(1.25f)
                                        .height(42.dp)
                                        .clip(CircleShape)
                                        .background(if (busy) accent.copy(alpha = 0.45f) else accent)
                                        .clickable(enabled = !busy) {
                                            busy = true
                                            progress = 0.03f
                                            status = tr("Loading source image...")
                                            scope.launch {
                                                try {
                                                    val res = runCatching {
                                                        val fullSrc = withContext(Dispatchers.IO) {
                                                            BitmapFactory.decodeFile(origFile.absolutePath)
                                                        } ?: error("Cannot decode PNG")
                                                        val enhanced = try {
                                                            LocalAiEngine.enhanceImage(
                                                                context = context,
                                                                src = fullSrc,
                                                                style = style,
                                                                mode = mode,
                                                                keepFilmGrain = keepGrain,
                                                            ) { p, msg ->
                                                                mainHandler.post {
                                                                    progress = p
                                                                    status = msg
                                                                }
                                                            }
                                                        } finally {
                                                            fullSrc.recycle()
                                                        }
                                                        val outW = enhanced.width
                                                        val outH = enhanced.height
                                                        mainHandler.post {
                                                            progress = 0.93f
                                                            status = tr("Saving PNG (${outW}×${outH})...")
                                                        }
                                                        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                                                        val out = File(dir, "${origFile.nameWithoutExtension}_ai_${System.currentTimeMillis()}.png")
                                                        withContext(Dispatchers.IO) {
                                                            FileOutputStream(out).use { fos ->
                                                                enhanced.compress(Bitmap.CompressFormat.PNG, 100, fos)
                                                            }
                                                        }
                                                        // Build crisp GPU-safe preview directly from enhanced before recycling
                                                        val previewMax = 3072
                                                        val longest = maxOf(outW, outH)
                                                        val previewCopy = if (longest <= previewMax) {
                                                            enhanced.copy(Bitmap.Config.ARGB_8888, false)
                                                        } else {
                                                            val sc = previewMax.toFloat() / longest.toFloat()
                                                            Bitmap.createScaledBitmap(
                                                                enhanced,
                                                                (outW * sc).toInt().coerceAtLeast(1),
                                                                (outH * sc).toInt().coerceAtLeast(1),
                                                                true,
                                                            )
                                                        }
                                                        enhanced.recycle()
                                                        Triple(out, previewCopy, outW to outH)
                                                    }
                                                    res.onSuccess { (outFile, prevBmp, dims) ->
                                                        currentFile = outFile
                                                        enhancedPreviewBmp = prevBmp
                                                        outputDims = dims
                                                        enhancedTag = when (mode) {
                                                            EnhanceMode.UPSCALE_2X -> "AI 2x"
                                                            EnhanceMode.UPSCALE_4X -> "AI 4x"
                                                            EnhanceMode.SHARPEN_DETAIL -> "AI Detail"
                                                            EnhanceMode.SHARPEN_FACES -> "AI Faces"
                                                        }
                                                        compareEnabled = true
                                                        splitFraction = 0.5f
                                                        savedDone = false
                                                        progress = 1f
                                                        status = ""
                                                        sidebarTab = 1
                                                    }.onFailure { err ->
                                                        vm.showNotice(tr("AI Enhance failed: ${err.message ?: "error"}"), warning = true)
                                                    }
                                                } finally {
                                                    busy = false
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        if (busy) tr("Enhancing...") else tr("Start Enhance"),
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Right Interactive Preview Pane (Pinch-Zoom + Pan + Double-Tap + Synchronized Before/After Split)
                val previewCard: @Composable (Modifier) -> Unit = { mod ->
                    var vpSize by remember { mutableStateOf(IntSize.Zero) }
                    val afterBmp = enhancedPreviewBmp ?: origPreviewBmp
                    val beforeBmp = origPreviewBmp
                    val showSplit = hasEnhanced && compareEnabled && beforeBmp != null && enhancedPreviewBmp != null

                    fun clampPan(p: Offset, z: Float, vp: IntSize): Offset {
                        if (z <= 1.01f || vp.width <= 0 || vp.height <= 0) return Offset.Zero
                        val maxX = (vp.width * (z - 1f) * 0.52f).coerceAtLeast(0f)
                        val maxY = (vp.height * (z - 1f) * 0.52f).coerceAtLeast(0f)
                        return Offset(p.x.coerceIn(-maxX, maxX), p.y.coerceIn(-maxY, maxY))
                    }

                    Box(
                        mod
                            .clip(paneShape)
                            .background(cardBg)
                            .border(0.85.dp, cardEdge, paneShape)
                            .clipToBounds()
                            .onSizeChanged { vpSize = it }
                            .pointerInput(showSplit, vpSize) {
                                val handleSlop = with(density) { 30.dp.toPx() }
                                var lastTapMs = 0L
                                var lastTapPos = Offset.Zero
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val downPos = down.position
                                    val downMs = down.uptimeMillis
                                    val grabbingSplit = showSplit &&
                                        size.width > 0 &&
                                        abs(downPos.x - splitFraction * size.width) <= handleSlop
                                    var moved = false
                                    var pinching = false
                                    var lastSingle = downPos
                                    var prevSpan = 0f
                                    var prevCentroid = downPos

                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) {
                                            if (!moved && !pinching && !grabbingSplit) {
                                                val dt = downMs - lastTapMs
                                                val dd = hypot(downPos.x - lastTapPos.x, downPos.y - lastTapPos.y)
                                                if (dt in 1L..300L && dd < 80f) {
                                                    if (zoom > 1.25f) {
                                                        zoom = 1f
                                                        pan = Offset.Zero
                                                    } else {
                                                        val nz = 3f
                                                        val cx = size.width * 0.5f
                                                        val cy = size.height * 0.5f
                                                        val np = Offset((cx - downPos.x) * (nz - 1f), (cy - downPos.y) * (nz - 1f))
                                                        zoom = nz
                                                        pan = clampPan(np, nz, IntSize(size.width, size.height))
                                                    }
                                                    lastTapMs = 0L
                                                } else {
                                                    lastTapMs = downMs
                                                    lastTapPos = downPos
                                                }
                                            }
                                            break
                                        }

                                        if (pressed.size >= 2) {
                                            val p0 = pressed[0].position
                                            val p1 = pressed[1].position
                                            val centroid = Offset((p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)
                                            val span = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(1f)
                                            if (!pinching) {
                                                pinching = true
                                                moved = true
                                                prevSpan = span
                                                prevCentroid = centroid
                                            } else {
                                                val ratio = (span / prevSpan.coerceAtLeast(1f)).coerceIn(0.5f, 2f)
                                                val oldZ = zoom
                                                val newZ = (oldZ * ratio).coerceIn(1f, 8f)
                                                val zScale = newZ / oldZ
                                                val cx = size.width * 0.5f
                                                val cy = size.height * 0.5f
                                                val focus = Offset(centroid.x - cx, centroid.y - cy)
                                                val dPan = centroid - prevCentroid
                                                val newPan = Offset(
                                                    pan.x * zScale + focus.x * (1f - zScale) + dPan.x,
                                                    pan.y * zScale + focus.y * (1f - zScale) + dPan.y,
                                                )
                                                zoom = newZ
                                                pan = clampPan(newPan, newZ, IntSize(size.width, size.height))
                                                prevSpan = span
                                                prevCentroid = centroid
                                            }
                                            pressed.forEach { it.consume() }
                                        } else if (!pinching) {
                                            val cur = pressed[0].position
                                            val delta = cur - lastSingle
                                            if (!moved && hypot(cur.x - downPos.x, cur.y - downPos.y) > 8f) {
                                                moved = true
                                            }
                                            if (grabbingSplit && size.width > 0) {
                                                splitFraction = (cur.x / size.width.toFloat()).coerceIn(0.03f, 0.97f)
                                                pressed[0].consume()
                                            } else if (moved && zoom > 1.01f) {
                                                pan = clampPan(pan + delta, zoom, IntSize(size.width, size.height))
                                                pressed[0].consume()
                                            }
                                            lastSingle = cur
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (afterBmp != null) {
                            val ratio = (afterBmp.width.toFloat() / afterBmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.8f)

                            @Composable
                            fun ZoomedImageBox(bmp: Bitmap, modifier: Modifier) {
                                Box(
                                    modifier.fillMaxSize().padding(18.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                scaleX = zoom
                                                scaleY = zoom
                                                translationX = pan.x
                                                translationY = pan.y
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            Modifier
                                                .aspectRatio(ratio)
                                                .clip(SmoothRoundedCornerShape(12.dp))
                                                .drawBehind {
                                                    val cell = 10.dp.toPx()
                                                    var y = 0f; var r = 0
                                                    while (y < size.height) {
                                                        var x = 0f; var c = 0
                                                        while (x < size.width) {
                                                            drawRect(
                                                                if ((r + c) % 2 == 0) Color(0xFFD6DAE2) else Color(0xFFFFFFFF),
                                                                Offset(x, y),
                                                                Size(cell, cell),
                                                            )
                                                            x += cell; c++
                                                        }
                                                        y += cell; r++
                                                    }
                                                },
                                        ) {
                                            Image(
                                                bmp.asImageBitmap(),
                                                contentDescription = null,
                                                contentScale = ContentScale.FillBounds,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                }
                            }

                            if (showSplit && beforeBmp != null) {
                                // Left half: Before (Original) | Right half: After (Enhanced) — 1:1 synced at any zoom!
                                ZoomedImageBox(
                                    bmp = beforeBmp,
                                    modifier = Modifier.drawWithContent {
                                        val sx = size.width * splitFraction
                                        clipRect(left = 0f, top = 0f, right = sx, bottom = size.height) {
                                            this@drawWithContent.drawContent()
                                        }
                                    },
                                )
                                ZoomedImageBox(
                                    bmp = afterBmp,
                                    modifier = Modifier.drawWithContent {
                                        val sx = size.width * splitFraction
                                        clipRect(left = sx, top = 0f, right = size.width, bottom = size.height) {
                                            this@drawWithContent.drawContent()
                                        }
                                    },
                                )
                                // Crisp vertical divider + draggable ◀ ▶ handle
                                Canvas(Modifier.fillMaxSize()) {
                                    val sx = size.width * splitFraction
                                    val cy = size.height * 0.5f
                                    val r = 17.dp.toPx()
                                    drawLine(Color(0x55000000), Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 3.dp.toPx())
                                    drawLine(Color.White.copy(alpha = 0.92f), Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 1.5.dp.toPx())
                                    drawCircle(Color(0xD91A1C24), radius = r, center = Offset(sx, cy))
                                    drawCircle(Color.White.copy(alpha = 0.85f), radius = r, center = Offset(sx, cy), style = Stroke(1.5.dp.toPx()))
                                    val triW = 4.dp.toPx()
                                    val triH = 4.5.dp.toPx()
                                    val gap = 3.5.dp.toPx()
                                    val leftTri = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(sx - gap - triW, cy)
                                        lineTo(sx - gap, cy - triH)
                                        lineTo(sx - gap, cy + triH)
                                        close()
                                    }
                                    val rightTri = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(sx + gap + triW, cy)
                                        lineTo(sx + gap, cy - triH)
                                        lineTo(sx + gap, cy + triH)
                                        close()
                                    }
                                    drawPath(leftTri, Color.White)
                                    drawPath(rightTri, Color.White)
                                }
                                // Before / After corner pills
                                Box(
                                    Modifier
                                        .align(Alignment.TopStart)
                                        .padding(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xB814161D))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(tr("Before"), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.90f))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(tr("After · ${enhancedTag ?: "AI"}"), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                ZoomedImageBox(bmp = afterBmp, modifier = Modifier)
                            }

                            // Floating zoom + Before/After toolbar pill at bottom of preview
                            Row(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 12.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC14161D))
                                    .border(0.85.dp, Color(0x36FFFFFF), CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(0x26FFFFFF))
                                        .clickable {
                                            val nz = (zoom / 1.5f).coerceIn(1f, 8f)
                                            zoom = nz
                                            pan = clampPan(pan, nz, vpSize)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("−", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "${(zoom * 100f).toInt()}%",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            zoom = 1f
                                            pan = Offset.Zero
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(0x26FFFFFF))
                                        .clickable {
                                            val nz = (zoom * 1.5f).coerceIn(1f, 8f)
                                            zoom = nz
                                            pan = clampPan(pan, nz, vpSize)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("+", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                if (hasEnhanced) {
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(if (compareEnabled) accent else Color(0x26FFFFFF))
                                            .clickable { compareEnabled = !compareEnabled }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            tr("Before / After"),
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(tr("Preparing PNG preview..."), color = subInk, fontSize = 14.sp)
                        }
                    }
                }

                if (wide) {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        sidebarCard(Modifier.width(292.dp).fillMaxHeight())
                        previewCard(Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        previewCard(Modifier.fillMaxWidth().weight(0.50f))
                        sidebarCard(Modifier.fillMaxWidth().weight(0.50f))
                    }
                }
            }
        }
    }
}
