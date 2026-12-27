package com.evraklens.app.ui

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.evraklens.app.export.PdfAndTiffExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerspectiveCropScreen(
    sourceBitmap: Bitmap,
    pageLabel: String,
    allowDoublePageSplit: Boolean,
    onApply: (List<Bitmap>) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler { onCancel() }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 48.dp.toPx() }
    val handleRadiusPx = with(density) { 12.dp.toPx() }
    val handleHaloPx = with(density) { 20.dp.toPx() }

    var workingBitmap by remember(sourceBitmap) { mutableStateOf(sourceBitmap) }
    var corners by remember(workingBitmap) {
        mutableStateOf(defaultInsetCorners())
    }
    var splitDoublePage by remember { mutableStateOf(false) }
    var splitRatio by remember { mutableFloatStateOf(0.5f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var activeCornerIndex by remember { mutableStateOf<Int?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    val imageBitmap = remember(workingBitmap) { workingBitmap.asImageBitmap() }
    val displayRect = remember(canvasSize, workingBitmap) {
        computeFitCenterRect(
            containerW = canvasSize.width.toFloat(),
            containerH = canvasSize.height.toFloat(),
            imageW = workingBitmap.width.toFloat(),
            imageH = workingBitmap.height.toFloat(),
            paddingPx = with(density) { 16.dp.toPx() }
        )
    }

    val currentCorners by rememberUpdatedState(corners)
    val currentDisplayRect by rememberUpdatedState(displayRect)
    val primaryColor = MaterialTheme.colorScheme.primary

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Kırp ve Düzelt",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = pageLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onCancel, enabled = !isProcessing) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "İptal"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color(0xFF10151C))
        ) {
            Text(
                text = "Köşe noktalarını belgenin dış kenarlarına sürükle.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFDCE4F0),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { canvasSize = it }
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(hitRadiusPx) {
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    val rect = currentDisplayRect
                                    if (rect.width < 2f || rect.height < 2f) return@detectDragGestures
                                    var bestIdx = -1
                                    var bestDist = Float.MAX_VALUE
                                    currentCorners.forEachIndexed { idx, pt ->
                                        val px = rect.left + pt.x * rect.width
                                        val py = rect.top + pt.y * rect.height
                                        val d = hypot(
                                            (startOffset.x - px).toDouble(),
                                            (startOffset.y - py).toDouble()
                                        ).toFloat()
                                        if (d < bestDist && d <= hitRadiusPx) {
                                            bestDist = d
                                            bestIdx = idx
                                        }
                                    }
                                    activeCornerIndex = if (bestIdx >= 0) bestIdx else null
                                },
                                onDrag = { change, _ ->
                                    val idx = activeCornerIndex ?: return@detectDragGestures
                                    val rect = currentDisplayRect
                                    if (rect.width < 2f || rect.height < 2f) return@detectDragGestures
                                    change.consume()
                                    val nx = ((change.position.x - rect.left) / rect.width).coerceIn(0f, 1f)
                                    val ny = ((change.position.y - rect.top) / rect.height).coerceIn(0f, 1f)
                                    val updated = currentCorners.toMutableList()
                                    updated[idx] = PointF(nx, ny)
                                    corners = updated
                                },
                                onDragEnd = { activeCornerIndex = null },
                                onDragCancel = { activeCornerIndex = null }
                            )
                        }
                ) {
                    if (displayRect.width < 2f || displayRect.height < 2f) return@Canvas

                    drawImage(
                        image = imageBitmap,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(workingBitmap.width, workingBitmap.height),
                        dstOffset = IntOffset(
                            displayRect.left.roundToInt(),
                            displayRect.top.roundToInt()
                        ),
                        dstSize = IntSize(
                            displayRect.width.roundToInt(),
                            displayRect.height.roundToInt()
                        )
                    )

                    val pts = corners.map { pt ->
                        Offset(
                            displayRect.left + pt.x * displayRect.width,
                            displayRect.top + pt.y * displayRect.height
                        )
                    }

                    if (pts.size == 4) {
                        val quadPath = Path().apply {
                            moveTo(pts[0].x, pts[0].y)
                            lineTo(pts[1].x, pts[1].y)
                            lineTo(pts[2].x, pts[2].y)
                            lineTo(pts[3].x, pts[3].y)
                            close()
                        }

                        clipPath(path = quadPath, clipOp = ClipOp.Difference) {
                            drawRect(
                                color = Color.Black.copy(alpha = 0.56f),
                                topLeft = Offset(displayRect.left, displayRect.top),
                                size = Size(displayRect.width, displayRect.height)
                            )
                        }

                        drawPath(
                            path = quadPath,
                            color = Color(0xFF4DA3FF),
                            style = Stroke(width = 3f)
                        )

                        if (allowDoublePageSplit && splitDoublePage) {
                            val topMid = lerpOffset(pts[0], pts[1], splitRatio)
                            val botMid = lerpOffset(pts[3], pts[2], splitRatio)
                            drawLine(
                                color = Color(0xFFFFC107),
                                start = topMid,
                                end = botMid,
                                strokeWidth = 4f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                            )
                        }

                        pts.forEachIndexed { idx, center ->
                            val isActive = activeCornerIndex == idx
                            drawCircle(
                                color = if (isActive) {
                                    Color(0xFFFFC107).copy(alpha = 0.35f)
                                } else {
                                    primaryColor.copy(alpha = 0.3f)
                                },
                                radius = if (isActive) handleHaloPx * 1.25f else handleHaloPx,
                                center = center
                            )
                            drawCircle(
                                color = if (isActive) Color(0xFFFFC107) else Color.White,
                                radius = handleRadiusPx,
                                center = center
                            )
                            drawCircle(
                                color = Color(0xFF1B365D),
                                radius = handleRadiusPx,
                                center = center,
                                style = Stroke(width = 3f)
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { corners = fullFrameCorners() },
                            enabled = !isProcessing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CropFree,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tüm Görsel")
                        }

                        OutlinedButton(
                            onClick = {
                                if (isProcessing) return@OutlinedButton
                                isProcessing = true
                                scope.launch {
                                    val rotated = withContext(Dispatchers.Default) {
                                        PdfAndTiffExporter.rotateBitmap90(workingBitmap)
                                    }
                                    workingBitmap = rotated
                                    corners = defaultInsetCorners()
                                    isProcessing = false
                                }
                            },
                            enabled = !isProcessing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.RotateRight,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("90° Döndür")
                        }
                    }

                    if (allowDoublePageSplit) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Çift Sayfayı Ortadan Böl",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Kalın dosyadaki karşılıklı iki sayfayı iki ayrı sayfaya çevirir.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = splitDoublePage,
                                onCheckedChange = { splitDoublePage = it },
                                enabled = !isProcessing
                            )
                        }

                        if (splitDoublePage) {
                            Slider(
                                value = splitRatio,
                                onValueChange = { splitRatio = it },
                                valueRange = 0.35f..0.65f,
                                enabled = !isProcessing
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (isProcessing) return@Button
                            isProcessing = true
                            val snapshotBitmap = workingBitmap
                            val snapshotCorners = corners.map { PointF(it.x, it.y) }
                            val doSplit = allowDoublePageSplit && splitDoublePage
                            val ratio = splitRatio

                            scope.launch {
                                val outputs = withContext(Dispatchers.Default) {
                                    val cropped = PdfAndTiffExporter.applyPerspectiveCrop(
                                        source = snapshotBitmap,
                                        cornersNormalized = snapshotCorners,
                                        maxOutputDim = 2000
                                    )
                                    if (doSplit) {
                                        val (left, right) = PdfAndTiffExporter.splitDoublePage(cropped, ratio)
                                        listOf(left, right)
                                    } else {
                                        listOf(cropped)
                                    }
                                }
                                isProcessing = false
                                onApply(outputs)
                            }
                        },
                        enabled = !isProcessing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        if (isProcessing) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("İşleniyor...")
                        } else {
                            Icon(imageVector = Icons.Filled.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (allowDoublePageSplit && splitDoublePage) "Kırp ve İkiye Böl" else "Kırp ve Uygula")
                        }
                    }
                }
            }
        }
    }
}

private fun defaultInsetCorners(): List<PointF> {
    return listOf(
        PointF(0.05f, 0.05f),
        PointF(0.95f, 0.05f),
        PointF(0.95f, 0.95f),
        PointF(0.05f, 0.95f)
    )
}

private fun fullFrameCorners(): List<PointF> {
    return listOf(
        PointF(0f, 0f),
        PointF(1f, 0f),
        PointF(1f, 1f),
        PointF(0f, 1f)
    )
}

private fun computeFitCenterRect(
    containerW: Float,
    containerH: Float,
    imageW: Float,
    imageH: Float,
    paddingPx: Float
): Rect {
    if (containerW <= 0f || containerH <= 0f || imageW <= 0f || imageH <= 0f) {
        return Rect.Zero
    }
    val availW = (containerW - paddingPx * 2f).coerceAtLeast(1f)
    val availH = (containerH - paddingPx * 2f).coerceAtLeast(1f)
    val scale = min(availW / imageW, availH / imageH)
    val drawW = imageW * scale
    val drawH = imageH * scale
    val left = (containerW - drawW) / 2f
    val top = (containerH - drawH) / 2f
    return Rect(left, top, left + drawW, top + drawH)
}

private fun lerpOffset(a: Offset, b: Offset, t: Float): Offset {
    return Offset(
        x = a.x + (b.x - a.x) * t,
        y = a.y + (b.y - a.y) * t
    )
}
