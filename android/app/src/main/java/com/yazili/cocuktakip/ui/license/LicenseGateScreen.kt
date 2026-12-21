package com.yazili.cocuktakip.ui.license

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.ui.theme.AlertRed
import com.yazili.cocuktakip.ui.theme.CardSurface
import com.yazili.cocuktakip.ui.theme.MutedText
import com.yazili.cocuktakip.ui.theme.NavyPrimary
import com.yazili.cocuktakip.ui.theme.SafeGreen
import com.yazili.cocuktakip.ui.theme.SoftBackground
import com.yazili.cocuktakip.ui.theme.TealSecondary
import com.yazili.cocuktakip.util.LicenseGenerator
import com.yazili.cocuktakip.util.LicenseStatus

private enum class MessageType { Info, Success, Error }

/**
 * v1.1.1: Tam ekran lisans paywall'ı.
 * Kurulum sonrası geçerli bir lisans anahtarı (veya aktif 7 günlük deneme) olana kadar
 * ana kontrol panelleri engellenir. Anahtar girilip doğrulandığında [onUnlocked] çağrılır.
 */
@Composable
fun LicenseGateScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    onUnlocked: () -> Unit,
    onOpenAdminPanel: () -> Unit,
) {
    val licStatus by repo.licenseStatusState.collectAsState()
    var key by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var messageType by remember { mutableStateOf(MessageType.Info) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBackground)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(min = 300.dp, max = 540.dp),
            colors = CardDefaults.cardColors(CardSurface),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Lisans",
                    modifier = Modifier.size(40.dp),
                    tint = TealSecondary
                )
                Text(
                    text = "🔐 Lisans Gerekiyor",
                    style = MaterialTheme.typography.titleLarge,
                    color = NavyPrimary,
                    fontWeight = FontWeight.Bold
                )
                when (val currentStatus = licStatus) {
                    is LicenseStatus.TrialActive -> {
                        val remainingMs = currentStatus.expiresMs - System.currentTimeMillis()
                        val days = (remainingMs / 86_400_000L).coerceAtLeast(0) + 1
                        Text(
                            text = "7 günlük ücretsiz Pro denemeniz aktif. Kalan: $days gün",
                            fontSize = 13.sp,
                            color = MutedText,
                            textAlign = TextAlign.Center
                        )
                    }
                    LicenseStatus.TrialExpired -> {
                        Text(
                            text = "Ücretsiz deneme süreniz dolmuş. Devam etmek için bir lisans anahtarı giriniz.",
                            fontSize = 13.sp,
                            color = MutedText,
                            textAlign = TextAlign.Center
                        )
                    }
                    LicenseStatus.NoLicense -> {
                        Text(
                            text = "Lisans anahtarı bulunamadı. Devam etmek için bir lisans anahtarı giriniz.",
                            fontSize = 13.sp,
                            color = MutedText,
                            textAlign = TextAlign.Center
                        )
                    }
                    is LicenseStatus.Licensed -> {
                        Text(
                            text = "${currentStatus.planLabel} aktifleştirildi.",
                            fontSize = 13.sp,
                            color = SafeGreen,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = {
                        Text(
                            "Lisans Anahtarı (Örn. EG-PRO_MONTHLY-20261218-ABCDEF123456)",
                            fontSize = 11.sp
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TealSecondary,
                        unfocusedBorderColor = Color(0xFFCBD5E1)
                    )
                )
                if (message.isNotBlank()) {
                    val col = when (messageType) {
                        MessageType.Success -> SafeGreen
                        MessageType.Error -> AlertRed
                        MessageType.Info -> TealSecondary
                    }
                    Text(
                        text = message,
                        fontSize = 12.sp,
                        color = col,
                        textAlign = TextAlign.Center
                    )
                }
                Button(
                    onClick = {
                        val now = System.currentTimeMillis()
                        val res = LicenseGenerator.verifyLicenseKey(key, now)
                        if (res.valid && res.expiresUtcMs > now) {
                            if (repo.enterLicenseKey(key)) {
                                message = "Lisans etkinleştirildi: ${res.planLabel}"
                                messageType = MessageType.Success
                                onUnlocked()
                            } else {
                                message = "Anahtar kaydedilemedi."
                                messageType = MessageType.Error
                            }
                        } else {
                            message = res.reason
                            messageType = MessageType.Error
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Etkinleştir", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                TextButton(
                    onClick = onOpenAdminPanel,
                    modifier = Modifier.align(alignment = Alignment.CenterHorizontally)
                ) {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Yeni pencerede aç",
                            modifier = Modifier.size(14.dp),
                            tint = NavyPrimary
                        )
                        Text(
                            text = "Sunucu üzerinden lisans al (Admin Paneli)",
                            fontSize = 12.sp,
                            color = NavyPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Text(
                    text = "Anahtar biçimi: EG-PLAN-YYYYMMDD-12 hane imza (HMAC-SHA256, çevrimdışı doğrulanır)",
                    fontSize = 10.sp,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * v1.1.1: Dar lisans durumu başlığı; çocuk ve veli panellerinin üst satırına eklenir.
 * Tıklanabilir: lisans detayı/anahtar girişi için [onClick] çalıştırılır.
 */
@Composable
fun LicenseStatusBanner(
    repo: GuardianRepository,
    onClick: () -> Unit = {},
) {
    val licStatus by repo.licenseStatusState.collectAsState()
    val (label, color, icon) = when (val currentStatus = licStatus) {
        is LicenseStatus.TrialActive -> {
            val days = ((currentStatus.expiresMs - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) + 1
            Triple("Deneme: $days gün", TealSecondary, Icons.Default.HourglassEmpty)
        }
        LicenseStatus.TrialExpired -> Triple("Deneme doldu", Color(0xFFF59E0B), Icons.Default.Error)
        LicenseStatus.NoLicense -> Triple("Lisans yok", AlertRed, Icons.Default.Error)
        is LicenseStatus.Licensed -> Triple(currentStatus.planLabel, SafeGreen, Icons.Default.Verified)
    }
    Row(
        modifier = Modifier.clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = "Lisans durumu",
            modifier = Modifier.size(14.dp),
            tint = color
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}