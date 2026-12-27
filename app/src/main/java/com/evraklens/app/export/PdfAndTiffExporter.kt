package com.evraklens.app.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.os.Build
import java.io.FileInputStream
import java.io.InputStream
import com.evraklens.app.model.ScanFilter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PdfAndTiffExporter {

    private const val A4_WIDTH = 1240
    private const val A4_HEIGHT = 1754

    data class DecodeResult(
        val bitmap: Bitmap?,
        val error: String?
    )

    fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int = 2200): Bitmap? {
        return decodeOrientedBitmapWithReason(context, uri, maxDim).bitmap
    }

    fun decodeOrientedBitmapWithReason(context: Context, uri: Uri, maxDim: Int = 2200): DecodeResult {
        val resolver = context.contentResolver
        val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        val errors = mutableListOf<String>()
        val tempFile = File(context.cacheDir, "evrak_import_${System.nanoTime()}.tmp")

        try {
            // 1) Akisi tek seferde gecici dosyaya kopyala; birden fazla acma hatalarini onle.
            runCatching {
                resolver.openInputStream(uri)?.use { copyStreamToFile(it, tempFile) }
                    ?: throw IllegalStateException("openInputStream null dondu")
            }.onFailure { err ->
                errors.add("Stream: ${err.javaClass.simpleName}: ${err.message}")
            }

            if (tempFile.length() <= 0L) {
                runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        afd.createInputStream().use { copyStreamToFile(it, tempFile) }
                    } ?: throw IllegalStateException("openAssetFileDescriptor null dondu")
                }.onFailure { err ->
                    errors.add("AFD: ${err.javaClass.simpleName}: ${err.message}")
                }
            }

            if (tempFile.length() <= 0L) {
                runCatching {
                    resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        FileInputStream(pfd.fileDescriptor).use { copyStreamToFile(it, tempFile) }
                    } ?: throw IllegalStateException("openFileDescriptor null dondu")
                }.onFailure { err ->
                    errors.add("PFD: ${err.javaClass.simpleName}: ${err.message}")
                }
            }

            if (tempFile.length() <= 0L && uri.scheme == "file") {
                val path = uri.path
                if (!path.isNullOrBlank()) {
                    runCatching {
                        File(path).inputStream().use { copyStreamToFile(it, tempFile) }
                    }.onFailure { err ->
                        errors.add("File: ${err.javaClass.simpleName}: ${err.message}")
                    }
                }
            }

            val copiedBytes = tempFile.length()

            // Kopyalama bos donerse ImageDecoder'i dogrudan URI uzerinde dene.
            if (copiedBytes <= 0L) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val directRes = runCatching {
                        val source = ImageDecoder.createSource(resolver, uri)
                        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                            val w = info.size.width
                            val h = info.size.height
                            val largest = max(w, h)
                            if (w > 0 && h > 0 && largest > maxDim && maxDim > 0) {
                                val ratio = maxDim.toFloat() / largest.toFloat()
                                decoder.setTargetSize(
                                    max(1, (w * ratio).roundToInt()),
                                    max(1, (h * ratio).roundToInt())
                                )
                            }
                        }
                    }
                    directRes.onSuccess { decoded ->
                        return DecodeResult(scaleDownIfNeeded(ensureArgb8888(decoded), maxDim), null)
                    }.onFailure { err ->
                        errors.add("DirectDecoder: ${err.javaClass.simpleName}: ${err.message}")
                    }
                }

                val detail = buildString {
                    append("Dosya verisi okunamadı, 0 bayt. ")
                    append("Tür: ${mime.ifBlank { "yok" }}")
                    append(" | Kaynak: ${uri.authority.orEmpty().ifBlank { uri.scheme.orEmpty() }}")
                    if (errors.isNotEmpty()) {
                        append(" | Detay: ${errors.joinToString(" ; ")}")
                    }
                }
                return DecodeResult(null, detail)
            }

            // 2) Android 9+ icin ImageDecoder: EXIF yonunu otomatik uygular, HEIC/AVIF/WebP destekler.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val imgRes = runCatching {
                    val source = ImageDecoder.createSource(tempFile)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                        val w = info.size.width
                        val h = info.size.height
                        val largest = max(w, h)
                        if (w > 0 && h > 0 && largest > maxDim && maxDim > 0) {
                            val ratio = maxDim.toFloat() / largest.toFloat()
                            decoder.setTargetSize(
                                max(1, (w * ratio).roundToInt()),
                                max(1, (h * ratio).roundToInt())
                            )
                        }
                    }
                }
                imgRes.onSuccess { decoded ->
                    return DecodeResult(scaleDownIfNeeded(ensureArgb8888(decoded), maxDim), null)
                }.onFailure { err ->
                    errors.add("ImageDecoder: ${err.javaClass.simpleName}: ${err.message}")
                }
            }

            // 3) Yedek: Yerel dosya uzerinden BitmapFactory + EXIF donusu.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
            var sampleSize = 1
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val largest = max(bounds.outWidth, bounds.outHeight)
                while (largest / sampleSize > maxDim * 2) {
                    sampleSize *= 2
                }
            }

            val raw = runCatching {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(tempFile.absolutePath, opts)
                    ?: BitmapFactory.decodeFile(
                        tempFile.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    )
                    ?: if (copiedBytes <= 15L * 1024L * 1024L) {
                        val bytes = tempFile.readBytes()
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } else {
                        null
                    }
            }.onFailure { err ->
                errors.add("BitmapFactory: ${err.javaClass.simpleName}: ${err.message}")
            }.getOrNull()

            if (raw != null) {
                val orientation = runCatching {
                    ExifInterface(tempFile.absolutePath).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

                val rotated = rotateByExif(raw, orientation)
                if (rotated !== raw) raw.recycle()
                return DecodeResult(scaleDownIfNeeded(ensureArgb8888(rotated), maxDim), null)
            }

            val header = inspectFileHeader(tempFile)
            val detail = buildString {
                if (header.startsWith("PDF")) {
                    append("Seçilen dosya gerçekte PDF biçiminde. ")
                }
                append("Boyut: $copiedBytes bayt")
                append(" | Tür: ${mime.ifBlank { "yok" }}")
                append(" | Başlık: $header")
                append(" | Bounds: ${bounds.outWidth}x${bounds.outHeight}")
                append(" | Kaynak: ${uri.authority.orEmpty().ifBlank { uri.scheme.orEmpty() }}")
                if (errors.isNotEmpty()) {
                    append(" | Detay: ${errors.joinToString(" ; ")}")
                }
            }
            return DecodeResult(null, detail)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun copyStreamToFile(input: InputStream, target: File): Long {
        FileOutputStream(target).use { out ->
            return input.copyTo(out, bufferSize = 16 * 1024)
        }
    }

    private fun ensureArgb8888(bitmap: Bitmap): Bitmap {
        if (bitmap.config == Bitmap.Config.ARGB_8888) return bitmap
        val converted = runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (converted != null && converted !== bitmap) {
            bitmap.recycle()
            return converted
        }
        return bitmap
    }

    private fun inspectFileHeader(file: File): String {
        return runCatching {
            val buf = ByteArray(16)
            val count = FileInputStream(file).use { it.read(buf) }
            if (count <= 0) return "bos"
            val hex = buf.take(min(count, 8)).joinToString(" ") { "%02X".format(it) }
            val tag = when {
                count >= 3 && (buf[0].toInt() and 0xFF) == 0xFF && (buf[1].toInt() and 0xFF) == 0xD8 && (buf[2].toInt() and 0xFF) == 0xFF -> "JPEG"
                count >= 4 && (buf[0].toInt() and 0xFF) == 0x89 && buf[1].toInt() == 0x50 && buf[2].toInt() == 0x4E && buf[3].toInt() == 0x47 -> "PNG"
                count >= 12 && String(buf, 0, 4, Charsets.US_ASCII) == "RIFF" && String(buf, 8, 4, Charsets.US_ASCII) == "WEBP" -> "WEBP"
                count >= 4 && String(buf, 0, 4, Charsets.US_ASCII) == "%PDF" -> "PDF"
                count >= 12 && String(buf, 4, 4, Charsets.US_ASCII) == "ftyp" -> "HEIF/AVIF"
                else -> "Bilinmeyen"
            }
            "$tag [$hex]"
        }.getOrDefault("okunamadi")
    }

    fun rotateBitmap90(source: Bitmap): Bitmap {
        val m = Matrix().apply { postRotate(90f) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
    }

    private fun rotateByExif(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    /**
     * cornersNormalized sirasi: Sol-Ust, Sag-Ust, Sag-Alt, Sol-Alt (0f..1f araliginda)
     */
    fun applyPerspectiveCrop(
        source: Bitmap,
        cornersNormalized: List<PointF>,
        maxOutputDim: Int = 2000
    ): Bitmap {
        if (cornersNormalized.size != 4) return source

        val tl = PointF(cornersNormalized[0].x * source.width, cornersNormalized[0].y * source.height)
        val tr = PointF(cornersNormalized[1].x * source.width, cornersNormalized[1].y * source.height)
        val br = PointF(cornersNormalized[2].x * source.width, cornersNormalized[2].y * source.height)
        val bl = PointF(cornersNormalized[3].x * source.width, cornersNormalized[3].y * source.height)

        val topW = hypot((tr.x - tl.x).toDouble(), (tr.y - tl.y).toDouble())
        val botW = hypot((br.x - bl.x).toDouble(), (br.y - bl.y).toDouble())
        val leftH = hypot((bl.x - tl.x).toDouble(), (bl.y - tl.y).toDouble())
        val rightH = hypot((br.x - tr.x).toDouble(), (br.y - tr.y).toDouble())

        var outW = max(topW, botW).roundToInt().coerceAtLeast(64)
        var outH = max(leftH, rightH).roundToInt().coerceAtLeast(64)

        val maxSide = max(outW, outH)
        if (maxSide > maxOutputDim) {
            val scale = maxOutputDim.toFloat() / maxSide.toFloat()
            outW = (outW * scale).roundToInt().coerceAtLeast(64)
            outH = (outH * scale).roundToInt().coerceAtLeast(64)
        }

        val src = floatArrayOf(tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y)
        val dst = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(src, 0, dst, 0, 4)
        if (!ok) return source

        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return result
    }

    fun splitDoublePage(source: Bitmap, splitRatio: Float = 0.5f): Pair<Bitmap, Bitmap> {
        val safeRatio = splitRatio.coerceIn(0.25f, 0.75f)
        val splitX = (source.width * safeRatio).roundToInt().coerceIn(1, source.width - 1)
        val left = Bitmap.createBitmap(source, 0, 0, splitX, source.height)
        val right = Bitmap.createBitmap(source, splitX, 0, source.width - splitX, source.height)
        return left to right
    }

    fun applyDocumentFilter(source: Bitmap, filter: ScanFilter): Bitmap {
        return when (filter) {
            ScanFilter.ORIGINAL -> source.copy(Bitmap.Config.ARGB_8888, false)
            ScanFilter.COLOR_CLEAN -> {
                // Mavi murekkebi ve banka kasesini koruyarak golgeyi hafifce acar.
                val contrast = 1.22f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 16f
                val cm = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                drawWithColorMatrix(source, cm)
            }
            ScanFilter.GRAYSCALE_HIGH_CONTRAST -> {
                val sat = ColorMatrix().apply { setSaturation(0f) }
                val contrast = 1.48f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 10f
                val con = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                sat.postConcat(con)
                drawWithColorMatrix(source, sat)
            }
            ScanFilter.BW_TEXT -> applyAdaptiveThreshold(source)
        }
    }

    private fun drawWithColorMatrix(source: Bitmap, matrix: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    private fun applyAdaptiveThreshold(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = IntArray(w * h)
        val integral = LongArray(w * h)
        for (y in 0 until h) {
            var rowSum = 0L
            for (x in 0 until w) {
                val idx = y * w + x
                val c = pixels[idx]
                val lum = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                gray[idx] = lum
                rowSum += lum
                integral[idx] = if (y > 0) integral[(y - 1) * w + x] + rowSum else rowSum
            }
        }

        val half = max(12, min(w, h) / 24)
        val outPixels = IntArray(w * h)
        for (y in 0 until h) {
            val y1 = max(0, y - half)
            val y2 = min(h - 1, y + half)
            for (x in 0 until w) {
                val x1 = max(0, x - half)
                val x2 = min(w - 1, x + half)
                val count = (x2 - x1 + 1) * (y2 - y1 + 1)
                val a = if (x1 > 0 && y1 > 0) integral[(y1 - 1) * w + (x1 - 1)] else 0L
                val b = if (y1 > 0) integral[(y1 - 1) * w + x2] else 0L
                val cVal = if (x1 > 0) integral[y2 * w + (x1 - 1)] else 0L
                val d = integral[y2 * w + x2]
                val localSum = d - b - cVal + a
                val idx = y * w + x
                val isDark = gray[idx] * count.toLong() < (localSum * 86L) / 100L
                outPixels[idx] = if (isDark) Color.BLACK else Color.WHITE
            }
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(outPixels, 0, w, 0, 0, w, h)
        return result
    }

    fun buildA4Pdf(
        pages: List<Bitmap>,
        outputFile: File,
        stackTwoPerPage: Boolean
    ): File {
        require(pages.isNotEmpty()) { "PDF oluşturmak için en az bir görsel gerekir." }
        outputFile.parentFile?.mkdirs()

        val pdf = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val margin = 48f
        val gap = 36f

        try {
            if (stackTwoPerPage) {
                var pageIndex = 1
                var i = 0
                while (i < pages.size) {
                    val info = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageIndex).create()
                    val page = pdf.startPage(info)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    val slotWidth = A4_WIDTH - margin * 2
                    val slotHeight = (A4_HEIGHT - margin * 2 - gap) / 2f

                    val topRect = RectF(margin, margin, margin + slotWidth, margin + slotHeight)
                    drawFitCenter(canvas, pages[i], topRect, paint)

                    if (i + 1 < pages.size) {
                        val dividerPaint = Paint().apply {
                            color = Color.LTGRAY
                            strokeWidth = 2f
                        }
                        val midY = margin + slotHeight + gap / 2f
                        canvas.drawLine(margin, midY, A4_WIDTH - margin, midY, dividerPaint)

                        val botTop = margin + slotHeight + gap
                        val botRect = RectF(margin, botTop, margin + slotWidth, botTop + slotHeight)
                        drawFitCenter(canvas, pages[i + 1], botRect, paint)
                    }

                    pdf.finishPage(page)
                    i += 2
                    pageIndex++
                }
            } else {
                pages.forEachIndexed { idx, bitmap ->
                    val info = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, idx + 1).create()
                    val page = pdf.startPage(info)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    val rect = RectF(margin, margin, A4_WIDTH - margin, A4_HEIGHT - margin)
                    drawFitCenter(canvas, bitmap, rect, paint)
                    pdf.finishPage(page)
                }
            }

            FileOutputStream(outputFile).use { fos ->
                pdf.writeTo(fos)
            }
        } finally {
            pdf.close()
        }
        return outputFile
    }

    private fun drawFitCenter(canvas: Canvas, bitmap: Bitmap, target: RectF, paint: Paint) {
        val scale = min(target.width() / bitmap.width.toFloat(), target.height() / bitmap.height.toFloat())
        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale
        val left = target.left + (target.width() - drawW) / 2f
        val top = target.top + (target.height() - drawH) / 2f
        val dst = RectF(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(bitmap, Rect(0, 0, bitmap.width, bitmap.height), dst, paint)
    }

    fun renderPdfPageBitmap(pdfFile: File, pageIndex: Int = 0, maxWidth: Int = 900): Bitmap? {
        if (!pdfFile.exists()) return null
        return runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount == 0) return null
                    val idx = pageIndex.coerceIn(0, renderer.pageCount - 1)
                    renderer.openPage(idx).use { page ->
                        val scale = maxWidth.toFloat() / page.width.toFloat()
                        val outW = maxWidth.coerceAtLeast(1)
                        val outH = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }
            }
        }.getOrNull()
    }

    fun getPdfPageCount(pdfFile: File): Int {
        if (!pdfFile.exists()) return 0
        return runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        }.getOrDefault(0)
    }

    fun convertPdfToUyapTiff(
        pdfFile: File,
        outputTiffFile: File,
        bilevel: Boolean = true,
        dpi: Int = 150,
        maxWidth: Int = 1240
    ): File {
        val pageBitmaps = mutableListOf<Bitmap>()
        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val scale = maxWidth.toFloat() / page.width.toFloat()
                            val w = maxWidth.coerceAtLeast(1)
                            val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            pageBitmaps.add(bmp)
                        }
                    }
                }
            }
            require(pageBitmaps.isNotEmpty()) { "PDF içinde TIFF'e dönüştürülecek sayfa bulunamadı." }
            return writeMultiPageTiff(pageBitmaps, outputTiffFile, bilevel, dpi)
        } finally {
            pageBitmaps.forEach { it.recycle() }
        }
    }

    private data class EncodedTiffPage(
        val width: Int,
        val height: Int,
        val stripData: ByteArray
    )

    private fun writeMultiPageTiff(
        pages: List<Bitmap>,
        outputFile: File,
        bilevel: Boolean,
        dpi: Int
    ): File {
        outputFile.parentFile?.mkdirs()
        val encodedPages = pages.map { bmp ->
            val compressed = ByteArrayOutputStream()
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)

            if (bilevel) {
                val rowBytesLen = (w + 7) / 8
                for (y in 0 until h) {
                    val row = ByteArray(rowBytesLen)
                    for (x in 0 until w) {
                        val c = pixels[y * w + x]
                        val lum = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                        if (lum < 175) {
                            val byteIdx = x shr 3
                            val bitPos = 7 - (x and 7)
                            row[byteIdx] = (row[byteIdx].toInt() or (1 shl bitPos)).toByte()
                        }
                    }
                    compressed.write(packBitsEncodeRow(row))
                }
            } else {
                for (y in 0 until h) {
                    val row = ByteArray(w)
                    for (x in 0 until w) {
                        val c = pixels[y * w + x]
                        val lum = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                        row[x] = lum.toByte()
                    }
                    compressed.write(packBitsEncodeRow(row))
                }
            }
            EncodedTiffPage(w, h, compressed.toByteArray())
        }

        val out = ByteArrayOutputStream()
        // Little-endian TIFF 6.0 basligi
        out.write(byteArrayOf('I'.code.toByte(), 'I'.code.toByte()))
        writeU16LE(out, 42)
        writeU32LE(out, 8)

        var currentOffset = 8
        val ifdEntryCount = 13
        val ifdSize = 2 + ifdEntryCount * 12 + 4

        encodedPages.forEachIndexed { idx, p ->
            val ifdOffset = currentOffset
            val xResOffset = ifdOffset + ifdSize
            val yResOffset = xResOffset + 8
            val stripOffset = yResOffset + 8
            val nextIfdOffset = if (idx < encodedPages.lastIndex) stripOffset + p.stripData.size else 0

            writeU16LE(out, ifdEntryCount)
            // Tagler artan sirada olmak zorunda
            writeIfdEntry(out, 254, 4, 1, 0)                                     // NewSubfileType
            writeIfdEntry(out, 256, 4, 1, p.width)                               // ImageWidth
            writeIfdEntry(out, 257, 4, 1, p.height)                              // ImageLength
            writeIfdEntry(out, 258, 3, 1, if (bilevel) 1 else 8)                 // BitsPerSample
            writeIfdEntry(out, 259, 3, 1, 32773)                                 // Compression: PackBits
            writeIfdEntry(out, 262, 3, 1, if (bilevel) 0 else 1)                 // Photometric
            writeIfdEntry(out, 273, 4, 1, stripOffset)                           // StripOffsets
            writeIfdEntry(out, 277, 3, 1, 1)                                     // SamplesPerPixel
            writeIfdEntry(out, 278, 4, 1, p.height)                              // RowsPerStrip
            writeIfdEntry(out, 279, 4, 1, p.stripData.size)                      // StripByteCounts
            writeIfdEntry(out, 282, 5, 1, xResOffset)                            // XResolution
            writeIfdEntry(out, 283, 5, 1, yResOffset)                            // YResolution
            writeIfdEntry(out, 296, 3, 1, 2)                                     // ResolutionUnit: inch
            writeU32LE(out, nextIfdOffset)

            writeU32LE(out, dpi)
            writeU32LE(out, 1)
            writeU32LE(out, dpi)
            writeU32LE(out, 1)

            out.write(p.stripData)
            currentOffset = stripOffset + p.stripData.size
        }

        FileOutputStream(outputFile).use { fos ->
            fos.write(out.toByteArray())
        }
        return outputFile
    }

    private fun packBitsEncodeRow(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(input.size + 16)
        var i = 0
        while (i < input.size) {
            var runLen = 1
            while (i + runLen < input.size && runLen < 128 && input[i + runLen] == input[i]) {
                runLen++
            }
            if (runLen >= 3) {
                out.write((257 - runLen) and 0xFF)
                out.write(input[i].toInt() and 0xFF)
                i += runLen
            } else {
                val litStart = i
                var litLen = 0
                while (i < input.size && litLen < 128) {
                    var ahead = 1
                    while (i + ahead < input.size && ahead < 3 && input[i + ahead] == input[i]) {
                        ahead++
                    }
                    if (ahead >= 3) break
                    i++
                    litLen++
                }
                out.write((litLen - 1) and 0xFF)
                out.write(input, litStart, litLen)
            }
        }
        return out.toByteArray()
    }

    private fun writeIfdEntry(out: ByteArrayOutputStream, tag: Int, type: Int, count: Int, value: Int) {
        writeU16LE(out, tag)
        writeU16LE(out, type)
        writeU32LE(out, count)
        if (type == 3 && count == 1) {
            writeU16LE(out, value)
            writeU16LE(out, 0)
        } else {
            writeU32LE(out, value)
        }
    }

    private fun writeU16LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }

    private fun writeU32LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 24) and 0xFF)
    }
}
