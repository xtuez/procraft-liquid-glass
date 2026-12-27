package io.github.artcraftandroid.procraft.canvas

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot

@Immutable
data class CollectionBoard(
    val id: String,
    val name: String,
    /** Empty string for the root artwork ("main"), or relative subfolder like "boards/board_2". */
    val relDir: String,
    /** Freeform world-space top-left X in canvas pixels. */
    val x: Float,
    /** Freeform world-space top-left Y in canvas pixels. */
    val y: Float,
    val width: Int,
    val height: Int,
) {
    fun resolveDir(rootDir: File): File = if (relDir.isBlank()) rootDir else File(rootDir, relDir)
}


@Immutable
data class CollectionFlow(
    val id: String,
    val name: String,
    val boardId: String,
)

@Immutable
data class ArtboardSnapGuide(
    val verticalWorldX: Float? = null,
    val vMinY: Float = 0f,
    val vMaxY: Float = 0f,
    val horizontalWorldY: Float? = null,
    val hMinX: Float = 0f,
    val hMaxX: Float = 0f,
)

internal sealed interface ArtboardOp {
    val label: String

    data class Add(
        val board: CollectionBoard,
        val trashDirName: String,
        override val label: String = "Add Artboard",
    ) : ArtboardOp

    data class Delete(
        val board: CollectionBoard,
        val index: Int,
        val wasActive: Boolean,
        val trashDirName: String,
        val promotedFrom: CollectionBoard? = null,
        val promotedIndex: Int = -1,
        val removedFlows: List<CollectionFlow> = emptyList(),
        override val label: String = "Delete Artboard",
    ) : ArtboardOp

    data class Move(
        val boardId: String,
        val fromX: Float,
        val fromY: Float,
        val toX: Float,
        val toY: Float,
        override val label: String = "Move Artboard",
    ) : ArtboardOp

    data class Rename(
        val boardId: String,
        val oldName: String,
        val newName: String,
        override val label: String = "Rename Artboard",
    ) : ArtboardOp
}

internal data class ArtboardUndoNode(
    val op: ArtboardOp,
    var canvasEditsAfter: Int = 0,
    var canvasEditsBefore: Int = 0,
)

internal data class CollectionManifest(
    val activeId: String,
    val boards: List<CollectionBoard>,
    val flows: List<CollectionFlow> = emptyList(),
)

/**
 * 2D affine helper matching ProCraft's core `viewMatrix` (`[a, b, c, d, e, f]`, canvas px -> screen px).
 */
internal data class CollectionAffine(
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    val e: Float,
    val f: Float,
) {
    companion object {
        private const val COL_MAJOR = true

        fun from(m: List<Float>): CollectionAffine =
            if (m.size >= 6) CollectionAffine(m[0], m[1], m[2], m[3], m[4], m[5])
            else CollectionAffine(1f, 0f, 0f, 1f, 0f, 0f)
    }

    /** Row-normalized matrix components: sx = m00*x + m01*y + e, sy = m10*x + m11*y + f */
    val m00: Float get() = a
    val m01: Float get() = if (COL_MAJOR) c else b
    val m10: Float get() = if (COL_MAJOR) b else c
    val m11: Float get() = d

    val det: Float get() = m00 * m11 - m01 * m10
    val zoom: Float get() = hypot(m01, m11).coerceAtLeast(1e-5f)
    val rotationRad: Float get() = atan2(-m01, m11)
    val isFlippedX: Boolean get() = det < 0f

    fun toScreen(cx: Float, cy: Float): Offset =
        Offset(m00 * cx + m01 * cy + e, m10 * cx + m11 * cy + f)

    fun toCanvas(sx: Float, sy: Float): Offset {
        val dt = det
        if (kotlin.math.abs(dt) < 1e-8f) return Offset.Zero
        val dx = sx - e
        val dy = sy - f
        return Offset((m11 * dx - m01 * dy) / dt, (-m10 * dx + m00 * dy) / dt)
    }

    fun screenDeltaToCanvas(dx: Float, dy: Float): Offset {
        val dt = det
        if (kotlin.math.abs(dt) < 1e-8f) return Offset.Zero
        return Offset((m11 * dx - m01 * dy) / dt, (-m10 * dx + m00 * dy) / dt)
    }
}

internal object CanvasCollectionStore {
    private const val FILE_NAME = "collection.json"
    const val TRASH_DIR = ".undo_trash"

    fun manifestFile(rootDir: File): File = File(rootDir, FILE_NAME)

    fun load(rootDir: File, mainWidth: Int, mainHeight: Int): CollectionManifest {
        val fallback = CollectionManifest(
            activeId = "main",
            boards = listOf(
                CollectionBoard(
                    id = "main",
                    name = "Canvas 1",
                    relDir = "",
                    x = 0f,
                    y = 0f,
                    width = mainWidth.coerceAtLeast(1),
                    height = mainHeight.coerceAtLeast(1),
                ),
            ),
        )
        val file = manifestFile(rootDir)
        if (!file.isFile) return fallback
        return runCatching {
            val obj = JSONObject(file.readText())
            val arr = obj.optJSONArray("boards") ?: return fallback
            val out = mutableListOf<CollectionBoard>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isEmpty()) continue
                val rel = o.optString("relDir", "")
                val dir = if (rel.isBlank()) rootDir else File(rootDir, rel)
                if (rel.isNotBlank() && !dir.isDirectory) continue
                val w = o.optInt("width", mainWidth).coerceAtLeast(1)
                val h = o.optInt("height", mainHeight).coerceAtLeast(1)
                val name = o.optString("name", "Canvas ${out.size + 1}").ifBlank { "Canvas ${out.size + 1}" }
                out.add(
                    CollectionBoard(
                        id = id,
                        name = name,
                        relDir = rel,
                        x = o.optDouble("x", 0.0).toFloat(),
                        y = o.optDouble("y", 0.0).toFloat(),
                        width = w,
                        height = h,
                    ),
                )
            }
            if (out.none { it.id == "main" }) {
                out.add(0, fallback.boards[0])
            } else {
                val idx = out.indexOfFirst { it.id == "main" }
                out[idx] = out[idx].copy(width = mainWidth.coerceAtLeast(1), height = mainHeight.coerceAtLeast(1))
            }
            val active = obj.optString("activeId", "main").takeIf { id -> out.any { it.id == id } } ?: "main"
            val validIds = out.map { it.id }.toSet()
            val flows = mutableListOf<CollectionFlow>()
            val flowArr = obj.optJSONArray("flows")
            if (flowArr != null) {
                for (i in 0 until flowArr.length()) {
                    val fo = flowArr.optJSONObject(i) ?: continue
                    val fid = fo.optString("id").trim()
                    val bid = fo.optString("boardId").trim()
                    if (fid.isEmpty() || bid !in validIds) continue
                    val fname = fo.optString("name", "Flow ${flows.size + 1}").ifBlank { "Flow ${flows.size + 1}" }
                    flows.add(CollectionFlow(id = fid, name = fname, boardId = bid))
                }
            }
            CollectionManifest(activeId = active, boards = out, flows = flows)
        }.getOrDefault(fallback)
    }

    fun save(
        rootDir: File,
        boards: List<CollectionBoard>,
        activeId: String,
        flows: List<CollectionFlow> = emptyList(),
    ) {
        runCatching {
            val file = manifestFile(rootDir)
            if (boards.size <= 1 && flows.isEmpty()) {
                if (file.exists()) file.delete()
                return
            }
            val arr = JSONArray()
            for (b in boards) {
                arr.put(
                    JSONObject().apply {
                        put("id", b.id)
                        put("name", b.name)
                        put("relDir", b.relDir)
                        put("x", b.x.toDouble())
                        put("y", b.y.toDouble())
                        put("width", b.width)
                        put("height", b.height)
                    },
                )
            }
            val validIds = boards.map { it.id }.toSet()
            val flowArr = JSONArray()
            for (fl in flows) {
                if (fl.boardId !in validIds) continue
                flowArr.put(
                    JSONObject().apply {
                        put("id", fl.id)
                        put("name", fl.name)
                        put("boardId", fl.boardId)
                    },
                )
            }
            val root = JSONObject().apply {
                put("version", 2)
                put("activeId", activeId)
                put("boards", arr)
                put("flows", flowArr)
            }
            val tmp = File(rootDir, "$FILE_NAME.tmp")
            tmp.writeText(root.toString(2))
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(2))
                tmp.delete()
            }
        }
    }

    /**
     * Orders artboards like Figma:
     * 1. Flow 1 is ALWAYS page 1 (Home), followed by Flow 2, Flow 3, ... regardless of canvas coordinates.
     * 2. Remaining artboards follow Figma reading order: top-to-bottom rows, left-to-right within each row.
     */
    fun orderBoardsForExport(
        boards: List<CollectionBoard>,
        flows: List<CollectionFlow>,
    ): List<CollectionBoard> {
        if (boards.size <= 1) return boards
        val byId = boards.associateBy { it.id }
        val result = ArrayList<CollectionBoard>(boards.size)
        val used = HashSet<String>(boards.size)

        for (fl in flows) {
            val b = byId[fl.boardId] ?: continue
            if (used.add(b.id)) {
                result.add(b)
            }
        }

        val remaining = boards.filter { it.id !in used }
            .sortedWith(compareBy<CollectionBoard> { it.y }.thenBy { it.x })

        // Cluster remaining boards into horizontal visual rows (tolerates slight vertical offsets)
        val rows = ArrayList<MutableList<CollectionBoard>>()
        for (b in remaining) {
            val bCenterY = b.y + b.height * 0.5f
            val matchedRow = rows.firstOrNull { row ->
                val rowMinY = row.minOf { it.y }
                val rowMaxY = row.maxOf { it.y + it.height }
                val rowCenterY = (rowMinY + rowMaxY) * 0.5f
                val rowMinH = row.minOf { it.height }.toFloat().coerceAtLeast(1f)
                val overlap = minOf(rowMaxY, b.y + b.height) - maxOf(rowMinY, b.y)
                overlap >= minOf(rowMinH, b.height.toFloat()) * 0.42f ||
                    kotlin.math.abs(bCenterY - rowCenterY) <= minOf(rowMinH, b.height.toFloat()) * 0.45f
            }
            if (matchedRow != null) {
                matchedRow.add(b)
            } else {
                rows.add(mutableListOf(b))
            }
        }

        rows.sortBy { row -> row.minOf { it.y } }
        for (row in rows) {
            row.sortWith(compareBy<CollectionBoard> { it.x }.thenBy { it.y })
            result.addAll(row)
        }
        return result
    }

    /** Places a new artboard cleanly to the right of `anchor` without colliding with existing boards. */
    fun placeNextTo(anchor: CollectionBoard, existing: List<CollectionBoard>, width: Int, height: Int): Pair<Float, Float> {
        val gap = (maxOf(anchor.width, width) * 0.14f).coerceAtLeast(120f)
        var candX = anchor.x + anchor.width + gap
        val candY = anchor.y
        var guard = 0
        while (guard < 32) {
            val overlaps = existing.any { b ->
                val pad = gap * 0.35f
                candX < b.x + b.width + pad &&
                    candX + width + pad > b.x &&
                    candY < b.y + b.height + pad &&
                    candY + height + pad > b.y
            }
            if (!overlaps) break
            val maxRight = existing
                .filter { candY < it.y + it.height + gap && candY + height + gap > it.y }
                .maxOfOrNull { it.x + it.width } ?: (candX + width)
            candX = maxOf(candX + width * 0.5f, maxRight + gap)
            guard++
        }
        return candX to candY
    }

    /** Copies a board's artwork files cleanly, skipping `boards/` and `collection.json` so nesting never recurses. */
    fun copyBoardDirectory(srcDir: File, dstDir: File) {
        dstDir.mkdirs()
        val children = srcDir.listFiles() ?: return
        for (child in children) {
            val name = child.name
            if (name == "boards" || name == TRASH_DIR || name == FILE_NAME || name == "$FILE_NAME.tmp" || name == "timelapse") continue
            val target = File(dstDir, name)
            if (child.isDirectory) {
                child.copyRecursively(target, overwrite = true)
            } else {
                child.copyTo(target, overwrite = true)
            }
        }
    }
    fun trashRoot(rootDir: File): File = File(rootDir, TRASH_DIR)

    fun moveToTrash(rootDir: File, srcDir: File, trashName: String) {
        if (!srcDir.exists()) return
        val tRoot = trashRoot(rootDir).apply { mkdirs() }
        val dst = File(tRoot, trashName)
        if (dst.exists()) dst.deleteRecursively()
        if (!srcDir.renameTo(dst)) {
            copyBoardDirectory(srcDir, dst)
            srcDir.deleteRecursively()
        }
    }

    fun copyRootToTrash(rootDir: File, trashName: String) {
        val tRoot = trashRoot(rootDir).apply { mkdirs() }
        val dst = File(tRoot, trashName)
        if (dst.exists()) dst.deleteRecursively()
        copyBoardDirectory(rootDir, dst)
    }

    fun restoreFromTrash(rootDir: File, trashName: String, dstDir: File): Boolean {
        val src = File(trashRoot(rootDir), trashName)
        if (!src.isDirectory) return false
        dstDir.parentFile?.mkdirs()
        if (dstDir.exists()) dstDir.deleteRecursively()
        if (!src.renameTo(dstDir)) {
            copyBoardDirectory(src, dstDir)
            src.deleteRecursively()
        }
        return true
    }

    fun restoreTrashToRoot(rootDir: File, trashName: String): Boolean {
        val src = File(trashRoot(rootDir), trashName)
        if (!src.isDirectory) return false
        rootDir.listFiles()?.forEach { child ->
            val n = child.name
            if (n != "boards" && n != TRASH_DIR && n != FILE_NAME && n != "$FILE_NAME.tmp") {
                runCatching { child.deleteRecursively() }
            }
        }
        copyBoardDirectory(src, rootDir)
        runCatching { src.deleteRecursively() }
        return true
    }

    fun deleteTrashEntry(rootDir: File, trashName: String) {
        runCatching { File(trashRoot(rootDir), trashName).deleteRecursively() }
    }

    fun clearTrash(rootDir: File?) {
        if (rootDir == null) return
        runCatching { trashRoot(rootDir).deleteRecursively() }
    }

}
