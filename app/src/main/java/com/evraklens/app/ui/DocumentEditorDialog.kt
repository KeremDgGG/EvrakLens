package com.evraklens.app.ui

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.evraklens.app.export.DocumentEnhancer
import com.evraklens.app.export.EnhanceParams
import com.evraklens.app.export.EnhancePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private data class FitImageRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentEditorDialog(
    sourceBitmap: Bitmap,
    initialPreset: EnhancePreset = EnhancePreset.MAGIC_COLOR,
    onApply: (Bitmap) -> Unit,
    onDismiss: () -> Unit,
    onSplitDoublePage: (() -> Unit)? = null
) {
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var workingSource by remember(sourceBitmap) { mutableStateOf(sourceBitmap) }
    var corners: List<PointF> by remember(sourceBitmap) {
        mutableStateOf(DocumentEnhancer.defaultCorners(0.04f))
    }
    var statusNote by remember { mutableStateOf("Belge kenarları taranıyor...") }
    var isDetecting by remember { mutableStateOf(false) }
    var isApplying by remember { mutableStateOf(false) }
    var isRenderingPreview by remember { mutableStateOf(false) }
    var showOriginalCompare by remember { mutableStateOf(false) }

    var params by remember { mutableStateOf(EnhanceParams.forPreset(initialPreset)) }
    var previewBaseBitmap by remember(sourceBitmap) { mutableStateOf<Bitmap?>(null) }
    var previewEnhancedBitmap by remember(sourceBitmap) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(workingSource) {
        isDetecting = true
        val res = withContext(Dispatchers.Default) {
            DocumentEnhancer.detectDocumentCorners(workingSource)
        }
        corners = res.corners
        statusNote = res.message
        isDetecting = false
    }

    LaunchedEffect(selectedTab, workingSource, corners) {
        if (selectedTab == 1) {
            isRenderingPreview = true
            val src = workingSource
            val c = corners
            val warpedSmall = withContext(Dispatchers.Default) {
                DocumentEnhancer.warpPerspective(src, c, maxDim = 920)
            }
            previewBaseBitmap = warpedSmall
            isRenderingPreview = false
        }
    }

    LaunchedEffect(selectedTab, previewBaseBitmap, params) {
        val base = previewBaseBitmap
        if (selectedTab != 1 || base == null) return@LaunchedEffect
        isRenderingPreview = true
        delay(65)
        val p = params
        val rendered = withContext(Dispatchers.Default) {
            DocumentEnhancer.enhanceDocument(base, p)
        }
        previewEnhancedBitmap = rendered
        isRenderingPreview = false
    }

    Dialog(
        onDismissRequest = { if (!isApplying) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            enabled = !isApplying
                        ) {
                            Icon(imageVector = Icons.Filled.Close, contentDescription = "Kapat")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Belge Düzenleyici",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (selectedTab == 0) "Otomatik kırp ve düzleştir" else "Filtre ve ince ayar",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                            )
                        }
                        Button(
                            onClick = {
                                isApplying = true
                                val src = workingSource
                                val c = corners
                                val p = params
                                scope.launch {
                                    val finalBmp = withContext(Dispatchers.Default) {
                                        val warped = DocumentEnhancer.warpPerspective(src, c, maxDim = 2000)
                                        DocumentEnhancer.enhanceDocument(warped, p)
                                    }
                                    isApplying = false
                                    onApply(finalBmp)
                                }
                            },
                            enabled = !isApplying && !isDetecting
                        ) {
                            if (isApplying) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Uygula")
                            }
                        }
                    }
                }

                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Kırp ve Düzelt") },
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.Crop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Filtre ve İnce Ayar") },
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }

                if (selectedTab == 0) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(Color(0xFF1A1D21), RoundedCornerShape(14.dp))
                        ) {
                            InteractivePerspectiveCropCanvas(
                                bitmap = workingSource,
                                corners = corners,
                                onCornersChange = { corners = it },
                                modifier = Modifier.fillMaxSize()
                            )

                            if (isDetecting) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xCC111827),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Köşeler algılanıyor...",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = statusNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        isDetecting = true
                                        val res = withContext(Dispatchers.Default) {
                                            DocumentEnhancer.detectDocumentCorners(workingSource)
                                        }
                                        corners = res.corners
                                        statusNote = res.message
                                        isDetecting = false
                                    }
                                },
                                enabled = !isDetecting && !isApplying
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Otomatik Köşe")
                            }

                            OutlinedButton(
                                onClick = {
                                    corners = DocumentEnhancer.fullFrameCorners()
                                    statusNote = "Tüm sayfa seçildi."
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Fullscreen,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tüm Sayfa")
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val rotated = withContext(Dispatchers.Default) {
                                            DocumentEnhancer.rotateBitmap(workingSource, 90f)
                                        }
                                        workingSource = rotated
                                    }
                                },
                                enabled = !isDetecting && !isApplying
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.RotateRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("90° Döndür")
                            }

                            if (onSplitDoublePage != null) {
                                OutlinedButton(
                                    onClick = onSplitDoublePage,
                                    enabled = !isDetecting && !isApplying
                                ) {
                                    Text("Çift Sayfa Böl")
                                }
                            }
                        }

                        Button(
                            onClick = { selectedTab = 1 },
                            enabled = !isApplying,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Düzleştir ve Filtreye Geç")
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(270.dp)
                                .background(Color(0xFF1A1D21), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val displayBmp = if (showOriginalCompare) previewBaseBitmap else (previewEnhancedBitmap ?: previewBaseBitmap)
                            if (displayBmp != null) {
                                Image(
                                    bitmap = remember(displayBmp) { displayBmp.asImageBitmap() },
                                    contentDescription = "Düzenlenmiş belge önizleme",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(6.dp)
                                )
                            } else {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                            }

                            if (isRenderingPreview) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .size(20.dp)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xCC111827),
                                onClick = { showOriginalCompare = !showOriginalCompare },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Visibility,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (showOriginalCompare) "Ham Hali" else "Filtreli Hali",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Hazır Filtreler",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                EnhancePreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = params.preset == preset,
                                        onClick = {
                                            params = EnhanceParams.forPreset(preset, params.deskewDeg)
                                        },
                                        label = { Text(preset.label) }
                                    )
                                }
                            }

                            Text(
                                text = params.preset.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val base = previewBaseBitmap ?: return@OutlinedButton
                                        scope.launch {
                                            isRenderingPreview = true
                                            val angle = withContext(Dispatchers.Default) {
                                                DocumentEnhancer.estimateDeskewAngle(base)
                                            }
                                            params = params.copy(deskewDeg = angle)
                                            isRenderingPreview = false
                                        }
                                    },
                                    enabled = previewBaseBitmap != null && !isRenderingPreview
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Straighten,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Otomatik Hizala")
                                }

                                TextButton(
                                    onClick = {
                                        params = EnhanceParams.forPreset(params.preset, 0f)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Sıfırla")
                                }
                            }

                            AdjustmentSliderRow(
                                label = "Eğim Açısı",
                                valueText = String.format(Locale.forLanguageTag("tr-TR"), "%.1f°", params.deskewDeg),
                                value = params.deskewDeg,
                                range = -12f..12f,
                                onValueChange = { params = params.copy(deskewDeg = it) }
                            )

                            if (params.preset != EnhancePreset.BW_ADAPTIVE) {
                                AdjustmentSliderRow(
                                    label = "Gölge Giderme",
                                    valueText = "${params.shadowRemoval.roundToInt()}%",
                                    value = params.shadowRemoval,
                                    range = 0f..100f,
                                    onValueChange = { params = params.copy(shadowRemoval = it) }
                                )

                                AdjustmentSliderRow(
                                    label = "Kontrast",
                                    valueText = String.format(Locale.forLanguageTag("tr-TR"), "%.2f", params.contrast),
                                    value = params.contrast,
                                    range = 0.6f..1.8f,
                                    onValueChange = { params = params.copy(contrast = it) }
                                )

                                AdjustmentSliderRow(
                                    label = "Parlaklık",
                                    valueText = params.brightness.roundToInt().toString(),
                                    value = params.brightness,
                                    range = -40f..40f,
                                    onValueChange = { params = params.copy(brightness = it) }
                                )

                                AdjustmentSliderRow(
                                    label = "Keskinlik",
                                    valueText = "${params.sharpness.roundToInt()}%",
                                    value = params.sharpness,
                                    range = 0f..100f,
                                    onValueChange = { params = params.copy(sharpness = it) }
                                )
                            } else {
                                AdjustmentSliderRow(
                                    label = "Metin Koyuluğu",
                                    valueText = params.bwSensitivity.roundToInt().toString(),
                                    value = params.bwSensitivity,
                                    range = -24f..24f,
                                    onValueChange = { params = params.copy(bwSensitivity = it) }
                                )

                                AdjustmentSliderRow(
                                    label = "Parlaklık Eşiği",
                                    valueText = params.brightness.roundToInt().toString(),
                                    value = params.brightness,
                                    range = -30f..30f,
                                    onValueChange = { params = params.copy(brightness = it) }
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
private fun AdjustmentSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Slider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onValueChange,
                valueRange = range
            )
        }
    }
}

@Composable
private fun InteractivePerspectiveCropCanvas(
    bitmap: Bitmap,
    corners: List<PointF>,
    onCornersChange: (List<PointF>) -> Unit,
    modifier: Modifier = Modifier
) {
    val imgBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var activeCornerIndex by remember { mutableIntStateOf(-1) }
    var dragCursorPx by remember { mutableStateOf(Offset.Zero) }

    val fitRect = remember(containerSize, imgBitmap) {
        computeFitRect(
            containerW = containerSize.width.toFloat(),
            containerH = containerSize.height.toFloat(),
            bmpW = imgBitmap.width.toFloat(),
            bmpH = imgBitmap.height.toFloat()
        )
    }

    val latestCorners by rememberUpdatedState(corners)
    val latestFitRect by rememberUpdatedState(fitRect)
    val latestOnChange by rememberUpdatedState(onCornersChange)

    val handleAccent = Color(0xFF38BDF8)

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        val rect = latestFitRect
                        if (rect.width <= 1f || rect.height <= 1f) return@detectDragGestures
                        var bestIdx = -1
                        var bestDist = 110f
                        latestCorners.forEachIndexed { idx, pt ->
                            val sx = rect.left + pt.x * rect.width
                            val sy = rect.top + pt.y * rect.height
                            val d = hypot(startOffset.x - sx, startOffset.y - sy)
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = idx
                            }
                        }
                        if (bestIdx in 0..3) {
                            activeCornerIndex = bestIdx
                            val p = latestCorners[bestIdx]
                            dragCursorPx = Offset(rect.left + p.x * rect.width, rect.top + p.y * rect.height)
                        }
                    },
                    onDrag = { change, dragAmount ->
                        val idx = activeCornerIndex
                        val rect = latestFitRect
                        if (idx !in 0..3 || rect.width <= 1f || rect.height <= 1f) return@detectDragGestures
                        change.consume()
                        val updatedPos = Offset(
                            (dragCursorPx.x + dragAmount.x).coerceIn(rect.left, rect.left + rect.width),
                            (dragCursorPx.y + dragAmount.y).coerceIn(rect.top, rect.top + rect.height)
                        )
                        dragCursorPx = updatedPos
                        val nx = ((updatedPos.x - rect.left) / rect.width).coerceIn(0f, 1f)
                        val ny = ((updatedPos.y - rect.top) / rect.height).coerceIn(0f, 1f)
                        val mutable = latestCorners.toMutableList()
                        mutable[idx] = PointF(nx, ny)
                        latestOnChange(mutable)
                    },
                    onDragEnd = { activeCornerIndex = -1 },
                    onDragCancel = { activeCornerIndex = -1 }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (fitRect.width <= 1f || fitRect.height <= 1f) return@Canvas

            drawImage(
                image = imgBitmap,
                dstOffset = IntOffset(fitRect.left.roundToInt(), fitRect.top.roundToInt()),
                dstSize = IntSize(fitRect.width.roundToInt(), fitRect.height.roundToInt())
            )

            if (corners.size == 4) {
                val screenPts = corners.map { pt ->
                    Offset(
                        fitRect.left + pt.x * fitRect.width,
                        fitRect.top + pt.y * fitRect.height
                    )
                }

                val maskPath = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(fitRect.left, fitRect.top, fitRect.left + fitRect.width, fitRect.top + fitRect.height))
                    moveTo(screenPts[0].x, screenPts[0].y)
                    lineTo(screenPts[1].x, screenPts[1].y)
                    lineTo(screenPts[2].x, screenPts[2].y)
                    lineTo(screenPts[3].x, screenPts[3].y)
                    close()
                }
                drawPath(maskPath, color = Color(0x88000000))

                val borderPath = Path().apply {
                    moveTo(screenPts[0].x, screenPts[0].y)
                    lineTo(screenPts[1].x, screenPts[1].y)
                    lineTo(screenPts[2].x, screenPts[2].y)
                    lineTo(screenPts[3].x, screenPts[3].y)
                    close()
                }
                drawPath(borderPath, color = handleAccent, style = Stroke(width = 5f))

                screenPts.forEachIndexed { idx, pt ->
                    val isActive = idx == activeCornerIndex
                    drawCircle(
                        color = if (isActive) Color.White else handleAccent,
                        radius = if (isActive) 22f else 17f,
                        center = pt
                    )
                    drawCircle(
                        color = if (isActive) handleAccent else Color.White,
                        radius = if (isActive) 13f else 9f,
                        center = pt
                    )
                }

                if (activeCornerIndex in 0..3) {
                    val activeNorm = corners[activeCornerIndex]
                    val loupeSize = min(size.width, size.height) * 0.28f
                    val loupeSizeInt = max(120, loupeSize.roundToInt())
                    val margin = 20f
                    val lx = if (activeNorm.x < 0.5f) size.width - loupeSizeInt - margin else margin
                    val ly = margin

                    val srcPatch = max(36, (min(imgBitmap.width, imgBitmap.height) * 0.16f).roundToInt())
                    val centerBmpX = (activeNorm.x * imgBitmap.width).roundToInt()
                    val centerBmpY = (activeNorm.y * imgBitmap.height).roundToInt()
                    val sx = (centerBmpX - srcPatch / 2).coerceIn(0, max(0, imgBitmap.width - srcPatch))
                    val sy = (centerBmpY - srcPatch / 2).coerceIn(0, max(0, imgBitmap.height - srcPatch))
                    val safePatchW = min(srcPatch, imgBitmap.width - sx)
                    val safePatchH = min(srcPatch, imgBitmap.height - sy)

                    val loupeRect = Rect(lx, ly, lx + loupeSizeInt, ly + loupeSizeInt)
                    val clip = Path().apply { addOval(loupeRect) }

                    clipPath(clip) {
                        drawImage(
                            image = imgBitmap,
                            srcOffset = IntOffset(sx, sy),
                            srcSize = IntSize(safePatchW, safePatchH),
                            dstOffset = IntOffset(lx.roundToInt(), ly.roundToInt()),
                            dstSize = IntSize(loupeSizeInt, loupeSizeInt)
                        )
                        val cx = lx + loupeSizeInt * 0.5f
                        val cy = ly + loupeSizeInt * 0.5f
                        drawLine(handleAccent, Offset(cx - 26f, cy), Offset(cx + 26f, cy), strokeWidth = 3f)
                        drawLine(handleAccent, Offset(cx, cy - 26f), Offset(cx, cy + 26f), strokeWidth = 3f)
                    }
                    drawOval(
                        color = handleAccent,
                        topLeft = Offset(lx, ly),
                        size = androidx.compose.ui.geometry.Size(loupeSizeInt.toFloat(), loupeSizeInt.toFloat()),
                        style = Stroke(width = 5f)
                    )
                }
            }
        }
    }
}

private fun computeFitRect(
    containerW: Float,
    containerH: Float,
    bmpW: Float,
    bmpH: Float
): FitImageRect {
    if (containerW <= 1f || containerH <= 1f || bmpW <= 1f || bmpH <= 1f) {
        return FitImageRect(0f, 0f, 0f, 0f)
    }
    val pad = 28f
    val availW = max(10f, containerW - pad * 2f)
    val availH = max(10f, containerH - pad * 2f)
    val scale = min(availW / bmpW, availH / bmpH)
    val drawW = bmpW * scale
    val drawH = bmpH * scale
    val left = (containerW - drawW) * 0.5f
    val top = (containerH - drawH) * 0.5f
    return FitImageRect(left, top, drawW, drawH)
}
