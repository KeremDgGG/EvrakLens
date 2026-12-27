package com.evraklens.app.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class EnhancePreset(
    val label: String,
    val subtitle: String,
    val defaultShadow: Float,
    val defaultContrast: Float,
    val defaultSharpness: Float
) {
    ORIGINAL(
        label = "Orijinal",
        subtitle = "Dokunmadan ham görüntü",
        defaultShadow = 0f,
        defaultContrast = 1.0f,
        defaultSharpness = 0f
    ),
    MAGIC_COLOR(
        label = "Sihirli Renk",
        subtitle = "Gölgeyi temizler, mavi mürekkep ve kaşeyi korur",
        defaultShadow = 85f,
        defaultContrast = 1.18f,
        defaultSharpness = 45f
    ),
    COLOR_CLEAN(
        label = "Renkli Temiz",
        subtitle = "Çek ve bono için dengeli renkli temizleme",
        defaultShadow = 55f,
        defaultContrast = 1.15f,
        defaultSharpness = 30f
    ),
    GRAY_CLEAN(
        label = "Gri Temiz",
        subtitle = "Gölgesiz yüksek okunaklı gri belge",
        defaultShadow = 80f,
        defaultContrast = 1.24f,
        defaultSharpness = 40f
    ),
    BW_ADAPTIVE(
        label = "Siyah-Beyaz Keskin",
        subtitle = "Yerel adaptif eşikleme ile UYAP uyumlu metin",
        defaultShadow = 0f,
        defaultContrast = 1.0f,
        defaultSharpness = 25f
    ),
    INK_BOOST(
        label = "Mürekkep Güçlendir",
        subtitle = "Soluk yazı, fotokopi ve silik kaşeleri koyulaştırır",
        defaultShadow = 70f,
        defaultContrast = 1.32f,
        defaultSharpness = 65f
    )
}

data class EnhanceParams(
    val preset: EnhancePreset = EnhancePreset.MAGIC_COLOR,
    val brightness: Float = 0f,
    val contrast: Float = 1.18f,
    val shadowRemoval: Float = 85f,
    val sharpness: Float = 45f,
    val bwSensitivity: Float = 0f,
    val deskewDeg: Float = 0f
) {
    companion object {
        fun forPreset(preset: EnhancePreset, currentDeskew: Float = 0f): EnhanceParams {
            return EnhanceParams(
                preset = preset,
                brightness = 0f,
                contrast = preset.defaultContrast,
                shadowRemoval = preset.defaultShadow,
                sharpness = preset.defaultSharpness,
                bwSensitivity = 0f,
                deskewDeg = currentDeskew
            )
        }
    }
}

data class AutoCropResult(
    val corners: List<PointF>,
    val detected: Boolean,
    val message: String
)

private data class IntPt(val x: Int, val y: Int)

private data class QuadCandidate(
    val corners: List<PointF>,
    val score: Double
)

object DocumentEnhancer {

    fun defaultCorners(inset: Float = 0.04f): List<PointF> {
        val lo = inset.coerceIn(0f, 0.2f)
        val hi = 1f - lo
        return listOf(
            PointF(lo, lo),
            PointF(hi, lo),
            PointF(hi, hi),
            PointF(lo, hi)
        )
    }

    fun fullFrameCorners(): List<PointF> {
        return defaultCorners(0f)
    }

    fun ensureReadableBitmap(source: Bitmap): Bitmap {
        if (source.config == Bitmap.Config.ARGB_8888) return source
        return runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrDefault(source)
    }

    fun scaleDown(source: Bitmap, maxDim: Int): Bitmap {
        val safe = ensureReadableBitmap(source)
        val largest = max(safe.width, safe.height)
        if (largest <= maxDim || maxDim <= 0) return safe
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = max(1, (safe.width * ratio).roundToInt())
        val targetH = max(1, (safe.height * ratio).roundToInt())
        return Bitmap.createScaledBitmap(safe, targetW, targetH, true)
    }

    fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        if (abs(degrees) < 0.05f) return source
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun rotateStraightenedWithBg(source: Bitmap, degrees: Float): Bitmap {
        if (abs(degrees) < 0.05f) return source
        val w = source.width
        val h = source.height
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val matrix = Matrix().apply {
            postRotate(degrees, w * 0.5f, h * 0.5f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    fun detectDocumentCorners(source: Bitmap): AutoCropResult {
        val work = scaleDown(source, 340)
        val w = work.width
        val h = work.height
        if (w < 40 || h < 40) {
            return AutoCropResult(defaultCorners(), false, "Görsel çok küçük; köşeler elle ayarlanabilir.")
        }

        val pixels = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            gray[i] = (77 * r + 150 * g + 29 * b) shr 8
        }

        val smooth = boxBlur3x3(gray, w, h)
        val edges = computeSobelMagnitude(smooth, w, h)

        val candidates = mutableListOf<QuadCandidate>()

        val borderStats = sampleBorderMedianColor(pixels, smooth, w, h)
        for (distThresh in intArrayOf(28, 42, 58)) {
            val blobQuad = detectByBackgroundDiff(pixels, smooth, w, h, borderStats, distThresh)
            if (blobQuad != null) {
                val scored = evaluateQuad(blobQuad, edges, w, h, preferBlob = true)
                if (scored != null) candidates.add(scored)
            }
        }

        val brightQuad = detectByBrightPaper(smooth, w, h, borderStats[3])
        if (brightQuad != null) {
            val scored = evaluateQuad(brightQuad, edges, w, h, preferBlob = true)
            if (scored != null) candidates.add(scored)
        }

        val edgeRayQuad = detectByEdgeRays(edges, w, h)
        if (edgeRayQuad != null) {
            val scored = evaluateQuad(edgeRayQuad, edges, w, h, preferBlob = false)
            if (scored != null) candidates.add(scored)
        }

        val best = candidates.maxByOrNull { it.score }
        if (best != null && best.score > 14.0) {
            val clamped = best.corners.map { pt ->
                PointF(pt.x.coerceIn(0f, 1f), pt.y.coerceIn(0f, 1f))
            }
            return AutoCropResult(
                corners = orderCornersClockwise(clamped),
                detected = true,
                message = "Belge köşeleri otomatik bulundu. Gerekirse sürükleyerek ince ayar yap."
            )
        }

        return AutoCropResult(
            corners = defaultCorners(0.05f),
            detected = false,
            message = "Kenarlar net ayrışmadı; 4 köşeyi büyüteçle elle yerleştirebilirsin."
        )
    }

    private fun sampleBorderMedianColor(pixels: IntArray, gray: IntArray, w: Int, h: Int): IntArray {
        val rs = mutableListOf<Int>()
        val gs = mutableListOf<Int>()
        val bs = mutableListOf<Int>()
        val ls = mutableListOf<Int>()

        val marginX = max(2, (w * 0.04f).toInt())
        val marginY = max(2, (h * 0.04f).toInt())
        val stepX = max(1, w / 40)
        val stepY = max(1, h / 40)

        for (x in marginX until (w - marginX) step stepX) {
            for (y in intArrayOf(1, marginY, h - 2, h - 1 - marginY)) {
                val idx = y.coerceIn(0, h - 1) * w + x
                val p = pixels[idx]
                rs.add((p shr 16) and 0xFF)
                gs.add((p shr 8) and 0xFF)
                bs.add(p and 0xFF)
                ls.add(gray[idx])
            }
        }
        for (y in marginY until (h - marginY) step stepY) {
            for (x in intArrayOf(1, marginX, w - 2, w - 1 - marginX)) {
                val idx = y * w + x.coerceIn(0, w - 1)
                val p = pixels[idx]
                rs.add((p shr 16) and 0xFF)
                gs.add((p shr 8) and 0xFF)
                bs.add(p and 0xFF)
                ls.add(gray[idx])
            }
        }
        if (rs.isEmpty()) return intArrayOf(128, 128, 128, 128)
        rs.sort()
        gs.sort()
        bs.sort()
        ls.sort()
        val mid = rs.size / 2
        return intArrayOf(rs[mid], gs[mid], bs[mid], ls[mid])
    }

    private fun detectByBackgroundDiff(
        pixels: IntArray,
        gray: IntArray,
        w: Int,
        h: Int,
        border: IntArray,
        threshold: Int
    ): List<PointF>? {
        val br = border[0]
        val bg = border[1]
        val bb = border[2]
        val t2 = threshold * threshold
        val mask = BooleanArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val dr = ((p shr 16) and 0xFF) - br
            val dg = ((p shr 8) and 0xFF) - bg
            val db = (p and 0xFF) - bb
            val dist2 = dr * dr + dg * dg + db * db
            if (dist2 >= t2 && gray[i] >= border[3] - 15) {
                mask[i] = true
            }
        }
        return extractQuadFromMask(mask, w, h)
    }

    private fun detectByBrightPaper(
        gray: IntArray,
        w: Int,
        h: Int,
        borderLuma: Int
    ): List<PointF>? {
        val cutoff = min(230, max(120, borderLuma + 22))
        val mask = BooleanArray(w * h)
        for (i in gray.indices) {
            if (gray[i] >= cutoff) {
                mask[i] = true
            }
        }
        return extractQuadFromMask(mask, w, h)
    }

    private fun extractQuadFromMask(mask: BooleanArray, w: Int, h: Int): List<PointF>? {
        val total = w * h
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var bestCount = 0
        var bestComp: IntArray? = null
        val minArea = (total * 0.10f).toInt()
        val maxArea = (total * 0.94f).toInt()

        for (start in 0 until total) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true

            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % w
                val cy = cur / w
                if (cx > 0) {
                    val ni = cur - 1
                    if (mask[ni] && !visited[ni]) {
                        visited[ni] = true
                        queue[tail++] = ni
                    }
                }
                if (cx + 1 < w) {
                    val ni = cur + 1
                    if (mask[ni] && !visited[ni]) {
                        visited[ni] = true
                        queue[tail++] = ni
                    }
                }
                if (cy > 0) {
                    val ni = cur - w
                    if (mask[ni] && !visited[ni]) {
                        visited[ni] = true
                        queue[tail++] = ni
                    }
                }
                if (cy + 1 < h) {
                    val ni = cur + w
                    if (mask[ni] && !visited[ni]) {
                        visited[ni] = true
                        queue[tail++] = ni
                    }
                }
            }

            if (tail > bestCount && tail in minArea..maxArea) {
                bestCount = tail
                val compSet = IntArray(tail)
                System.arraycopy(queue, 0, compSet, 0, tail)
                bestComp = compSet
            }
        }

        val comp = bestComp ?: return null
        val inBest = BooleanArray(total)
        for (idx in comp) inBest[idx] = true

        val boundary = mutableListOf<IntPt>()
        for (idx in comp) {
            val x = idx % w
            val y = idx / w
            val isEdge = x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
                !inBest[idx - 1] || !inBest[idx + 1] || !inBest[idx - w] || !inBest[idx + w]
            if (isEdge) boundary.add(IntPt(x, y))
        }
        if (boundary.size < 16) return null

        val hull = convexHull(boundary)
        if (hull.size < 4) return null

        val quadPts = simplifyHullToQuad(hull)
        if (quadPts.size != 4) return null

        val normalized = quadPts.map { pt ->
            PointF(pt.x.toFloat() / (w - 1).toFloat(), pt.y.toFloat() / (h - 1).toFloat())
        }
        return orderCornersClockwise(normalized)
    }

    private fun convexHull(points: List<IntPt>): List<IntPt> {
        val sorted = points.distinct().sortedWith(compareBy<IntPt> { it.x }.thenBy { it.y })
        if (sorted.size <= 3) return sorted

        val lower = mutableListOf<IntPt>()
        for (p in sorted) {
            while (lower.size >= 2 && crossInt(lower[lower.size - 2], lower[lower.size - 1], p) <= 0L) {
                lower.removeAt(lower.lastIndex)
            }
            lower.add(p)
        }

        val upper = mutableListOf<IntPt>()
        for (i in sorted.lastIndex downTo 0) {
            val p = sorted[i]
            while (upper.size >= 2 && crossInt(upper[upper.size - 2], upper[upper.size - 1], p) <= 0L) {
                upper.removeAt(upper.lastIndex)
            }
            upper.add(p)
        }

        lower.removeAt(lower.lastIndex)
        upper.removeAt(upper.lastIndex)
        return lower + upper
    }

    private fun crossInt(o: IntPt, a: IntPt, b: IntPt): Long {
        return (a.x - o.x).toLong() * (b.y - o.y).toLong() -
            (a.y - o.y).toLong() * (b.x - o.x).toLong()
    }

    private fun simplifyHullToQuad(hull: List<IntPt>): List<IntPt> {
        val poly = hull.toMutableList()
        while (poly.size > 4) {
            var removeIdx = 0
            var minTriArea = Long.MAX_VALUE
            val n = poly.size
            for (i in 0 until n) {
                val prev = poly[(i - 1 + n) % n]
                val curr = poly[i]
                val next = poly[(i + 1) % n]
                val area2 = abs(crossInt(prev, curr, next))
                if (area2 < minTriArea) {
                    minTriArea = area2
                    removeIdx = i
                }
            }
            poly.removeAt(removeIdx)
        }
        return poly
    }

    private fun detectByEdgeRays(edges: IntArray, w: Int, h: Int): List<PointF>? {
        val threshold = percentileThreshold(edges, 0.88f).coerceAtLeast(38)

        val topPts = mutableListOf<PointF>()
        val botPts = mutableListOf<PointF>()
        val leftPts = mutableListOf<PointF>()
        val rightPts = mutableListOf<PointF>()

        val xStart = (w * 0.14f).toInt()
        val xEnd = (w * 0.86f).toInt()
        val xStep = max(2, (xEnd - xStart) / 34)
        for (x in xStart..xEnd step xStep) {
            val yTopMax = (h * 0.42f).toInt()
            for (y in 2..yTopMax) {
                if (edges[y * w + x] >= threshold) {
                    topPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
            val yBotMin = (h * 0.58f).toInt()
            for (y in (h - 3) downTo yBotMin) {
                if (edges[y * w + x] >= threshold) {
                    botPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
        }

        val yStart = (h * 0.14f).toInt()
        val yEnd = (h * 0.86f).toInt()
        val yStep = max(2, (yEnd - yStart) / 34)
        for (y in yStart..yEnd step yStep) {
            val xLeftMax = (w * 0.42f).toInt()
            for (x in 2..xLeftMax) {
                if (edges[y * w + x] >= threshold) {
                    leftPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
            val xRightMin = (w * 0.58f).toInt()
            for (x in (w - 3) downTo xRightMin) {
                if (edges[y * w + x] >= threshold) {
                    rightPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
        }

        val topLine = fitRobustLine(topPts, horizontal = true) ?: return null
        val botLine = fitRobustLine(botPts, horizontal = true) ?: return null
        val leftLine = fitRobustLine(leftPts, horizontal = false) ?: return null
        val rightLine = fitRobustLine(rightPts, horizontal = false) ?: return null

        val tl = intersectHorizVert(topLine, leftLine) ?: return null
        val tr = intersectHorizVert(topLine, rightLine) ?: return null
        val br = intersectHorizVert(botLine, rightLine) ?: return null
        val bl = intersectHorizVert(botLine, leftLine) ?: return null

        val pts = listOf(tl, tr, br, bl).map { p ->
            PointF(p.x / (w - 1).toFloat(), p.y / (h - 1).toFloat())
        }
        if (pts.any { it.x < -0.05f || it.x > 1.05f || it.y < -0.05f || it.y > 1.05f }) {
            return null
        }
        return orderCornersClockwise(pts.map { PointF(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) })
    }

    private fun fitRobustLine(points: List<PointF>, horizontal: Boolean): DoubleArray? {
        if (points.size < 6) return null
        val n = points.size
        var bestInliers = 0
        var bestSlope = 0.0
        var bestIntercept = 0.0
        val tol = 4.5

        val step = max(1, n / 12)
        for (i in 0 until n step step) {
            for (j in (i + step) until n step step) {
                val p1 = points[i]
                val p2 = points[j]
                val u1 = if (horizontal) p1.x.toDouble() else p1.y.toDouble()
                val v1 = if (horizontal) p1.y.toDouble() else p1.x.toDouble()
                val u2 = if (horizontal) p2.x.toDouble() else p2.y.toDouble()
                val v2 = if (horizontal) p2.y.toDouble() else p2.x.toDouble()
                if (abs(u2 - u1) < 8.0) continue
                val m = (v2 - v1) / (u2 - u1)
                if (abs(m) > 0.65) continue
                val b = v1 - m * u1
                val denom = hypot(1.0, m)
                var inliers = 0
                for (k in 0 until n) {
                    val pk = points[k]
                    val uk = if (horizontal) pk.x.toDouble() else pk.y.toDouble()
                    val vk = if (horizontal) pk.y.toDouble() else pk.x.toDouble()
                    val dist = abs(vk - (m * uk + b)) / denom
                    if (dist <= tol) inliers++
                }
                if (inliers > bestInliers) {
                    bestInliers = inliers
                    bestSlope = m
                    bestIntercept = b
                }
            }
        }

        if (bestInliers < max(5, (n * 0.4f).toInt())) return null

        val denom = hypot(1.0, bestSlope)
        var sumU = 0.0
        var sumV = 0.0
        var sumUU = 0.0
        var sumUV = 0.0
        var count = 0
        for (pk in points) {
            val uk = if (horizontal) pk.x.toDouble() else pk.y.toDouble()
            val vk = if (horizontal) pk.y.toDouble() else pk.x.toDouble()
            val dist = abs(vk - (bestSlope * uk + bestIntercept)) / denom
            if (dist <= tol) {
                sumU += uk
                sumV += vk
                sumUU += uk * uk
                sumUV += uk * vk
                count++
            }
        }
        val d = count * sumUU - sumU * sumU
        if (abs(d) < 1e-6) return doubleArrayOf(bestSlope, bestIntercept)
        val finalSlope = (count * sumUV - sumU * sumV) / d
        val finalIntercept = (sumV - finalSlope * sumU) / count
        return doubleArrayOf(finalSlope, finalIntercept)
    }

    private fun intersectHorizVert(horiz: DoubleArray, vert: DoubleArray): PointF? {
        // horiz: y = mh * x + bh, vert: x = mv * y + bv
        val mh = horiz[0]
        val bh = horiz[1]
        val mv = vert[0]
        val bv = vert[1]
        val denom = 1.0 - mh * mv
        if (abs(denom) < 1e-5) return null
        val y = (mh * bv + bh) / denom
        val x = mv * y + bv
        return PointF(x.toFloat(), y.toFloat())
    }

    private fun evaluateQuad(
        corners: List<PointF>,
        edges: IntArray,
        w: Int,
        h: Int,
        preferBlob: Boolean
    ): QuadCandidate? {
        if (corners.size != 4) return null
        val ordered = orderCornersClockwise(corners)

        val area = polygonArea(ordered)
        if (area < 0.11 || area > 0.96) return null
        if (!isConvexQuad(ordered)) return null

        val topLen = dist(ordered[0], ordered[1])
        val rightLen = dist(ordered[1], ordered[2])
        val botLen = dist(ordered[2], ordered[3])
        val leftLen = dist(ordered[3], ordered[0])
        if (min(min(topLen, botLen), min(leftLen, rightLen)) < 0.14f) return null

        val edgeRatioH = min(topLen, botLen) / max(topLen, botLen)
        val edgeRatioV = min(leftLen, rightLen) / max(leftLen, rightLen)
        if (edgeRatioH < 0.45f || edgeRatioV < 0.45f) return null

        var edgeSum = 0.0
        var sampleCount = 0
        for (i in 0 until 4) {
            val a = ordered[i]
            val b = ordered[(i + 1) % 4]
            for (s in 1 until 24) {
                val t = s / 24f
                val px = ((a.x + (b.x - a.x) * t) * (w - 1)).roundToInt().coerceIn(1, w - 2)
                val py = ((a.y + (b.y - a.y) * t) * (h - 1)).roundToInt().coerceIn(1, h - 2)
                var localMax = 0
                for (dy in -2..2) {
                    val ny = (py + dy).coerceIn(0, h - 1)
                    for (dx in -2..2) {
                        val nx = (px + dx).coerceIn(0, w - 1)
                        val e = edges[ny * w + nx]
                        if (e > localMax) localMax = e
                    }
                }
                edgeSum += localMax
                sampleCount++
            }
        }
        val avgEdge = if (sampleCount > 0) edgeSum / sampleCount else 0.0

        val areaScore = when {
            area in 0.22..0.86 -> 18.0
            area in 0.15..0.92 -> 10.0
            else -> 2.0
        }
        val shapeBonus = (edgeRatioH + edgeRatioV) * 8.0
        val sourceBonus = if (preferBlob) 6.0 else 2.0
        return QuadCandidate(ordered, avgEdge * 0.45 + areaScore + shapeBonus + sourceBonus)
    }

    fun orderCornersClockwise(points: List<PointF>): List<PointF> {
        if (points.size != 4) return points
        var cx = 0f
        var cy = 0f
        for (p in points) {
            cx += p.x
            cy += p.y
        }
        cx /= 4f
        cy /= 4f

        val sortedBySum = points.sortedBy { it.x + it.y }
        val sortedByDiff = points.sortedBy { it.x - it.y }

        val tl = sortedBySum.first()
        val br = sortedBySum.last()
        val bl = sortedByDiff.first()
        val tr = sortedByDiff.last()

        val candidate = listOf(tl, tr, br, bl)
        if (candidate.distinctBy { "${(it.x * 1000).toInt()}_${(it.y * 1000).toInt()}" }.size == 4) {
            return candidate
        }

        return points.sortedBy {
            kotlin.math.atan2((it.y - cy).toDouble(), (it.x - cx).toDouble())
        }
    }

    fun warpPerspective(source: Bitmap, corners: List<PointF>, maxDim: Int = 2000): Bitmap {
        val safeSrc = ensureReadableBitmap(source)
        if (corners.size != 4) return safeSrc
        val ordered = orderCornersClockwise(corners)
        val srcW = safeSrc.width
        val srcH = safeSrc.height

        val tlX = ordered[0].x.coerceIn(0f, 1f) * (srcW - 1)
        val tlY = ordered[0].y.coerceIn(0f, 1f) * (srcH - 1)
        val trX = ordered[1].x.coerceIn(0f, 1f) * (srcW - 1)
        val trY = ordered[1].y.coerceIn(0f, 1f) * (srcH - 1)
        val brX = ordered[2].x.coerceIn(0f, 1f) * (srcW - 1)
        val brY = ordered[2].y.coerceIn(0f, 1f) * (srcH - 1)
        val blX = ordered[3].x.coerceIn(0f, 1f) * (srcW - 1)
        val blY = ordered[3].y.coerceIn(0f, 1f) * (srcH - 1)

        val topWidth = hypot((trX - tlX).toDouble(), (trY - tlY).toDouble())
        val botWidth = hypot((brX - blX).toDouble(), (brY - blY).toDouble())
        val leftHeight = hypot((blX - tlX).toDouble(), (blY - tlY).toDouble())
        val rightHeight = hypot((brX - trX).toDouble(), (brY - trY).toDouble())

        var outW = max(topWidth, botWidth).roundToInt().coerceAtLeast(16)
        var outH = max(leftHeight, rightHeight).roundToInt().coerceAtLeast(16)

        val largest = max(outW, outH)
        if (largest > maxDim && maxDim > 0) {
            val scale = maxDim.toFloat() / largest.toFloat()
            outW = max(16, (outW * scale).roundToInt())
            outH = max(16, (outH * scale).roundToInt())
        }

        val dstPts = doubleArrayOf(
            0.0, 0.0,
            (outW - 1).toDouble(), 0.0,
            (outW - 1).toDouble(), (outH - 1).toDouble(),
            0.0, (outH - 1).toDouble()
        )
        val srcPts = doubleArrayOf(
            tlX.toDouble(), tlY.toDouble(),
            trX.toDouble(), trY.toDouble(),
            brX.toDouble(), brY.toDouble(),
            blX.toDouble(), blY.toDouble()
        )

        val hMat = solveHomography(dstPts, srcPts) ?: return safeSrc

        val srcPixels = IntArray(srcW * srcH)
        safeSrc.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)
        val dstPixels = IntArray(outW * outH)

        val h0 = hMat[0]
        val h1 = hMat[1]
        val h2 = hMat[2]
        val h3 = hMat[3]
        val h4 = hMat[4]
        val h5 = hMat[5]
        val h6 = hMat[6]
        val h7 = hMat[7]

        for (dy in 0 until outH) {
            val rowOff = dy * outW
            val dyD = dy.toDouble()
            val numXBase = h1 * dyD + h2
            val numYBase = h4 * dyD + h5
            val denBase = h7 * dyD + 1.0

            for (dx in 0 until outW) {
                val dxD = dx.toDouble()
                val den = h6 * dxD + denBase
                if (abs(den) < 1e-8) continue
                val sx = (h0 * dxD + numXBase) / den
                val sy = (h3 * dxD + numYBase) / den

                val x0 = sx.toInt().coerceIn(0, srcW - 1)
                val y0 = sy.toInt().coerceIn(0, srcH - 1)
                val x1 = if (x0 + 1 < srcW) x0 + 1 else x0
                val y1 = if (y0 + 1 < srcH) y0 + 1 else y0
                val fx = (sx - x0).coerceIn(0.0, 1.0).toFloat()
                val fy = (sy - y0).coerceIn(0.0, 1.0).toFloat()
                val invFx = 1f - fx
                val invFy = 1f - fy

                val p00 = srcPixels[y0 * srcW + x0]
                val p10 = srcPixels[y0 * srcW + x1]
                val p01 = srcPixels[y1 * srcW + x0]
                val p11 = srcPixels[y1 * srcW + x1]

                val w00 = invFx * invFy
                val w10 = fx * invFy
                val w01 = invFx * fy
                val w11 = fx * fy

                val r = (((p00 shr 16) and 0xFF) * w00 +
                    ((p10 shr 16) and 0xFF) * w10 +
                    ((p01 shr 16) and 0xFF) * w01 +
                    ((p11 shr 16) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
                val g = (((p00 shr 8) and 0xFF) * w00 +
                    ((p10 shr 8) and 0xFF) * w10 +
                    ((p01 shr 8) and 0xFF) * w01 +
                    ((p11 shr 8) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
                val b = ((p00 and 0xFF) * w00 +
                    (p10 and 0xFF) * w10 +
                    (p01 and 0xFF) * w01 +
                    (p11 and 0xFF) * w11).roundToInt().coerceIn(0, 255)

                dstPixels[rowOff + dx] = Color.argb(255, r, g, b)
            }
        }

        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        result.setPixels(dstPixels, 0, outW, 0, 0, outW, outH)
        return result
    }

    private fun solveHomography(from: DoubleArray, to: DoubleArray): DoubleArray? {
        val a = Array(8) { DoubleArray(8) }
        val b = DoubleArray(8)

        for (i in 0 until 4) {
            val x = from[i * 2]
            val y = from[i * 2 + 1]
            val u = to[i * 2]
            val v = to[i * 2 + 1]

            val r0 = i * 2
            a[r0][0] = x
            a[r0][1] = y
            a[r0][2] = 1.0
            a[r0][3] = 0.0
            a[r0][4] = 0.0
            a[r0][5] = 0.0
            a[r0][6] = -u * x
            a[r0][7] = -u * y
            b[r0] = u

            val r1 = r0 + 1
            a[r1][0] = 0.0
            a[r1][1] = 0.0
            a[r1][2] = 0.0
            a[r1][3] = x
            a[r1][4] = y
            a[r1][5] = 1.0
            a[r1][6] = -v * x
            a[r1][7] = -v * y
            b[r1] = v
        }

        for (col in 0 until 8) {
            var pivot = col
            var maxVal = abs(a[col][col])
            for (row in col + 1 until 8) {
                val cand = abs(a[row][col])
                if (cand > maxVal) {
                    maxVal = cand
                    pivot = row
                }
            }
            if (maxVal < 1e-12) return null
            if (pivot != col) {
                val tmpRow = a[col]
                a[col] = a[pivot]
                a[pivot] = tmpRow
                val tmpB = b[col]
                b[col] = b[pivot]
                b[pivot] = tmpB
            }
            val div = a[col][col]
            for (row in col + 1 until 8) {
                val factor = a[row][col] / div
                for (k in col until 8) {
                    a[row][k] -= factor * a[col][k]
                }
                b[row] -= factor * b[col]
            }
        }

        val x = DoubleArray(8)
        for (i in 7 downTo 0) {
            var sum = b[i]
            for (k in i + 1 until 8) {
                sum -= a[i][k] * x[k]
            }
            x[i] = sum / a[i][i]
        }
        return x
    }

    fun estimateDeskewAngle(source: Bitmap): Float {
        val work = scaleDown(source, 440)
        val w = work.width
        val h = work.height
        if (w < 40 || h < 40) return 0f

        val pixels = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            gray[i] = (77 * ((p shr 16) and 0xFF) + 150 * ((p shr 8) and 0xFF) + 29 * (p and 0xFF)) shr 8
        }

        val sat = buildIntegralImage(gray, w, h)
        val radius = max(8, min(w, h) / 28)
        val inkX = mutableListOf<Int>()
        val inkY = mutableListOf<Int>()

        for (y in 2 until h - 2 step 2) {
            for (x in 2 until w - 2 step 2) {
                val mean = queryBoxMean(sat, w, h, x, y, radius)
                val lum = gray[y * w + x]
                if (lum < mean - 16 && lum < 215) {
                    inkX.add(x)
                    inkY.add(y)
                }
            }
        }
        if (inkX.size < 80) return 0f

        val cx = w * 0.5f
        val cy = h * 0.5f
        val histSize = h + 160
        val histOff = 80
        val hist = IntArray(histSize)

        fun scoreAngle(deg: Float): Double {
            hist.fill(0)
            val rad = Math.toRadians(deg.toDouble())
            val s = sin(rad).toFloat()
            val c = cos(rad).toFloat()
            for (i in inkX.indices) {
                val dx = inkX[i] - cx
                val dy = inkY[i] - cy
                val yRot = (-dx * s + dy * c + cy).toInt() + histOff
                if (yRot in 0 until histSize) {
                    hist[yRot]++
                }
            }
            var varianceScore = 0.0
            for (bin in hist) {
                varianceScore += bin.toDouble() * bin.toDouble()
            }
            return varianceScore
        }

        var bestAngle = 0f
        var bestScore = scoreAngle(0f)
        var coarse = -8f
        while (coarse <= 8f) {
            val sc = scoreAngle(coarse)
            if (sc > bestScore) {
                bestScore = sc
                bestAngle = coarse
            }
            coarse += 1f
        }

        var fineBest = bestAngle
        var fine = bestAngle - 1.25f
        val fineEnd = bestAngle + 1.25f
        while (fine <= fineEnd) {
            val sc = scoreAngle(fine)
            if (sc > bestScore) {
                bestScore = sc
                fineBest = fine
            }
            fine += 0.25f
        }

        val correction = (-fineBest).coerceIn(-10f, 10f)
        return (correction * 4f).roundToInt() / 4f
    }

    fun enhanceDocument(source: Bitmap, params: EnhanceParams): Bitmap {
        val base = if (abs(params.deskewDeg) >= 0.05f) {
            rotateStraightenedWithBg(ensureReadableBitmap(source), params.deskewDeg)
        } else {
            ensureReadableBitmap(source)
        }

        val hasAdjustments = params.preset != EnhancePreset.ORIGINAL ||
            abs(params.brightness) > 0.5f ||
            abs(params.contrast - 1f) > 0.02f ||
            params.shadowRemoval > 0.5f ||
            params.sharpness > 0.5f

        if (!hasAdjustments) {
            return if (base === source) source.copy(Bitmap.Config.ARGB_8888, false) else base
        }

        val w = base.width
        val h = base.height
        val total = w * h
        val pixels = IntArray(total)
        base.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(total)
        for (i in 0 until total) {
            val p = pixels[i]
            luma[i] = (77 * ((p shr 16) and 0xFF) + 150 * ((p shr 8) and 0xFF) + 29 * (p and 0xFF)) shr 8
        }

        val needBgSat = params.shadowRemoval > 1f || params.preset == EnhancePreset.BW_ADAPTIVE
        val sat = if (needBgSat) buildIntegralImage(luma, w, h) else null
        val bgRadius = max(18, min(w, h) / 11)
        val bwRadius = max(10, min(w, h) / 30)

        val shadowStrength = (params.shadowRemoval / 100f).coerceIn(0f, 1f)
        val contrast = params.contrast.coerceIn(0.5f, 2.0f)
        val brightShift = params.brightness * 1.4f
        val offsetPct = (12f - params.bwSensitivity * 0.25f).coerceIn(3f, 28f)
        val bwFactor = 1f - offsetPct / 100f

        val outPixels = IntArray(total)
        val outLuma = if (params.sharpness > 0.5f) IntArray(total) else null

        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x
                val p = pixels[idx]
                var r = ((p shr 16) and 0xFF).toFloat()
                var g = ((p shr 8) and 0xFF).toFloat()
                var b = (p and 0xFF).toFloat()
                val origL = luma[idx]

                if (params.preset == EnhancePreset.BW_ADAPTIVE && sat != null) {
                    val localMean = queryBoxMean(sat, w, h, x, y, bwRadius).toFloat()
                    val threshold = min(localMean * bwFactor, localMean - 6f)
                    val adjusted = origL - brightShift * 0.35f
                    val v = if (adjusted < threshold && adjusted < 228f) 0 else 255
                    outPixels[idx] = Color.argb(255, v, v, v)
                    if (outLuma != null) outLuma[idx] = v
                    continue
                }

                if (shadowStrength > 0.01f && sat != null) {
                    val localBg = queryBoxMean(sat, w, h, x, y, bgRadius).coerceAtLeast(42).toFloat()
                    val gain = (246f / localBg).coerceIn(0.85f, 2.9f)
                    val nr = (r * gain).coerceIn(0f, 255f)
                    val ng = (g * gain).coerceIn(0f, 255f)
                    val nb = (b * gain).coerceIn(0f, 255f)
                    r = r + (nr - r) * shadowStrength
                    g = g + (ng - g) * shadowStrength
                    b = b + (nb - b) * shadowStrength
                }

                if (params.preset == EnhancePreset.MAGIC_COLOR) {
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val chroma = maxC - minC
                    val curL = (0.299f * r + 0.587f * g + 0.114f * b)
                    if (chroma < 28f && curL > 205f) {
                        val lift = ((curL - 205f) / 38f).coerceIn(0f, 1f)
                        r += (255f - r) * lift
                        g += (255f - g) * lift
                        b += (255f - b) * lift
                    } else if (chroma >= 24f && curL < 225f) {
                        val avg = (r + g + b) / 3f
                        r = avg + (r - avg) * 1.28f
                        g = avg + (g - avg) * 1.28f
                        b = avg + (b - avg) * 1.28f
                    }
                }

                if (params.preset == EnhancePreset.GRAY_CLEAN) {
                    val gl = (0.299f * r + 0.587f * g + 0.114f * b)
                    r = gl
                    g = gl
                    b = gl
                }

                if (params.preset == EnhancePreset.INK_BOOST) {
                    r = (r / 255f).coerceIn(0f, 1f).pow(1.28f) * 255f
                    g = (g / 255f).coerceIn(0f, 1f).pow(1.28f) * 255f
                    b = (b / 255f).coerceIn(0f, 1f).pow(1.28f) * 255f
                }

                r = ((r - 128f) * contrast + 128f + brightShift).coerceIn(0f, 255f)
                g = ((g - 128f) * contrast + 128f + brightShift).coerceIn(0f, 255f)
                b = ((b - 128f) * contrast + 128f + brightShift).coerceIn(0f, 255f)

                val ir = r.roundToInt()
                val ig = g.roundToInt()
                val ib = b.roundToInt()
                outPixels[idx] = Color.argb(255, ir, ig, ib)
                if (outLuma != null) {
                    outLuma[idx] = (77 * ir + 150 * ig + 29 * ib) shr 8
                }
            }
        }

        if (outLuma != null && params.sharpness > 0.5f && params.preset != EnhancePreset.BW_ADAPTIVE) {
            val amount = (params.sharpness / 100f) * 1.55f
            for (y in 1 until h - 1) {
                val rowOff = y * w
                for (x in 1 until w - 1) {
                    val idx = rowOff + x
                    val sum = outLuma[idx - w - 1] + outLuma[idx - w] + outLuma[idx - w + 1] +
                        outLuma[idx - 1] + outLuma[idx] + outLuma[idx + 1] +
                        outLuma[idx + w - 1] + outLuma[idx + w] + outLuma[idx + w + 1]
                    val avg = sum / 9f
                    val delta = (outLuma[idx] - avg) * amount
                    if (abs(delta) < 1f) continue
                    val p = outPixels[idx]
                    val nr = (((p shr 16) and 0xFF) + delta).roundToInt().coerceIn(0, 255)
                    val ng = (((p shr 8) and 0xFF) + delta).roundToInt().coerceIn(0, 255)
                    val nb = ((p and 0xFF) + delta).roundToInt().coerceIn(0, 255)
                    outPixels[idx] = Color.argb(255, nr, ng, nb)
                }
            }
        }

        val outBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(outPixels, 0, w, 0, 0, w, h)
        return outBitmap
    }

    private fun buildIntegralImage(values: IntArray, w: Int, h: Int): LongArray {
        val stride = w + 1
        val sat = LongArray((h + 1) * stride)
        for (y in 0 until h) {
            var rowSum = 0L
            val srcRow = y * w
            val curRow = (y + 1) * stride
            val prevRow = y * stride
            for (x in 0 until w) {
                rowSum += values[srcRow + x].toLong()
                sat[curRow + x + 1] = sat[prevRow + x + 1] + rowSum
            }
        }
        return sat
    }

    private fun queryBoxMean(sat: LongArray, w: Int, h: Int, x: Int, y: Int, radius: Int): Int {
        val x0 = max(0, x - radius)
        val y0 = max(0, y - radius)
        val x1 = min(w - 1, x + radius)
        val y1 = min(h - 1, y + radius)
        val stride = w + 1
        val sum = sat[(y1 + 1) * stride + (x1 + 1)] -
            sat[y0 * stride + (x1 + 1)] -
            sat[(y1 + 1) * stride + x0] +
            sat[y0 * stride + x0]
        val area = (x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong()
        return (sum / area).toInt()
    }

    private fun boxBlur3x3(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - 1)
            val y1 = min(h - 1, y + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - 1)
                val x1 = min(w - 1, x + 1)
                var sum = 0
                var count = 0
                for (yy in y0..y1) {
                    val off = yy * w
                    for (xx in x0..x1) {
                        sum += src[off + xx]
                        count++
                    }
                }
                out[y * w + x] = sum / count
            }
        }
        return out
    }

    private fun computeSobelMagnitude(gray: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 1 until h - 1) {
            val r0 = (y - 1) * w
            val r1 = y * w
            val r2 = (y + 1) * w
            for (x in 1 until w - 1) {
                val gx = -gray[r0 + x - 1] + gray[r0 + x + 1] -
                    2 * gray[r1 + x - 1] + 2 * gray[r1 + x + 1] -
                    gray[r2 + x - 1] + gray[r2 + x + 1]
                val gy = -gray[r0 + x - 1] - 2 * gray[r0 + x] - gray[r0 + x + 1] +
                    gray[r2 + x - 1] + 2 * gray[r2 + x] + gray[r2 + x + 1]
                out[r1 + x] = min(255, (abs(gx) + abs(gy)) / 4)
            }
        }
        return out
    }

    private fun percentileThreshold(values: IntArray, fraction: Float): Int {
        val hist = IntArray(256)
        for (v in values) {
            hist[v.coerceIn(0, 255)]++
        }
        val target = (values.size * fraction).toInt()
        var acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 64
    }

    private fun polygonArea(pts: List<PointF>): Double {
        var sum = 0.0
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
        }
        return abs(sum) * 0.5
    }

    private fun isConvexQuad(pts: List<PointF>): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-5f) return false
            val curSign = if (cross > 0f) 1 else -1
            if (sign == 0) sign = curSign
            else if (sign != curSign) return false
        }
        return true
    }

    private fun dist(a: PointF, b: PointF): Float {
        return hypot(b.x - a.x, b.y - a.y)
    }
}
