package com.evraklens.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.evraklens.app.data.ApiProviderType
import com.evraklens.app.data.EvrakDatabaseHelper
import com.evraklens.app.data.EvrakFileManager
import com.evraklens.app.data.SecureApiSettingsStore
import com.evraklens.app.model.DashboardStats
import com.evraklens.app.model.DocumentType
import com.evraklens.app.ui.ApiSettingsScreen
import com.evraklens.app.ui.CreditorDetailScreen
import com.evraklens.app.ui.CreditorFoldersScreen
import com.evraklens.app.ui.HomeScreen
import com.evraklens.app.ui.ScanFlowScreen
import com.evraklens.app.ui.theme.EvrakLensTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface AppScreen {
    data object Home : AppScreen
    data class Scan(val docType: DocumentType) : AppScreen
    data object Creditors : AppScreen
    data class CreditorDetail(val creditorId: Long, val highlightDocId: Long? = null) : AppScreen
    data object ApiSettings : AppScreen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settingsStore = SecureApiSettingsStore(applicationContext)
        val dbHelper = EvrakDatabaseHelper(applicationContext)
        val fileManager = EvrakFileManager(this)

        setContent {
            EvrakLensTheme {
                var currentScreen by remember { mutableStateOf<AppScreen>(AppScreen.Home) }
                var scanReturnScreen by remember { mutableStateOf<AppScreen>(AppScreen.Home) }
                var providerConfigs by remember { mutableStateOf(settingsStore.loadAll()) }
                var dashboardStats by remember { mutableStateOf(DashboardStats()) }

                LaunchedEffect(currentScreen) {
                    if (currentScreen == AppScreen.Home) {
                        dashboardStats = withContext(Dispatchers.IO) {
                            dbHelper.getDashboardStats()
                        }
                    }
                }

                when (val screen = currentScreen) {
                    AppScreen.Home -> {
                        val activeProviderCount = providerConfigs.count {
                            it.enabled &&
                                it.baseUrl.isNotBlank() &&
                                it.modelName.isNotBlank() &&
                                (it.type == ApiProviderType.OPENAI_COMPATIBLE || it.apiKey.isNotBlank())
                        }
                        HomeScreen(
                            stats = dashboardStats,
                            activeProviderCount = activeProviderCount,
                            onStartScan = { docType ->
                                scanReturnScreen = AppScreen.Home
                                currentScreen = AppScreen.Scan(docType)
                            },
                            onOpenCreditors = { currentScreen = AppScreen.Creditors },
                            onOpenApiSettings = { currentScreen = AppScreen.ApiSettings }
                        )
                    }

                    is AppScreen.Scan -> {
                        ScanFlowScreen(
                            docType = screen.docType,
                            providerConfigs = providerConfigs,
                            dbHelper = dbHelper,
                            fileManager = fileManager,
                            onSaved = { creditorId, docId ->
                                currentScreen = AppScreen.CreditorDetail(
                                    creditorId = creditorId,
                                    highlightDocId = docId
                                )
                            },
                            onClose = {
                                currentScreen = scanReturnScreen
                            }
                        )
                    }

                    AppScreen.Creditors -> {
                        BackHandler { currentScreen = AppScreen.Home }
                        CreditorFoldersScreen(
                            dbHelper = dbHelper,
                            onOpenFolder = { creditorId ->
                                currentScreen = AppScreen.CreditorDetail(creditorId = creditorId)
                            },
                            onBack = { currentScreen = AppScreen.Home }
                        )
                    }

                    is AppScreen.CreditorDetail -> {
                        BackHandler { currentScreen = AppScreen.Creditors }
                        CreditorDetailScreen(
                            creditorId = screen.creditorId,
                            highlightDocId = screen.highlightDocId,
                            dbHelper = dbHelper,
                            fileManager = fileManager,
                            onStartScan = { docType ->
                                scanReturnScreen = AppScreen.CreditorDetail(screen.creditorId)
                                currentScreen = AppScreen.Scan(docType)
                            },
                            onBack = { currentScreen = AppScreen.Creditors }
                        )
                    }

                    AppScreen.ApiSettings -> {
                        BackHandler { currentScreen = AppScreen.Home }
                        ApiSettingsScreen(
                            initialConfigs = providerConfigs,
                            onSave = { updated ->
                                settingsStore.saveAll(updated)
                                providerConfigs = updated
                            },
                            onBack = { currentScreen = AppScreen.Home }
                        )
                    }
                }
            }
        }
    }
}
