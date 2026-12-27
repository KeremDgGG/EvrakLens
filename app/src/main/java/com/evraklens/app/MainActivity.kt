package com.evraklens.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.evraklens.app.data.SecureApiSettingsStore
import com.evraklens.app.ui.ApiSettingsScreen
import com.evraklens.app.ui.HomeScreen
import com.evraklens.app.ui.theme.EvrakLensTheme

private enum class AppScreen {
    HOME,
    API_SETTINGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settingsStore = SecureApiSettingsStore(applicationContext)

        setContent {
            EvrakLensTheme {
                var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
                var providerConfigs by remember { mutableStateOf(settingsStore.loadAll()) }

                when (currentScreen) {
                    AppScreen.HOME -> {
                        val activeProviderCount = providerConfigs.count {
                            it.enabled && it.apiKey.isNotBlank() && it.modelName.isNotBlank()
                        }
                        HomeScreen(
                            activeProviderCount = activeProviderCount,
                            onOpenApiSettings = { currentScreen = AppScreen.API_SETTINGS }
                        )
                    }

                    AppScreen.API_SETTINGS -> {
                        BackHandler { currentScreen = AppScreen.HOME }
                        ApiSettingsScreen(
                            initialConfigs = providerConfigs,
                            onSave = { updated ->
                                settingsStore.saveAll(updated)
                                providerConfigs = updated
                            },
                            onBack = { currentScreen = AppScreen.HOME }
                        )
                    }
                }
            }
        }
    }
}
