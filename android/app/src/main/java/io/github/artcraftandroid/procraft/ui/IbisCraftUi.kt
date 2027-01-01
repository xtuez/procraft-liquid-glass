package io.github.artcraftandroid.procraft.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Point
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.InterfaceSwitch
import io.github.artcraftandroid.procraft.SettingsActivity
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.core.RustIbisPortalAnim
import io.github.artcraftandroid.procraft.core.RustIbisPortalFrame
import io.github.artcraftandroid.procraft.core.RustIbisStageAnim
import io.github.artcraftandroid.procraft.core.RustIbisStageFrame
import io.github.artcraftandroid.procraft.core.RustScalarSpring
import io.github.artcraftandroid.procraft.core.rustFlightBgScale
import io.github.artcraftandroid.procraft.gallery.Artwork
import io.github.artcraftandroid.procraft.gallery.CanvasPreset
import io.github.artcraftandroid.procraft.gallery.GalleryDrag
import io.github.artcraftandroid.procraft.gallery.GalleryEntry
import io.github.artcraftandroid.procraft.gallery.Stack
import io.github.artcraftandroid.procraft.gallery.startArtworkDrag
import io.github.artcraftandroid.procraft.gallery.startMultiDrag
import io.github.artcraftandroid.procraft.gallery.startStackDrag
import io.github.artcraftandroid.procraft.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class IbisCraftRoute {
    HOME,
    MY_GALLERY,
    PHOTOS,
    APP_STORAGE,
}

private data class IbisQuickPreset(
    val title: String,
    val width: Int,
    val height: Int,
    val subtitle: String,
)

private val IBIS_QUICK_PRESETS = listOf(
    IbisQuickPreset("HD (Quality)", 3200, 2136, "3200 × 2136"),
    IbisQuickPreset("1 : 1 (2K)", 2048, 2048, "2048 × 2048"),
    IbisQuickPreset("3 : 4 (2K)", 1536, 2048, "1536 × 2048"),
    IbisQuickPreset("9 : 16 (2K)", 1080, 1920, "1080 × 1920"),
    IbisQuickPreset("16 : 9 (2K)", 1920, 1080, "1920 × 1080"),
    IbisQuickPreset("A4 (300 DPI)", 2480, 3508, "2480 × 3508"),
    IbisQuickPreset("Vertical Comic", 800, 4096, "800 × 4096"),
)

// Pure neutral monochromatic Liquid Glass AGSL (zero blue/slate tint — exact R=G=B grayscale tint)
private const val IBIS_NEUTRAL_GLASS_AGSL = """
uniform shader content;
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 glassNormal(float2 p, float2 b, float r) {
    float eps = 1.25;
    float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
    float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    float len = length(g);
    return len > 1e-4 ? (g / len) : float2(0.0);
}

half4 main(float2 fragCoord) {
    float2 halfSize = max(uSize * 0.5, float2(1.0));
    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);
    float radius = clamp(uRadius, 0.0, minHalf);
    float2 p = fragCoord - halfSize;
    float d = sdRoundedBox(p, halfSize, radius);

    float cov = 1.0 - smoothstep(-0.75, 0.75, d);
    if (cov <= 0.001) {
        return half4(0.0);
    }

    float2 n2d = glassNormal(p, halfSize, radius);
    float bezel = max(min(15.0 * uDensity, minHalf * 0.72), 4.0 * uDensity);
    float t = clamp(-d / bezel, 0.0, 1.0);
    float uEdge = 1.0 - t;
    float uCurve = uEdge * sqrt(max(uEdge, 0.0));
    float bend = (uCurve * 1.12) / sqrt(max(1.0 - uEdge * uEdge * 0.92, 0.08));
    float refractAmp = min(20.0 * uDensity, minHalf * 0.88);
    float refractPx = refractAmp * clamp(bend, 0.0, 3.2);
    float2 sampleCoord = clamp(fragCoord - n2d * refractPx, float2(0.5), max(uSize - float2(0.5), float2(0.5)));

    half4 src = content.eval(sampleCoord);
    float3 rgb = float3(src.rgb);

    // Pure neutral monochrome tint (strictly R == G == B: zero bluish/slate cast)
    float3 tintRgb = mix(float3(0.075, 0.075, 0.075), float3(0.96, 0.96, 0.96), uIsLight);
    float tintAmt = mix(0.42, 0.50, uIsLight);
    rgb = mix(rgb, tintRgb, tintAmt);

    float postLuma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    if (uIsLight < 0.5) {
        float glare = smoothstep(0.60, 0.95, postLuma);
        rgb = mix(rgb, float3(0.08, 0.08, 0.08), glare * 0.28);
    } else {
        float deep = 1.0 - smoothstep(0.08, 0.34, postLuma);
        rgb = mix(rgb, float3(0.96, 0.96, 0.96), deep * 0.24);
    }

    float rimW = max(2.2 * uDensity, 2.0);
    float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.85 * uDensity, 0.8), -d);
    float wideSheen = (uEdge > 0.0 ? uEdge * uEdge * uEdge : 0.0) * smoothstep(0.0, max(1.1 * uDensity, 0.9), -d);

    float2 keyDir = normalize(float2(-0.55, -0.83));
    float2 bounceDir = normalize(float2(0.55, 0.83));
    float dKey = max(dot(n2d, keyDir), 0.0);
    float dBounce = max(dot(n2d, bounceDir), 0.0);
    float dirSpec = dKey * dKey * mix(0.42, 0.44, uIsLight)
        + dBounce * dBounce * sqrt(max(dBounce, 0.0)) * 0.20;
    float fresnel = mix(0.14, 0.22, uIsLight);
    float highlight = (dirSpec + fresnel) * crispRim + (dirSpec * 0.22 + mix(0.028, 0.055, uIsLight)) * wideSheen;

    rgb = clamp(rgb + float3(highlight), float3(0.0), float3(1.0));
    return half4(half3(rgb * cov), half(cov));
}
"""

// Circular expanding Liquid Glass portal mask with reverse-fisheye (concave meniscus) refraction
private const val IBIS_PORTAL_FISHEYE_AGSL = """
uniform shader content;
uniform float2 uCenter;
uniform float uRadius;
uniform float uRefract;
uniform float uRimAlpha;
uniform float uDensity;

half4 main(float2 fragCoord) {
    float2 delta = fragCoord - uCenter;
    float dist = length(delta);
    float r = max(uRadius, 1.0);
    float d = dist - r;
    float cov = 1.0 - smoothstep(-1.0, 1.0, d);
    if (cov <= 0.001) {
        return half4(0.0);
    }

    float rn = clamp(dist / r, 0.0, 1.0);
    float2 dir = dist > 1e-4 ? (delta / dist) : float2(0.0, -1.0);

    // Subtle concave Liquid Glass meniscus (tighter outer radius & gentler intensity)
    float edge = smoothstep(0.62, 1.0, rn);
    float bend = (edge * edge) / sqrt(max(1.0 - edge * edge * 0.55, 0.45));
    float shift = clamp(bend * 0.115 * uRefract, 0.0, 0.16);
    float mappedR = max(rn - shift, 0.0);
    float2 sampleCoord = uCenter + dir * (mappedR * r);

    half4 src = content.eval(sampleCoord);
    float3 rgb = float3(src.rgb);

    // Crisp monochrome Liquid Glass meniscus catchlight along the expanding circle boundary
    float rimW = max(5.0 * uDensity, 4.0);
    float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float crispRim = (rimT * rimT) * smoothstep(0.0, max(1.0 * uDensity, 1.0), -d);
    float meniscus = smoothstep(0.76, 1.0, rn) * (1.0 - smoothstep(0.985, 1.0, rn));

    float2 keyDir = normalize(float2(-0.55, -0.83));
    float2 bounceDir = normalize(float2(0.55, 0.83));
    float dk = max(dot(dir, keyDir), 0.0);
    float db = max(dot(dir, bounceDir), 0.0);
    float spec = dk * dk * 0.64 + db * db * 0.30 + 0.22;
    float glow = (spec * crispRim + (spec * 0.22 + 0.045) * meniscus) * uRimAlpha;

    rgb = clamp(rgb + float3(glow), float3(0.0), float3(1.0));
    return half4(half3(rgb * cov), half(cov));
}
"""

private data class IbisPortalOrigin(val center: Offset, val radiusPx: Float)

/**
 * Full IbisCraft UI Shell (pure-Rust animations + monochromatic ProCraft Liquid Glass):
 * - Home: pure black/white ProCraft look, circular Liquid Glass orbs (My Gallery / Photos)
 *   that expand via a Rust-driven circular reverse-fisheye liquid mask, and Largest Projects dock.
 * - My Gallery: floating Liquid Glass top bar, Grid that stays mounted behind a zero-lag
 *   Rust 3D zoom-morph Stage Preview, plus Rust-morphed Liquid Glass popovers (+, ⋮, (i), Share, Settings).
 */
@Composable
internal fun IbisCraftShell(vm: CanvasViewModel) {
    ProvideLiquidMorphHost {
        IbisCraftShellBody(vm)
    }
}

@Composable
private fun IbisCraftShellBody(vm: CanvasViewModel) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val tagStore = remember(context) { GalleryTagStore(context) }

    // Pure-Rust portal controller (Home <-> My Gallery / Photos / Storage)
    val portalAnim = remember { RustIbisPortalAnim() }
    var portalTarget by remember { mutableStateOf<IbisCraftRoute?>(null) }
    var portalOpen by remember { mutableStateOf(false) }
    var portalFrame by remember { mutableStateOf(portalAnim.currentFrame()) }
    var portalOrigin by remember { mutableStateOf<IbisPortalOrigin?>(null) }

    // Pure-Rust stage zoom-morph controller (My Gallery Grid cell <-> Stage Preview)
    val stageAnim = remember { RustIbisStageAnim() }
    var stageArtwork by remember { mutableStateOf<Artwork?>(null) }
    var stageOpen by remember { mutableStateOf(false) }
    var stageFrame by remember { mutableStateOf(stageAnim.currentFrame()) }
    var stageStartRect by remember { mutableStateOf<Rect?>(null) }
    var stageInitialThumb by remember { mutableStateOf<ImageBitmap?>(null) }

    // Pure-Rust scalar spring for expanding the Largest Projects dock into full-screen Storage
    val storageSpring = remember { RustScalarSpring(0f, 0.44f, 0.88f) }
    var storageOpen by remember { mutableStateOf(false) }
    var storageProgress by remember { mutableFloatStateOf(0f) }
    var storageFromDock by remember { mutableStateOf(true) }
    var homeDockBounds by remember { mutableStateOf<Rect?>(null) }

    // Pure-Rust scalar spring for blurring backdrop behind About (?)
    val aboutBlurSpring = remember { RustScalarSpring(0f, 0.28f, 0.94f) }
    var aboutBlurProgress by remember { mutableFloatStateOf(0f) }

    // Popups & dialogs (all driven by pure-Rust RustGlassAnim via rememberLiquidMorph)
    var newCanvasOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var shareSheetFor by remember { mutableStateOf<List<Artwork>?>(null) }
    var shareSheetOpen by remember { mutableStateOf(false) }
    var folderInfoOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }
    var previewList by remember { mutableStateOf<List<Artwork>?>(null) }
    var previewStart by remember { mutableIntStateOf(0) }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var renamingArtwork by remember { mutableStateOf<Artwork?>(null) }
    var renameArtworkText by remember { mutableStateOf("") }
    var renamingStack by remember { mutableStateOf<Stack?>(null) }
    var renameStackText by remember { mutableStateOf("") }
    var deletingArtwork by remember { mutableStateOf<Artwork?>(null) }
    var deletingStack by remember { mutableStateOf<Stack?>(null) }
    var deletingSelected by remember { mutableStateOf<io.github.artcraftandroid.procraft.gallery.Pick?>(null) }
    var storageRefreshTick by remember { mutableIntStateOf(0) }
    var photosSearch by remember { mutableStateOf("") }

    val galleryGrid = rememberLazyGridState()
    var activeGrid by remember { mutableStateOf(galleryGrid) }

    // Shell-level live GraphicsLayer so all floating popovers & modals refract real Liquid Glass
    val shellBackdropLayer = rememberGraphicsLayer()
    val shellCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var shellOrigin by remember { mutableStateOf(Offset.Zero) }
    var animBackdropTick by remember { mutableIntStateOf(0) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { vm.newFromPicture(it) }
    }
    val importFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importFile(it) }
    }

    val appVersion = remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "Ver. ${info.versionName ?: "1.0"}"
        }.getOrDefault("Ver. 1.0")
    }

    val storageItems by produceState<List<ProjectStorageItem>>(
        initialValue = emptyList(),
        vm.galleryVersion,
        vm.diskCacheUsedBytes,
        storageRefreshTick,
    ) {
        value = withContext(Dispatchers.IO) {
            scanProjectStorage(vm.store.list(), vm.diskCacheDir)
        }
    }
    val sizeByFolder = remember(storageItems) { storageItems.associate { it.artwork.dir.name to it.totalBytes } }

    // Sync active focused artwork if renamed/deleted
    val activeStageArtwork = remember(stageArtwork, vm.galleryEntries, vm.artworks) {
        val cur = stageArtwork ?: return@remember null
        vm.galleryEntries.filterIsInstance<Artwork>().firstOrNull { it.dir.path == cur.dir.path }
            ?: vm.artworks.firstOrNull { it.dir.path == cur.dir.path }
    }
    LaunchedEffect(stageArtwork, activeStageArtwork) {
        if (stageArtwork != null && activeStageArtwork == null) {
            stageOpen = false
            stageAnim.snap(false)
            stageFrame = stageAnim.currentFrame()
            stageArtwork = null
        }
    }
    LaunchedEffect(newCanvasOpen) {
        vm.newCanvasListShown(newCanvasOpen)
    }

    // Drive pure-Rust Portal spring at display refresh rate (sleeps at 0% CPU when settled)
    LaunchedEffect(portalOpen, portalTarget) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (pace <= 0.01f) {
            portalFrame = portalAnim.snap(portalOpen)
            if (!portalOpen) portalTarget = null
            animBackdropTick++
            return@LaunchedEffect
        }
        portalFrame = portalAnim.setOpen(portalOpen)
        animBackdropTick++
        if (!portalFrame.moving) {
            if (!portalOpen && !portalFrame.visible) portalTarget = null
            return@LaunchedEffect
        }
        val paceDiv = pace.coerceIn(0.25f, 4f)
        var lastNs = withFrameNanos { it }
        while (true) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f / paceDiv).coerceIn(0.001f, 0.033f)
            lastNs = nowNs
            val next = portalAnim.step(dt)
            portalFrame = next
            animBackdropTick++
            if (!next.moving) break
        }
        if (!portalOpen && !portalFrame.visible) {
            portalTarget = null
        }
    }

    // Drive pure-Rust Stage Preview zoom-morph spring at display refresh rate
    LaunchedEffect(stageOpen, stageArtwork?.dir?.path) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (pace <= 0.01f) {
            stageFrame = stageAnim.snap(stageOpen)
            if (!stageOpen) stageArtwork = null
            animBackdropTick++
            return@LaunchedEffect
        }
        stageFrame = stageAnim.setOpen(stageOpen)
        animBackdropTick++
        if (!stageFrame.moving) {
            if (!stageOpen && !stageFrame.visible) stageArtwork = null
            return@LaunchedEffect
        }
        val paceDiv = pace.coerceIn(0.25f, 4f)
        var lastNs = withFrameNanos { it }
        while (true) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f / paceDiv).coerceIn(0.001f, 0.033f)
            lastNs = nowNs
            val next = stageAnim.step(dt)
            stageFrame = next
            animBackdropTick++
            if (!next.moving) break
        }
        if (!stageOpen && !stageFrame.visible) {
            stageArtwork = null
        }
    }

    // Drive pure-Rust About (?) backdrop blur spring
    LaunchedEffect(aboutOpen) {
        val goal = if (aboutOpen) 1f else 0f
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (pace <= 0.01f) {
            aboutBlurProgress = aboutBlurSpring.snap(goal)
            return@LaunchedEffect
        }
        var st = aboutBlurSpring.setTarget(goal)
        aboutBlurProgress = st.value
        if (!st.moving) return@LaunchedEffect
        val paceDiv = pace.coerceIn(0.25f, 4f)
        var lastNs = withFrameNanos { it }
        while (true) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f / paceDiv).coerceIn(0.001f, 0.033f)
            lastNs = nowNs
            st = aboutBlurSpring.step(dt)
            aboutBlurProgress = st.value
            if (!st.moving) break
        }
    }

    // Drive pure-Rust Storage panel expand/collapse spring
    LaunchedEffect(storageOpen) {
        val goal = if (storageOpen) 1f else 0f
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (pace <= 0.01f) {
            storageProgress = storageSpring.snap(goal)
            animBackdropTick++
            return@LaunchedEffect
        }
        var st = storageSpring.setTarget(goal)
        storageProgress = st.value
        animBackdropTick++
        if (!st.moving) return@LaunchedEffect
        val paceDiv = pace.coerceIn(0.25f, 4f)
        var lastNs = withFrameNanos { it }
        while (true) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f / paceDiv).coerceIn(0.001f, 0.033f)
            lastNs = nowNs
            st = storageSpring.step(dt)
            storageProgress = st.value
            animBackdropTick++
            if (!st.moving) break
        }
    }

    fun endSelect() {
        selecting = false
        selected.clear()
    }

    fun pickedNow() = vm.store.pick(vm.galleryEntries, selected, vm.openStack != null)

    val effectiveRoute = if (portalOpen && portalTarget != null) portalTarget!! else IbisCraftRoute.HOME

    BackHandler(
        enabled = vm.screen == Screen.GALLERY && (
            settingsOpen || aboutOpen || newCanvasOpen || moreMenuOpen || shareSheetOpen ||
                folderInfoOpen || storageOpen || selecting || stageOpen || vm.openStack != null || portalOpen
            ),
    ) {
        when {
            aboutOpen -> aboutOpen = false
            settingsOpen -> settingsOpen = false
            shareSheetOpen -> shareSheetOpen = false
            newCanvasOpen -> newCanvasOpen = false
            moreMenuOpen -> moreMenuOpen = false
            folderInfoOpen -> folderInfoOpen = false
            storageOpen -> storageOpen = false
            selecting -> endSelect()
            stageOpen -> stageOpen = false
            vm.openStack != null -> vm.popStack()
            portalOpen -> portalOpen = false
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Pc.GalleryBackground),
    ) {
        val fullW = maxWidth
        val fullH = maxHeight
        val fullWPx = constraints.maxWidth.coerceAtLeast(1).toFloat()
        val fullHPx = constraints.maxHeight.coerceAtLeast(1).toFloat()
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

        fun openStoragePanel(fromDock: Boolean) {
            vm.syncDiskCacheAsync()
            storageRefreshTick++
            storageFromDock = fromDock
            storageProgress = storageSpring.setTarget(1f).value
            storageOpen = true
        }

        fun openPortal(target: IbisCraftRoute, origin: IbisPortalOrigin?) {
            val orig = origin ?: IbisPortalOrigin(Offset(fullWPx * 0.5f, fullHPx * 0.5f), with(density) { 48.dp.toPx() })
            val shellPos = shellCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: shellOrigin
            val cx = (orig.center.x - shellPos.x).coerceIn(0f, fullWPx)
            val cy = (orig.center.y - shellPos.y).coerceIn(0f, fullHPx)
            val maxR = maxOf(
                hypot(cx, cy),
                hypot(fullWPx - cx, cy),
                hypot(cx, fullHPx - cy),
                hypot(fullWPx - cx, fullHPx - cy),
            )
            portalOrigin = orig
            portalAnim.configure(cx, cy, orig.radiusPx, maxR)
            portalFrame = portalAnim.setOpen(true)
            portalTarget = target
            portalOpen = true
        }

        fun openStageFor(art: Artwork, fromRect: Rect?, thumbBmp: ImageBitmap?) {
            val shellPos = shellCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: shellOrigin
            val rawFrom = fromRect ?: vm.thumbBoxAt[art.dir.name] ?: Rect(
                fullWPx * 0.35f,
                fullHPx * 0.35f,
                fullWPx * 0.65f,
                fullHPx * 0.65f,
            )
            val localFrom = rawFrom.translate(-shellPos)
            val toRect = computeIbisStageTargetRect(
                fullW = fullWPx,
                fullH = fullHPx,
                topInsetPx = with(density) { (statusTop + 68.dp).toPx() },
                bottomInsetPx = with(density) { 108.dp.toPx() },
                ratio = art.ratio,
            )
            stageStartRect = localFrom
            stageInitialThumb = thumbBmp
                ?: peekShownThumbnail(art.thumbnail.path)
                ?: vm.cachedGalleryThumbnail(art)
                ?: PreviewCache.peekMem(art)
            stageAnim.configure(
                fromL = localFrom.left,
                fromT = localFrom.top,
                fromR = localFrom.right,
                fromB = localFrom.bottom,
                fromCornerPx = with(density) { 14.dp.toPx() },
                toL = toRect.left,
                toT = toRect.top,
                toR = toRect.right,
                toB = toRect.bottom,
                toCornerPx = with(density) { 18.dp.toPx() },
                winW = fullWPx,
                winH = fullHPx,
            )
            stageFrame = stageAnim.setOpen(true)
            stageArtwork = art
            stageOpen = true
        }

        SideEffect {
            GalleryCoordSpace.contentScale = 1f
            vm.windowPx = IntSize(constraints.maxWidth.coerceAtLeast(1), constraints.maxHeight.coerceAtLeast(1))
            vm.activeGalleryGrid = activeGrid
            vm.gallerySnapUiKey = "ibis2|${effectiveRoute.name}|${activeStageArtwork?.dir?.name.orEmpty()}|${vm.openStack?.dir?.path.orEmpty()}|${vm.galleryVersion}|${Pc.light}|${Pc.disableLiquidGlass}|$storageOpen"
        }

        val liveShellOrigin: () -> Offset = {
            shellCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: shellOrigin
        }
        val shellBackdropTick: () -> Int = {
            animBackdropTick +
                (activeGrid.firstVisibleItemIndex * 100_000) +
                activeGrid.firstVisibleItemScrollOffset +
                vm.galleryVersion * 17
        }
        val hostZoomScale: () -> Float = {
            rustFlightBgScale(vm.zoomBgProgress.coerceIn(0f, 1f)).coerceIn(0.5f, 1.5f)
        }

        // Everything inside this Box is recorded into shellBackdropLayer so popups/modals have real Liquid Glass blur+refraction
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val bPx = aboutBlurProgress.coerceIn(0f, 1f) * 22f * this.density
                    renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && bPx > 0.6f) {
                        RenderEffect.createBlurEffect(bPx, bPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
                    } else {
                        null
                    }
                }
                .onGloballyPositioned {
                    shellCoordsRef[0] = it
                    shellOrigin = it.positionInWindow()
                }
                .drawWithContent {
                    if (!Pc.disableLiquidGlass && (newCanvasOpen || moreMenuOpen || shareSheetOpen || folderInfoOpen || settingsOpen || vm.gestureControlsOpen || deletingArtwork != null || deletingStack != null || deletingSelected != null || renamingArtwork != null || renamingStack != null)) {
                        shellBackdropLayer.record {
                            drawRect(Pc.GalleryBackground)
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(shellBackdropLayer)
                    } else {
                        drawContent()
                    }
                },
        ) {
            // 1. Home Screen (mounted while Home is visible or portal/storage is still expanding/collapsing)
            val storageCoveringAll = storageOpen && storageProgress >= 0.996f
            if (!portalFrame.settled && !storageCoveringAll) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val portalScale = if (portalFrame.visible) portalFrame.bgScale else 1f
                            val stScale = if (storageFromDock && storageProgress > 0.002f) (1f - 0.045f * storageProgress.coerceIn(0f, 1f)) else 1f
                            val s = minOf(portalScale, stScale)
                            scaleX = s
                            scaleY = s
                            transformOrigin = TransformOrigin.Center
                        },
                ) {
                    IbisCraftHomeScreen(
                        vm = vm,
                        appVersion = appVersion,
                        statusTop = statusTop,
                        largestItems = storageItems,
                        dockVisible = !(storageFromDock && (storageOpen || storageProgress > 0.002f)),
                        hostZoomScale = hostZoomScale,
                        onDockBounds = { rect -> homeDockBounds = rect },
                        onOpenMyGallery = { origin ->
                            stageOpen = false
                            stageArtwork = null
                            endSelect()
                            vm.showStack(null)
                            openPortal(IbisCraftRoute.MY_GALLERY, origin)
                        },
                        onOpenPhotos = { origin ->
                            photosSearch = ""
                            openPortal(IbisCraftRoute.PHOTOS, origin)
                        },
                        onOpenAppStorage = { openStoragePanel(fromDock = true) },
                        onOpenSettings = { settingsOpen = true },
                        onOpenAbout = { aboutOpen = true },
                        onOpenProject = { art -> vm.openArtwork(art) },
                    )
                    if (portalFrame.visible && portalFrame.bgDim > 0.002f) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = portalFrame.bgDim)))
                    }
                }
            }

            // 2. Destination Screen inside Circular Reverse-Fisheye Liquid Glass Portal
            val targetRoute = portalTarget
            if (targetRoute != null && (portalFrame.visible || portalOpen)) {
                val portalShader = remember {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(IBIS_PORTAL_FISHEYE_AGSL) else null
                }
                val maskActive = !portalFrame.settled && portalFrame.progress < 0.995f
                val zoomActive = !portalFrame.settled
                val portalMaskMod = if (maskActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && portalShader != null) {
                    Modifier.graphicsLayer {
                        portalShader.setFloatUniform("uCenter", portalFrame.centerX, portalFrame.centerY)
                        portalShader.setFloatUniform("uRadius", portalFrame.radiusPx)
                        portalShader.setFloatUniform("uRefract", portalFrame.refractStrength)
                        portalShader.setFloatUniform("uRimAlpha", portalFrame.rimAlpha)
                        portalShader.setFloatUniform("uDensity", this.density)
                        val portalFx = RenderEffect.createRuntimeShaderEffect(portalShader, "content")
                        val blurNorm = (1f - ((portalFrame.zoomProgress - 0.02f) / 0.72f).coerceIn(0f, 1f))
                        val blurPx = blurNorm * blurNorm * 12f * this.density
                        renderEffect = if (blurPx > 0.6f) {
                            val blurFx = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                            RenderEffect.createChainEffect(portalFx, blurFx).asComposeRenderEffect()
                        } else {
                            portalFx.asComposeRenderEffect()
                        }
                    }
                } else if (maskActive) {
                    // Fallback circular reveal for API < 33
                    Modifier.drawWithContent {
                        val c = Offset(portalFrame.centerX, portalFrame.centerY)
                        val r = portalFrame.radiusPx.coerceAtLeast(1f)
                        val p = Path().apply { addOval(Rect(c, r)) }
                        clipPath(p) { this@drawWithContent.drawContent() }
                        if (portalFrame.rimAlpha > 0.01f) {
                            drawCircle(
                                Color.White.copy(alpha = portalFrame.rimAlpha * 0.55f),
                                radius = r,
                                center = c,
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }
                } else {
                    Modifier
                }
                val portalZoomMod = if (zoomActive) {
                    Modifier.graphicsLayer {
                        val cs = portalFrame.contentScale
                        scaleX = cs
                        scaleY = cs
                        transformOrigin = TransformOrigin(
                            (portalFrame.centerX / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                            (portalFrame.centerY / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f),
                        )
                        if (!maskActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val blurNorm = (1f - ((portalFrame.zoomProgress - 0.02f) / 0.72f).coerceIn(0f, 1f))
                            val blurPx = blurNorm * blurNorm * 10f * this.density
                            renderEffect = if (blurPx > 0.6f) {
                                RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
                            } else {
                                null
                            }
                        } else {
                            renderEffect = null
                        }
                    }
                } else {
                    Modifier
                }

                Box(
                    Modifier
                        .fillMaxSize()
                        .then(portalMaskMod)
                        .background(Pc.GalleryBackground),
                ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(portalZoomMod),
                ) {
                    when (targetRoute) {
                        IbisCraftRoute.MY_GALLERY -> IbisCraftMyGalleryScreen(
                            vm = vm,
                            statusTop = statusTop,
                            screenWidth = fullW,
                            screenHeight = fullH,
                            portalFrame = portalFrame,
                            gridState = galleryGrid,
                            sizeByFolder = sizeByFolder,
                            stageArtwork = activeStageArtwork,
                            stageFrame = stageFrame,
                            stageOpen = stageOpen,
                            stageInitialThumb = stageInitialThumb,
                            selecting = selecting,
                            selected = selected,
                            folderInfoOpen = folderInfoOpen,
                            hostZoomScale = hostZoomScale,
                            onGridReady = { activeGrid = it },
                            onBack = {
                                newCanvasOpen = false
                                moreMenuOpen = false
                                folderInfoOpen = false
                                when {
                                    selecting -> endSelect()
                                    stageOpen -> stageOpen = false
                                    vm.openStack != null -> vm.popStack()
                                    else -> portalOpen = false
                                }
                            },
                            onOpenNewCanvas = {
                                moreMenuOpen = false
                                folderInfoOpen = false
                                newCanvasOpen = !newCanvasOpen
                            },
                            onToggleFolderInfo = {
                                newCanvasOpen = false
                                moreMenuOpen = false
                                folderInfoOpen = !folderInfoOpen
                            },
                            onPlayPreview = {
                                val list = vm.galleryEntries.filterIsInstance<Artwork>()
                                if (list.isNotEmpty()) {
                                    val idx = activeStageArtwork?.let { f -> list.indexOfFirst { it.dir.path == f.dir.path } }?.takeIf { it >= 0 } ?: 0
                                    previewStart = idx
                                    previewList = list
                                }
                            },
                            onShare = {
                                val targets = when {
                                    selecting && selected.isNotEmpty() -> pickedNow().artworks
                                    activeStageArtwork != null && stageOpen -> listOf(activeStageArtwork)
                                    else -> vm.galleryEntries.filterIsInstance<Artwork>().take(1)
                                }
                                if (targets.isNotEmpty()) {
                                    shareSheetFor = targets
                                    shareSheetOpen = true
                                }
                            },
                            onToggleMore = {
                                newCanvasOpen = false
                                folderInfoOpen = false
                                moreMenuOpen = !moreMenuOpen
                            },
                            onToggleSelect = {
                                if (selecting) {
                                    endSelect()
                                } else {
                                    stageOpen = false
                                    selecting = true
                                }
                            },
                            onEditFocused = {
                                val target = (if (stageOpen) activeStageArtwork else null)
                                    ?: vm.galleryEntries.filterIsInstance<Artwork>().firstOrNull()
                                if (target != null) vm.openArtwork(target)
                            },
                            onTapArtwork = { art, rect, bmp ->
                                if (selecting) {
                                    val key = art.dir.name
                                    if (key in selected) selected.remove(key) else selected.add(key)
                                } else {
                                    openStageFor(art, rect, bmp)
                                }
                            },
                            onSwitchStageArtwork = { nextArt ->
                                val shellPos = liveShellOrigin()
                                val toRect = computeIbisStageTargetRect(
                                    fullW = fullWPx,
                                    fullH = fullHPx,
                                    topInsetPx = with(density) { (statusTop + 68.dp).toPx() },
                                    bottomInsetPx = with(density) { 108.dp.toPx() },
                                    ratio = nextArt.ratio,
                                )
                                val nextFrom = (vm.thumbBoxAt[nextArt.dir.name] ?: toRect).translate(-shellPos)
                                stageStartRect = nextFrom
                                stageInitialThumb = peekShownThumbnail(nextArt.thumbnail.path)
                                    ?: vm.cachedGalleryThumbnail(nextArt)
                                    ?: PreviewCache.peekMem(nextArt)
                                stageAnim.configure(
                                    fromL = nextFrom.left,
                                    fromT = nextFrom.top,
                                    fromR = nextFrom.right,
                                    fromB = nextFrom.bottom,
                                    fromCornerPx = with(density) { 14.dp.toPx() },
                                    toL = toRect.left,
                                    toT = toRect.top,
                                    toR = toRect.right,
                                    toB = toRect.bottom,
                                    toCornerPx = with(density) { 18.dp.toPx() },
                                    winW = fullWPx,
                                    winH = fullHPx,
                                )
                                stageArtwork = nextArt
                                stageFrame = stageAnim.snap(true)
                            },
                            onCloseStage = { stageOpen = false },
                            onQuickOpenArtwork = { art -> vm.openArtwork(art) },
                            onOpenStack = { st ->
                                if (selecting) {
                                    val key = st.dir.name
                                    if (key in selected) selected.remove(key) else selected.add(key)
                                } else {
                                    stageOpen = false
                                    vm.showStack(st)
                                }
                            },
                            onRenameArtwork = { renameArtworkText = it.name; renamingArtwork = it },
                            onRenameStack = { renameStackText = it.name; renamingStack = it },
                            onSelectStack = {
                                vm.stackPicked(pickedNow().entries)
                                endSelect()
                            },
                            onSelectDuplicate = {
                                vm.duplicateEntries(pickedNow().entries)
                                endSelect()
                            },
                            onSelectDelete = { deletingSelected = pickedNow() },
                        )

                        IbisCraftRoute.PHOTOS -> IbisCraftPhotosScreen(
                            statusTop = statusTop,
                            screenWidth = fullW,
                            searchQuery = photosSearch,
                            hostZoomScale = hostZoomScale,
                            onBack = { portalOpen = false },
                            onPickPhoto = { uri -> vm.newFromPicture(uri) },
                            onPickPhotos = { uris -> if (uris.size == 1) vm.newFromPicture(uris[0]) else vm.importFiles(uris) },
                            onOpenSystemPicker = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onGridReady = { activeGrid = it },
                        )

                        IbisCraftRoute.APP_STORAGE, IbisCraftRoute.HOME -> Unit
                    }
                }
                }
            }

            // 3. Expanding Storage Panel (dock itself smoothly expands to full-screen Storage & collapses back)
            if (storageOpen || storageProgress > 0.002f) {
                val pVal = storageProgress.coerceIn(0f, 1f)
                val shellPos = liveShellOrigin()
                val defaultDock = Rect(
                    with(density) { 12.dp.toPx() },
                    (fullHPx - with(density) { 216.dp.toPx() }).coerceAtLeast(0f),
                    (fullWPx - with(density) { 12.dp.toPx() }).coerceAtLeast(2f),
                    (fullHPx - with(density) { 10.dp.toPx() }).coerceAtLeast(2f),
                )
                val startRect = if (storageFromDock) {
                    homeDockBounds?.translate(-shellPos) ?: defaultDock
                } else {
                    defaultDock
                }
                val curL = startRect.left * (1f - pVal)
                val curT = startRect.top * (1f - pVal)
                val curR = startRect.right + (fullWPx - startRect.right) * pVal
                val curB = startRect.bottom + (fullHPx - startRect.bottom) * pVal
                val curW = (curR - curL).coerceAtLeast(2f)
                val curH = (curB - curT).coerceAtLeast(2f)
                val cornerDp = (26f * (1f - pVal)).dp
                val panelShape = SmoothRoundedCornerShape(cornerDp)
                val isLight = Pc.light
                val panelEdgeAlpha = (1f - pVal).coerceIn(0f, 1f)

                val storageLayer = rememberGraphicsLayer()
                val storageCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
                var storageOrigin by remember { mutableStateOf(Offset.Zero) }

                if (pVal < 0.995f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.34f * pVal))
                            .pointerInput(storageOpen) {
                                if (storageOpen) detectTapGestures { storageOpen = false }
                            },
                    )
                }

                Box(
                    Modifier
                        .offset { IntOffset(curL.roundToInt(), curT.roundToInt()) }
                        .size(with(density) { curW.toDp() }, with(density) { curH.toDp() })
                        .clip(panelShape)
                        .background(
                            if (pVal >= 0.98f) Pc.GalleryBackground
                            else if (isLight) Color(0xFFF0F0F0) else Color(0xFF0A0A0A),
                        )
                        .then(
                            if (panelEdgeAlpha > 0.01f) {
                                Modifier.border(
                                    0.9.dp,
                                    (if (isLight) Color.White else Color.White).copy(alpha = panelEdgeAlpha * if (isLight) 0.72f else 0.24f),
                                    panelShape,
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    val contentAlpha = ((pVal - 0.14f) / 0.56f).coerceIn(0f, 1f)
                    if (contentAlpha > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    alpha = contentAlpha
                                    translationY = (1f - contentAlpha) * 20f * this.density
                                },
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .onGloballyPositioned { storageCoordsRef[0] = it; storageOrigin = it.positionInWindow() }
                                    .drawWithContent {
                                        if (!Pc.disableLiquidGlass && pVal >= 0.96f) {
                                            storageLayer.record {
                                                drawRect(Pc.GalleryBackground)
                                                this@drawWithContent.drawContent()
                                            }
                                            drawLayer(storageLayer)
                                        } else {
                                            drawContent()
                                        }
                                    },
                            ) {
                                GalleryAppStorageView(
                                    vm = vm,
                                    items = storageItems,
                                    tagStore = tagStore,
                                    topPadding = statusTop + 68.dp,
                                    onOpenArtwork = { vm.openArtwork(it) },
                                    onDeleteArtwork = { deletingArtwork = it },
                                    onOpenGestureControls = { vm.gestureControlsOpen = true },
                                    onOpenDefaultSignature = {},
                                    onRefreshStorage = {
                                        vm.syncDiskCacheAsync()
                                        storageRefreshTick++
                                    },
                                )
                            }
                            IbisFloatingTopBar(
                                statusTop = statusTop,
                                backdropLayer = storageLayer,
                                backdropOrigin = { storageCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: storageOrigin },
                                backdropTick = { storageRefreshTick + vm.galleryVersion + (pVal * 100f).roundToInt() },
                                hostZoomScale = hostZoomScale,
                                left = { IbisBackPill(onClick = { storageOpen = false }) },
                                title = tr("Largest Projects"),
                                right = null,
                            )
                        }
                    }

                    // Smooth crossfade of the dock header while expanding from the Largest Projects dock
                    val dockFade = (1f - pVal * 3.2f).coerceIn(0f, 1f)
                    if (storageFromDock && dockFade > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp, start = 18.dp, end = 18.dp)
                                .graphicsLayer { alpha = dockFade },
                        ) {
                            Text(
                                text = tr("Largest Projects"),
                                color = Pc.GalleryTitle,
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.align(Alignment.Center),
                            )
                            Text(
                                text = tr("Storage"),
                                color = Pc.GalleryText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.align(Alignment.CenterEnd),
                            )
                        }
                    }
                }
            }
        }

        // =========================================================================
        // Pure-Rust Morphed Real Liquid Glass Popups & Modals (Monochromatic)
        // =========================================================================

        // 1. Contextual Info Popup (Project Info + Tags when previewing; Folder Info when browsing grid)
        run {
            val entries = vm.galleryEntries
            val folderName = vm.openStack?.name ?: tr("My Gallery")
            val artCount = entries.filterIsInstance<Artwork>().size
            val foldCount = entries.filterIsInstance<Stack>().size
            val totalBytes = remember(entries, sizeByFolder) {
                entries.sumOf { e ->
                    when (e) {
                        is Artwork -> sizeByFolder[e.dir.name] ?: 0L
                        is Stack -> e.artworks.sumOf { sizeByFolder[it.dir.name] ?: 0L }
                    }
                }
            }
            val inspectingArt = if (stageOpen) activeStageArtwork else null
            val inspectingStorage = remember(inspectingArt, storageItems) {
                inspectingArt?.let { art -> storageItems.firstOrNull { it.artwork.dir.name == art.dir.name } }
            }
            val tagVer = tagStore.version
            IbisRustMorphPopup(
                expanded = folderInfoOpen,
                anchorId = "ibis_info",
                origin = TransformOrigin(1f, 0f),
                corner = 22.dp,
                scrimAlpha = 0.16f,
                alignment = if (inspectingArt != null) Alignment.TopEnd else Alignment.BottomEnd,
                padding = if (inspectingArt != null) {
                    PaddingValues(top = statusTop + 62.dp, end = 16.dp)
                } else {
                    PaddingValues(end = 20.dp, bottom = 20.dp)
                },
                onDismiss = { folderInfoOpen = false },
                backdropLayer = shellBackdropLayer,
                backdropOrigin = liveShellOrigin,
                backdropTick = shellBackdropTick,
                hostZoomScale = hostZoomScale,
            ) {
                Column(Modifier.width(328.dp).padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (inspectingArt != null) tr("Project Information") else tr("Folder Information"),
                            color = Pc.GalleryTitle,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).clickable { folderInfoOpen = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(PcIcons.Tick, contentDescription = tr("Done"), tint = Pc.Accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(0.75.dp).background(Pc.Divider))
                    Spacer(Modifier.height(10.dp))

                    if (inspectingArt != null) {
                        val modifiedStr = remember(inspectingArt.modified) {
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(inspectingArt.modified))
                        }
                        val artBytes = inspectingStorage?.totalBytes ?: (sizeByFolder[inspectingArt.dir.name] ?: 0L)
                        IbisInfoRow(tr("Title"), inspectingArt.name)
                        IbisInfoRow(tr("Dimensions"), "${inspectingArt.width} × ${inspectingArt.height} px")
                        IbisInfoRow(tr("Location"), inspectingStorage?.stackName ?: folderName)
                        IbisInfoRow(tr("Total Size"), formatPro6Bytes(artBytes))
                        if (inspectingStorage != null) {
                            IbisInfoRow(tr("Artwork Data"), formatPro6Bytes(inspectingStorage.artworkBytes))
                            if (inspectingStorage.timelapseBytes > 0L) {
                                IbisInfoRow(tr("Time-lapse"), formatPro6Bytes(inspectingStorage.timelapseBytes))
                            }
                            if (inspectingStorage.cacheBytes > 0L) {
                                IbisInfoRow(tr("Cache"), formatPro6Bytes(inspectingStorage.cacheBytes))
                            }
                        }
                        IbisInfoRow(tr("Modified"), modifiedStr)

                        // Interactive Tag picker for this project
                        val curTag = if (tagVer >= 0) tagStore.tagOf(inspectingArt.dir.name) else null
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().height(0.75.dp).background(Pc.Divider))
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tr("Tag"), color = Pc.GallerySize, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = curTag?.label ?: tr("None"),
                                color = curTag?.color ?: Pc.GallerySize,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            item {
                                val noneActive = curTag == null
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(if (Pc.light) Color(0x14000000) else Color(0x1FFFFFFF))
                                        .then(if (noneActive) Modifier.border(2.dp, Pc.GalleryTitle, CircleShape) else Modifier)
                                        .clickable { tagStore.setTag(inspectingArt.dir.name, null) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(PcIcons.Cross, contentDescription = tr("Clear"), tint = Pc.GallerySize, modifier = Modifier.size(12.dp))
                                }
                            }
                            itemsIndexed(tagStore.allTags, key = { _, t -> t.id }) { _, tag ->
                                val isSel = curTag?.id == tag.id
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(tag.color)
                                        .then(if (isSel) Modifier.border(2.2.dp, Color.White, CircleShape) else Modifier)
                                        .clickable { tagStore.toggleTag(inspectingArt.dir.name, tag) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSel) {
                                        Icon(PcIcons.Tick, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(SmoothRoundedCornerShape(12.dp))
                                    .background(if (Pc.light) Color(0x14000000) else Color(0x1FFFFFFF))
                                    .clickable {
                                        folderInfoOpen = false
                                        renameArtworkText = inspectingArt.name; renamingArtwork = inspectingArt
                                    }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(tr("Rename"), color = Pc.GalleryTitle, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(SmoothRoundedCornerShape(12.dp))
                                    .background(Pc.Accent)
                                    .clickable {
                                        folderInfoOpen = false
                                        vm.openArtwork(inspectingArt)
                                    }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(tr("Edit"), color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        IbisInfoRow(tr("Folder Name"), folderName)
                        IbisInfoRow(tr("Total Size"), formatPro6Bytes(totalBytes))
                        IbisInfoRow(tr("Content"), "$artCount ${tr("Files")}, $foldCount ${tr("Folders")}")
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(SmoothRoundedCornerShape(12.dp))
                                .background(if (Pc.light) Color(0x14000000) else Color(0x1FFFFFFF))
                                .clickable {
                                    folderInfoOpen = false
                                    vm.syncDiskCacheAsync()
                                    storageRefreshTick++
                                    openPortal(IbisCraftRoute.APP_STORAGE, null)
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(tr("Open App Storage"), color = Pc.GalleryTitle, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // 2. "+" New Canvas Popover (morphs directly from '+' pill anchor)
        IbisRustMorphPopup(
            expanded = newCanvasOpen,
            anchorId = "ibis_new",
            origin = TransformOrigin(0.85f, 0f),
            corner = 26.dp,
            scrimAlpha = 0.24f,
            alignment = Alignment.TopEnd,
            padding = PaddingValues(top = statusTop + 62.dp, end = 16.dp, bottom = 20.dp),
            onDismiss = { newCanvasOpen = false },
            backdropLayer = shellBackdropLayer,
            backdropOrigin = liveShellOrigin,
            backdropTick = shellBackdropTick,
            hostZoomScale = hostZoomScale,
        ) {
            IbisNewCanvasContent(
                vm = vm,
                onDismiss = { newCanvasOpen = false },
                onImportPicture = {
                    newCanvasOpen = false
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onImportFile = {
                    newCanvasOpen = false
                    importFilePicker.launch(arrayOf("*/*"))
                },
                onCreateSize = { w, h ->
                    newCanvasOpen = false
                    vm.newArtwork(w, h)
                },
                onPickPreset = { preset ->
                    newCanvasOpen = false
                    vm.newPresetArtwork(preset)
                },
                onClipboard = {
                    newCanvasOpen = false
                    vm.newFromClipboard()
                },
            )
        }

        // 3. "⋮" More Menu Popover (morphs directly from '⋮' pill anchor)
        IbisRustMorphPopup(
            expanded = moreMenuOpen,
            anchorId = "ibis_more",
            origin = TransformOrigin(0.88f, 0f),
            corner = 24.dp,
            scrimAlpha = 0.20f,
            alignment = Alignment.TopEnd,
            padding = PaddingValues(top = statusTop + 62.dp, end = 16.dp),
            onDismiss = { moreMenuOpen = false },
            backdropLayer = shellBackdropLayer,
            backdropOrigin = liveShellOrigin,
            backdropTick = shellBackdropTick,
            hostZoomScale = hostZoomScale,
        ) {
            IbisMoreMenuContent(
                focusedArtwork = if (stageOpen) activeStageArtwork else null,
                onDelete = { art ->
                    moreMenuOpen = false
                    deletingArtwork = art
                },
                onDuplicate = { art ->
                    moreMenuOpen = false
                    vm.duplicateArtwork(art)
                },
                onRename = { art ->
                    moreMenuOpen = false
                    renameArtworkText = art.name; renamingArtwork = art
                },
                onSaveImage = { art ->
                    moreMenuOpen = false
                    shareSheetFor = listOf(art)
                    shareSheetOpen = true
                },
                onSaveTimelapse = { art ->
                    moreMenuOpen = false
                    vm.openForAnimatedExport(art, CanvasViewModel.Animated.MP4)
                },
                onOpenStorage = {
                    moreMenuOpen = false
                    openStoragePanel(fromDock = false)
                },
                onRecover = {
                    moreMenuOpen = false
                    scope.launch { vm.recoverLostArtworks() }
                },
            )
        }

        // 4. Share / Export Format Sheet (morphs from Share button anchor)
        IbisRustMorphPopup(
            expanded = shareSheetOpen && shareSheetFor != null,
            anchorId = "ibis_share",
            origin = TransformOrigin(0.5f, 0f),
            corner = 24.dp,
            scrimAlpha = 0.28f,
            alignment = Alignment.Center,
            padding = PaddingValues(20.dp),
            onDismiss = { shareSheetOpen = false },
            backdropLayer = shellBackdropLayer,
            backdropOrigin = liveShellOrigin,
            backdropTick = shellBackdropTick,
            hostZoomScale = hostZoomScale,
        ) {
            val targets = shareSheetFor.orEmpty()
            IbisShareFormatContent(
                count = targets.size,
                onPickFormat = { fmt ->
                    shareSheetOpen = false
                    val anim = CanvasViewModel.Animated.entries.firstOrNull { it.title == fmt }
                    if (anim != null) {
                        targets.firstOrNull()?.let { vm.openForAnimatedExport(it, anim) }
                    } else if (targets.isNotEmpty()) {
                        vm.viewModelScope.launch {
                            vm.shareFromGallery(targets, fmt)?.let { (files, mime) ->
                                offerToShare(vm, context, files, mime)
                            }
                        }
                    }
                },
                onDismiss = { shareSheetOpen = false },
            )
        }

        // 5. Centered Settings Modal (morphs directly from Settings gear orb via RustGlassAnim)
        IbisRustMorphPopup(
            expanded = settingsOpen,
            anchorId = "ibis_settings",
            origin = TransformOrigin(0.9f, 0.08f),
            corner = 28.dp,
            scrimAlpha = 0.36f,
            alignment = Alignment.Center,
            padding = PaddingValues(horizontal = 20.dp, vertical = 28.dp),
            onDismiss = { settingsOpen = false },
            backdropLayer = shellBackdropLayer,
            backdropOrigin = liveShellOrigin,
            backdropTick = shellBackdropTick,
            hostZoomScale = hostZoomScale,
        ) {
            IbisSettingsContent(
                vm = vm,
                onDismiss = { settingsOpen = false },
                onOpenStorage = {
                    settingsOpen = false
                    openStoragePanel(fromDock = false)
                },
                onOpenAdvancedSettings = {
                    settingsOpen = false
                    runCatching { context.startActivity(Intent(context, SettingsActivity::class.java)) }
                },
                onShareLog = {
                    shareLog(context, vm.viewModelScope) {
                        android.widget.Toast.makeText(context, LOG_NOT_READY, android.widget.Toast.LENGTH_LONG).show()
                    }
                },
            )
        }

        // Fullscreen ProCraft ArtworkPreview (for ▶ play / presentation)
        previewList?.let { list ->
            ArtworkPreview(
                list = list,
                version = vm.galleryVersion,
                start = previewStart,
                playing = true,
                onClose = { previewList = null },
            )
        }

        // About ProCraft overlay
        if (aboutOpen) {
            AboutApp(
                onRecover = {
                    aboutOpen = false
                    scope.launch { vm.recoverLostArtworks() }
                },
                onShareLog = {
                    shareLog(context, vm.viewModelScope) {
                        android.widget.Toast.makeText(context, LOG_NOT_READY, android.widget.Toast.LENGTH_LONG).show()
                    }
                },
                onClose = { aboutOpen = false },
            )
        }

        // Liquid Glass Alerts (Rename & Delete — backed directly by shellBackdropLayer)
        val ibisAlertGlass = remember(shellBackdropLayer) {
            GalleryGlassBackdrop(layer = shellBackdropLayer).apply { originProvider = liveShellOrigin; scrollTickProvider = shellBackdropTick }
        }
        CompositionLocalProvider(LocalGalleryGlassBackdrop provides ibisAlertGlass) {
            Alert(
                renamingArtwork,
                title = { tr("Rename Artwork") },
                message = { "" },
                action = tr("Save"),
                destructive = false,
                field = renameArtworkText,
                onField = { renameArtworkText = it },
                onCancel = { renamingArtwork = null },
                onAction = { art ->
                    val clean = renameArtworkText.trim()
                    if (clean.isNotEmpty()) vm.renameArtwork(art, clean)
                    renamingArtwork = null
                },
            )
            Alert(
                renamingStack,
                title = { tr("Rename Stack") },
                message = { "" },
                action = tr("Save"),
                destructive = false,
                field = renameStackText,
                onField = { renameStackText = it },
                onCancel = { renamingStack = null },
                onAction = { st ->
                    val clean = renameStackText.trim()
                    if (clean.isNotEmpty()) vm.renameStack(st, clean)
                    renamingStack = null
                },
            )
            Alert(
                deletingArtwork,
                title = { a -> tr("Delete “{0}”?", a.name) },
                message = { tr("This can't be undone.") },
                action = tr("Delete"),
                icon = PcIcons.Trash,
                onCancel = { deletingArtwork = null },
                onAction = { a ->
                    if (activeStageArtwork?.dir?.path == a.dir.path) stageOpen = false
                    vm.deleteArtwork(a)
                    deletingArtwork = null
                    storageRefreshTick++
                },
            )
            Alert(
                deletingStack,
                title = { st -> tr("Delete “{0}”?", st.name) },
                message = { st -> tr("Its {0} artworks go with it. This can't be undone.", st.artworks.size) },
                action = tr("Delete"),
                icon = PcIcons.Trash,
                onCancel = { deletingStack = null },
                onAction = { st ->
                    vm.deleteStack(st)
                    deletingStack = null
                    storageRefreshTick++
                },
            )
            Alert(
                deletingSelected,
                title = { p -> p.deleteTitle },
                message = { p -> p.deleteMessage },
                action = tr("Delete"),
                icon = PcIcons.Trash,
                onCancel = { deletingSelected = null },
                onAction = { p ->
                    vm.deleteEntries(p.entries)
                    deletingSelected = null
                    endSelect()
                    storageRefreshTick++
                },
            )
            if (vm.screen == Screen.GALLERY && vm.gestureControlsOpen) {
                Box(Modifier.fillMaxSize()) { GestureControls(vm) }
            }
        }
    }
}

private fun computeIbisStageTargetRect(
    fullW: Float,
    fullH: Float,
    topInsetPx: Float,
    bottomInsetPx: Float,
    ratio: Float,
): Rect {
    val safeRatio = ratio.coerceIn(0.32f, 3.0f)
    val availW = (fullW - 140f).coerceAtLeast(fullW * 0.62f)
    val availH = (fullH - topInsetPx - bottomInsetPx - 24f).coerceAtLeast(fullH * 0.42f)
    val (w, h) = if (availW / availH > safeRatio) {
        (availH * safeRatio) to availH
    } else {
        availW to (availW / safeRatio)
    }
    val left = (fullW - w) * 0.5f
    val top = topInsetPx + (availH - h) * 0.5f
    return Rect(left, top, left + w, top + h)
}

// =========================================================================
// 1. IbisCraft Home Screen (Pure Monochrome + Real Liquid Glass)
// =========================================================================

@Composable
private fun IbisCraftHomeScreen(
    vm: CanvasViewModel,
    appVersion: String,
    statusTop: Dp,
    largestItems: List<ProjectStorageItem>,
    dockVisible: Boolean,
    hostZoomScale: () -> Float,
    onDockBounds: (Rect) -> Unit,
    onOpenMyGallery: (IbisPortalOrigin?) -> Unit,
    onOpenPhotos: (IbisPortalOrigin?) -> Unit,
    onOpenAppStorage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenProject: (Artwork) -> Unit,
) {
    val titleInk = Pc.GalleryTitle
    val subInk = Pc.GalleryText
    val mutedInk = Pc.GallerySize
    val isLight = Pc.light

    val homeBackdropLayer = rememberGraphicsLayer()
    val homeCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var homeOrigin by remember { mutableStateOf(Offset.Zero) }
    val liveHomeOrigin: () -> Offset = {
        homeCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: homeOrigin
    }

    var galleryOrbOrigin by remember { mutableStateOf<IbisPortalOrigin?>(null) }
    var photosOrbOrigin by remember { mutableStateOf<IbisPortalOrigin?>(null) }

    val homeTick: () -> Int = { vm.galleryVersion * 13 + largestItems.size }

    Box(Modifier.fillMaxSize().background(Pc.GalleryBackground)) {
        // Leaf backdrop layer for floating Home Liquid Glass elements (strictly acyclic)
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { homeCoordsRef[0] = it; homeOrigin = it.positionInWindow() }
                .drawWithContent {
                    if (!Pc.disableLiquidGlass) {
                        homeBackdropLayer.record {
                            drawRect(Pc.GalleryBackground)
                        }
                        drawLayer(homeBackdropLayer)
                    } else {
                        drawContent()
                    }
                },
        )
        Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(statusTop + 56.dp))
                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    ) {
                        Text(
                            text = "ProCraft",
                            color = titleInk,
                            fontSize = 54.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-1.2).sp,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(5.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Text(
                                text = "Liquid Glass",
                                color = subInk,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Box(
                                Modifier
                                    .clip(SmoothRoundedCornerShape(8.dp))
                                    .background(if (isLight) Color(0x14000000) else Color(0x1FFFFFFF))
                                    .border(0.75.dp, if (isLight) Color(0x26000000) else Color(0x38FFFFFF), SmoothRoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "EDITION",
                                    color = titleInk,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.0.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(text = appVersion, color = mutedInk, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)

                        Spacer(Modifier.height(42.dp))

                        // Twin Circular Liquid Glass Orbs (My Gallery | Photos)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(74.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            IbisHomeOrbButton(
                                icon = PcIcons.Brush,
                                iconSize = 44.dp,
                                label = tr("My Gallery"),
                                backdropLayer = homeBackdropLayer,
                                backdropOrigin = liveHomeOrigin,
                                backdropTick = homeTick,
                                hostZoomScale = hostZoomScale,
                                onPlaced = { galleryOrbOrigin = it },
                                onClick = { onOpenMyGallery(galleryOrbOrigin) },
                            )
                            IbisHomeOrbButton(
                                icon = PcIcons.SourcePhoto,
                                iconSize = 38.dp,
                                label = tr("Photos"),
                                backdropLayer = homeBackdropLayer,
                                backdropOrigin = liveHomeOrigin,
                                backdropTick = homeTick,
                                hostZoomScale = hostZoomScale,
                                onPlaced = { photosOrbOrigin = it },
                                onClick = { onOpenPhotos(photosOrbOrigin) },
                            )
                        }
                    }
                }
            // Reserve height for bottom dock
            Spacer(Modifier.height(216.dp))
        }

        // Top-right floating Liquid Glass buttons (?, Settings)
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = statusTop + 14.dp, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IbisLiquidGlassPill(
                backdropLayer = homeBackdropLayer,
                backdropOrigin = liveHomeOrigin,
                backdropTick = homeTick,
                hostZoomScale = hostZoomScale,
                modifier = Modifier.size(44.dp),
                onClick = onOpenAbout,
            ) {
                Icon(PcIcons.TabHelp, contentDescription = tr("About ProCraft"), tint = titleInk, modifier = Modifier.size(28.dp))
            }
            IbisLiquidGlassPill(
                backdropLayer = homeBackdropLayer,
                backdropOrigin = liveHomeOrigin,
                backdropTick = homeTick,
                hostZoomScale = hostZoomScale,
                modifier = Modifier
                    .size(44.dp)
                    .registerMorphAnchor("ibis_settings", corner = 22.dp),
                onClick = onOpenSettings,
            ) {
                Icon(PcIcons.StudioProperties, contentDescription = tr("Settings"), tint = titleInk, modifier = Modifier.requiredSize(60.dp))
            }
        }

        // Bottom Floating Liquid Glass Dock: "Largest Projects" (tap header or Storage to expand full screen)
        val cardH = 142.dp
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .graphicsLayer { alpha = if (dockVisible) 1f else 0f }
                .onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    if (b.width > 10f && b.height > 10f) onDockBounds(b)
                },
        ) {
            IbisLiquidGlassSurface(
                corner = 26.dp,
                backdropLayer = homeBackdropLayer,
                backdropOrigin = liveHomeOrigin,
                backdropTick = homeTick,
                hostZoomScale = hostZoomScale,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp)) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                        Text(
                            text = tr("Largest Projects"),
                            color = titleInk,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clip(SmoothRoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenAppStorage)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                        if (largestItems.isNotEmpty()) {
                            Text(
                                text = tr("Storage"),
                                color = subInk,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clip(SmoothRoundedCornerShape(10.dp))
                                    .clickable(onClick = onOpenAppStorage)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (largestItems.isEmpty()) {
                        Box(Modifier.fillMaxWidth().height(132.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = tr("No projects yet — tap My Gallery to create one."),
                                color = mutedInk,
                                fontSize = 14.sp,
                            )
                        }
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(15.dp),
                            flingBehavior = rememberScrollFling(),
                            overscrollEffect = rememberScrollEdges(),
                        ) {
                            itemsIndexed(largestItems.take(15), key = { _, it -> it.artwork.dir.path }) { idx, item ->
                                IbisLargestProjectCard(
                                    vm = vm,
                                    rank = idx + 1,
                                    item = item,
                                    cardHeight = cardH,
                                    onClick = { onOpenProject(item.artwork) },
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
private fun IbisHomeOrbButton(
    icon: ImageVector,
    iconSize: Dp,
    label: String,
    backdropLayer: GraphicsLayer,
    backdropOrigin: () -> Offset,
    backdropTick: () -> Int,
    hostZoomScale: () -> Float,
    onPlaced: (IbisPortalOrigin) -> Unit,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(SmoothRoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        IbisLiquidGlassPill(
            backdropLayer = backdropLayer,
            backdropOrigin = backdropOrigin,
            backdropTick = backdropTick,
            hostZoomScale = hostZoomScale,
            modifier = Modifier
                .size(106.dp)
                .onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    if (b.width > 4f) {
                        onPlaced(IbisPortalOrigin(b.center, b.width * 0.5f))
                    }
                },
        ) {
            Icon(icon, contentDescription = label, tint = Pc.GalleryTitle, modifier = Modifier.size(iconSize))
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = label,
            color = Pc.GalleryTitle,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun IbisLargestProjectCard(
    vm: CanvasViewModel,
    rank: Int,
    item: ProjectStorageItem,
    cardHeight: Dp,
    onClick: () -> Unit,
) {
    val art = item.artwork
    val isLight = Pc.light
    val cardW = (cardHeight * 0.86f).coerceIn(110.dp, 166.dp)
    val thumbShape = SmoothRoundedCornerShape(14.dp)
    val inFlight = vm.isFolderInFlight(art.dir.name)
    val visKey = "|${art.dir.name}"

    DisposableEffect(visKey) {
        vm.visibleThumbKeys.add(visKey)
        onDispose { vm.visibleThumbKeys.remove(visKey) }
    }

    Column(
        Modifier
            .width(cardW)
            .clip(SmoothRoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Clean monochrome storage size above thumbnail (no #rank badge)
        Text(
            text = formatPro6Bytes(item.totalBytes),
            color = Pc.GallerySize,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        )

        Box(
            Modifier
                .width(cardW)
                .height(cardHeight)
                .graphicsLayer { alpha = if (inFlight) 0f else 1f }
                .onGloballyPositioned { coords ->
                    val rect = coords.boundsInWindow()
                    vm.thumbBoxAt[art.dir.name] = rect
                    vm.thumbAt[art.dir.name] = fittedIn(rect, art.ratio)
                }
                .clip(thumbShape)
                .background(if (isLight) Color(0x14000000) else Color(0x16FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            IbisArtworkThumbImage(vm = vm, artwork = art, modifier = Modifier.fillMaxSize())
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = art.name,
            color = Pc.GalleryTitle,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
}

// =========================================================================
// 2. IbisCraft My Gallery (Stack Fly Anim + Hold-to-Drag Reorder/Stack + Rust Swipe Stage Preview)
// =========================================================================

private class IbisDropPlaces {
    var grid: LazyGridState? = null
    var gridAt: Offset = Offset.Zero
    var gridHeight: Float = 0f
    var back: Rect? = null
}

private data class IbisDropAt(val onto: String?, val slot: Int)

private fun ibisDropAt(
    grid: LazyGridState,
    entries: List<GalleryEntry>,
    draggedNames: Set<String>,
    p: Offset,
): IbisDropAt? {
    val items = grid.layoutInfo.visibleItemsInfo
    for (info in items) {
        val x = info.offset.x.toFloat()
        val y = info.offset.y.toFloat()
        val w = info.size.width.toFloat().coerceAtLeast(1f)
        val h = info.size.height.toFloat().coerceAtLeast(1f)
        if (p.x < x || p.x >= x + w || p.y < y || p.y >= y + h) continue
        val e = entries.getOrNull(info.index) ?: return null
        val marginX = w * 0.20f
        val thumbBottom = y + h * 0.80f
        val inStackZone = p.x >= x + marginX && p.x <= x + w - marginX && p.y <= thumbBottom
        if (e.dir.name !in draggedNames && inStackZone) {
            return IbisDropAt(e.dir.name, info.index)
        }
        return IbisDropAt(null, if (p.x < x + w * 0.5f) info.index else info.index + 1)
    }
    val last = items.lastOrNull() ?: return null
    return if (last.index == entries.size - 1 &&
        (p.y >= last.offset.y + last.size.height || (p.y >= last.offset.y && p.x >= last.offset.x + last.size.width))
    ) {
        IbisDropAt(null, entries.size)
    } else {
        null
    }
}

@Composable
private fun Modifier.ibisGalleryDrop(
    places: IbisDropPlaces,
    entries: List<GalleryEntry>,
    inStack: Boolean,
    onBack: () -> Unit,
    onOpenStack: (Stack) -> Unit,
    onBackLit: (Boolean) -> Unit,
    onOver: (String?) -> Unit,
    onEnded: () -> Unit,
    onMove: (List<GalleryEntry>, Int) -> Unit,
    onTakeOut: (List<GalleryEntry>) -> Unit,
    onStack: (List<GalleryEntry>, GalleryEntry) -> Unit,
): Modifier {
    val now = androidx.compose.runtime.rememberUpdatedState(entries)
    val inStackNow = androidx.compose.runtime.rememberUpdatedState(inStack)
    val back = androidx.compose.runtime.rememberUpdatedState(onBack)
    val open = androidx.compose.runtime.rememberUpdatedState(onOpenStack)
    val backLit = androidx.compose.runtime.rememberUpdatedState(onBackLit)
    val over = androidx.compose.runtime.rememberUpdatedState(onOver)
    val ended = androidx.compose.runtime.rememberUpdatedState(onEnded)
    val move = androidx.compose.runtime.rememberUpdatedState(onMove)
    val takeOut = androidx.compose.runtime.rememberUpdatedState(onTakeOut)
    val stack = androidx.compose.runtime.rememberUpdatedState(onStack)
    val density = LocalDensity.current
    val edgePx = with(density) { 88.dp.toPx() }
    val stepPx = with(density) { 14.dp.toPx() }
    val scope = rememberCoroutineScope()
    var scrollDir by remember { mutableIntStateOf(0) }

    LaunchedEffect(scrollDir) {
        while (scrollDir != 0) {
            places.grid?.scrollBy(scrollDir * stepPx)
            withFrameNanos { }
        }
    }

    val target = remember {
        object : DragAndDropTarget {
            var at: IbisDropAt? = null
            var hoverJob: kotlinx.coroutines.Job? = null
            var hoverKey: String? = null
            var onBackNow = false

            fun stopHover() {
                hoverJob?.cancel()
                hoverJob = null
                hoverKey = null
                backLit.value(false)
            }

            fun startHover(key: String, then: () -> Unit) {
                if (hoverKey == key) return
                stopHover()
                hoverKey = key
                backLit.value(key.isEmpty())
                hoverJob = scope.launch {
                    kotlinx.coroutines.delay(600L)
                    stopHover()
                    then()
                }
            }

            fun draggedList(e: DragAndDropEvent): List<GalleryEntry>? =
                (e.toAndroidDragEvent().localState as? GalleryDrag)?.entries

            fun track(e: DragAndDropEvent) {
                val d = e.toAndroidDragEvent()
                val dragged = draggedList(e) ?: return
                val draggedNames = dragged.map { it.dir.name }.toSet()
                val r = Offset(d.x, d.y)
                onBackNow = inStackNow.value && places.back?.contains(r) == true
                if (onBackNow) {
                    at = null
                    scrollDir = 0
                    over.value(null)
                    startHover("") { back.value() }
                    return
                }
                val p = r - places.gridAt
                scrollDir = when {
                    p.y < edgePx -> -1
                    p.y > places.gridHeight - edgePx -> 1
                    else -> 0
                }
                at = places.grid?.let { ibisDropAt(it, now.value, draggedNames, p) }
                over.value(at?.onto)
                val targetStack = at?.onto?.let { name -> now.value.firstOrNull { it.dir.name == name } } as? Stack
                if (targetStack != null && targetStack.dir.name !in draggedNames) {
                    startHover(targetStack.dir.name) { open.value(targetStack) }
                } else {
                    stopHover()
                }
            }

            override fun onEntered(event: DragAndDropEvent) = track(event)
            override fun onMoved(event: DragAndDropEvent) = track(event)
            override fun onExited(event: DragAndDropEvent) {
                at = null
                onBackNow = false
                scrollDir = 0
                stopHover()
                over.value(null)
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                val dragged = draggedList(event) ?: return false
                if (onBackNow && inStackNow.value) {
                    takeOut.value(dragged)
                    return true
                }
                val drop = at ?: return true
                val list = now.value
                val draggedNames = dragged.map { it.dir.name }.toSet()
                val onto = drop.onto?.let { name -> list.firstOrNull { it.dir.name == name } }
                if (onto != null && onto.dir.name !in draggedNames) {
                    stack.value(dragged, onto)
                } else {
                    val removedBefore = list.take(drop.slot.coerceIn(0, list.size)).count { it.dir.name in draggedNames }
                    val to = (drop.slot - removedBefore).coerceAtLeast(0)
                    move.value(dragged, to)
                }
                return true
            }

            override fun onEnded(event: DragAndDropEvent) {
                at = null
                onBackNow = false
                scrollDir = 0
                stopHover()
                ended.value()
            }
        }
    }

    return this.dragAndDropTarget(
        shouldStartDragAndDrop = { it.toAndroidDragEvent().localState is GalleryDrag },
        target = target,
    )
}

@Composable
private fun Modifier.ibisStackFlyIn(from: Rect?, enabled: Boolean): Modifier {
    if (from == null) return this
    val progress = remember(from) { Animatable(if (enabled) 0f else 1f) }
    var cellCenter by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(from, enabled) {
        if (enabled) {
            progress.animateTo(1f, Motion.stackPop())
        } else {
            progress.snapTo(1f)
        }
    }
    return this
        .onGloballyPositioned { coords ->
            if (cellCenter == null) cellCenter = coords.boundsInWindow().center
        }
        .graphicsLayer {
            val p = progress.value.coerceIn(0f, 1f)
            if (p < 0.998f) {
                val c = cellCenter
                if (c != null) {
                    translationX = (from.center.x - c.x) * (1f - p)
                    translationY = (from.center.y - c.y) * (1f - p)
                }
                val s = 0.42f + 0.58f * p
                scaleX = s
                scaleY = s
                alpha = (p * 1.4f).coerceIn(0f, 1f)
            }
        }
}

@Composable
private fun Modifier.ibisStackFlyOut(target: Rect?, progress: () -> Float): Modifier {
    if (target == null) return this
    var cellCenter by remember { mutableStateOf<Offset?>(null) }
    return this
        .onGloballyPositioned { coords ->
            if (progress() <= 0.001f) cellCenter = coords.boundsInWindow().center
        }
        .graphicsLayer {
            val p = progress().coerceIn(0f, 1f)
            if (p > 0.001f) {
                val c = cellCenter
                if (c != null) {
                    translationX = (target.center.x - c.x) * p
                    translationY = (target.center.y - c.y) * p
                }
                val s = 1f - 0.58f * p
                scaleX = s
                scaleY = s
                alpha = (1f - p * 1.25f).coerceIn(0f, 1f)
            }
        }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IbisCraftMyGalleryScreen(
    vm: CanvasViewModel,
    statusTop: Dp,
    screenWidth: Dp,
    screenHeight: Dp,
    portalFrame: RustIbisPortalFrame,
    gridState: LazyGridState,
    sizeByFolder: Map<String, Long>,
    stageArtwork: Artwork?,
    stageFrame: RustIbisStageFrame,
    stageOpen: Boolean,
    stageInitialThumb: ImageBitmap?,
    selecting: Boolean,
    selected: List<String>,
    folderInfoOpen: Boolean,
    hostZoomScale: () -> Float,
    onGridReady: (LazyGridState) -> Unit,
    onBack: () -> Unit,
    onOpenNewCanvas: () -> Unit,
    onToggleFolderInfo: () -> Unit,
    onPlayPreview: () -> Unit,
    onShare: () -> Unit,
    onToggleMore: () -> Unit,
    onToggleSelect: () -> Unit,
    onEditFocused: () -> Unit,
    onTapArtwork: (Artwork, Rect?, ImageBitmap?) -> Unit,
    onSwitchStageArtwork: (Artwork) -> Unit,
    onCloseStage: () -> Unit,
    onQuickOpenArtwork: (Artwork) -> Unit,
    onOpenStack: (Stack) -> Unit,
    onRenameArtwork: (Artwork) -> Unit,
    onRenameStack: (Stack) -> Unit,
    onSelectStack: () -> Unit,
    onSelectDuplicate: () -> Unit,
    onSelectDelete: () -> Unit,
) {
    val entries = vm.galleryEntries
    val stack = vm.openStack
    val folderName = stack?.name ?: tr("My Gallery")
    val artworkCount = entries.filterIsInstance<Artwork>().size
    val totalCount = entries.size
    val hasArtwork = (stageOpen && stageArtwork != null) || artworkCount > 0

    val titleInk = Pc.GalleryTitle
    val accent = Pc.Accent

    // Drag & Drop state (long-press to reorder, stack, or take out of stack)
    val dropPlaces = remember { IbisDropPlaces() }
    var draggingDirs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dropOnto by remember { mutableStateOf<String?>(null) }
    var backLit by remember { mutableStateOf(false) }

    // Live backdrop layer for the floating Liquid Glass top bar & stage controls
    val galleryLayer = rememberGraphicsLayer()
    val galleryCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var galleryOrigin by remember { mutableStateOf(Offset.Zero) }
    val liveGalleryOrigin: () -> Offset = {
        galleryCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: galleryOrigin
    }
    val galleryTick: () -> Int = {
        (vm.activeGalleryGrid.firstVisibleItemIndex * 100_000) +
            vm.activeGalleryGrid.firstVisibleItemScrollOffset +
            (stageFrame.progress * 1000f).roundToInt() +
            vm.galleryVersion * 13 +
            vm.stackPath.size * 31
    }

    val prevStackDepthRef = remember { intArrayOf(vm.stackPath.size) }
    val isPushNav = vm.stackPath.size > prevStackDepthRef[0]
    SideEffect { prevStackDepthRef[0] = vm.stackPath.size }

    Box(
        Modifier
            .fillMaxSize()
            .background(Pc.GalleryBackground)
            .ibisGalleryDrop(
                places = dropPlaces,
                entries = entries,
                inStack = stack != null,
                onBack = { vm.popStack() },
                onOpenStack = { st -> vm.showStack(st) },
                onBackLit = { backLit = it },
                onOver = { dropOnto = it },
                onEnded = {
                    draggingDirs = emptySet()
                    dropOnto = null
                    backLit = false
                },
                onMove = { movedList, to -> vm.moveEntriesInGallery(movedList, to) },
                onTakeOut = { takenList -> vm.takeOutOfStack(takenList) },
                onStack = { draggedList, onto -> vm.dropEntriesOnto(draggedList, onto) },
            ),
    ) {
        // Layer A: Persistent Animated Stack/Grid Host (with smooth open/close stack fly animation!)
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { galleryCoordsRef[0] = it; galleryOrigin = it.positionInWindow() }
                .drawWithContent {
                    if (!Pc.disableLiquidGlass) {
                        if (!stageFrame.moving || galleryLayer.size.width <= 0) {
                            galleryLayer.record {
                                drawRect(Pc.GalleryBackground)
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(galleryLayer)
                        } else {
                            drawContent()
                        }
                    } else {
                        drawContent()
                    }
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (stageFrame.visible) {
                            scaleX = stageFrame.bgScale
                            scaleY = stageFrame.bgScale
                            transformOrigin = TransformOrigin.Center
                            val blurPx = stageFrame.progress.coerceIn(0f, 1f) * 20f * this.density
                            renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.6f) {
                                RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
                            } else {
                                null
                            }
                        } else {
                            renderEffect = null
                        }
                    },
            ) {
                AnimatedContent(
                    targetState = Triple(vm.openStack, vm.stackPath.size, entries),
                    contentKey = { it.first?.dir?.path },
                    transitionSpec = {
                        if (targetState.second > initialState.second) {
                            ContentTransform(
                                EnterTransition.None,
                                fadeOut(tween(170, easing = Motion.EaseOut)) +
                                    scaleOut(tween(210, easing = Motion.EaseOut), targetScale = 1.05f),
                                targetContentZIndex = 1f,
                                sizeTransform = null,
                            )
                        } else {
                            ContentTransform(
                                fadeIn(Motion.stackPop()) +
                                    scaleIn(Motion.stackPop(), initialScale = Motion.STACK_POP_SCALE),
                                ExitTransition.KeepUntilTransitionsFinished,
                                targetContentZIndex = -1f,
                                sizeTransform = null,
                            )
                        }
                    },
                    label = "ibis_stack_nav",
                ) { (curStack, depth, curEntries) ->
                    val stackKey = curStack?.dir?.path
                    val stackFrom = remember(stackKey) {
                        if (isPushNav) curStack?.let { vm.stackCellAt[it.dir.path] ?: vm.stackCellAt[it.dir.name] } else null
                    }
                    val leaving = transition.targetState == EnterExitState.PostExit
                    val poppingOut = leaving && vm.stackPath.size < depth
                    val leaveProgress by transition.animateFloat(
                        transitionSpec = { Motion.stackPop() },
                        label = "ibis_stack_leave",
                    ) { st -> if (st == EnterExitState.PostExit) 1f else 0f }
                    val flyOutTarget = stackFrom ?: curStack?.let { vm.stackCellAt[it.dir.path] ?: vm.stackCellAt[it.dir.name] }

                    if (curEntries.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = tr("There is no artwork.\nPress '+' button to create a new artwork."),
                                color = Pc.GallerySize,
                                fontSize = 15.5.sp,
                                textAlign = TextAlign.Center,
                                lineHeight = 22.sp,
                            )
                        }
                    } else {
                        val cols = when {
                            screenWidth >= 1080.dp -> 5
                            screenWidth >= 760.dp -> 4
                            screenWidth >= 500.dp -> 3
                            else -> 2
                        }
                        val curGrid = if (curStack == null) gridState else rememberLazyGridState()
                        SideEffect {
                            if (curStack?.dir == vm.openStack?.dir) {
                                onGridReady(curGrid)
                            }
                        }

                        val densityNow = LocalDensity.current
                        val gridWPx = with(densityNow) { screenWidth.toPx() }.coerceAtLeast(1f)
                        val gridHPx = with(densityNow) { screenHeight.toPx() }.coerceAtLeast(1f)
                        val padXPx = with(densityNow) { 20.dp.toPx() }
                        val gapXPx = with(densityNow) { 18.dp.toPx() }
                        val gapYPx = with(densityNow) { 20.dp.toPx() }
                        val topPadPx = with(densityNow) { (statusTop + 68.dp).toPx() }
                        val cellWPx = ((gridWPx - padXPx * 2f - gapXPx * (cols - 1)) / cols).coerceAtLeast(60f)
                        val cellHPx = cellWPx / 1.12f + with(densityNow) { 46.dp.toPx() }
                        val maxRadialDist = hypot(gridWPx, gridHPx).coerceAtLeast(1f) * 0.72f
                        val radialActive = !portalFrame.settled && curStack == null

                        LazyVerticalGrid(
                            columns = GridCells.Fixed(cols),
                            state = curGrid,
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = 20.dp,
                                top = statusTop + 68.dp,
                                bottom = 28.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            flingBehavior = rememberScrollFling(),
                            overscrollEffect = rememberScrollEdges(),
                            modifier = Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { coords ->
                                    if (curStack?.dir == vm.openStack?.dir) {
                                        dropPlaces.grid = curGrid
                                        dropPlaces.gridAt = coords.positionInRoot()
                                        dropPlaces.gridHeight = coords.size.height.toFloat()
                                    }
                                },
                        ) {
                            gridItemsIndexed(curEntries, key = { _, it -> it.dir.path }) { index, entry ->
                                val radialMod = if (radialActive) {
                                    Modifier.graphicsLayer {
                                        val col = index % cols
                                        val row = index / cols
                                        val estX = padXPx + col * (cellWPx + gapXPx) + cellWPx * 0.5f
                                        val estY = topPadPx + row * (cellHPx + gapYPx) + cellHPx * 0.5f
                                        val dx = estX - portalFrame.centerX
                                        val dy = estY - portalFrame.centerY
                                        val distNorm = (hypot(dx, dy) / maxRadialDist).coerceIn(0f, 1.25f)
                                        val delay = distNorm * 0.18f
                                        val localP = ((portalFrame.zoomProgress - delay) / (1f - delay)).coerceIn(0f, 1f)
                                        val inv = 1f - localP
                                        val rem = inv * inv
                                        val push = (0.30f + 0.24f * distNorm) * rem
                                        val s = 1f + (0.22f + 0.18f * distNorm) * rem
                                        translationX = dx * push
                                        translationY = dy * push
                                        scaleX = s
                                        scaleY = s
                                        val tAlpha = (localP / 0.42f).coerceIn(0f, 1f)
                                        alpha = 0.25f + 0.75f * (tAlpha * tAlpha * (3f - 2f * tAlpha))
                                    }
                                } else {
                                    Modifier
                                }
                                val itemMod = Modifier
                                    .animateItem(fadeInSpec = null, fadeOutSpec = null)
                                    .then(radialMod)
                                    .ibisStackFlyIn(stackFrom, enabled = stackFrom != null)
                                    .ibisStackFlyOut(flyOutTarget) { if (poppingOut) leaveProgress else 0f }

                                Box(itemMod) {
                                    when (entry) {
                                        is Stack -> IbisGalleryStackTile(
                                            vm = vm,
                                            stack = entry,
                                            selecting = selecting,
                                            chosen = entry.dir.name in selected,
                                            dragged = entry.dir.name in draggingDirs,
                                            dropHover = dropOnto == entry.dir.name,
                                            onPlaced = { rect ->
                                                if (!leaving) {
                                                    vm.stackCellAt[entry.dir.path] = rect
                                                    vm.stackCellAt[entry.dir.name] = rect
                                                }
                                            },
                                            onStartDrag = { view, w, h, held ->
                                                val toDrag = if (selecting) {
                                                    val names = (selected + entry.dir.name).toSet()
                                                    curEntries.filter { it.dir.name in names }
                                                } else {
                                                    listOf(entry)
                                                }
                                                val started = if (toDrag.size > 1) {
                                                    startMultiDrag(view, toDrag, vm.store.root, w, h, held)
                                                } else {
                                                    startStackDrag(view, entry, w, h, held)
                                                }
                                                if (started) draggingDirs = toDrag.map { it.dir.name }.toSet()
                                            },
                                            onClick = { onOpenStack(entry) },
                                            onRename = { onRenameStack(entry) },
                                        )
                                        is Artwork -> {
                                            val hiddenForStage = stageFrame.visible && stageArtwork?.dir?.path == entry.dir.path
                                            IbisGalleryArtworkTile(
                                                vm = vm,
                                                artwork = entry,
                                                bytes = sizeByFolder[entry.dir.name] ?: 0L,
                                                selecting = selecting,
                                                chosen = entry.dir.name in selected,
                                                dragged = entry.dir.name in draggingDirs,
                                                dropHover = dropOnto == entry.dir.name,
                                                hiddenForStage = hiddenForStage,
                                                onStartDrag = { view, w, h, held ->
                                                    val toDrag = if (selecting) {
                                                        val names = (selected + entry.dir.name).toSet()
                                                        curEntries.filter { it.dir.name in names }
                                                    } else {
                                                        listOf(entry)
                                                    }
                                                    val started = if (toDrag.size > 1) {
                                                        startMultiDrag(view, toDrag, vm.store.root, w, h, held)
                                                    } else {
                                                        startArtworkDrag(view, entry, vm.store.root, w, h, held)
                                                    }
                                                    if (started) draggingDirs = toDrag.map { it.dir.name }.toSet()
                                                },
                                                onTap = { rect, bmp -> onTapArtwork(entry, rect, bmp) },
                                                onRename = { onRenameArtwork(entry) },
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

        // Layer B: Pure-Rust Zero-Lag Zoom-Morph + Horizontal Swipe Stage Preview Overlay (sibling: acyclic)
        if (stageArtwork != null && stageFrame.visible) {
            val artworksInView = remember(entries) { entries.filterIsInstance<Artwork>() }
            val idx = artworksInView.indexOfFirst { it.dir.path == stageArtwork.dir.path }.coerceAtLeast(0)
            IbisZoomMorphStageOverlay(
                vm = vm,
                artwork = stageArtwork,
                bytes = sizeByFolder[stageArtwork.dir.name] ?: 0L,
                stageFrame = stageFrame,
                initialThumb = stageInitialThumb,
                backdropLayer = galleryLayer,
                backdropOrigin = liveGalleryOrigin,
                backdropTick = galleryTick,
                hostZoomScale = hostZoomScale,
                canPrev = idx > 0,
                canNext = idx < artworksInView.lastIndex,
                onPrev = { artworksInView.getOrNull(idx - 1)?.let(onSwitchStageArtwork) },
                onNext = { artworksInView.getOrNull(idx + 1)?.let(onSwitchStageArtwork) },
                onEdit = { onQuickOpenArtwork(stageArtwork) },
                onRename = { onRenameArtwork(stageArtwork) },
                onClose = onCloseStage,
            )
        }

        // Layer C: Floating Monochromatic Liquid Glass Top Bar (also acts as < Back drop target to take out of stack)
        IbisFloatingTopBar(
            statusTop = statusTop,
            backdropLayer = galleryLayer,
            backdropOrigin = liveGalleryOrigin,
            backdropTick = galleryTick,
            hostZoomScale = hostZoomScale,
            left = {
                Box(
                    Modifier
                        .onGloballyPositioned { dropPlaces.back = it.boundsInRoot() }
                        .then(
                            if (backLit) Modifier.clip(CircleShape).background(accent.copy(alpha = 0.28f)) else Modifier,
                        ),
                ) {
                    IbisBackPill(
                        label = if (stageOpen) tr("Gallery") else tr("Back"),
                        onClick = onBack,
                    )
                }
            },
            title = "$folderName ($totalCount)",
            right = {
                if (selecting) {
                    val anySel = selected.isNotEmpty()
                    IbisBarTextButton(tr("Stack"), enabled = selected.size >= 2, onClick = onSelectStack)
                    IbisBarTextButton(tr("Duplicate"), enabled = anySel, onClick = onSelectDuplicate)
                    IbisBarTextButton(
                        tr("Share"),
                        enabled = anySel,
                        modifier = Modifier.registerMorphAnchor("ibis_share", corner = 14.dp),
                        onClick = onShare,
                    )
                    IbisBarTextButton(tr("Delete"), enabled = anySel, tint = Pc.MenuDanger, onClick = onSelectDelete)
                    IbisBarTextButton(tr("Done"), tint = accent, bold = true, onClick = onToggleSelect)
                } else {
                    IbisBarIconButton(
                        icon = PcIcons.Add,
                        contentDescription = tr("New canvas"),
                        tint = accent,
                        modifier = Modifier.registerMorphAnchor("ibis_new", corner = 18.dp),
                        onClick = onOpenNewCanvas,
                    )
                    IbisBarIconButton(
                        icon = PcIcons.InfoAbout,
                        contentDescription = if (stageOpen) tr("Project Information") else tr("Folder Information"),
                        tint = if (folderInfoOpen) accent else titleInk,
                        modifier = Modifier.registerMorphAnchor("ibis_info", corner = 18.dp),
                        onClick = onToggleFolderInfo,
                    )
                    if (stageOpen && stageArtwork != null) {
                        IbisBarIconButton(
                            icon = PcIcons.ShareOut,
                            contentDescription = tr("Share"),
                            tint = titleInk,
                            modifier = Modifier.registerMorphAnchor("ibis_share", corner = 18.dp),
                            onClick = onShare,
                        )
                    }
                    IbisBarIconButton(
                        icon = PcIcons.More,
                        contentDescription = tr("More"),
                        tint = titleInk,
                        modifier = Modifier.registerMorphAnchor("ibis_more", corner = 18.dp),
                        onClick = onToggleMore,
                    )
                    IbisBarTextButton(
                        label = tr("Select"),
                        enabled = totalCount > 0,
                        tint = if (totalCount > 0) titleInk else Pc.Disabled,
                        onClick = onToggleSelect,
                    )
                    IbisBarTextButton(
                        label = tr("Edit"),
                        enabled = hasArtwork,
                        tint = if (hasArtwork) accent else Pc.Disabled,
                        bold = stageOpen,
                        onClick = onEditFocused,
                    )
                }
            },
        )
    }
}

@Composable
private fun IbisZoomMorphStageOverlay(
    vm: CanvasViewModel,
    artwork: Artwork,
    bytes: Long,
    stageFrame: RustIbisStageFrame,
    initialThumb: ImageBitmap?,
    backdropLayer: GraphicsLayer,
    backdropOrigin: () -> Offset,
    backdropTick: () -> Int,
    hostZoomScale: () -> Float,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onClose: () -> Unit,
) {
    val density = LocalDensity.current
    val isLight = Pc.light
    val inFlight = vm.isFolderInFlight(artwork.dir.name)
    val visKey = "${vm.openStack?.dir?.path.orEmpty()}|${artwork.dir.name}"
    DisposableEffect(visKey) {
        vm.visibleThumbKeys.add(visKey)
        onDispose { vm.visibleThumbKeys.remove(visKey) }
    }

    // Pure-Rust spring for horizontal swipe-to-switch-project in Stage Preview
    val swipeSpring = remember { RustScalarSpring(0f, 0.30f, 0.86f) }
    var swipeOffsetPx by remember { mutableFloatStateOf(0f) }
    var swipeDragging by remember { mutableStateOf(false) }
    var swipeSettleTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(swipeSettleTick, swipeDragging) {
        if (swipeDragging) return@LaunchedEffect
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (pace <= 0.01f) {
            swipeOffsetPx = swipeSpring.snap(0f)
            return@LaunchedEffect
        }
        var st = swipeSpring.setTarget(0f)
        swipeOffsetPx = st.value
        if (!st.moving) return@LaunchedEffect
        val paceDiv = pace.coerceIn(0.25f, 4f)
        var lastNs = withFrameNanos { it }
        while (!swipeDragging) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f / paceDiv).coerceIn(0.001f, 0.033f)
            lastNs = nowNs
            st = swipeSpring.step(dt)
            swipeOffsetPx = st.value
            if (!st.moving) break
        }
    }

    // Zero-lag Frame 0: render cached/thumbnail bitmap immediately, upgrade to sharp 1600px ONLY after morph settles!
    val immediateBmp = remember(artwork.dir.path, vm.galleryVersion, initialThumb) {
        initialThumb
            ?: PreviewCache.peekMem(artwork)
            ?: peekShownThumbnail(artwork.thumbnail.path)
            ?: vm.cachedGalleryThumbnail(artwork)
    }
    var sharpBmp by remember(artwork.dir.path, vm.galleryVersion) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(artwork.dir.path, vm.galleryVersion, stageFrame.settled) {
        if (!stageFrame.settled) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            PreviewCache.loadOrBuild(artwork, 1600)
                ?: PreviewCache.readDisk(artwork, 1600)
                ?: BitmapFactory.decodeFile(artwork.thumbnail.path)?.asImageBitmap()
        }
        if (loaded != null) {
            vm.cacheGalleryThumbnail(artwork, loaded)
            sharpBmp = loaded
        }
    }

    val shownBmp = sharpBmp ?: immediateBmp
    val dateText = remember(artwork.modified) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(artwork.modified))
    }

    val cardW = (stageFrame.right - stageFrame.left).coerceAtLeast(2f)
    val cardH = (stageFrame.bottom - stageFrame.top).coerceAtLeast(2f)

    fun triggerSwipeSwitch(dirNext: Boolean) {
        if (dirNext && canNext) {
            onNext()
            swipeOffsetPx = swipeSpring.snap(cardW * 0.52f)
            swipeSettleTick++
        } else if (!dirNext && canPrev) {
            onPrev()
            swipeOffsetPx = swipeSpring.snap(-cardW * 0.52f)
            swipeSettleTick++
        }
    }

    val swipeMod = if (stageFrame.settled) {
        Modifier.pointerInput(artwork.dir.path, canPrev, canNext, cardW) {
            detectHorizontalDragGestures(
                onDragStart = { swipeDragging = true },
                onDragCancel = {
                    swipeDragging = false
                    swipeSpring.snap(swipeOffsetPx)
                    swipeSettleTick++
                },
                onDragEnd = {
                    swipeDragging = false
                    val threshold = (cardW * 0.20f).coerceIn(with(density) { 56.dp.toPx() }, with(density) { 160.dp.toPx() })
                    when {
                        swipeOffsetPx < -threshold && canNext -> {
                            onNext()
                            swipeOffsetPx = swipeSpring.snap(cardW * 0.58f)
                        }
                        swipeOffsetPx > threshold && canPrev -> {
                            onPrev()
                            swipeOffsetPx = swipeSpring.snap(-cardW * 0.58f)
                        }
                        else -> swipeSpring.snap(swipeOffsetPx)
                    }
                    swipeSettleTick++
                },
                onHorizontalDrag = { change, amount ->
                    change.consume()
                    val nextVal = swipeOffsetPx + amount
                    val resist = if ((nextVal > 0f && !canPrev) || (nextVal < 0f && !canNext)) 0.24f else 1f
                    swipeOffsetPx += amount * resist
                },
            )
        }
    } else {
        Modifier
    }

    Box(Modifier.fillMaxSize().then(swipeMod)) {
        // Pure monochrome scrim behind morphing card (tap outside to zoom-morph back to grid)
        Box(
            Modifier
                .fillMaxSize()
                .background(if (isLight) Color(0xFFF0F0F0).copy(alpha = stageFrame.bgDim * 0.68f) else Color.Black.copy(alpha = stageFrame.bgDim * 0.72f))
                .pointerInput(onClose) { detectTapGestures { onClose() } },
        )

        // Pure-Rust Zoom-Morphing & Swipeable 3D Artwork Card
        val cornerDp = with(density) { stageFrame.cornerPx.toDp() }
        val cardShape = SmoothRoundedCornerShape(cornerDp)
        val swipeFrac = (swipeOffsetPx / cardW.coerceAtLeast(1f)).coerceIn(-1.2f, 1.2f)

        Box(
            Modifier
                .offset { IntOffset(stageFrame.left.roundToInt(), stageFrame.top.roundToInt()) }
                .size(with(density) { cardW.toDp() }, with(density) { cardH.toDp() })
                .graphicsLayer {
                    alpha = if (inFlight) 0f else (1f - kotlin.math.abs(swipeFrac) * 0.24f).coerceIn(0.45f, 1f)
                    translationX = swipeOffsetPx
                    val sc = 1f - kotlin.math.abs(swipeFrac) * 0.055f
                    scaleX = sc
                    scaleY = sc
                    rotationX = stageFrame.rotX
                    rotationY = stageFrame.rotY + swipeFrac * 7.5f
                    cameraDistance = 14f * this.density
                }
                .onGloballyPositioned { coords ->
                    if (stageFrame.settled && kotlin.math.abs(swipeOffsetPx) < 1f) {
                        val rect = coords.boundsInWindow()
                        vm.thumbBoxAt[artwork.dir.name] = rect
                        vm.thumbAt[artwork.dir.name] = fittedIn(rect, artwork.ratio)
                    }
                }
                .shadow(22.dp, cardShape, ambientColor = Color.Black.copy(alpha = 0.28f), spotColor = Color.Black.copy(alpha = 0.42f))
                .clip(cardShape)
                .background(if (isLight) Color.White else Color(0xFF1A1A1A))
                .border(0.85.dp, if (isLight) Color(0x20000000) else Color(0x26FFFFFF), cardShape)
                .clickable(enabled = stageFrame.settled, onClick = onEdit),
            contentAlignment = Alignment.Center,
        ) {
            if (shownBmp != null) {
                Image(
                    bitmap = shownBmp,
                    contentDescription = artwork.name,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Medium,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Prev / Next floating Liquid Glass pills
        val uiA = stageFrame.uiAlpha
        if (uiA > 0.02f) {
            if (canPrev) {
                IbisLiquidGlassPill(
                    backdropLayer = backdropLayer,
                    backdropOrigin = backdropOrigin,
                    backdropTick = backdropTick,
                    hostZoomScale = hostZoomScale,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 18.dp)
                        .size(44.dp)
                        .graphicsLayer { alpha = uiA },
                    onClick = { triggerSwipeSwitch(dirNext = false) },
                ) {
                    Icon(PcIcons.ChevronLeft, contentDescription = null, tint = Pc.GalleryTitle, modifier = Modifier.size(20.dp))
                }
            }
            if (canNext) {
                IbisLiquidGlassPill(
                    backdropLayer = backdropLayer,
                    backdropOrigin = backdropOrigin,
                    backdropTick = backdropTick,
                    hostZoomScale = hostZoomScale,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 18.dp)
                        .size(44.dp)
                        .graphicsLayer { alpha = uiA },
                    onClick = { triggerSwipeSwitch(dirNext = true) },
                ) {
                    Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.GalleryTitle, modifier = Modifier.size(20.dp))
                }
            }

            // Floating Liquid Glass Stage Footer Bar (Title · Dimensions · Storage · Edit)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .widthIn(max = 660.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = uiA
                        translationY = (1f - uiA) * 18f * this.density
                    },
            ) {
                IbisLiquidGlassSurface(
                    corner = 22.dp,
                    backdropLayer = backdropLayer,
                    backdropOrigin = backdropOrigin,
                    backdropTick = backdropTick,
                    hostZoomScale = hostZoomScale,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(SmoothRoundedCornerShape(10.dp))
                                .clickable(onClick = onRename)
                                .padding(end = 12.dp),
                        ) {
                            Text(
                                text = artwork.name,
                                color = Pc.GalleryTitle,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${artwork.width} × ${artwork.height} px  ·  ${formatPro6Bytes(bytes)}  ·  $dateText",
                                color = Pc.GallerySize,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            Modifier
                                .clip(SmoothRoundedCornerShape(14.dp))
                                .background(Pc.Accent)
                                .clickable(onClick = onEdit)
                                .padding(horizontal = 22.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(tr("Edit"), color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IbisGalleryArtworkTile(
    vm: CanvasViewModel,
    artwork: Artwork,
    bytes: Long,
    selecting: Boolean,
    chosen: Boolean,
    dragged: Boolean,
    dropHover: Boolean,
    hiddenForStage: Boolean,
    onStartDrag: (android.view.View, Int, Int, Point) -> Unit,
    onTap: (Rect?, ImageBitmap?) -> Unit,
    onRename: () -> Unit,
) {
    val isLight = Pc.light
    val view = LocalView.current
    val cellScope = rememberCoroutineScope()
    val inFlight = vm.isFolderInFlight(artwork.dir.name)
    val visKey = "${vm.openStack?.dir?.path.orEmpty()}|${artwork.dir.name}"
    DisposableEffect(visKey) {
        vm.visibleThumbKeys.add(visKey)
        onDispose { vm.visibleThumbKeys.remove(visKey) }
    }

    val lift = remember { Animatable(1f) }
    val faint by animateFloatAsState(if (dragged) 0.28f else 1f, Motion.artworkLift(), label = "ibis_dragged")
    var tileRect by remember { mutableStateOf<Rect?>(null) }
    var loadedBmp by remember(artwork.dir.path, vm.galleryVersion) {
        mutableStateOf(
            peekShownThumbnail(artwork.thumbnail.path)
                ?: vm.cachedGalleryThumbnail(artwork)
                ?: PreviewCache.peekMem(artwork),
        )
    }

    val shape = SmoothRoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = faint
                scaleX = lift.value
                scaleY = lift.value
            }
            .pointerInput(artwork.dir.path, selecting, chosen) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val pressJob = cellScope.launch {
                        kotlinx.coroutines.delay(Motion.ARTWORK_PRESS_DELAY_MS)
                        lift.animateTo(Motion.ARTWORK_PRESSED, Motion.artworkPress())
                    }
                    try {
                        var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        var moved = false
                        val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (up == null && !moved) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) {
                                    up = c
                                } else if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    moved = true
                                }
                            }
                            false
                        } ?: true

                        if (moved) return@awaitEachGesture
                        if (!held) {
                            up?.let {
                                it.consume()
                                onTap(tileRect, loadedBmp)
                            }
                            return@awaitEachGesture
                        }

                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        cellScope.launch { lift.animateTo(Motion.ARTWORK_LIFTED, Motion.artworkLift()) }
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                val rect = tileRect
                                val w = ((rect?.width ?: size.width.toFloat()) * Motion.ARTWORK_LIFTED).toInt().coerceAtLeast(48)
                                val h = ((rect?.height ?: size.width.toFloat()) * Motion.ARTWORK_LIFTED).toInt().coerceAtLeast(48)
                                val hx = (c.position.x * Motion.ARTWORK_LIFTED).toInt().coerceIn(0, w)
                                val hy = (c.position.y * Motion.ARTWORK_LIFTED).toInt().coerceIn(0, h)
                                onStartDrag(view, w, h, Point(hx, hy))
                                break
                            }
                        }
                    } finally {
                        pressJob.cancel()
                        cellScope.launch { lift.animateTo(1f, Motion.artworkDrop()) }
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.12f)
                .graphicsLayer { alpha = if (inFlight || hiddenForStage) 0f else 1f }
                .onGloballyPositioned { coords ->
                    val rect = coords.boundsInWindow()
                    tileRect = rect
                    if (!hiddenForStage) {
                        vm.thumbBoxAt[artwork.dir.name] = rect
                        vm.thumbAt[artwork.dir.name] = fittedIn(rect, artwork.ratio)
                    }
                }
                .clip(shape)
                .background(if (isLight) Color(0x12000000) else Color(0x14FFFFFF))
                .then(
                    when {
                        dropHover -> Modifier.border(2.8.dp, Pc.Accent, shape)
                        chosen -> Modifier.border(2.5.dp, Pc.Accent, shape)
                        else -> Modifier.border(0.75.dp, if (isLight) Color(0x14000000) else Color(0x1CFFFFFF), shape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            IbisArtworkThumbImage(
                vm = vm,
                artwork = artwork,
                modifier = Modifier.fillMaxSize(),
                onLoaded = { loadedBmp = it },
            )
            if (dropHover) {
                Box(Modifier.matchParentSize().background(Pc.Accent.copy(alpha = 0.22f)))
            }
            if (selecting) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (chosen) Pc.Accent else Color(0x66000000))
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (chosen) {
                        Icon(PcIcons.Tick, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = artwork.name,
            color = Pc.GalleryTitle,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(SmoothRoundedCornerShape(6.dp))
                .clickable(enabled = !selecting, onClick = onRename)
                .padding(horizontal = 4.dp),
        )
        Text(
            text = "${artwork.width} × ${artwork.height}" + if (bytes > 0L) " · ${formatPro6Bytes(bytes)}" else "",
            color = Pc.GallerySize,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IbisGalleryStackTile(
    vm: CanvasViewModel,
    stack: Stack,
    selecting: Boolean,
    chosen: Boolean,
    dragged: Boolean,
    dropHover: Boolean,
    onPlaced: (Rect) -> Unit,
    onStartDrag: (android.view.View, Int, Int, Point) -> Unit,
    onClick: () -> Unit,
    onRename: () -> Unit,
) {
    val isLight = Pc.light
    val view = LocalView.current
    val cellScope = rememberCoroutineScope()
    val lift = remember { Animatable(1f) }
    val faint by animateFloatAsState(if (dragged) 0.28f else 1f, Motion.artworkLift(), label = "ibis_stack_dragged")
    var tileRect by remember { mutableStateOf<Rect?>(null) }

    val outerShape = SmoothRoundedCornerShape(16.dp)
    val sheetShape = SmoothRoundedCornerShape(8.dp)
    val outerFill = if (isLight) Color(0xFFE4E4E4) else Color(0xFF1A1A1A)
    val outerBorder = if (isLight) Color(0x28000000) else Color(0x2EFFFFFF)
    val backSheetFill = if (isLight) Color(0xFFC8C8C8) else Color(0xFF282828)
    val backSheetEdge = if (isLight) Color(0xFF9C9C9C) else Color(0xFF4F4F4F)
    val midSheetFill = if (isLight) Color(0xFFD6D6D6) else Color(0xFF333333)
    val midSheetEdge = if (isLight) Color(0xFFAAAAAA) else Color(0xFF636363)
    val frontEdge = if (isLight) Color(0xFF8C8C8C) else Color(0xFF787878)
    val cover = stack.artworks.firstOrNull()

    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = faint
                scaleX = lift.value
                scaleY = lift.value
            }
            .pointerInput(stack.dir.path, selecting, chosen) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val pressJob = cellScope.launch {
                        kotlinx.coroutines.delay(Motion.ARTWORK_PRESS_DELAY_MS)
                        lift.animateTo(Motion.ARTWORK_PRESSED, Motion.artworkPress())
                    }
                    try {
                        var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        var moved = false
                        val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (up == null && !moved) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) {
                                    up = c
                                } else if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    moved = true
                                }
                            }
                            false
                        } ?: true

                        if (moved) return@awaitEachGesture
                        if (!held) {
                            up?.let {
                                it.consume()
                                onClick()
                            }
                            return@awaitEachGesture
                        }

                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        cellScope.launch { lift.animateTo(Motion.ARTWORK_LIFTED, Motion.artworkLift()) }
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                val rect = tileRect
                                val w = ((rect?.width ?: size.width.toFloat()) * Motion.ARTWORK_LIFTED).toInt().coerceAtLeast(48)
                                val h = ((rect?.height ?: size.width.toFloat()) * Motion.ARTWORK_LIFTED).toInt().coerceAtLeast(48)
                                val hx = (c.position.x * Motion.ARTWORK_LIFTED).toInt().coerceIn(0, w)
                                val hy = (c.position.y * Motion.ARTWORK_LIFTED).toInt().coerceIn(0, h)
                                onStartDrag(view, w, h, Point(hx, hy))
                                break
                            }
                        }
                    } finally {
                        pressJob.cancel()
                        cellScope.launch { lift.animateTo(1f, Motion.artworkDrop()) }
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // ibisPaint-inspired stacked folder card in pure ProCraft monochrome palette
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.12f)
                .onGloballyPositioned { coords ->
                    val rect = coords.boundsInWindow()
                    tileRect = rect
                    onPlaced(rect)
                }
                .clip(outerShape)
                .background(outerFill)
                .then(
                    when {
                        dropHover -> Modifier.border(2.8.dp, Pc.Accent, outerShape)
                        chosen -> Modifier.border(2.5.dp, Pc.Accent, outerShape)
                        else -> Modifier.border(1.dp, outerBorder, outerShape)
                    },
                )
                .padding(10.dp),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, top = 10.dp)
                    .clip(sheetShape)
                    .background(backSheetFill)
                    .border(1.dp, backSheetEdge, sheetShape),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = 5.dp, top = 5.dp, end = 5.dp, bottom = 5.dp)
                    .clip(sheetShape)
                    .background(midSheetFill)
                    .border(1.dp, midSheetEdge, sheetShape),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(end = 10.dp, bottom = 10.dp)
                    .shadow(4.dp, sheetShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.35f))
                    .clip(sheetShape)
                    .background(if (isLight) Color.White else Color(0xFF121212))
                    .border(1.dp, frontEdge, sheetShape),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    IbisArtworkThumbImage(
                        vm = vm,
                        artwork = cover,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(PcIcons.Folder, contentDescription = null, tint = Pc.GallerySize, modifier = Modifier.size(34.dp))
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(SmoothRoundedCornerShape(8.dp))
                        .background(if (isLight) Color(0xCC1C1C1C) else Color(0xCC000000))
                        .border(0.75.dp, Color(0x33FFFFFF), SmoothRoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("${stack.artworks.size}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (dropHover) {
                Box(Modifier.matchParentSize().clip(outerShape).background(Pc.Accent.copy(alpha = 0.20f)))
            }
            if (selecting) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (chosen) Pc.Accent else Color(0x66000000))
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (chosen) {
                        Icon(PcIcons.Tick, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = stack.name,
            color = Pc.GalleryTitle,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(SmoothRoundedCornerShape(6.dp))
                .clickable(enabled = !selecting, onClick = onRename)
                .padding(horizontal = 4.dp),
        )
        Text(
            text = "${stack.artworks.size} ${tr("Artworks")}",
            color = Pc.GallerySize,
            fontSize = 11.5.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun IbisArtworkThumbImage(
    vm: CanvasViewModel,
    artwork: Artwork,
    modifier: Modifier = Modifier,
    onLoaded: ((ImageBitmap) -> Unit)? = null,
) {
    val cached = remember(artwork.dir.path, vm.galleryVersion) {
        peekShownThumbnail(artwork.thumbnail.path)
            ?: vm.cachedGalleryThumbnail(artwork)
            ?: PreviewCache.peekMem(artwork)
    }
    val bmp by produceState<ImageBitmap?>(cached, artwork.dir.path, vm.galleryVersion) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(artwork.thumbnail.path)?.asImageBitmap()
                    ?: PreviewCache.readDisk(artwork, 512)
            }
            if (loaded != null) {
                vm.cacheGalleryThumbnail(artwork, loaded)
                value = loaded
            }
        }
    }
    val folderPreview = remember(artwork.dir.path, vm.galleryVersion) { peekArtboardFolderPreview(artwork.dir) }
    val img = bmp ?: folderPreview?.tiles?.firstOrNull()
    SideEffect { if (img != null) onLoaded?.invoke(img) }
    if (img != null) {
        Image(
            bitmap = img,
            contentDescription = artwork.name,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            modifier = modifier,
        )
    }
}

// =========================================================================
// 3. IbisCraft Photos Screen (Existing Local Gallery Browser + Floating Liquid Glass Top Bar)
// =========================================================================

@Composable
private fun IbisCraftPhotosScreen(
    statusTop: Dp,
    screenWidth: Dp,
    searchQuery: String,
    hostZoomScale: () -> Float,
    onBack: () -> Unit,
    onPickPhoto: (android.net.Uri) -> Unit,
    onPickPhotos: (List<android.net.Uri>) -> Unit,
    onOpenSystemPicker: () -> Unit,
    onGridReady: (LazyGridState) -> Unit,
) {
    val photosLayer = rememberGraphicsLayer()
    val photosCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var photosOrigin by remember { mutableStateOf(Offset.Zero) }
    var photosGrid by remember { mutableStateOf<LazyGridState?>(null) }
    var photoPreviewOpen by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Pc.GalleryBackground)) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { photosCoordsRef[0] = it; photosOrigin = it.positionInWindow() }
                .drawWithContent {
                    if (!Pc.disableLiquidGlass && !photoPreviewOpen) {
                        photosLayer.record {
                            drawRect(Pc.GalleryBackground)
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(photosLayer)
                    } else {
                        drawContent()
                    }
                },
        ) {
            GalleryMediaBrowserView(
                searchQuery = searchQuery,
                topPadding = statusTop + 68.dp,
                previewTopPadding = statusTop,
                screenWidth = screenWidth,
                onPickPhoto = onPickPhoto,
                onPickPhotos = onPickPhotos,
                onOpenSystemPicker = onOpenSystemPicker,
                onPreviewChanged = { photoPreviewOpen = it },
                onGridReady = {
                    photosGrid = it
                    onGridReady(it)
                },
            )
        }
        if (!photoPreviewOpen) {
            IbisFloatingTopBar(
                statusTop = statusTop,
                backdropLayer = photosLayer,
                backdropOrigin = { photosCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: photosOrigin },
                backdropTick = {
                    val g = photosGrid
                    if (g != null) (g.firstVisibleItemIndex * 100_000) + g.firstVisibleItemScrollOffset else 0
                },
                hostZoomScale = hostZoomScale,
                left = { IbisBackPill(onClick = onBack) },
                title = tr("Photos"),
                right = {
                    IbisBarTextButton(label = tr("Browse Files"), tint = Pc.Accent, onClick = onOpenSystemPicker)
                },
            )
        }
    }
}

// =========================================================================
// 4. Popup & Modal Contents (Monochromatic, rendered inside Pure-Rust Liquid Glass Morph)
// =========================================================================

@Composable
private fun IbisNewCanvasContent(
    vm: CanvasViewModel,
    onDismiss: () -> Unit,
    onImportPicture: () -> Unit,
    onImportFile: () -> Unit,
    onCreateSize: (Int, Int) -> Unit,
    onPickPreset: (CanvasPreset) -> Unit,
    onClipboard: () -> Unit,
) {
    val root = LocalView.current.rootView
    val screenW = root.width.coerceAtLeast(1)
    val screenH = root.height.coerceAtLeast(1)
    var customW by remember { mutableStateOf("2048") }
    var customH by remember { mutableStateOf("2048") }
    val isLight = Pc.light

    Column(Modifier.width(340.dp).heightIn(max = 560.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr("New Canvas"), color = Pc.GalleryTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (isLight) Color(0x14000000) else Color(0x1FFFFFFF))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(PcIcons.Cross, contentDescription = tr("Close"), tint = Pc.GalleryTitle, modifier = Modifier.size(14.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(0.75.dp).background(Pc.Divider))

        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            flingBehavior = rememberScrollFling(),
            overscrollEffect = rememberScrollEdges(),
        ) {
            item { IbisMenuRow(PcIcons.SourcePhoto, tr("Import Picture"), null, onClick = onImportPicture) }
            item { IbisMenuRow(PcIcons.TabImport, tr("Import File"), null, onClick = onImportFile) }
            if (vm.clipboardPicture != null) {
                item { IbisMenuRow(PcIcons.PasteDown, tr("From Clipboard"), null, onClick = onClipboard) }
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    tr("Custom Size"),
                    color = Pc.GallerySize,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(SmoothRoundedCornerShape(14.dp))
                        .background(if (isLight) Color(0x0E000000) else Color(0x12FFFFFF))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IbisDimField(customW, { customW = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f))
                    Text("×", color = Pc.GallerySize, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    IbisDimField(customH, { customH = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(SmoothRoundedCornerShape(10.dp))
                            .background(Pc.Accent)
                            .clickable {
                                val w = (customW.toIntOrNull() ?: 2048).coerceIn(64, 16384)
                                val h = (customH.toIntOrNull() ?: 2048).coerceIn(64, 16384)
                                onCreateSize(w, h)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(tr("OK"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            item {
                IbisMenuRow(PcIcons.FitCanvas, tr("Screen Size"), "$screenW × $screenH") { onCreateSize(screenW, screenH) }
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    tr("Illustration & Print"),
                    color = Pc.GallerySize,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            items(IBIS_QUICK_PRESETS.size) { i ->
                val q = IBIS_QUICK_PRESETS[i]
                IbisMenuRow(null, q.title, q.subtitle) { onCreateSize(q.width, q.height) }
            }
            if (vm.canvasPresets.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr("Saved Presets"),
                        color = Pc.GallerySize,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                items(vm.canvasPresets.size) { i ->
                    val p = vm.canvasPresets[i]
                    IbisMenuRow(null, p.name, p.label) { onPickPreset(p) }
                }
            }
        }
    }
}

@Composable
private fun IbisMoreMenuContent(
    focusedArtwork: Artwork?,
    onDelete: (Artwork) -> Unit,
    onDuplicate: (Artwork) -> Unit,
    onRename: (Artwork) -> Unit,
    onSaveImage: (Artwork) -> Unit,
    onSaveTimelapse: (Artwork) -> Unit,
    onOpenStorage: () -> Unit,
    onRecover: () -> Unit,
) {
    Column(Modifier.width(276.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = tr("Please select"),
            color = Pc.GallerySize,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
        if (focusedArtwork != null) {
            IbisMenuRow(null, tr("Delete"), null, labelColor = Pc.MenuDanger) { onDelete(focusedArtwork) }
            IbisMenuRow(null, tr("Duplicate"), null) { onDuplicate(focusedArtwork) }
            IbisMenuRow(null, tr("Rename"), null) { onRename(focusedArtwork) }
            IbisMenuRow(null, tr("Save Image (PNG / JPEG / PSD)"), null) { onSaveImage(focusedArtwork) }
            IbisMenuRow(null, tr("Save Time-lapse Video (MP4)"), null) { onSaveTimelapse(focusedArtwork) }
            Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(0.75.dp).background(Pc.Divider))
        }
        IbisMenuRow(null, tr("App Storage & Backup"), null, onClick = onOpenStorage)
        IbisMenuRow(null, tr("Gallery Recovery"), null, onClick = onRecover)
    }
}

@Composable
private fun IbisShareFormatContent(
    count: Int,
    onPickFormat: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val formats = listOf("PNG", "JPEG", "PSD", "PDF", "ProCraft", "MP4")
    Column(Modifier.width(296.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (count > 1) tr("Export {0} Artworks", count) else tr("Save / Share Image"),
                color = Pc.GalleryTitle,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Icon(PcIcons.Cross, contentDescription = tr("Close"), tint = Pc.GallerySize, modifier = Modifier.size(18.dp).clickable(onClick = onDismiss))
        }
        Box(Modifier.fillMaxWidth().height(0.75.dp).background(Pc.Divider))
        for (fmt in formats) {
            IbisMenuRow(null, fmt, null) { onPickFormat(fmt) }
        }
    }
}

@Composable
private fun IbisSettingsContent(
    vm: CanvasViewModel,
    onDismiss: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenAdvancedSettings: () -> Unit,
    onShareLog: () -> Unit,
) {
    val isLight = Pc.light
    val titleInk = Pc.GalleryTitle
    val mutedInk = Pc.GallerySize
    val accent = Pc.Accent

    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().heightIn(max = 640.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr("Settings"), color = titleInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (isLight) Color(0x14000000) else Color(0x1FFFFFFF))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(PcIcons.Cross, contentDescription = tr("Close"), tint = titleInk, modifier = Modifier.size(16.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(0.75.dp).background(Pc.Divider))

        var pressurePage by remember { mutableStateOf(false) }
        BackHandler(enabled = pressurePage) { pressurePage = false }
        if (pressurePage) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .kineticVerticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(SmoothRoundedCornerShape(12.dp))
                        .clickable { pressurePage = false }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(PcIcons.ChevronLeft, contentDescription = tr("Back"), tint = accent, modifier = Modifier.size(18.dp))
                    Text(tr("Pressure & Smoothing"), color = titleInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                PressureSmoothingSection(vm)
            }
        } else {
        Column(
            Modifier
                .fillMaxWidth()
                .kineticVerticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IbisSettingsSectionLabel(tr("Interface"))
            IbisSettingsGroup {
                Column(Modifier.padding(14.dp)) {
                    Text(tr("App Interface"), color = titleInk, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(SmoothRoundedCornerShape(14.dp))
                            .background(if (isLight) Color(0x12000000) else Color(0x18FFFFFF))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        InterfaceSwitch.CHOICES.forEachIndexed { idx, name ->
                            val active = (idx == InterfaceSwitch.IBISCRAFT_ROW && vm.bottomInterface) ||
                                (idx == InterfaceSwitch.FULL_ROW && !vm.bottomInterface)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(SmoothRoundedCornerShape(10.dp))
                                    .background(if (active) accent else Color.Transparent)
                                    .clickable {
                                        when (idx) {
                                            InterfaceSwitch.POCKET_ROW -> {
                                                onDismiss()
                                                val to = vm.switchToPhone
                                                if (to != null) vm.leaveForSwitch(to)
                                            }
                                            InterfaceSwitch.FULL_ROW -> {
                                                onDismiss()
                                                vm.changeBottomInterface(false)
                                            }
                                            InterfaceSwitch.IBISCRAFT_ROW -> vm.changeBottomInterface(true)
                                        }
                                    }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = name,
                                    color = if (active) Color.White else titleInk,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                IbisSettingsDivider()
                IbisSettingsToggleRow(tr("Light interface"), vm.lightInterface) { vm.changeLightInterface(it) }
                IbisSettingsDivider()
                IbisSettingsToggleRow(tr("Disable Liquid Glass"), vm.disableLiquidGlass) { vm.changeDisableLiquidGlass(it) }
                IbisSettingsDivider()
                IbisSettingsToggleRow(tr("Right-hand interface"), vm.rightHanded) { vm.changeRightHanded(it) }
            }

            IbisSettingsSectionLabel(tr("Gesture & Brush"))
            IbisSettingsGroup {
                IbisSettingsNavRow(tr("Gesture controls"), null) {
                    onDismiss()
                    vm.gestureControlsOpen = true
                }
                if (vm.bottomInterface) {
                    IbisSettingsDivider()
                    IbisSettingsNavRow(tr("Pressure & Smoothing"), null) {
                        pressurePage = true
                    }
                }
                IbisSettingsDivider()
                IbisSettingsToggleRow(tr("Brush cursor"), vm.brushCursorOn) { vm.changeBrushCursor(it) }
                IbisSettingsDivider()
                IbisSettingsNavRow(tr("Brush scaling"), if (vm.brushOnScreen) tr("Screen") else tr("Canvas")) {
                    vm.changeBrushScaling(!vm.brushOnScreen)
                }
                IbisSettingsDivider()
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(tr("Rapid undo delay"), color = titleInk, fontSize = 15.sp)
                        Text("%.2fs".format(vm.rapidUndoDelay), color = mutedInk, fontSize = 13.5.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    val frac = ((vm.rapidUndoDelay - CanvasViewModel.RAPID_UNDO_MIN_S) /
                        (CanvasViewModel.RAPID_UNDO_MAX_S - CanvasViewModel.RAPID_UNDO_MIN_S)).coerceIn(0f, 1f)
                    Pro6IosSlider(
                        value = frac,
                        onValueChange = { f ->
                            vm.changeRapidUndoDelay(
                                CanvasViewModel.RAPID_UNDO_MIN_S +
                                    f * (CanvasViewModel.RAPID_UNDO_MAX_S - CanvasViewModel.RAPID_UNDO_MIN_S),
                            )
                        },
                        valueRange = 0f..1f,
                        onValueChangeFinished = {},
                    )
                }
            }

            IbisSettingsSectionLabel(tr("Storage & System"))
            IbisSettingsGroup {
                IbisSettingsNavRow(tr("App Storage & Backup"), null, onClick = onOpenStorage)
                IbisSettingsDivider()
                IbisSettingsNavRow(tr("Advanced settings"), null, onClick = onOpenAdvancedSettings)
                IbisSettingsDivider()
                IbisSettingsNavRow(tr("Share log"), null, labelColor = accent, onClick = onShareLog)
            }
        }
        }
    }
}

// =========================================================================
// 5. Core Pure-Rust Morph Popup + Real Monochromatic Liquid Glass Surfaces
// =========================================================================

@Composable
private fun IbisRustMorphPopup(
    expanded: Boolean,
    anchorId: String?,
    origin: TransformOrigin,
    corner: Dp,
    scrimAlpha: Float,
    alignment: Alignment,
    padding: PaddingValues,
    onDismiss: () -> Unit,
    backdropLayer: GraphicsLayer,
    backdropOrigin: () -> Offset,
    backdropTick: () -> Int,
    hostZoomScale: () -> Float,
    content: @Composable BoxScope.() -> Unit,
) {
    val host = LocalLiquidMorphHost.current
    val morph = rememberLiquidMorph(
        expanded = expanded,
        triggerKey = if (expanded) (anchorId ?: true) else null,
        preset = LiquidMorphPreset.CONTEXT_MENU,
    )
    LaunchedEffect(host, anchorId, morph.visible, morph.progress, morph.expanding) {
        if (host != null && anchorId != null) {
            host.setMorphActive(anchorId, morph.progress, morph.visible, morph.expanding)
        }
    }
    DisposableEffect(host, anchorId) {
        onDispose {
            if (host != null && anchorId != null) host.setMorphActive(anchorId, 0f, false)
        }
    }
    if (!morph.visible) return

    val anchored = morph.withContext(
        anchorId = anchorId,
        anchor = host?.anchorOf(anchorId),
        origin = origin,
        clampToTarget = false,
    )

    Box(Modifier.fillMaxSize()) {
        if (expanded || morph.progress > 0.01f) {
            val a = (scrimAlpha * morph.progress.coerceIn(0f, 1f))
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = a))
                    .pointerInput(expanded, onDismiss) {
                        if (!expanded) return@pointerInput
                        detectTapGestures { onDismiss() }
                    },
            )
        }
        Box(
            Modifier
                .align(alignment)
                .padding(padding)
                .pointerInput(Unit) { detectTapGestures { } }
                .liquidGlassMorph(
                    morph = anchored,
                    corner = corner,
                    selfDrawsBackdrop = !Pc.disableLiquidGlass,
                ),
        ) {
            IbisLiquidGlassSurface(
                corner = corner,
                backdropLayer = backdropLayer,
                backdropOrigin = backdropOrigin,
                backdropTick = backdropTick,
                hostZoomScale = hostZoomScale,
                content = content,
            )
        }
    }
}

@Composable
private fun IbisFloatingTopBar(
    statusTop: Dp,
    backdropLayer: GraphicsLayer,
    backdropOrigin: () -> Offset,
    backdropTick: () -> Int,
    hostZoomScale: () -> Float,
    left: @Composable () -> Unit,
    title: String,
    right: (@Composable () -> Unit)? = null,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = statusTop + 10.dp, start = 14.dp, end = 14.dp)
            .height(44.dp),
    ) {
        // Left floating Liquid Glass pill (Back)
        IbisLiquidGlassPill(
            backdropLayer = backdropLayer,
            backdropOrigin = backdropOrigin,
            backdropTick = backdropTick,
            hostZoomScale = hostZoomScale,
            modifier = Modifier.align(Alignment.CenterStart).height(42.dp),
        ) {
            Box(Modifier.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) { left() }
        }

        // Center floating Liquid Glass title pill
        IbisLiquidGlassPill(
            backdropLayer = backdropLayer,
            backdropOrigin = backdropOrigin,
            backdropTick = backdropTick,
            hostZoomScale = hostZoomScale,
            modifier = Modifier.align(Alignment.Center).height(38.dp),
        ) {
            Text(
                text = title,
                color = Pc.GalleryTitle,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        // Right floating Liquid Glass action capsule (rendered only when actions exist)
        if (right != null) {
            IbisLiquidGlassPill(
                backdropLayer = backdropLayer,
                backdropOrigin = backdropOrigin,
                backdropTick = backdropTick,
                hostZoomScale = hostZoomScale,
                modifier = Modifier.align(Alignment.CenterEnd).height(42.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    right()
                }
            }
        }
    }
}

@Composable
private fun IbisLiquidGlassPill(
    backdropLayer: GraphicsLayer,
    backdropOrigin: () -> Offset,
    backdropTick: () -> Int,
    hostZoomScale: () -> Float,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val isLight = Pc.light
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    if (Pc.disableLiquidGlass) {
        val solidFill = if (isLight) Color(0xFFEAEAEA) else Color(0xFF1C1C1C)
        val solidEdge = if (isLight) Color(0xFFD0D0D0) else Color(0xFF303030)
        Box(
            modifier.clip(CircleShape).background(solidFill).border(1.dp, solidEdge, CircleShape).then(clickMod),
            contentAlignment = Alignment.Center,
            content = content,
        )
        return
    }
    var boxOrigin by remember { mutableStateOf(Offset.Zero) }
    val boxCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(IBIS_NEUTRAL_GLASS_AGSL) else null
    }
    val galleryBg = Pc.GalleryBackground

    Box(modifier.clip(CircleShape).then(clickMod), contentAlignment = Alignment.Center) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .onGloballyPositioned {
                        boxCoordsRef[0] = it
                        boxOrigin = it.positionInWindow()
                    }
                    .graphicsLayer {
                        val w = size.width
                        val h = size.height
                        if (w > 1f && h > 1f) {
                            runtimeShader.setFloatUniform("uSize", w, h)
                            runtimeShader.setFloatUniform("uRadius", h * 0.5f)
                            runtimeShader.setFloatUniform("uDensity", density)
                            runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                            val blurPx = (7.2f * density).coerceAtLeast(1f)
                            val blurFx = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                            val glassFx = RenderEffect.createRuntimeShaderEffect(runtimeShader, "content")
                            renderEffect = RenderEffect.createChainEffect(glassFx, blurFx).asComposeRenderEffect()
                        }
                    }
                    .drawBehind {
                        drawRect(galleryBg)
                        val _t = backdropTick()
                        if (_t >= Int.MIN_VALUE && backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                            val gOrig = backdropOrigin()
                            val bOrig = boxCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: boxOrigin
                            val s = hostZoomScale()
                            translate(left = (gOrig.x - bOrig.x) / s, top = (gOrig.y - bOrig.y) / s) {
                                drawLayer(backdropLayer)
                            }
                        }
                    },
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(if (isLight) Color(0xD8F2F2F2) else Color(0xCC1C1C1C))
                    .border(0.85.dp, if (isLight) Color(0x99FFFFFF) else Color(0x36FFFFFF), CircleShape),
            )
        }
        content()
    }
}

@Composable
private fun IbisLiquidGlassSurface(
    corner: Dp,
    backdropLayer: GraphicsLayer,
    backdropOrigin: () -> Offset,
    backdropTick: () -> Int,
    hostZoomScale: () -> Float,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val isLight = Pc.light
    val shape = SmoothRoundedCornerShape(corner)
    if (Pc.disableLiquidGlass) {
        val solidFill = if (isLight) Color(0xFFEFEFEF) else Color(0xFF1C1C1C)
        val solidEdge = if (isLight) Color(0xFFD2D2D2) else Color(0xFF303030)
        Box(
            modifier
                .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.35f))
                .clip(shape)
                .background(solidFill)
                .border(0.85.dp, solidEdge, shape),
            content = content,
        )
        return
    }
    var boxOrigin by remember { mutableStateOf(Offset.Zero) }
    val boxCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(IBIS_NEUTRAL_GLASS_AGSL) else null
    }
    val galleryBg = Pc.GalleryBackground

    Box(
        modifier
            .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.38f))
            .clip(shape),
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .onGloballyPositioned {
                        boxCoordsRef[0] = it
                        boxOrigin = it.positionInWindow()
                    }
                    .graphicsLayer {
                        val w = size.width
                        val h = size.height
                        if (w > 1f && h > 1f) {
                            runtimeShader.setFloatUniform("uSize", w, h)
                            runtimeShader.setFloatUniform("uRadius", corner.toPx().coerceAtMost(minOf(w, h) * 0.5f))
                            runtimeShader.setFloatUniform("uDensity", density)
                            runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                            val blurPx = (8.5f * density).coerceAtLeast(1f)
                            val blurFx = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                            val glassFx = RenderEffect.createRuntimeShaderEffect(runtimeShader, "content")
                            renderEffect = RenderEffect.createChainEffect(glassFx, blurFx).asComposeRenderEffect()
                        }
                    }
                    .drawBehind {
                        drawRect(galleryBg)
                        val _t = backdropTick()
                        if (_t >= Int.MIN_VALUE && backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                            val gOrig = backdropOrigin()
                            val bOrig = boxCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: boxOrigin
                            val s = hostZoomScale()
                            translate(left = (gOrig.x - bOrig.x) / s, top = (gOrig.y - bOrig.y) / s) {
                                drawLayer(backdropLayer)
                            }
                        }
                    },
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(if (isLight) Color(0xE0F2F2F2) else Color(0xD81C1C1C))
                    .border(0.85.dp, if (isLight) Color(0x99FFFFFF) else Color(0x36FFFFFF), shape),
            )
        }
        content()
    }
}

@Composable
private fun IbisBackPill(label: String = tr("Back"), onClick: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(PcIcons.ChevronLeft, contentDescription = label, tint = Pc.GalleryTitle, modifier = Modifier.size(17.dp))
        Text(label, color = Pc.GalleryTitle, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun IbisBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun IbisBarTextButton(
    label: String,
    enabled: Boolean = true,
    tint: Color = Pc.GalleryTitle,
    bold: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) tint else Pc.Disabled,
            fontSize = 14.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun IbisInfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Pc.GallerySize, fontSize = 13.sp)
        Text(
            value,
            color = Pc.GalleryTitle,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IbisDimField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val isLight = Pc.light
    Box(
        modifier
            .clip(SmoothRoundedCornerShape(10.dp))
            .background(if (isLight) Color(0xCCFFFFFF) else Color(0x22FFFFFF))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = TextStyle(color = Pc.GalleryTitle, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(Pc.Accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun IbisMenuRow(
    icon: ImageVector?,
    label: String,
    trailing: String?,
    labelColor: Color = Pc.GalleryTitle,
    onClick: () -> Unit,
) {
    val isLight = Pc.light
    Row(
        Modifier
            .fillMaxWidth()
            .clip(SmoothRoundedCornerShape(12.dp))
            .background(if (isLight) Color(0x0A000000) else Color(0x10FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = labelColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = label,
            color = labelColor,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, color = Pc.GallerySize, fontSize = 12.5.sp, maxLines = 1)
        }
    }
}

@Composable
private fun IbisSettingsSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        color = Pc.GallerySize,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 8.dp),
    )
}

@Composable
private fun IbisSettingsGroup(content: @Composable () -> Unit) {
    val isLight = Pc.light
    val shape = SmoothRoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isLight) Color(0x0D000000) else Color(0x12FFFFFF)),
    ) {
        content()
    }
}

@Composable
private fun IbisSettingsDivider() {
    Box(Modifier.padding(start = 14.dp).fillMaxWidth().height(0.75.dp).background(Pc.Divider))
}

@Composable
private fun IbisSettingsToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Pc.GalleryTitle, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked, enabled = true)
    }
}

@Composable
private fun IbisSettingsNavRow(
    label: String,
    value: String?,
    labelColor: Color = Pc.GalleryTitle,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = labelColor, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (value != null) {
            Text(value, color = Pc.GallerySize, fontSize = 14.sp, modifier = Modifier.padding(end = 6.dp))
        }
        Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.GallerySize, modifier = Modifier.size(16.dp))
    }
}
