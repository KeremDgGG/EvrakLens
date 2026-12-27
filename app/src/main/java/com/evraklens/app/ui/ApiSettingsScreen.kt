package com.evraklens.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.evraklens.app.ai.AiVisionClient
import com.evraklens.app.ai.ApiCatalog
import com.evraklens.app.ai.FetchedModelList
import com.evraklens.app.ai.ModelOption
import com.evraklens.app.ai.ProviderKind
import com.evraklens.app.ai.ServerPreset
import com.evraklens.app.data.ApiProviderConfig
import com.evraklens.app.data.ApiProviderType
import kotlinx.coroutines.launch

private data class TestFeedback(
    val success: Boolean,
    val message: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiSettingsScreen(
    initialConfigs: List<ApiProviderConfig>,
    aiEnabled: Boolean,
    onToggleAiEnabled: (Boolean) -> Unit,
    onSave: (List<ApiProviderConfig>) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var configs by remember(initialConfigs) { mutableStateOf(initialConfigs) }
    var testingType by remember { mutableStateOf<ApiProviderType?>(null) }
    var fetchingType by remember { mutableStateOf<ApiProviderType?>(null) }
    var testResults: Map<ApiProviderType, TestFeedback> by remember { mutableStateOf(emptyMap()) }
    var fetchFeedback: Map<ApiProviderType, TestFeedback> by remember { mutableStateOf(emptyMap()) }
    var fetchedModels: Map<ApiProviderType, FetchedModelList> by remember { mutableStateOf(emptyMap()) }
    var expandedGuides: Set<ApiProviderType> by remember {
        mutableStateOf(initialConfigs.filter { it.apiKey.isBlank() }.map { it.type }.toSet())
    }
    var manualEditTypes: Set<ApiProviderType> by remember { mutableStateOf(emptySet()) }
    var modelPickerType by remember { mutableStateOf<ApiProviderType?>(null) }
    var serverPickerType by remember { mutableStateOf<ApiProviderType?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun moveProvider(fromIndex: Int, toIndex: Int) {
        if (toIndex !in configs.indices || fromIndex !in configs.indices) return
        val mutable = configs.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        configs = mutable
    }

    fun updateConfig(updated: ApiProviderConfig) {
        configs = configs.map { if (it.type == updated.type) updated else it }
    }

    fun openUrl(url: String) {
        openExternalUrl(context, url) { message ->
            scope.launch { snackbarHostState.showSnackbar(message) }
        }
    }

    modelPickerType?.let { targetType ->
        val targetConfig = configs.firstOrNull { it.type == targetType }
        if (targetConfig != null) {
            val liveItems = fetchedModels[targetType]?.items.orEmpty()
            val presetItems = ApiCatalog.presetModelsFor(targetConfig)
            ModelPickerDialog(
                title = "${targetConfig.type.title} Modeli Seç",
                selectedModelId = targetConfig.modelName.trim(),
                liveModels = liveItems,
                presetModels = presetItems,
                onSelect = { modelId ->
                    updateConfig(targetConfig.copy(modelName = modelId))
                    modelPickerType = null
                },
                onManualEdit = {
                    manualEditTypes = manualEditTypes + targetType
                    modelPickerType = null
                },
                onDismiss = { modelPickerType = null }
            )
        }
    }

    serverPickerType?.let { targetType ->
        val targetConfig = configs.firstOrNull { it.type == targetType }
        if (targetConfig != null) {
            val currentPreset = ApiCatalog.matchServerPreset(targetConfig.baseUrl)
            ServerPresetPickerDialog(
                selectedPresetId = currentPreset.id,
                onSelect = { preset ->
                    val nextUrl = if (preset.isCustom) targetConfig.baseUrl else preset.baseUrl
                    val validIds = preset.models.map { it.id }
                    val nextModel = when {
                        preset.isCustom -> targetConfig.modelName
                        targetConfig.modelName.trim() in validIds -> targetConfig.modelName
                        preset.models.isNotEmpty() -> preset.models.first().id
                        else -> targetConfig.modelName
                    }
                    updateConfig(targetConfig.copy(baseUrl = nextUrl, modelName = nextModel))
                    fetchedModels = fetchedModels - targetType
                    fetchFeedback = fetchFeedback - targetType
                    if (preset.isCustom) {
                        manualEditTypes = manualEditTypes + targetType
                    } else {
                        manualEditTypes = manualEditTypes - targetType
                    }
                    serverPickerType = null
                },
                onDismiss = { serverPickerType = null }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Yapay Zeka ve API Ayarları",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (aiEnabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (aiEnabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Yapay Zeka Çözümleme",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (aiEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = if (aiEnabled) {
                                "Açık. Taramalarda aktif bağlantılar sırayla denenir."
                            } else {
                                "Kapalı. Taramalar yalnızca PDF ve manuel kayıtla çalışır; anahtarların silinmez."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (aiEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = aiEnabled,
                        onCheckedChange = onToggleAiEnabled
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "API anahtarları Android Keystore ile şifrelenerek yalnızca cihazında tutulur. Model adını elle yazmana gerek yok; listeden seçebilir veya Modelleri Getir ile hesabındaki güncel sürümleri yükleyebilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            configs.forEachIndexed { index, config ->
                val isBusy = testingType != null || fetchingType != null
                ProviderConfigCard(
                    priorityOrder = index + 1,
                    canMoveUp = index > 0,
                    canMoveDown = index < configs.lastIndex,
                    config = config,
                    liveModels = fetchedModels[config.type]?.items.orEmpty(),
                    guideExpanded = config.type in expandedGuides,
                    manualEditEnabled = config.type in manualEditTypes,
                    isTesting = testingType == config.type,
                    isFetchingModels = fetchingType == config.type,
                    anyBusy = isBusy,
                    testFeedback = testResults[config.type],
                    fetchFeedback = fetchFeedback[config.type],
                    onToggleGuide = {
                        expandedGuides = if (config.type in expandedGuides) {
                            expandedGuides - config.type
                        } else {
                            expandedGuides + config.type
                        }
                    },
                    onToggleManualEdit = {
                        manualEditTypes = if (config.type in manualEditTypes) {
                            manualEditTypes - config.type
                        } else {
                            manualEditTypes + config.type
                        }
                    },
                    onOpenModelPicker = { modelPickerType = config.type },
                    onOpenServerPicker = { serverPickerType = config.type },
                    onOpenUrl = { openUrl(it) },
                    onFetchModels = {
                        fetchingType = config.type
                        scope.launch {
                            val result = ApiCatalog.fetchAvailableModels(config)
                            val feedback = result.fold(
                                onSuccess = { list ->
                                    fetchedModels = fetchedModels + (config.type to list)
                                    TestFeedback(
                                        true,
                                        "${list.items.size} güncel model yüklendi. Model kutusuna dokunup seçebilirsin."
                                    )
                                },
                                onFailure = { err ->
                                    TestFeedback(
                                        false,
                                        err.message ?: "Güncel modeller alınamadı."
                                    )
                                }
                            )
                            fetchFeedback = fetchFeedback + (config.type to feedback)
                            fetchingType = null
                        }
                    },
                    onMoveUp = { moveProvider(index, index - 1) },
                    onMoveDown = { moveProvider(index, index + 1) },
                    onTest = {
                        testingType = config.type
                        scope.launch {
                            val result = AiVisionClient.testConnection(config)
                            val feedback = result.fold(
                                onSuccess = { TestFeedback(true, it) },
                                onFailure = { TestFeedback(false, it.message ?: "Bağlantı başarısız.") }
                            )
                            testResults = testResults + (config.type to feedback)
                            testingType = null
                        }
                    },
                    onChange = { updated -> updateConfig(updated) }
                )
            }

            Button(
                onClick = {
                    onSave(configs)
                    scope.launch {
                        snackbarHostState.showSnackbar("Ayarlar ve öncelik sırası şifreli olarak kaydedildi.")
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Save,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Ayarları Kaydet")
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderConfigCard(
    priorityOrder: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    config: ApiProviderConfig,
    liveModels: List<ModelOption>,
    guideExpanded: Boolean,
    manualEditEnabled: Boolean,
    isTesting: Boolean,
    isFetchingModels: Boolean,
    anyBusy: Boolean,
    testFeedback: TestFeedback?,
    fetchFeedback: TestFeedback?,
    onToggleGuide: () -> Unit,
    onToggleManualEdit: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenServerPicker: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onFetchModels: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onTest: () -> Unit,
    onChange: (ApiProviderConfig) -> Unit
) {
    var showApiKey by remember(config.type) { mutableStateOf(false) }
    val kind = remember(config.type) { ApiCatalog.kindOf(config.type) }
    val guide = remember(config.type, config.baseUrl) { ApiCatalog.guideFor(config) }
    val selectedPreset = remember(config.type, config.baseUrl) {
        ApiCatalog.matchServerPreset(config.baseUrl)
    }
    val modelDisplay = remember(config.type, config.baseUrl, config.modelName, liveModels) {
        ApiCatalog.formatModelDisplay(config, liveModels)
    }
    val isDeprecated = remember(config.modelName) { ApiCatalog.isDeprecatedModel(config.modelName) }
    val recommendedId = remember(config.type, config.baseUrl) {
        ApiCatalog.recommendedModelId(config)
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "$priorityOrder.",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = config.type.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ArrowUpward,
                        contentDescription = "Önceliği yükselt",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ArrowDownward,
                        contentDescription = "Önceliği düşür",
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { onChange(config.copy(enabled = it)) }
                )
            }

            Text(
                text = config.type.helperNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (kind == ProviderKind.OPENAI_COMPATIBLE) {
                SelectorFieldBox(
                    label = "Sunucu Seçimi",
                    title = selectedPreset.label,
                    subtitle = if (selectedPreset.isCustom) {
                        config.baseUrl.ifBlank { "Özel adres için Elle düzenle aç" }
                    } else {
                        selectedPreset.note
                    },
                    onClick = onOpenServerPicker
                )
            }

            OutlinedTextField(
                value = config.apiKey,
                onValueChange = { onChange(config.copy(apiKey = it)) },
                label = { Text("API Anahtarı") },
                placeholder = { Text("Aldığın anahtarı buraya yapıştır") },
                singleLine = true,
                visualTransformation = if (showApiKey) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showApiKey = !showApiKey }) {
                        Icon(
                            imageVector = if (showApiKey) {
                                Icons.Filled.VisibilityOff
                            } else {
                                Icons.Filled.Visibility
                            },
                            contentDescription = if (showApiKey) "Gizle" else "Göster"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onOpenUrl(guide.keyPageUrl) },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Anahtar Al")
                }

                if (kind == ProviderKind.OPENAI_COMPATIBLE && selectedPreset.isCustom) {
                    OutlinedButton(
                        onClick = { onOpenUrl(ApiCatalog.OPENAI_KEY_URL) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("OpenAI Linki")
                    }
                }

                TextButton(onClick = onToggleGuide) {
                    Text(if (guideExpanded) "Rehberi Gizle" else "Nasıl Alınır?")
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (guideExpanded) {
                            Icons.Filled.ExpandLess
                        } else {
                            Icons.Filled.ExpandMore
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (guideExpanded) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = guide.summary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        guide.steps.forEachIndexed { idx, step ->
                            Text(
                                text = "${idx + 1}. $step",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = guide.privacyNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = { onOpenUrl(guide.keyPageUrl) },
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(guide.keyButtonLabel)
                        }
                    }
                }
            }

            SelectorFieldBox(
                label = "Model Seçimi",
                title = modelDisplay.displayName,
                subtitle = buildString {
                    if (modelDisplay.id.isNotBlank() && modelDisplay.id != modelDisplay.displayName) {
                        append(modelDisplay.id)
                        append(" · ")
                    }
                    append(modelDisplay.note)
                },
                badge = modelDisplay.badge,
                onClick = onOpenModelPicker
            )

            if (isDeprecated && recommendedId.isNotBlank() && recommendedId != config.modelName.trim()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFFF4E5),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Kayıtlı model eski görünüyor. Güncel öneri: $recommendedId",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF92400E),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { onChange(config.copy(modelName = recommendedId)) }
                        ) {
                            Text("Geç")
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onFetchModels,
                    enabled = !anyBusy,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (isFetchingModels) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Modeller alınıyor...")
                    } else {
                        Icon(
                            imageVector = Icons.Filled.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Modelleri Getir")
                    }
                }

                TextButton(onClick = onToggleManualEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (manualEditEnabled) "Elle Girişi Gizle" else "Elle Düzenle")
                }
            }

            if (fetchFeedback != null) {
                FeedbackBanner(feedback = fetchFeedback)
            }

            if (manualEditEnabled) {
                OutlinedTextField(
                    value = config.baseUrl,
                    onValueChange = { onChange(config.copy(baseUrl = it)) },
                    label = { Text("Temel Adres") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = config.modelName,
                    onValueChange = { onChange(config.copy(modelName = it)) },
                    label = { Text("Model Kimliği") },
                    placeholder = { Text("Özel model adı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedButton(
                onClick = onTest,
                enabled = !anyBusy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Bağlantı test ediliyor...")
                } else {
                    Icon(
                        imageVector = Icons.Filled.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Bağlantıyı Test Et")
                }
            }

            if (testFeedback != null) {
                FeedbackBanner(feedback = testFeedback)
            }
        }
    }
}

@Composable
private fun SelectorFieldBox(
    label: String,
    title: String,
    subtitle: String,
    badge: String = "",
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (badge.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = "Seçim listesini aç",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ModelPickerDialog(
    title: String,
    selectedModelId: String,
    liveModels: List<ModelOption>,
    presetModels: List<ModelOption>,
    onSelect: (String) -> Unit,
    onManualEdit: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (liveModels.isNotEmpty()) {
                    item(key = "live_header") {
                        Text(
                            text = "Hesabından Gelen Modeller",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    items(liveModels, key = { "live_${it.id}" }) { option ->
                        PickerRow(
                            title = option.displayName,
                            subtitle = buildString {
                                if (option.displayName != option.id) {
                                    append(option.id)
                                    append(" · ")
                                }
                                append(option.note)
                            },
                            badge = option.badge,
                            selected = option.id.equals(selectedModelId, ignoreCase = true),
                            onClick = { onSelect(option.id) }
                        )
                    }
                }

                if (presetModels.isNotEmpty()) {
                    item(key = "preset_header") {
                        if (liveModels.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        }
                        Text(
                            text = "Önerilen Hazır Modeller",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    items(presetModels, key = { "preset_${it.id}" }) { option ->
                        PickerRow(
                            title = option.displayName,
                            subtitle = "${option.id} · ${option.note}",
                            badge = option.badge,
                            selected = option.id.equals(selectedModelId, ignoreCase = true),
                            onClick = { onSelect(option.id) }
                        )
                    }
                }

                if (liveModels.isEmpty() && presetModels.isEmpty()) {
                    item(key = "empty_models") {
                        Text(
                            text = "Bu sunucu için hazır model listesi yok. Önce Modelleri Getir düğmesini deneyebilir veya elle girebilirsin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onManualEdit) {
                Text("Elle Gir")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Kapat")
            }
        }
    )
}

@Composable
private fun ServerPresetPickerDialog(
    selectedPresetId: String,
    onSelect: (ServerPreset) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sunucu Seç") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ApiCatalog.serverPresets, key = { it.id }) { preset ->
                    PickerRow(
                        title = preset.label,
                        subtitle = if (preset.baseUrl.isNotBlank()) {
                            "${preset.baseUrl} · ${preset.note}"
                        } else {
                            preset.note
                        },
                        badge = "",
                        selected = preset.id == selectedPresetId,
                        onClick = { onSelect(preset) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Kapat")
            }
        }
    )
}

@Composable
private fun PickerRow(
    title: String,
    subtitle: String,
    badge: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (badge.isNotBlank()) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Seçili",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun FeedbackBanner(feedback: TestFeedback) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (feedback.success) Color(0xFFE6F4EA) else Color(0xFFFDECEA),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = feedback.message,
            style = MaterialTheme.typography.bodySmall,
            color = if (feedback.success) Color(0xFF14532D) else Color(0xFFB42318),
            modifier = Modifier.padding(10.dp)
        )
    }
}

private fun openExternalUrl(
    context: Context,
    url: String,
    onError: (String) -> Unit
) {
    val cleanUrl = url.trim()
    if (cleanUrl.isEmpty()) {
        onError("Geçerli bir bağlantı bulunamadı.")
        return
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl))
        context.startActivity(intent)
    }.onFailure {
        onError("Tarayıcı açılamadı.")
    }
}
