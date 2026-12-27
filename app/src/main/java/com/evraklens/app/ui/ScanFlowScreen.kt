package com.evraklens.app.ui

import com.evraklens.app.export.DocumentEnhancer
import com.evraklens.app.export.EnhancePreset
import androidx.compose.material.icons.filled.AutoAwesome
import kotlin.math.abs

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.evraklens.app.data.ApiProviderConfig
import com.evraklens.app.data.EvrakDatabaseHelper
import com.evraklens.app.data.EvrakFileManager
import com.evraklens.app.export.PdfAndTiffExporter
import com.evraklens.app.model.DocumentType
import com.evraklens.app.model.ScanFilter
import com.evraklens.app.validation.DocumentSummaryBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class ScanStep {
    PAGES,
    CROP,
    REVIEW
}

private data class CapturedPage(
    val id: Long,
    val original: Bitmap,
    val customFiltered: Boolean = false
)

private fun autoCropAndDeskewIfConfident(bitmap: Bitmap): Pair<Bitmap, Boolean> {
    val detection = DocumentEnhancer.detectDocumentCorners(bitmap)
    if (!detection.detected || detection.corners.size != 4) {
        return bitmap to false
    }
    val pts = detection.corners
    var areaSum = 0.0
    for (i in pts.indices) {
        val a = pts[i]
        val b = pts[(i + 1) % pts.size]
        areaSum += a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
    }
    val area = abs(areaSum) * 0.5
    if (area !in 0.16..0.88) {
        return bitmap to false
    }
    val warped = DocumentEnhancer.warpPerspective(bitmap, pts, maxDim = 1800)
    val angle = DocumentEnhancer.estimateDeskewAngle(warped)
    val finalBmp = if (abs(angle) in 0.75f..8.0f) {
        DocumentEnhancer.rotateStraightenedWithBg(warped, angle)
    } else {
        warped
    }
    if (finalBmp !== warped && warped !== bitmap) {
        warped.recycle()
    }
    return finalBmp to true
}

private fun scanFilterToPreset(filter: ScanFilter): EnhancePreset {
    return when (filter) {
        ScanFilter.ORIGINAL -> EnhancePreset.ORIGINAL
        ScanFilter.COLOR_CLEAN -> EnhancePreset.MAGIC_COLOR
        ScanFilter.GRAYSCALE_HIGH_CONTRAST -> EnhancePreset.GRAY_CLEAN
        ScanFilter.BW_TEXT -> EnhancePreset.BW_ADAPTIVE
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScanFlowScreen(
    docType: DocumentType,
    providerConfigs: List<ApiProviderConfig>,
    dbHelper: EvrakDatabaseHelper,
    fileManager: EvrakFileManager,
    onSaved: (creditorId: Long, documentId: Long) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var step by remember { mutableStateOf(ScanStep.PAGES) }
    var nextPageId by remember { mutableLongStateOf(1L) }
    var pages by remember { mutableStateOf<List<CapturedPage>>(emptyList()) }
    var selectedFilter by remember(docType) {
        mutableStateOf(
            if (docType == DocumentType.MAHKEME) ScanFilter.GRAYSCALE_HIGH_CONTRAST else ScanFilter.COLOR_CLEAN
        )
    }
    var stackTwoPerPage by remember(docType) { mutableStateOf(docType != DocumentType.MAHKEME) }
    var filteredCache: Map<Long, Bitmap> by remember { mutableStateOf(emptyMap()) }
    var isFiltering by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var cropTargetIndex by remember { mutableIntStateOf(-1) }
    var useLegacySplitCrop by remember { mutableStateOf(false) }
    var autoCropOnImport by remember { mutableStateOf(true) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var importErrorDetail by remember { mutableStateOf<String?>(null) }

    importErrorDetail?.let { detailText ->
        AlertDialog(
            onDismissRequest = { importErrorDetail = null },
            title = { Text("Görsel Okunamadı") },
            text = { Text(detailText) },
            confirmButton = {
                TextButton(onClick = { importErrorDetail = null }) {
                    Text("Tamam")
                }
            }
        )
    }

    var pendingCameraUriStr by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(pages, selectedFilter) {
        if (pages.isEmpty()) {
            filteredCache = emptyMap()
            return@LaunchedEffect
        }
        isFiltering = true
        val snapshot = pages.toList()
        val filter = selectedFilter
        val updated = withContext(Dispatchers.Default) {
            snapshot.associate { page ->
                val bmp = if (page.customFiltered) {
                    page.original
                } else {
                    PdfAndTiffExporter.applyDocumentFilter(page.original, filter)
                }
                page.id to bmp
            }
        }
        filteredCache = updated
        isFiltering = false
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uriStr = pendingCameraUriStr
        val tempPath = pendingCameraPath
        pendingCameraUriStr = null
        pendingCameraPath = null

        if (success && uriStr != null) {
            isImporting = true
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    val decoded = PdfAndTiffExporter.decodeOrientedBitmapWithReason(context, Uri.parse(uriStr), 1800)
                    if (tempPath != null) {
                        runCatching { File(tempPath).delete() }
                    }
                    decoded
                }
                isImporting = false
                val rawBmp = outcome.bitmap
                if (rawBmp != null) {
                    val (finalBmp, didAutoCrop) = if (autoCropOnImport) {
                        withContext(Dispatchers.Default) {
                            autoCropAndDeskewIfConfident(rawBmp)
                        }
                    } else {
                        rawBmp to false
                    }
                    val pageId = nextPageId++
                    pages = pages + CapturedPage(pageId, finalBmp)
                    if (didAutoCrop) {
                        snackbarHostState.showSnackbar("Belge köşeleri otomatik kırpıldı ve hizalandı.")
                    }
                } else {
                    importErrorDetail = outcome.error ?: "Fotoğraf okunamadı."
                }
            }
        } else if (tempPath != null) {
            runCatching { File(tempPath).delete() }
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val (file, uri) = fileManager.createCameraTempFile(docType.fileTag.lowercase())
            pendingCameraPath = file.absolutePath
            pendingCameraUriStr = uri.toString()
            takePictureLauncher.launch(uri)
        }.onFailure { err ->
            scope.launch {
                snackbarHostState.showSnackbar("Kamera açılamadı: ${err.message ?: "bilinmeyen hata"}")
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Kamera izni verilmedi. Galeriden görsel seçebilirsiniz.")
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        isImporting = true
        scope.launch {
            val outcomes = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    PdfAndTiffExporter.decodeOrientedBitmapWithReason(context, uri, 1800)
                }
            }
            isImporting = false
            val loaded = outcomes.mapNotNull { it.bitmap }
            val failedReasons = outcomes.mapNotNull { it.error }
            if (loaded.isNotEmpty()) {
                val processed = if (autoCropOnImport) {
                    withContext(Dispatchers.Default) {
                        loaded.map { bmp -> autoCropAndDeskewIfConfident(bmp) }
                    }
                } else {
                    loaded.map { bmp -> bmp to false }
                }
                val appended = processed.map { (bmp, _) -> CapturedPage(nextPageId++, bmp) }
                val autoCroppedCount = processed.count { it.second }
                pages = pages + appended
                if (failedReasons.isNotEmpty()) {
                    importErrorDetail = "${loaded.size} görsel eklendi, ${failedReasons.size} görsel okunamadı.\n\n${failedReasons.first()}"
                } else if (autoCroppedCount > 0) {
                    snackbarHostState.showSnackbar("$autoCroppedCount görsel otomatik kırpıldı ve hizalandı.")
                }
            } else {
                importErrorDetail = failedReasons.firstOrNull()
                    ?: "Seçilen görseller okunamadı. Bilinmeyen bir çözümleme hatası oluştu."
            }
        }
    }

    fun handlePagesBack() {
        if (pages.isNotEmpty()) {
            showDiscardDialog = true
        } else {
            onClose()
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Taramadan çıkılsın mı?") },
            text = { Text("Kaydedilmemiş ${pages.size} sayfa silinecek.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        onClose()
                    }
                ) {
                    Text("Çık")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Devam Et")
                }
            }
        )
    }

    when (step) {
        ScanStep.CROP -> {
            val target = pages.getOrNull(cropTargetIndex)
            if (target == null) {
                useLegacySplitCrop = false
                step = ScanStep.PAGES
            } else if (useLegacySplitCrop) {
                PerspectiveCropScreen(
                    sourceBitmap = target.original,
                    pageLabel = pageSlotLabel(docType, cropTargetIndex),
                    allowDoublePageSplit = docType == DocumentType.MAHKEME,
                    onApply = { croppedList ->
                        if (croppedList.isNotEmpty()) {
                            val newItems = croppedList.map { bmp ->
                                CapturedPage(nextPageId++, bmp, customFiltered = target.customFiltered)
                            }
                            val mutable = pages.toMutableList()
                            if (cropTargetIndex in mutable.indices) {
                                mutable.removeAt(cropTargetIndex)
                                mutable.addAll(cropTargetIndex, newItems)
                                pages = mutable
                            }
                        }
                        useLegacySplitCrop = false
                        cropTargetIndex = -1
                        step = ScanStep.PAGES
                    },
                    onCancel = {
                        useLegacySplitCrop = false
                        cropTargetIndex = -1
                        step = ScanStep.PAGES
                    }
                )
            } else {
                val initPreset = if (target.customFiltered) {
                    EnhancePreset.ORIGINAL
                } else {
                    scanFilterToPreset(selectedFilter)
                }
                DocumentEditorDialog(
                    sourceBitmap = target.original,
                    initialPreset = initPreset,
                    onApply = { editedBmp ->
                        val mutable = pages.toMutableList()
                        if (cropTargetIndex in mutable.indices) {
                            mutable[cropTargetIndex] = CapturedPage(
                                id = nextPageId++,
                                original = editedBmp,
                                customFiltered = true
                            )
                            pages = mutable
                        }
                        useLegacySplitCrop = false
                        cropTargetIndex = -1
                        step = ScanStep.PAGES
                    },
                    onDismiss = {
                        useLegacySplitCrop = false
                        cropTargetIndex = -1
                        step = ScanStep.PAGES
                    },
                    onSplitDoublePage = if (docType == DocumentType.MAHKEME) {
                        { useLegacySplitCrop = true }
                    } else {
                        null
                    }
                )
            }
        }

        ScanStep.REVIEW -> {
            val processedPages = remember(pages, filteredCache) {
                pages.map { p -> filteredCache[p.id] ?: p.original }
            }
            BackHandler {
                if (!isSaving) step = ScanStep.PAGES
            }
            DocumentReviewForm(
                docType = docType,
                pages = processedPages,
                providerConfigs = providerConfigs,
                dbHelper = dbHelper,
                isSaving = isSaving,
                onSaveRequested = { draft, cName, cIdNo ->
                    if (isSaving) return@DocumentReviewForm
                    isSaving = true
                    val pagesSnapshot = pages.toList()
                    val filterSnapshot = selectedFilter
                    val stackSnapshot = stackTwoPerPage
                    scope.launch {
                        val saveResult = withContext(Dispatchers.IO) {
                            runCatching {
                                val finalBitmaps = pagesSnapshot.map { p ->
                                    if (p.customFiltered) {
                                        p.original
                                    } else {
                                        filteredCache[p.id]
                                            ?: PdfAndTiffExporter.applyDocumentFilter(p.original, filterSnapshot)
                                    }
                                }
                                val folder = dbHelper.createOrGetCreditor(cName, cIdNo)
                                val targetDir = fileManager.creditorDir(folder.folderSlug)
                                val preparedDraft = draft.copy(
                                    creditorId = folder.id,
                                    creditorName = folder.name,
                                    creditorIdNo = folder.taxOrTcNo
                                )
                                val baseName = DocumentSummaryBuilder.buildCleanPdfBaseName(preparedDraft)
                                val pdfFile = fileManager.uniqueTargetFile(targetDir, baseName, "pdf")
                                PdfAndTiffExporter.buildA4Pdf(
                                    pages = finalBitmaps,
                                    outputFile = pdfFile,
                                    stackTwoPerPage = stackSnapshot
                                )
                                val finalDoc = preparedDraft.copy(
                                    pdfPath = pdfFile.absolutePath,
                                    title = DocumentSummaryBuilder.buildDocumentTitle(preparedDraft),
                                    warnings = DocumentSummaryBuilder.buildWarnings(preparedDraft)
                                )
                                val docId = dbHelper.saveDocument(finalDoc)
                                folder.id to docId
                            }
                        }
                        isSaving = false
                        saveResult.onSuccess { (creditorId, docId) ->
                            onSaved(creditorId, docId)
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(
                                "Kayıt başarısız: ${err.message ?: "bilinmeyen hata"}"
                            )
                        }
                    }
                },
                onBack = {
                    if (!isSaving) step = ScanStep.PAGES
                }
            )
        }

        ScanStep.PAGES -> {
            BackHandler { handlePagesBack() }

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = "${docType.label} Tara",
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${pages.size} sayfa hazır",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { handlePagesBack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Geri"
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            titleContentColor = MaterialTheme.colorScheme.onPrimary,
                            navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = when (docType) {
                                DocumentType.CEK -> "Önce çekin ön yüzünü, ardından ciro ve karşılıksız kaşesinin bulunduğu arka yüzünü çekin. İki yüz alt alta tek A4 PDF olarak birleştirilir."
                                DocumentType.BONO -> "Önce bononun ön yüzünü, varsa ciro ve protesto içeren arka yüzünü çekin. Renkli Temiz filtresi ıslak imza ve pulu korur."
                                DocumentType.MAHKEME -> "Sayfaları sırayla çekin. Karşılıklı iki açık sayfa çektiyseniz Kırp ekranından ortadan bölebilirsiniz."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    launchCameraCapture()
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            enabled = !isImporting,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Icon(imageVector = Icons.Filled.CameraAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Kamera")
                        }

                        OutlinedButton(
                            onClick = { galleryLauncher.launch("image/*") },
                            enabled = !isImporting,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Icon(imageVector = Icons.Filled.PhotoLibrary, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Galeriden Seç")
                        }
                    }

                    if (isImporting) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Görsel hazırlanıyor...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    if (pages.isNotEmpty()) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Görüntü Filtresi",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ScanFilter.entries.forEach { filter ->
                                        FilterChip(
                                            selected = selectedFilter == filter,
                                            onClick = { selectedFilter = filter },
                                            label = { Text(filter.label) }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "İçe aktarırken otomatik kırp ve hizala",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = autoCropOnImport,
                                        onCheckedChange = { autoCropOnImport = it }
                                    )
                                }
                                if (pages.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            val snapshot = pages.toList()
                                            isImporting = true
                                            scope.launch {
                                                val batchRes = withContext(Dispatchers.Default) {
                                                    snapshot.map { page ->
                                                        val (bmp, cropped) = autoCropAndDeskewIfConfident(page.original)
                                                        if (cropped) {
                                                            CapturedPage(
                                                                id = nextPageId++,
                                                                original = bmp,
                                                                customFiltered = page.customFiltered
                                                            ) to true
                                                        } else {
                                                            page to false
                                                        }
                                                    }
                                                }
                                                isImporting = false
                                                val changed = batchRes.count { it.second }
                                                if (changed > 0) {
                                                    pages = batchRes.map { it.first }
                                                    snackbarHostState.showSnackbar("$changed sayfa otomatik kırpıldı ve hizalandı.")
                                                } else {
                                                    snackbarHostState.showSnackbar("Belirgin dış kenar bulunamadı. Kırp düğmesiyle elle ayarlayabilirsin.")
                                                }
                                            }
                                        },
                                        enabled = !isImporting && !isFiltering,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Tüm Sayfaları Oto Kırp ve Hizala")
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "İki yüzü tek A4 sayfada alt alta birleştir",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = stackTwoPerPage,
                                        onCheckedChange = { stackTwoPerPage = it }
                                    )
                                }
                            }
                        }
                    }

                    pages.forEachIndexed { index, page ->
                        val previewBmp = filteredCache[page.id] ?: page.original
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = pageSlotLabel(docType, index),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (index > 0) {
                                        IconButton(
                                            onClick = {
                                                val list = pages.toMutableList()
                                                val item = list.removeAt(index)
                                                list.add(index - 1, item)
                                                pages = list
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.ArrowUpward,
                                                contentDescription = "Yukarı taşı",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (index < pages.lastIndex) {
                                        IconButton(
                                            onClick = {
                                                val list = pages.toMutableList()
                                                val item = list.removeAt(index)
                                                list.add(index + 1, item)
                                                pages = list
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.ArrowDownward,
                                                contentDescription = "Aşağı taşı",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            pages = pages.filterNot { it.id == page.id }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Sayfayı sil",
                                            tint = Color(0xFFB42318),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFFECEFF4), RoundedCornerShape(10.dp))
                                        .padding(4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = remember(previewBmp) { previewBmp.asImageBitmap() },
                                        contentDescription = pageSlotLabel(docType, index),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 140.dp, max = 300.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            cropTargetIndex = index
                                            step = ScanStep.CROP
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Crop,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (docType == DocumentType.MAHKEME) "Kırp / Böl" else "Kırp")
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                val rotated = withContext(Dispatchers.Default) {
                                                    PdfAndTiffExporter.rotateBitmap90(page.original)
                                                }
                                                pages = pages.map {
                                                    if (it.id == page.id) it.copy(original = rotated) else it
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.RotateRight,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Döndür")
                                    }
                                }
                            }
                        }
                    }

                    if (pages.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Henüz sayfa eklenmedi",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Yukarıdaki Kamera veya Galeriden Seç düğmesini kullanarak başlayın.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { step = ScanStep.REVIEW },
                        enabled = pages.isNotEmpty() && !isImporting && !isFiltering,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    ) {
                        Text(if (isFiltering) "Filtre uygulanıyor..." else "Onay Kartına Geç")
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            }
        }
    }
}

private fun pageSlotLabel(docType: DocumentType, index: Int): String {
    return when (docType) {
        DocumentType.CEK, DocumentType.BONO -> when (index) {
            0 -> "Ön Yüz"
            1 -> "Arka Yüz"
            else -> "Ek Sayfa ${index + 1}"
        }
        DocumentType.MAHKEME -> "Sayfa ${index + 1}"
    }
}
