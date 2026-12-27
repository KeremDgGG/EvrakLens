package com.evraklens.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.evraklens.app.data.EvrakDatabaseHelper
import com.evraklens.app.data.EvrakFileManager
import com.evraklens.app.export.PdfAndTiffExporter
import com.evraklens.app.model.CreditorFolder
import com.evraklens.app.model.DocumentStatus
import com.evraklens.app.model.DocumentType
import com.evraklens.app.model.EvrakDocument
import com.evraklens.app.validation.DocumentSummaryBuilder
import com.evraklens.app.validation.TurkishIdValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class PdfPreviewState(
    val exists: Boolean = false,
    val pageCount: Int = 0,
    val sizeBytes: Long = 0L,
    val thumbnail: Bitmap? = null,
    val loaded: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreditorDetailScreen(
    creditorId: Long,
    highlightDocId: Long?,
    dbHelper: EvrakDatabaseHelper,
    fileManager: EvrakFileManager,
    onStartScan: (DocumentType) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var refreshTick by remember { mutableIntStateOf(0) }
    var selectedStatus by remember { mutableStateOf<DocumentStatus?>(null) }
    var folder by remember { mutableStateOf<CreditorFolder?>(null) }
    var allDocuments by remember { mutableStateOf<List<EvrakDocument>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    var showNewScanDialog by remember { mutableStateOf(false) }
    var showDeleteFolderDialog by remember { mutableStateOf(false) }
    var statusEditDoc by remember { mutableStateOf<EvrakDocument?>(null) }
    var noteEditDoc by remember { mutableStateOf<EvrakDocument?>(null) }
    var shareTargetDoc by remember { mutableStateOf<EvrakDocument?>(null) }
    var deleteTargetDoc by remember { mutableStateOf<EvrakDocument?>(null) }
    var viewerDoc by remember { mutableStateOf<EvrakDocument?>(null) }

    LaunchedEffect(highlightDocId) {
        if (highlightDocId != null && highlightDocId > 0L) {
            snackbarHostState.showSnackbar("Temiz PDF oluşturuldu ve klasöre kaydedildi.")
        }
    }

    LaunchedEffect(creditorId, refreshTick) {
        isLoading = true
        val loaded = withContext(Dispatchers.IO) {
            val f = dbHelper.getCreditorById(creditorId)
            val docs = if (f != null) dbHelper.getDocumentsForCreditor(creditorId, null) else emptyList()
            f to docs
        }
        folder = loaded.first
        allDocuments = loaded.second
        isLoading = false
    }

    val visibleDocs = remember(allDocuments, selectedStatus) {
        if (selectedStatus == null) {
            allDocuments
        } else {
            allDocuments.filter { it.status == selectedStatus }
        }
    }

    fun copyNoteToClipboard(doc: EvrakDocument) {
        val text = DocumentSummaryBuilder.buildClipboardText(doc)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("EvrakLens Notu", text))
        scope.launch {
            snackbarHostState.showSnackbar("Alacaklı, borçlu ve bakiye notu panoya kopyalandı.")
        }
    }

    fun openPdfExternal(doc: EvrakDocument) {
        val file = File(doc.pdfPath)
        if (!file.exists()) {
            scope.launch { snackbarHostState.showSnackbar("PDF dosyası bulunamadı.") }
            return
        }
        runCatching {
            fileManager.openFile(file, "application/pdf")
        }.onFailure {
            scope.launch { snackbarHostState.showSnackbar("Cihazda uygun PDF görüntüleyici bulunamadı.") }
        }
    }

    fun sharePdf(doc: EvrakDocument, includeNote: Boolean) {
        val file = File(doc.pdfPath)
        if (!file.exists()) {
            scope.launch { snackbarHostState.showSnackbar("PDF dosyası bulunamadı.") }
            return
        }
        val extraText = if (includeNote) DocumentSummaryBuilder.buildClipboardText(doc) else null
        runCatching {
            fileManager.shareFile(file, "application/pdf", "PDF Paylaş", extraText)
        }.onFailure {
            scope.launch { snackbarHostState.showSnackbar("Paylaşım penceresi açılamadı.") }
        }
    }

    fun shareAsUyapTiff(doc: EvrakDocument, bilevel: Boolean) {
        val pdfFile = File(doc.pdfPath)
        if (!pdfFile.exists()) {
            scope.launch { snackbarHostState.showSnackbar("Kaynak PDF dosyası bulunamadı.") }
            return
        }
        busyMessage = if (bilevel) {
            "UYAP uyumlu siyah-beyaz TIFF hazırlanıyor..."
        } else {
            "UYAP uyumlu gri ton TIFF hazırlanıyor..."
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val suffix = if (bilevel) "uyap_sb" else "uyap_gri"
                    val targetDir = pdfFile.parentFile ?: fileManager.documentsRoot
                    val tiffFile = File(targetDir, "${pdfFile.nameWithoutExtension}_$suffix.tif")
                    PdfAndTiffExporter.convertPdfToUyapTiff(
                        pdfFile = pdfFile,
                        outputTiffFile = tiffFile,
                        bilevel = bilevel,
                        dpi = 150,
                        maxWidth = 1240
                    )
                    dbHelper.updateTiffPath(doc.id, tiffFile.absolutePath)
                    tiffFile
                }
            }
            busyMessage = null
            result.onSuccess { tiffFile ->
                refreshTick++
                runCatching {
                    fileManager.shareFile(tiffFile, "image/tiff", "TIFF Paylaş")
                }.onFailure {
                    snackbarHostState.showSnackbar("Paylaşım penceresi açılamadı.")
                }
            }.onFailure { err ->
                snackbarHostState.showSnackbar("TIFF üretilemedi: ${err.message ?: "bilinmeyen hata"}")
            }
        }
    }

    if (busyMessage != null) {
        Dialog(onDismissRequest = {}) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = busyMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }

    if (showNewScanDialog) {
        AlertDialog(
            onDismissRequest = { showNewScanDialog = false },
            title = { Text("Yeni Evrak Türü") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showNewScanDialog = false
                            onStartScan(DocumentType.CEK)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Çek Tara") }
                    OutlinedButton(
                        onClick = {
                            showNewScanDialog = false
                            onStartScan(DocumentType.BONO)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Bono Tara") }
                    OutlinedButton(
                        onClick = {
                            showNewScanDialog = false
                            onStartScan(DocumentType.MAHKEME)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Mahkeme ve İcra Evrakı") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showNewScanDialog = false }) { Text("Kapat") }
            }
        )
    }

    if (showDeleteFolderDialog) {
        val currentFolder = folder
        AlertDialog(
            onDismissRequest = { showDeleteFolderDialog = false },
            title = { Text("Klasör silinsin mi?") },
            text = {
                Text(
                    "${currentFolder?.name.orEmpty()} klasöründeki ${allDocuments.size} evrak ve tüm PDF dosyaları kalıcı olarak silinecek."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteFolderDialog = false
                        val docsCopy = allDocuments.toList()
                        val slug = currentFolder?.folderSlug.orEmpty()
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                docsCopy.forEach { d ->
                                    fileManager.deleteFileQuietly(d.pdfPath)
                                    fileManager.deleteFileQuietly(d.tiffPath)
                                }
                                if (slug.isNotBlank()) {
                                    fileManager.deleteCreditorFolderFiles(slug)
                                }
                                dbHelper.deleteCreditor(creditorId)
                            }
                            onBack()
                        }
                    }
                ) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteFolderDialog = false }) { Text("Vazgeç") }
            }
        )
    }

    statusEditDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { statusEditDoc = null },
            title = { Text("Evrak Durumunu Güncelle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DocumentStatus.entries.forEach { st ->
                        val isCurrent = target.status == st
                        if (isCurrent) {
                            Button(
                                onClick = { statusEditDoc = null },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(st.label) }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    statusEditDoc = null
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            dbHelper.updateDocumentStatus(target.id, st)
                                        }
                                        refreshTick++
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(st.label) }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { statusEditDoc = null }) { Text("Kapat") }
            }
        )
    }

    noteEditDoc?.let { target ->
        var noteText by remember(target.id) { mutableStateOf(target.officeNote) }
        AlertDialog(
            onDismissRequest = { noteEditDoc = null },
            title = { Text("Ofis Notu") },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    placeholder = { Text("Örn. Asıl çek ofis kasasında, ihtiyati haciz hazırlanacak.") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        noteEditDoc = null
                        val savedNote = noteText.trim()
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                dbHelper.updateOfficeNote(target.id, savedNote)
                            }
                            refreshTick++
                            snackbarHostState.showSnackbar("Ofis notu güncellendi.")
                        }
                    }
                ) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { noteEditDoc = null }) { Text("Vazgeç") }
            }
        )
    }

    shareTargetDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { shareTargetDoc = null },
            title = { Text("Paylaşım Biçimi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            shareTargetDoc = null
                            sharePdf(target, includeNote = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Temiz PDF Paylaş") }
                    OutlinedButton(
                        onClick = {
                            shareTargetDoc = null
                            sharePdf(target, includeNote = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("PDF ve Açıklama Notu Paylaş") }
                    OutlinedButton(
                        onClick = {
                            shareTargetDoc = null
                            shareAsUyapTiff(target, bilevel = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("UYAP Siyah-Beyaz TIFF Paylaş") }
                    OutlinedButton(
                        onClick = {
                            shareTargetDoc = null
                            shareAsUyapTiff(target, bilevel = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("UYAP Gri Ton TIFF Paylaş") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { shareTargetDoc = null }) { Text("Kapat") }
            }
        )
    }

    deleteTargetDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTargetDoc = null },
            title = { Text("Evrak silinsin mi?") },
            text = { Text("${target.title} kaydı ve bağlı PDF ile TIFF dosyaları silinecek.") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTargetDoc = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                dbHelper.deleteDocument(target.id)
                                fileManager.deleteFileQuietly(target.pdfPath)
                                fileManager.deleteFileQuietly(target.tiffPath)
                            }
                            refreshTick++
                            snackbarHostState.showSnackbar("Evrak silindi.")
                        }
                    }
                ) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetDoc = null }) { Text("Vazgeç") }
            }
        )
    }

    viewerDoc?.let { target ->
        PdfPageViewerDialog(
            doc = target,
            onOpenExternal = {
                viewerDoc = null
                openPdfExternal(target)
            },
            onDismiss = { viewerDoc = null }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = folder?.name ?: "Alacaklı Klasörü",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        folder?.let { f ->
                            Text(
                                text = buildString {
                                    if (f.taxOrTcNo.isNotBlank()) append("No: ${f.taxOrTcNo} · ")
                                    append("${f.documentCount} evrak")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri"
                        )
                    }
                },
                actions = {
                    if (folder != null) {
                        IconButton(onClick = { showDeleteFolderDialog = true }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Klasörü sil"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        if (isLoading && folder == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(strokeWidth = 2.5.dp)
            }
        } else if (folder == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Klasör kaydı bulunamadı.")
            }
        } else {
            val currentFolder = requireNotNull(folder)
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "folder_summary") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MoneySummaryLine(
                                    label = "Toplam Evrak Bedeli",
                                    value = TurkishIdValidator.formatTurkishCurrency(currentFolder.totalAmountKurus)
                                )
                                MoneySummaryLine(
                                    label = "Toplam Kısmi Ödeme",
                                    value = TurkishIdValidator.formatTurkishCurrency(currentFolder.totalPaidKurus)
                                )
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                MoneySummaryLine(
                                    label = "Toplam Bakiye Alacak",
                                    value = TurkishIdValidator.formatTurkishCurrency(currentFolder.totalRemainingKurus),
                                    emphasized = true
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showNewScanDialog = true },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Yeni Evrak")
                            }

                            OutlinedButton(
                                onClick = {
                                    busyMessage = "Toplu ZIP paketi hazırlanıyor..."
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching {
                                                fileManager.exportCreditorZip(currentFolder, allDocuments)
                                            }
                                        }
                                        busyMessage = null
                                        res.onSuccess { zip ->
                                            runCatching {
                                                fileManager.shareFile(zip, "application/zip", "ZIP Paket Paylaş")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar("Paylaşım penceresi açılamadı.")
                                            }
                                        }.onFailure { err ->
                                            snackbarHostState.showSnackbar("ZIP oluşturulamadı: ${err.message ?: "hata"}")
                                        }
                                    }
                                },
                                enabled = allDocuments.isNotEmpty(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Archive,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ZIP Paylaş")
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching {
                                                fileManager.exportCreditorCsv(currentFolder, allDocuments)
                                            }
                                        }
                                        res.onSuccess { csv ->
                                            runCatching {
                                                fileManager.shareFile(csv, "text/csv", "CSV Liste Paylaş")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar("Paylaşım penceresi açılamadı.")
                                            }
                                        }.onFailure { err ->
                                            snackbarHostState.showSnackbar("CSV oluşturulamadı: ${err.message ?: "hata"}")
                                        }
                                    }
                                },
                                enabled = allDocuments.isNotEmpty(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.TableChart,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("CSV Liste")
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = selectedStatus == null,
                                onClick = { selectedStatus = null },
                                label = { Text("Tümü") }
                            )
                            DocumentStatus.entries.forEach { st ->
                                FilterChip(
                                    selected = selectedStatus == st,
                                    onClick = { selectedStatus = st },
                                    label = { Text(st.label) }
                                )
                            }
                        }
                    }
                }

                if (visibleDocs.isEmpty()) {
                    item(key = "empty_docs") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (selectedStatus == null) {
                                    "Bu klasörde henüz evrak yok."
                                } else {
                                    "Bu durumda evrak bulunmuyor."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(visibleDocs, key = { it.id }) { doc ->
                        DocumentCard(
                            doc = doc,
                            isHighlighted = highlightDocId == doc.id,
                            onPreviewPdf = { viewerDoc = doc },
                            onOpenPdf = { openPdfExternal(doc) },
                            onShare = { shareTargetDoc = doc },
                            onCopyNote = { copyNoteToClipboard(doc) },
                            onEditStatus = { statusEditDoc = doc },
                            onEditNote = { noteEditDoc = doc },
                            onDelete = { deleteTargetDoc = doc }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentCard(
    doc: EvrakDocument,
    isHighlighted: Boolean,
    onPreviewPdf: () -> Unit,
    onOpenPdf: () -> Unit,
    onShare: () -> Unit,
    onCopyNote: () -> Unit,
    onEditStatus: () -> Unit,
    onEditNote: () -> Unit,
    onDelete: () -> Unit
) {
    var previewState by remember(doc.id, doc.pdfPath) { mutableStateOf(PdfPreviewState()) }

    LaunchedEffect(doc.id, doc.pdfPath) {
        previewState = withContext(Dispatchers.IO) {
            val file = File(doc.pdfPath)
            if (!file.exists()) {
                PdfPreviewState(exists = false, loaded = true)
            } else {
                PdfPreviewState(
                    exists = true,
                    pageCount = PdfAndTiffExporter.getPdfPageCount(file),
                    sizeBytes = file.length(),
                    thumbnail = PdfAndTiffExporter.renderPdfPageBitmap(file, 0, 520),
                    loaded = true
                )
            }
        }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isHighlighted) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TagBadge(
                    text = doc.docType.label,
                    bg = MaterialTheme.colorScheme.primary,
                    fg = MaterialTheme.colorScheme.onPrimary
                )
                TagBadge(
                    text = doc.status.label,
                    bg = MaterialTheme.colorScheme.primaryContainer,
                    fg = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = onEditStatus
                )
                if (doc.docType != DocumentType.MAHKEME) {
                    TagBadge(
                        text = "Kalan: ${TurkishIdValidator.formatTurkishCurrency(doc.remainingKurus, doc.currency)}",
                        bg = Color(0xFFE6F4EA),
                        fg = Color(0xFF14532D)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .width(104.dp)
                        .height(142.dp)
                        .background(Color(0xFFECEFF4), RoundedCornerShape(10.dp))
                        .clickable(enabled = previewState.exists) { onPreviewPdf() },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        !previewState.loaded -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        previewState.thumbnail != null -> {
                            Image(
                                bitmap = remember(previewState.thumbnail) {
                                    previewState.thumbnail!!.asImageBitmap()
                                },
                                contentDescription = "PDF Önizleme",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(4.dp)
                            )
                        }
                        else -> Text(
                            text = if (previewState.exists) "Önizleme yok" else "Dosya yok",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = doc.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append("Alacaklı: ${doc.creditorName}")
                            if (doc.creditorIdNo.isNotBlank()) {
                                append(" · No: ${doc.creditorIdNo}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (previewState.exists) {
                        Text(
                            text = "${previewState.pageCount} sayfa · ${formatFileSize(previewState.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (doc.bankOrCourtName.isNotBlank()) {
                        Text(
                            text = doc.bankOrCourtName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (doc.serialOrCaseNo.isNotBlank()) {
                        Text(
                            text = "No: ${doc.serialOrCaseNo}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (doc.dueOrIbrazDate.isNotBlank()) {
                        val dateLabel = when (doc.docType) {
                            DocumentType.CEK -> "İbraz"
                            DocumentType.BONO -> "Vade"
                            DocumentType.MAHKEME -> "Kritik Tarih"
                        }
                        Text(
                            text = "$dateLabel: ${doc.dueOrIbrazDate}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (doc.aiSource.isNotBlank()) {
                        Text(
                            text = "Çözümleme: ${doc.aiSource}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (doc.debtors.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Borçlular",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        doc.debtors.forEachIndexed { idx, p ->
                            val idText = if (p.idNumber.isNotBlank()) {
                                "${p.idType.ifBlank { "No" }}: ${p.idNumber}"
                            } else {
                                "TC veya vergi no belgede yer almıyor"
                            }
                            Text(
                                text = "${idx + 1}. ${p.name} · ${p.role.label} · $idText",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (!p.idValid && p.idNumber.isNotBlank()) {
                                    Color(0xFFB42318)
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            }

            if (doc.docType != DocumentType.MAHKEME) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        MoneySummaryLine(
                            label = "Evrak Bedeli",
                            value = TurkishIdValidator.formatTurkishCurrency(doc.amountKurus, doc.currency)
                        )
                        MoneySummaryLine(
                            label = "Takas veya Kısmi Ödeme",
                            value = TurkishIdValidator.formatTurkishCurrency(doc.paidKurus, doc.currency)
                        )
                        MoneySummaryLine(
                            label = "Bakiye Asıl Alacak",
                            value = TurkishIdValidator.formatTurkishCurrency(doc.remainingKurus, doc.currency),
                            emphasized = true
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            if (doc.hasDishonorStamp) {
                                TagBadge(
                                    text = "Karşılıksız",
                                    bg = Color(0xFFFDECEA),
                                    fg = Color(0xFFB42318)
                                )
                            }
                            if (doc.hasTakasPayment) {
                                TagBadge(
                                    text = "Takas Ödeme",
                                    bg = Color(0xFFFFF4E5),
                                    fg = Color(0xFF92400E)
                                )
                            }
                            if (doc.hasProtest) {
                                TagBadge(
                                    text = "Protestolu",
                                    bg = Color(0xFFFDECEA),
                                    fg = Color(0xFFB42318)
                                )
                            }
                        }
                    }
                }
            }

            if (doc.autoSummary.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFF2F6FC),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Açıklama",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = doc.autoSummary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (doc.warnings.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFFF4E5),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = Color(0xFFB45309),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Kontrol Notları",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF92400E),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        doc.warnings.forEach { w ->
                            Text(
                                text = "• $w",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF78350F)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ofis Notu",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = doc.officeNote.ifBlank { "Henüz not eklenmedi." },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (doc.officeNote.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
                IconButton(onClick = onEditNote) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Ofis notunu düzenle",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider()

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenPdf,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PictureAsPdf,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("PDF Aç")
                }

                Button(
                    onClick = onShare,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Paylaş")
                }

                OutlinedButton(
                    onClick = onCopyNote,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Notu Kopyala")
                }

                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Evrakı sil",
                        tint = Color(0xFFB42318)
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfPageViewerDialog(
    doc: EvrakDocument,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit
) {
    var pageIndex by remember { mutableIntStateOf(0) }
    var pageCount by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(doc.pdfPath, pageIndex) {
        isLoading = true
        val res = withContext(Dispatchers.IO) {
            val file = File(doc.pdfPath)
            val total = PdfAndTiffExporter.getPdfPageCount(file)
            val bmp = PdfAndTiffExporter.renderPdfPageBitmap(file, pageIndex, 1080)
            total to bmp
        }
        pageCount = res.first
        pageBitmap = res.second
        isLoading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = doc.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = if (pageCount > 0) "Sayfa ${pageIndex + 1} / $pageCount" else "PDF önizleme",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = "Kapat")
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 260.dp, max = 520.dp)
                        .background(Color(0xFFECEFF4), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
                    } else if (pageBitmap != null) {
                        Image(
                            bitmap = remember(pageBitmap) { pageBitmap!!.asImageBitmap() },
                            contentDescription = "PDF Sayfası",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(6.dp)
                        )
                    } else {
                        Text("PDF sayfası açılamadı.")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pageCount > 1) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (pageIndex > 0) pageIndex-- },
                                enabled = pageIndex > 0
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Önceki sayfa"
                                )
                            }
                            IconButton(
                                onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                                enabled = pageIndex < pageCount - 1
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Sonraki sayfa"
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }

                    Button(onClick = onOpenExternal) {
                        Icon(
                            imageVector = Icons.Filled.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Dışarıda Aç")
                    }
                }
            }
        }
    }
}

@Composable
private fun TagBadge(
    text: String,
    bg: Color,
    fg: Color,
    onClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
        modifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MoneySummaryLine(
    label: String,
    value: String,
    emphasized: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = if (emphasized) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            text = value,
            style = if (emphasized) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(Locale.forLanguageTag("tr-TR"), "%.0f KB", kb)
    } else {
        String.format(Locale.forLanguageTag("tr-TR"), "%.1f MB", kb / 1024.0)
    }
}
