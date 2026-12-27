package com.evraklens.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.evraklens.app.BuildConfig
import com.evraklens.app.model.DashboardStats
import com.evraklens.app.model.DocumentType
import com.evraklens.app.validation.TurkishIdValidator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    stats: DashboardStats,
    activeProviderCount: Int,
    onStartScan: (DocumentType) -> Unit,
    onOpenCreditors: () -> Unit,
    onOpenApiSettings: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "EvrakLens",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sürüm ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenApiSettings) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "API Ayarları"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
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
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        HomeStatCell(
                            label = "Alacaklı Klasörü",
                            value = stats.creditorCount.toString(),
                            modifier = Modifier.weight(1f)
                        )
                        HomeStatCell(
                            label = "Kayıtlı Evrak",
                            value = stats.documentCount.toString(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        HomeStatCell(
                            label = "İhtiyati Haciz",
                            value = "${stats.pendingIhtiyatiCount} evrak",
                            modifier = Modifier.weight(1f)
                        )
                        HomeStatCell(
                            label = "Toplam Bakiye",
                            value = TurkishIdValidator.formatTurkishCurrency(stats.totalRemainingKurus),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = if (activeProviderCount > 0) {
                            "$activeProviderCount yapay zeka bağlantısı cihazda şifreli ve hazır."
                        } else {
                            "Yapay zeka anahtarı girilmedi; manuel kayıt ve PDF akışı aktif."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Text(
                text = "Tarama Modları",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )

            ActionRowCard(
                icon = Icons.Filled.Payments,
                title = "Çek Tara",
                subtitle = "Ön ve arka yüz tek A4 PDF, ciro ve takas özeti",
                onClick = { onStartScan(DocumentType.CEK) }
            )

            ActionRowCard(
                icon = Icons.Filled.ReceiptLong,
                title = "Bono Tara",
                subtitle = "Düzenleyen, kefil, vade ve alacaklı tespiti",
                onClick = { onStartScan(DocumentType.BONO) }
            )

            ActionRowCard(
                icon = Icons.Filled.Gavel,
                title = "Mahkeme ve İcra Evrakı",
                subtitle = "Seri çekim, çift sayfa bölme ve dosya düzeni",
                onClick = { onStartScan(DocumentType.MAHKEME) }
            )

            Text(
                text = "Arşiv ve Ayarlar",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp)
            )

            ActionRowCard(
                icon = Icons.Filled.Folder,
                title = "Alacaklı Klasörleri",
                subtitle = "Müvekkil bazlı temiz PDF, not ve TIFF paylaşımı",
                onClick = onOpenCreditors
            )

            ActionRowCard(
                icon = Icons.Filled.Settings,
                title = "Yapay Zeka ve API Ayarları",
                subtitle = "Gemini, Groq ve özel sunucu bağlantılarını yönet",
                onClick = onOpenApiSettings
            )
        }
    }
}

@Composable
private fun HomeStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun ActionRowCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
