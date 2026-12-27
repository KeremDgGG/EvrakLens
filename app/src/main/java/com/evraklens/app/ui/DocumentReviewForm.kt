package com.evraklens.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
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
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.evraklens.app.ai.AiVisionClient
import com.evraklens.app.data.ApiProviderConfig
import com.evraklens.app.data.ApiProviderType
import com.evraklens.app.data.EvrakDatabaseHelper
import com.evraklens.app.model.CreditorFolder
import com.evraklens.app.model.DocumentStatus
import com.evraklens.app.model.DocumentType
import com.evraklens.app.model.EvrakDocument
import com.evraklens.app.model.PartyInfo
import com.evraklens.app.model.PartyRole
import com.evraklens.app.validation.DocumentSummaryBuilder
import com.evraklens.app.validation.TurkishIdValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EditableParty(
    val localId: Long,
    val role: PartyRole,
    val name: String,
    val idNumber: String,
    val sourceHint: String = ""
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DocumentReviewForm(
    docType: DocumentType,
    pages: List<Bitmap>,
    providerConfigs: List<ApiProviderConfig>,
    dbHelper: EvrakDatabaseHelper,
    isSaving: Boolean,
    onSaveRequested: (draft: EvrakDocument, creditorName: String, creditorIdNo: String) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var nextPartyLocalId by remember { mutableLongStateOf(1L) }

    val activeProviders = remember(providerConfigs) {
        providerConfigs.filter {
            it.enabled &&
                it.baseUrl.isNotBlank() &&
                it.modelName.isNotBlank() &&
                (it.type == ApiProviderType.OPENAI_COMPATIBLE || it.apiKey.isNotBlank())
        }
    }

    var creditorName by remember { mutableStateOf("") }
    var creditorIdNo by remember { mutableStateOf("") }
    var endorsementCandidates by remember { mutableStateOf<List<PartyInfo>>(emptyList()) }
    var matchedFolder by remember { mutableStateOf<CreditorFolder?>(null) }

    val defaultDebtorRole = remember(docType) {
        when (docType) {
            DocumentType.CEK -> PartyRole.KESIDECI
            DocumentType.BONO -> PartyRole.DUZENLEYEN
            DocumentType.MAHKEME -> PartyRole.DIGER
        }
    }

    var debtors by remember(docType) {
        mutableStateOf(
            if (docType == DocumentType.MAHKEME) {
                emptyList()
            } else {
                listOf(EditableParty(localId = 0L, role = defaultDebtorRole, name = "", idNumber = ""))
            }
        )
    }

    var status by remember(docType) {
        mutableStateOf(
            if (docType == DocumentType.MAHKEME) DocumentStatus.ARSIV else DocumentStatus.IHTIYATI_HACIZ
        )
    }

    var amountInput by remember { mutableStateOf("") }
    var paidInput by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("TL") }
    var writtenAmountText by remember { mutableStateOf("") }
    var issueDate by remember { mutableStateOf("") }
    var dueOrIbrazDate by remember { mutableStateOf("") }
    var placeOfIssue by remember { mutableStateOf("") }
    var bankOrCourtName by remember { mutableStateOf("") }
    var serialOrCaseNo by remember { mutableStateOf("") }
    var hasDishonorStamp by remember { mutableStateOf(false) }
    var hasTakasPayment by remember { mutableStateOf(false) }
    var hasProtest by remember { mutableStateOf(false) }
    var paymentNote by remember { mutableStateOf("") }
    var autoSummary by remember { mutableStateOf("") }
    var officeNote by remember { mutableStateOf("") }

    var aiSource by remember { mutableStateOf("") }
    var aiObservationNote by remember { mutableStateOf("") }
    var uncertainFields by remember { mutableStateOf<List<String>>(emptyList()) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var aiErrorText by remember { mutableStateOf("") }
    var showAiConsentDialog by remember { mutableStateOf(false) }
    var showCreditorError by remember { mutableStateOf(false) }

    LaunchedEffect(creditorName, creditorIdNo) {
        matchedFolder = if (creditorName.isBlank() && creditorIdNo.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                dbHelper.findMatchingCreditor(creditorName, creditorIdNo)
            }
        }
    }

    val amountKurus = remember(amountInput) { TurkishIdValidator.parseAmountToKurus(amountInput) }
    val paidKurus = remember(paidInput) { TurkishIdValidator.parseAmountToKurus(paidInput) }
    val creditorIdCheck = remember(creditorIdNo) { TurkishIdValidator.inspectIdNumber(creditorIdNo) }

    fun buildCurrentDraft(overrideSummary: String? = null): EvrakDocument {
        val partyList = mutableListOf<PartyInfo>()
        if (creditorName.isNotBlank()) {
            val cCheck = TurkishIdValidator.inspectIdNumber(creditorIdNo)
            partyList.add(
                PartyInfo(
                    role = PartyRole.ALACAKLI,
                    name = creditorName.trim(),
                    idNumber = cCheck.cleaned,
                    idType = cCheck.idType,
                    idValid = cCheck.isValid
                )
            )
        }
        debtors.filter { it.name.isNotBlank() }.forEach { ep ->
            val dCheck = TurkishIdValidator.inspectIdNumber(ep.idNumber)
            partyList.add(
                PartyInfo(
                    role = ep.role,
                    name = ep.name.trim(),
                    idNumber = dCheck.cleaned,
                    idType = dCheck.idType,
                    idValid = dCheck.isValid,
                    sourceHint = ep.sourceHint
                )
            )
        }

        val base = EvrakDocument(
            creditorName = creditorName.trim(),
            creditorIdNo = creditorIdCheck.cleaned,
            docType = docType,
            status = status,
            amountKurus = amountKurus,
            paidKurus = paidKurus,
            writtenAmountText = writtenAmountText.trim(),
            currency = currency,
            issueDate = issueDate.trim(),
            dueOrIbrazDate = dueOrIbrazDate.trim(),
            placeOfIssue = placeOfIssue.trim(),
            bankOrCourtName = bankOrCourtName.trim(),
            serialOrCaseNo = serialOrCaseNo.trim(),
            hasDishonorStamp = hasDishonorStamp,
            hasTakasPayment = hasTakasPayment,
            hasProtest = hasProtest,
            paymentNote = paymentNote.trim(),
            autoSummary = overrideSummary ?: autoSummary.trim(),
            officeNote = officeNote.trim(),
            aiSource = aiSource,
            parties = partyList
        )
        val warnings = DocumentSummaryBuilder.buildWarnings(base)
        return base.copy(
            title = DocumentSummaryBuilder.buildDocumentTitle(base),
            warnings = warnings
        )
    }

    val currentDraftPreview = remember(
        docType, status, creditorName, creditorIdNo, debtors, amountKurus, paidKurus,
        currency, writtenAmountText, issueDate, dueOrIbrazDate, placeOfIssue,
        bankOrCourtName, serialOrCaseNo, hasDishonorStamp, hasTakasPayment,
        hasProtest, paymentNote, autoSummary, officeNote, aiSource
    ) {
        buildCurrentDraft()
    }

    val fileNamePreview = remember(currentDraftPreview) {
        DocumentSummaryBuilder.buildCleanPdfBaseName(currentDraftPreview) + ".pdf"
    }

    fun runAiAnalysis() {
        if (isAnalyzing) return
        isAnalyzing = true
        aiErrorText = ""
        scope.launch {
            val result = AiVisionClient.analyzeDocument(
                providers = activeProviders,
                docType = docType,
                images = pages
            )
            isAnalyzing = false
            result.onSuccess { ai ->
                aiSource = ai.providerLabel
                aiObservationNote = ai.aiSummaryNote
                uncertainFields = ai.uncertainFields

                val combinedCandidates = mutableListOf<PartyInfo>()
                if (ai.suggestedCreditorName.isNotBlank()) {
                    val cCheck = TurkishIdValidator.inspectIdNumber(ai.suggestedCreditorIdNo)
                    combinedCandidates.add(
                        PartyInfo(
                            role = PartyRole.ALACAKLI,
                            name = ai.suggestedCreditorName.trim(),
                            idNumber = cCheck.cleaned,
                            idType = cCheck.idType,
                            idValid = cCheck.isValid,
                            sourceHint = ai.creditorSourceHint.ifBlank { "Yapay zeka öncelikli öneri" }
                        )
                    )
                }
                ai.endorsementCandidates.forEach { cand ->
                    val alreadyExists = combinedCandidates.any {
                        TurkishIdValidator.normalizeName(it.name) == TurkishIdValidator.normalizeName(cand.name)
                    }
                    if (!alreadyExists) {
                        combinedCandidates.add(cand)
                    }
                }
                endorsementCandidates = combinedCandidates

                val primaryCreditor = combinedCandidates.firstOrNull()
                if (primaryCreditor != null) {
                    creditorName = primaryCreditor.name
                    creditorIdNo = primaryCreditor.idNumber
                    showCreditorError = false
                }

                if (ai.debtors.isNotEmpty()) {
                    debtors = ai.debtors.map { p ->
                        val local = nextPartyLocalId++
                        EditableParty(
                            localId = local,
                            role = p.role,
                            name = p.name,
                            idNumber = p.idNumber,
                            sourceHint = p.sourceHint
                        )
                    }
                }

                if (ai.amountKurus > 0L) amountInput = TurkishIdValidator.formatKurusInput(ai.amountKurus)
                if (ai.paidKurus > 0L) paidInput = TurkishIdValidator.formatKurusInput(ai.paidKurus)
                if (ai.currency.isNotBlank()) currency = ai.currency.uppercase()
                if (ai.writtenAmountText.isNotBlank()) writtenAmountText = ai.writtenAmountText
                if (ai.issueDate.isNotBlank()) issueDate = ai.issueDate
                if (ai.dueOrIbrazDate.isNotBlank()) dueOrIbrazDate = ai.dueOrIbrazDate
                if (ai.placeOfIssue.isNotBlank()) placeOfIssue = ai.placeOfIssue
                if (ai.bankOrCourtName.isNotBlank()) bankOrCourtName = ai.bankOrCourtName
                if (ai.serialOrCaseNo.isNotBlank()) serialOrCaseNo = ai.serialOrCaseNo
                hasDishonorStamp = ai.hasDishonorStamp
                hasTakasPayment = ai.hasTakasPayment
                hasProtest = ai.hasProtest
                if (ai.paymentNote.isNotBlank()) paymentNote = ai.paymentNote

                val refreshed = EvrakDocument(
                    creditorName = creditorName.trim(),
                    creditorIdNo = TurkishIdValidator.inspectIdNumber(creditorIdNo).cleaned,
                    docType = docType,
                    status = status,
                    amountKurus = TurkishIdValidator.parseAmountToKurus(amountInput),
                    paidKurus = TurkishIdValidator.parseAmountToKurus(paidInput),
                    writtenAmountText = writtenAmountText.trim(),
                    currency = currency,
                    issueDate = issueDate.trim(),
                    dueOrIbrazDate = dueOrIbrazDate.trim(),
                    placeOfIssue = placeOfIssue.trim(),
                    bankOrCourtName = bankOrCourtName.trim(),
                    serialOrCaseNo = serialOrCaseNo.trim(),
                    hasDishonorStamp = hasDishonorStamp,
                    hasTakasPayment = hasTakasPayment,
                    hasProtest = hasProtest,
                    paymentNote = paymentNote.trim(),
                    parties = debtors.filter { it.name.isNotBlank() }.map { ep ->
                        val chk = TurkishIdValidator.inspectIdNumber(ep.idNumber)
                        PartyInfo(
                            role = ep.role,
                            name = ep.name.trim(),
                            idNumber = chk.cleaned,
                            idType = chk.idType,
                            idValid = chk.isValid
                        )
                    }
                )
                autoSummary = DocumentSummaryBuilder.buildAutoSummary(refreshed)
                snackbarHostState.showSnackbar("${ai.providerLabel} ile bilgiler dolduruldu. Lütfen kontrol edin.")
            }.onFailure { err ->
                aiErrorText = err.message ?: "Yapay zeka analizi sırasında hata oluştu."
            }
        }
    }

    if (showAiConsentDialog) {
        val providerNames = activeProviders.joinToString(", ") { it.type.title }
        AlertDialog(
            onDismissRequest = { showAiConsentDialog = false },
            title = { Text("Yapay Zeka Gönderim Onayı") },
            text = {
                Text(
                    "Taranan ${pages.size} görsel, şu sırayla tanımlı bağlantılara gönderilecek: $providerNames.\n\n" +
                        "Müvekkil kimlik ve evrak bilgileri içeriyorsa göndermeden önce bağlantının gizlilik koşullarından emin olun."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAiConsentDialog = false
                        runAiAnalysis()
                    }
                ) {
                    Text("Onayla ve Çözümle")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAiConsentDialog = false }) {
                    Text("Vazgeç")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Onay Kartı",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${docType.label} · ${pages.size} sayfa",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isSaving && !isAnalyzing) {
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Yapay Zeka Paneli
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Yapay Zeka ile Okuma",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (activeProviders.isNotEmpty()) {
                                    "${activeProviders.size} aktif bağlantı hazır. Hata halinde sıradakine geçer."
                                } else {
                                    "Aktif API yok. Alanları elle doldurabilir veya ayarlardan bağlantı ekleyebilirsiniz."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Button(
                        onClick = { showAiConsentDialog = true },
                        enabled = activeProviders.isNotEmpty() && !isAnalyzing && !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isAnalyzing) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Belgeler çözümleniyor...")
                        } else {
                            Icon(imageVector = Icons.Filled.AutoAwesome, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Yapay Zeka ile Çözümle")
                        }
                    }

                    if (aiSource.isNotBlank()) {
                        Surface(
                            color = Color(0xFFE6F4EA),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF1E7E34),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Kaynak: $aiSource",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF14532D),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    if (aiObservationNote.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Yapay zeka gözlemi: $aiObservationNote",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (uncertainFields.isNotEmpty()) {
                        WarningBox(
                            title = "Silik veya belirsiz alanlar",
                            lines = uncertainFields
                        )
                    }

                    if (aiErrorText.isNotBlank()) {
                        Surface(
                            color = Color(0xFFFDECEA),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = aiErrorText,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB42318),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // Ciro Silsilesi Adaylari
            if (endorsementCandidates.size > 1) {
                SectionCard(title = "Ciro Adaylarından Alacaklı Seç") {
                    Text(
                        text = "En alttaki isim varsayılan seçildi. Müvekkil farklıysa listeden dokunarak değiştirin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    endorsementCandidates.forEach { cand ->
                        val selected = TurkishIdValidator.normalizeName(cand.name) ==
                            TurkishIdValidator.normalizeName(creditorName)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    creditorName = cand.name
                                    creditorIdNo = cand.idNumber
                                    showCreditorError = false
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        creditorName = cand.name
                                        creditorIdNo = cand.idNumber
                                        showCreditorError = false
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cand.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val sub = buildString {
                                        if (cand.idNumber.isNotBlank()) append(cand.idNumber)
                                        if (cand.sourceHint.isNotBlank()) {
                                            if (isNotEmpty()) append(" · ")
                                            append(cand.sourceHint)
                                        }
                                    }
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Alacakli Bilgisi
            SectionCard(title = "Alacaklı ve Klasör Eşleşmesi") {
                OutlinedTextField(
                    value = creditorName,
                    onValueChange = {
                        creditorName = it
                        if (it.isNotBlank()) showCreditorError = false
                    },
                    label = { Text("Alacaklı Ad Soyad veya Unvan") },
                    isError = showCreditorError,
                    supportingText = if (showCreditorError) {
                        { Text("Kayıt için alacaklı adı gerekli.") }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = creditorIdNo,
                    onValueChange = { creditorIdNo = it.filter { ch -> ch.isDigit() || ch == ' ' } },
                    label = { Text("Alacaklı TC veya Vergi No") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = {
                        Text(
                            text = creditorIdCheck.message,
                            color = when {
                                creditorIdNo.isBlank() -> MaterialTheme.colorScheme.onSurfaceVariant
                                creditorIdCheck.isValid -> Color(0xFF1E7E34)
                                else -> Color(0xFFB42318)
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (matchedFolder != null) {
                        Color(0xFFE6F4EA)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Folder,
                            contentDescription = null,
                            tint = if (matchedFolder != null) Color(0xFF1E7E34) else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = matchedFolder?.let {
                                "Mevcut klasöre eklenecek: ${it.name} · ${it.documentCount} kayıtlı evrak"
                            } ?: "Yeni alacaklı klasörü oluşturulacak.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Borclular Listesi
            SectionCard(title = "Borçlular") {
                if (debtors.isEmpty()) {
                    Text(
                        text = "Henüz borçlu eklenmedi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                debtors.forEachIndexed { idx, party ->
                    val pCheck = TurkishIdValidator.inspectIdNumber(party.idNumber)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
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
                                Icon(
                                    imageVector = Icons.Filled.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Borçlu ${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        debtors = debtors.filterNot { it.localId == party.localId }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "Borçluyu kaldır",
                                        tint = Color(0xFFB42318),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf(
                                    PartyRole.KESIDECI,
                                    PartyRole.DUZENLEYEN,
                                    PartyRole.KEFIL,
                                    PartyRole.CIRANTA,
                                    PartyRole.DIGER
                                ).forEach { roleOption ->
                                    FilterChip(
                                        selected = party.role == roleOption,
                                        onClick = {
                                            debtors = debtors.map {
                                                if (it.localId == party.localId) it.copy(role = roleOption) else it
                                            }
                                        },
                                        label = { Text(roleOption.label) }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = party.name,
                                onValueChange = { value ->
                                    debtors = debtors.map {
                                        if (it.localId == party.localId) it.copy(name = value) else it
                                    }
                                },
                                label = { Text("Ad Soyad veya Unvan") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = party.idNumber,
                                onValueChange = { value ->
                                    val filtered = value.filter { ch -> ch.isDigit() || ch == ' ' }
                                    debtors = debtors.map {
                                        if (it.localId == party.localId) it.copy(idNumber = filtered) else it
                                    }
                                },
                                label = { Text("TC veya Vergi No") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                supportingText = {
                                    Text(
                                        text = pCheck.message,
                                        color = when {
                                            party.idNumber.isBlank() -> MaterialTheme.colorScheme.onSurfaceVariant
                                            pCheck.isValid -> Color(0xFF1E7E34)
                                            else -> Color(0xFFB42318)
                                        }
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val local = nextPartyLocalId++
                        debtors = debtors + EditableParty(
                            localId = local,
                            role = if (debtors.isEmpty()) defaultDebtorRole else PartyRole.CIRANTA,
                            name = "",
                            idNumber = ""
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Borçlu Ekle")
                }
            }

            // Tutar, Takas ve Bakiye
            if (docType != DocumentType.MAHKEME) {
                SectionCard(title = "Tutar, Takas ve Bakiye Özeti") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("TL", "USD", "EUR").forEach { unit ->
                            FilterChip(
                                selected = currency == unit,
                                onClick = { currency = unit },
                                label = { Text(unit) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Evrak Bedeli") },
                        placeholder = { Text("Örn. 250.000,00") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = writtenAmountText,
                        onValueChange = { writtenAmountText = it },
                        label = { Text("Yazıyla Tutar") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = paidInput,
                        onValueChange = { paidInput = it },
                        label = { Text("Takas veya Kısmi Ödeme Tutarı") },
                        placeholder = { Text("Ödeme yoksa boş bırakın") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (docType == DocumentType.CEK) {
                        ToggleRow(
                            label = "Arka yüzde karşılıksızdır şerhi var",
                            checked = hasDishonorStamp,
                            onCheckedChange = { hasDishonorStamp = it }
                        )
                        ToggleRow(
                            label = "Takas sistemi kapsamında ödeme yapıldı",
                            checked = hasTakasPayment,
                            onCheckedChange = { hasTakasPayment = it }
                        )
                    } else {
                        ToggleRow(
                            label = "Protesto şerhi mevcut",
                            checked = hasProtest,
                            onCheckedChange = { hasProtest = it }
                        )
                    }

                    OutlinedTextField(
                        value = paymentNote,
                        onValueChange = { paymentNote = it },
                        label = { Text("Ödeme veya Şerh Notu") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (paidKurus > amountKurus && amountKurus > 0L) {
                            Color(0xFFFDECEA)
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SummaryMoneyLine(
                                label = "Evrak Bedeli",
                                value = TurkishIdValidator.formatTurkishCurrency(amountKurus, currency)
                            )
                            SummaryMoneyLine(
                                label = "Düşülen Ödeme",
                                value = TurkishIdValidator.formatTurkishCurrency(paidKurus, currency)
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            SummaryMoneyLine(
                                label = "Bakiye Asıl Alacak",
                                value = TurkishIdValidator.formatTurkishCurrency(
                                    (amountKurus - paidKurus).coerceAtLeast(0L),
                                    currency
                                ),
                                emphasized = true
                            )
                        }
                    }
                }
            }

            // Belge Bilgileri ve Durum
            SectionCard(title = "Belge Bilgileri ve Takip Rafı") {
                Text(
                    text = "Klasör Durumu",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DocumentStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = bankOrCourtName,
                    onValueChange = { bankOrCourtName = it },
                    label = {
                        Text(if (docType == DocumentType.MAHKEME) "Mahkeme veya İcra Dairesi" else "Banka veya Şube Adı")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = serialOrCaseNo,
                    onValueChange = { serialOrCaseNo = it },
                    label = {
                        Text(if (docType == DocumentType.MAHKEME) "Esas veya Dosya No" else "Seri veya Evrak No")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = issueDate,
                    onValueChange = { issueDate = it },
                    label = { Text("Düzenleme veya Belge Tarihi") },
                    placeholder = { Text("Örn. 15.12.2026") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = dueOrIbrazDate,
                    onValueChange = { dueOrIbrazDate = it },
                    label = {
                        Text(
                            when (docType) {
                                DocumentType.CEK -> "İbraz Tarihi"
                                DocumentType.BONO -> "Vade Tarihi"
                                DocumentType.MAHKEME -> "Tebliğ veya Kritik Tarih"
                            }
                        )
                    },
                    placeholder = { Text("Örn. 27.12.2026") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (docType != DocumentType.MAHKEME) {
                    OutlinedTextField(
                        value = placeOfIssue,
                        onValueChange = { placeOfIssue = it },
                        label = { Text("Keşide veya Düzenleme Yeri") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Şekil ve Uyarı Kutusu
            if (currentDraftPreview.warnings.isNotEmpty()) {
                WarningBox(
                    title = "Kayıt Öncesi Kontroller",
                    lines = currentDraftPreview.warnings
                )
            }

            // Aciklama ve Ofis Notu
            SectionCard(title = "Belge Kartı Açıklaması ve Not") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Otomatik Açıklama",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            autoSummary = DocumentSummaryBuilder.buildAutoSummary(currentDraftPreview)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Özeti Yenile")
                    }
                }

                OutlinedTextField(
                    value = autoSummary,
                    onValueChange = { autoSummary = it },
                    placeholder = { Text("Kaydederken boşsa güncel bilgilerden otomatik oluşturulur.") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = officeNote,
                    onValueChange = { officeNote = it },
                    label = { Text("Ofis Notu") },
                    placeholder = { Text("Örn. Asıl çek ofis kasasında, ihtiyati haciz hazırlanacak.") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "PDF adı: $fileNamePreview",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Button(
                onClick = {
                    if (creditorName.isBlank()) {
                        showCreditorError = true
                        scope.launch {
                            snackbarHostState.showSnackbar("Lütfen alacaklı adını girin.")
                        }
                        return@Button
                    }
                    val finalSummary = autoSummary.trim().ifEmpty {
                        DocumentSummaryBuilder.buildAutoSummary(currentDraftPreview)
                    }
                    val finalDraft = buildCurrentDraft(overrideSummary = finalSummary)
                    onSaveRequested(finalDraft, creditorName.trim(), creditorIdCheck.cleaned)
                },
                enabled = !isSaving && !isAnalyzing,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("PDF oluşturuluyor ve kaydediliyor...")
                } else {
                    Icon(imageVector = Icons.Filled.Save, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Kaydet ve Temiz PDF Oluştur")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
private fun WarningBox(
    title: String,
    lines: List<String>
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFFFF4E5),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = Color(0xFFB45309),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF92400E),
                    fontWeight = FontWeight.SemiBold
                )
            }
            lines.forEach { line ->
                Text(
                    text = "• $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF78350F)
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SummaryMoneyLine(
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
