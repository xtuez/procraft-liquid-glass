package io.github.artcraftandroid.procraft.canvas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater

/**
 * Combines multiple artboards (already ordered by Flow 1..N + Figma top-left reading order)
 * into a single multi-page PDF or multi-layer PSD file (which can also be packaged into
 * `.procraft` or `.procreate` via the native Rust exporter).
 */
internal object ArtboardMultiExporter {

    data class PageSource(
        val name: String,
        val pngFile: File,
        val width: Int,
        val height: Int,
    )

    /**
     * Writes a standards-compliant multi-page PDF 1.4 where every artboard gets its own page
     * at its exact aspect ratio & dimensions (300 DPI print scale).
     * [quality] < 100 encodes pages as JPEG (DCTDecode); [quality] == 100 uses lossless FlateDecode.
     */
    fun writeMultiPagePdf(
        pages: List<PageSource>,
        outFile: File,
        quality: Int = 100,
        dpi: Float = 300f,
    ): Boolean {
        if (pages.isEmpty()) return false
        val tmp = File(outFile.parentFile, "${outFile.name}.tmp")
        val q = quality.coerceIn(10, 100)
        val scale = 72.0 / dpi.coerceAtLeast(1f).toDouble()
        try {
            val offsets = ArrayList<Long>()
            val pageObjIds = ArrayList<Int>(pages.size)
            val cos = CountingOutputStream(BufferedOutputStream(FileOutputStream(tmp), 64 * 1024))
            cos.use { out ->
                fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.US_ASCII))
                fun beginObj(id: Int) {
                    while (offsets.size <= id) offsets.add(0L)
                    offsets[id] = out.count
                    writeAscii("$id 0 obj\n")
                }
                fun endObj() = writeAscii("\nendobj\n")

                writeAscii("%PDF-1.4\n")
                out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

                // Reserve obj 1 (Catalog) and obj 2 (Pages) — written at the end once page IDs are known
                var nextId = 3
                for (page in pages) {
                    val bmp = BitmapFactory.decodeFile(page.pngFile.path) ?: continue
                    val w = bmp.width.coerceAtLeast(1)
                    val h = bmp.height.coerceAtLeast(1)
                    val ptW = String.format(java.util.Locale.US, "%.3f", w * scale)
                    val ptH = String.format(java.util.Locale.US, "%.3f", h * scale)

                    val imgId = nextId++
                    val contentId = nextId++
                    val pageId = nextId++
                    pageObjIds.add(pageId)

                    val imgBytes: ByteArray
                    val filterName: String
                    if (q < 100) {
                        val rgbBmp = flattenOnWhite(bmp)
                        val baos = ByteArrayOutputStream()
                        rgbBmp.compress(Bitmap.CompressFormat.JPEG, q, baos)
                        if (rgbBmp !== bmp) rgbBmp.recycle()
                        imgBytes = baos.toByteArray()
                        filterName = "/DCTDecode"
                    } else {
                        imgBytes = compressRgbFlate(bmp)
                        filterName = "/FlateDecode"
                    }
                    bmp.recycle()

                    beginObj(imgId)
                    writeAscii(
                        "<< /Type /XObject /Subtype /Image /Width $w /Height $h " +
                            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter $filterName " +
                            "/Length ${imgBytes.size} >>\nstream\n",
                    )
                    out.write(imgBytes)
                    writeAscii("\nendstream")
                    endObj()

                    val streamCmd = "q $ptW 0 0 $ptH 0 0 cm /Im0 Do Q\n"
                    val streamBytes = streamCmd.toByteArray(StandardCharsets.US_ASCII)
                    beginObj(contentId)
                    writeAscii("<< /Length ${streamBytes.size} >>\nstream\n")
                    out.write(streamBytes)
                    writeAscii("endstream")
                    endObj()

                    beginObj(pageId)
                    writeAscii(
                        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $ptW $ptH] " +
                            "/Resources << /XObject << /Im0 $imgId 0 R >> >> " +
                            "/Contents $contentId 0 R >>",
                    )
                    endObj()
                }

                if (pageObjIds.isEmpty()) return false

                beginObj(1)
                writeAscii("<< /Type /Catalog /Pages 2 0 R >>")
                endObj()

                val kids = pageObjIds.joinToString(" ") { "$it 0 R" }
                beginObj(2)
                writeAscii("<< /Type /Pages /Kids [ $kids ] /Count ${pageObjIds.size} >>")
                endObj()

                val xrefStart = out.count
                writeAscii("xref\n0 $nextId\n")
                writeAscii("0000000000 65535 f \n")
                for (id in 1 until nextId) {
                    val off = offsets.getOrElse(id) { 0L }
                    writeAscii(String.format(java.util.Locale.US, "%010d 00000 n \n", off))
                }
                writeAscii("trailer\n<< /Size $nextId /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
            }
            if (outFile.exists()) outFile.delete()
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
            return outFile.isFile && outFile.length() > 0L
        } catch (_: Throwable) {
            tmp.delete()
            return false
        }
    }

    /**
     * Writes a standards-compliant multi-layer 8BPS PSD (PackBits RLE compressed):
     * - [pages] are ordered Page 1 (Flow 1 / Home) first.
     * - In PSD binary, layers are stored bottom-to-top, so Page 1 is written LAST and appears
     *   at the VERY TOP of the layer stack in Photoshop, Procreate, Clip Studio, and ProCraft!
     * - The merged composite preview image renders Page 1 (Flow 1 / Home) centered on canvas.
     */
    fun writeMultiPagePsd(
        pages: List<PageSource>,
        outFile: File,
        dpi: Float = 300f,
    ): Boolean {
        if (pages.isEmpty()) return false
        val tmp = File(outFile.parentFile, "${outFile.name}.tmp")
        try {
            // Measure max canvas bounds across all artboards
            var docW = 1
            var docH = 1
            val dims = ArrayList<Pair<Int, Int>>(pages.size)
            for (p in pages) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(p.pngFile.path, opts)
                val w = (if (opts.outWidth > 0) opts.outWidth else p.width).coerceAtLeast(1)
                val h = (if (opts.outHeight > 0) opts.outHeight else p.height).coerceAtLeast(1)
                docW = maxOf(docW, w)
                docH = maxOf(docH, h)
                dims.add(w to h)
            }

            // Encode layers in BOTTOM-TO-TOP order (Page N first, Page 1 / Flow 1 last -> top of stack!)
            class EncodedLayer(
                val name: String,
                val top: Int,
                val left: Int,
                val bottom: Int,
                val right: Int,
                val chFiles: List<File>,   // [A, R, G, B] encoded channel files
                val chLens: IntArray,      // byte lengths including 2-byte compression header
            )

            val scratchDir = File(outFile.parentFile, ".psd_scratch_${System.nanoTime()}").apply { mkdirs() }
            try {
                val encodedLayers = ArrayList<EncodedLayer>(pages.size)
                val reversedIdx = (pages.indices).reversed()
                for ((orderPos, idx) in reversedIdx.withIndex()) {
                    val page = pages[idx]
                    val bmp = BitmapFactory.decodeFile(page.pngFile.path) ?: continue
                    val bw = bmp.width.coerceAtLeast(1)
                    val bh = bmp.height.coerceAtLeast(1)
                    val left = (docW - bw) / 2
                    val top = (docH - bh) / 2
                    val right = left + bw
                    val bottom = top + bh

                    val chFiles = ArrayList<File>(4)
                    val chLens = IntArray(4)
                    val shifts = intArrayOf(24, 16, 8, 0) // Channel IDs: -1 (A), 0 (R), 1 (G), 2 (B)
                    val rowPixels = IntArray(bw)
                    val rowBytes = ByteArray(bw)
                    val rleBuf = ByteArray(bw + (bw ushr 7) + 4)

                    for (c in 0 until 4) {
                        val shift = shifts[c]
                        val rowLens = IntArray(bh)
                        val bodyTmp = File(scratchDir, "l${orderPos}_c${c}_body.bin")
                        BufferedOutputStream(FileOutputStream(bodyTmp), 32 * 1024).use { bodyOut ->
                            for (y in 0 until bh) {
                                bmp.getPixels(rowPixels, 0, bw, 0, y, bw, 1)
                                for (x in 0 until bw) {
                                    rowBytes[x] = ((rowPixels[x] ushr shift) and 0xFF).toByte()
                                }
                                val rleLen = packBitsEncode(rowBytes, bw, rleBuf)
                                rowLens[y] = rleLen
                                bodyOut.write(rleBuf, 0, rleLen)
                            }
                        }
                        val chFile = File(scratchDir, "l${orderPos}_c${c}.bin")
                        DataOutputStream(BufferedOutputStream(FileOutputStream(chFile), 32 * 1024)).use { dos ->
                            dos.writeShort(1) // PackBits RLE
                            for (y in 0 until bh) dos.writeShort(rowLens[y])
                            bodyTmp.inputStream().buffered(32 * 1024).use { it.copyTo(dos) }
                        }
                        bodyTmp.delete()
                        chFiles.add(chFile)
                        chLens[c] = chFile.length().toInt()
                    }
                    bmp.recycle()
                    encodedLayers.add(EncodedLayer(page.name, top, left, bottom, right, chFiles, chLens))
                }

                if (encodedLayers.isEmpty()) return false

                // Build Layer Info records buffer
                val recordsBaos = ByteArrayOutputStream()
                DataOutputStream(recordsBaos).use { rec ->
                    rec.writeShort((-encodedLayers.size).toShort().toInt())
                    val chIds = shortArrayOf(-1, 0, 1, 2)
                    for (layer in encodedLayers) {
                        rec.writeInt(layer.top)
                        rec.writeInt(layer.left)
                        rec.writeInt(layer.bottom)
                        rec.writeInt(layer.right)
                        rec.writeShort(4)
                        for (c in 0 until 4) {
                            rec.writeShort(chIds[c].toInt())
                            rec.writeInt(layer.chLens[c])
                        }
                        rec.writeBytes("8BIM")
                        rec.writeBytes("norm")
                        rec.writeByte(255) // opacity
                        rec.writeByte(0)   // clipping
                        rec.writeByte(0)   // flags: visible
                        rec.writeByte(0)   // filler

                        // Extra data field: mask(4) + blendRanges(4) + pascalName(padded 4) + luni block
                        val extra = ByteArrayOutputStream()
                        DataOutputStream(extra).use { ex ->
                            ex.writeInt(0) // layer mask len
                            ex.writeInt(0) // blending ranges len
                            val ascii = layer.name.map { ch -> if (ch.code in 32..126) ch.code.toByte() else '?'.code.toByte() }
                                .take(255).toByteArray()
                            ex.writeByte(ascii.size)
                            ex.write(ascii)
                            val rem = (1 + ascii.size) % 4
                            if (rem != 0) repeat(4 - rem) { ex.writeByte(0) }

                            // Unicode layer name ('luni') so non-ASCII/emoji artboard names survive round-trip
                            val uChars = layer.name
                            val luniContentLen = 4 + uChars.length * 2
                            val luniPad = if (luniContentLen % 4 == 0) 0 else (4 - (luniContentLen % 4))
                            ex.writeBytes("8BIM")
                            ex.writeBytes("luni")
                            ex.writeInt(luniContentLen + luniPad)
                            ex.writeInt(uChars.length)
                            for (ch in uChars) ex.writeShort(ch.code)
                            repeat(luniPad) { ex.writeByte(0) }
                        }
                        val extraBytes = extra.toByteArray()
                        rec.writeInt(extraBytes.size)
                        rec.write(extraBytes)
                    }
                }
                val recordsBytes = recordsBaos.toByteArray()
                var channelTotalBytes = 0L
                for (l in encodedLayers) for (len in l.chLens) channelTotalBytes += len
                val rawLayerInfoLen = recordsBytes.size.toLong() + channelTotalBytes
                val padLayerInfo = if ((rawLayerInfoLen and 1L) != 0L) 1 else 0
                val layerInfoLen = rawLayerInfoLen + padLayerInfo
                val layerAndMaskSectionLen = 4L + layerInfoLen + 4L // layerInfoLen field + body + globalMaskLen(0)

                // Write final PSD file
                DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 64 * 1024)).use { out ->
                    // 1. Header (26 bytes)
                    out.writeBytes("8BPS")
                    out.writeShort(1)
                    out.write(ByteArray(6))
                    out.writeShort(4) // RGBA
                    out.writeInt(docH)
                    out.writeInt(docW)
                    out.writeShort(8)
                    out.writeShort(3) // RGB color mode

                    // 2. Color Mode Data
                    out.writeInt(0)

                    // 3. Image Resources (Resolution 0x03ED)
                    val fixedDpi = (dpi.coerceIn(1f, 9999f) * 65536f).toInt()
                    out.writeInt(28)
                    out.writeBytes("8BIM")
                    out.writeShort(0x03ED)
                    out.writeShort(0)
                    out.writeInt(16)
                    out.writeInt(fixedDpi); out.writeShort(1); out.writeShort(1)
                    out.writeInt(fixedDpi); out.writeShort(1); out.writeShort(1)

                    // 4. Layer and Mask Information Section
                    out.writeInt(layerAndMaskSectionLen.toInt())
                    out.writeInt(layerInfoLen.toInt())
                    out.write(recordsBytes)
                    for (layer in encodedLayers) {
                        for (cf in layer.chFiles) {
                            cf.inputStream().buffered(32 * 1024).use { it.copyTo(out) }
                        }
                    }
                    if (padLayerInfo == 1) out.writeByte(0)
                    out.writeInt(0) // Global layer mask info

                    // 5. Merged Image Data (Page 1 / Flow 1 centered on canvas, planar R,G,B,A PackBits RLE)
                    writeMergedCompositeRle(pages.first(), docW, docH, scratchDir, out)
                }

                if (outFile.exists()) outFile.delete()
                if (!tmp.renameTo(outFile)) {
                    tmp.copyTo(outFile, overwrite = true)
                    tmp.delete()
                }
                return outFile.isFile && outFile.length() > 0L
            } finally {
                scratchDir.deleteRecursively()
            }
        } catch (_: Throwable) {
            tmp.delete()
            return false
        }
    }

    private fun writeMergedCompositeRle(
        firstPage: PageSource,
        docW: Int,
        docH: Int,
        scratchDir: File,
        out: DataOutputStream,
    ) {
        val bmp = BitmapFactory.decodeFile(firstPage.pngFile.path)
        val bw = bmp?.width ?: 0
        val bh = bmp?.height ?: 0
        val ox = (docW - bw) / 2
        val oy = (docH - bh) / 2

        val shifts = intArrayOf(16, 8, 0, 24) // Planar order for PSD composite: R, G, B, A
        val rowCounts = IntArray(4 * docH)
        val bodyFile = File(scratchDir, "merged_body.bin")
        val srcRow = if (bw > 0) IntArray(bw) else IntArray(0)
        val rowBytes = ByteArray(docW)
        val rleBuf = ByteArray(docW + (docW ushr 7) + 4)

        BufferedOutputStream(FileOutputStream(bodyFile), 32 * 1024).use { bodyOut ->
            for (c in 0 until 4) {
                val shift = shifts[c]
                val fillVal: Byte = if (c == 3) 0.toByte() else 0xFF.toByte()
                for (y in 0 until docH) {
                    val sy = y - oy
                    if (bmp != null && sy in 0 until bh && bw > 0) {
                        bmp.getPixels(srcRow, 0, bw, 0, sy, bw, 1)
                        rowBytes.fill(fillVal)
                        for (x in 0 until bw) {
                            val dx = ox + x
                            if (dx in 0 until docW) {
                                rowBytes[dx] = ((srcRow[x] ushr shift) and 0xFF).toByte()
                            }
                        }
                    } else {
                        rowBytes.fill(fillVal)
                    }
                    val len = packBitsEncode(rowBytes, docW, rleBuf)
                    rowCounts[c * docH + y] = len
                    bodyOut.write(rleBuf, 0, len)
                }
            }
        }
        bmp?.recycle()

        out.writeShort(1) // PackBits RLE
        for (rc in rowCounts) out.writeShort(rc)
        bodyFile.inputStream().buffered(32 * 1024).use { it.copyTo(out) }
        bodyFile.delete()
    }

    private fun packBitsEncode(src: ByteArray, len: Int, dst: ByteArray): Int {
        var i = 0
        var o = 0
        while (i < len) {
            var run = 1
            while (i + run < len && run < 128 && src[i + run] == src[i]) run++
            if (run >= 3) {
                dst[o++] = (257 - run).toByte()
                dst[o++] = src[i]
                i += run
            } else {
                val litStart = i
                var lit = 0
                while (i < len && lit < 128) {
                    if (i + 2 < len && src[i] == src[i + 1] && src[i] == src[i + 2]) break
                    i++
                    lit++
                }
                dst[o++] = (lit - 1).toByte()
                System.arraycopy(src, litStart, dst, o, lit)
                o += lit
            }
        }
        return o
    }

    private fun flattenOnWhite(src: Bitmap): Bitmap {
        if (!src.hasAlpha()) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(src, 0f, 0f, null)
        return out
    }

    private fun compressRgbFlate(bmp: Bitmap): ByteArray {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w)
        val rgbRow = ByteArray(w * 3)
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        val baos = ByteArrayOutputStream(w * h / 4)
        val buf = ByteArray(16 * 1024)
        try {
            for (y in 0 until h) {
                bmp.getPixels(pixels, 0, w, 0, y, w, 1)
                var j = 0
                for (x in 0 until w) {
                    val p = pixels[x]
                    val a = (p ushr 24) and 0xFF
                    var r = (p ushr 16) and 0xFF
                    var g = (p ushr 8) and 0xFF
                    var b = p and 0xFF
                    if (a < 255) {
                        val inv = 255 - a
                        r = (r * a + 255 * inv + 127) / 255
                        g = (g * a + 255 * inv + 127) / 255
                        b = (b * a + 255 * inv + 127) / 255
                    }
                    rgbRow[j++] = r.toByte()
                    rgbRow[j++] = g.toByte()
                    rgbRow[j++] = b.toByte()
                }
                deflater.setInput(rgbRow)
                while (!deflater.needsInput()) {
                    val n = deflater.deflate(buf)
                    if (n > 0) baos.write(buf, 0, n) else break
                }
            }
            deflater.finish()
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) baos.write(buf, 0, n) else break
            }
        } finally {
            deflater.end()
        }
        return baos.toByteArray()
    }

    private class CountingOutputStream(private val inner: java.io.OutputStream) : java.io.OutputStream() {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            inner.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            inner.write(b, off, len)
            count += len
        }

        override fun flush() = inner.flush()
        override fun close() = inner.close()
    }
}
