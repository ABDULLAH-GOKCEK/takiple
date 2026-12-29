package com.yazili.cocuktakip.ui.parent

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.ui.components.AutoSizeText
import com.yazili.cocuktakip.ui.components.DailyAndWeeklyPlanOverviewCard
import com.yazili.cocuktakip.ui.components.ProfileAvatarView
import com.yazili.cocuktakip.ui.components.StatusPill
import com.yazili.cocuktakip.ui.components.formatTime
import com.yazili.cocuktakip.ui.theme.*
import kotlinx.coroutines.delay

/**
 * Findmykids standartlarında "Aile Çevresi" Üst Durum ve Hızlı Kontrol Kartı.
 * Çocuğun avatarı, anlık yer/durum özeti, batarya, ses profili, canlı ortak sayaç ve
 * Süper Sinyal / Kilit / Serbest / Canlı Ses aksiyonlarını tek bakışta sunar.
 */
@Composable
fun FamilyCircleHeroCard(
    state: GuardianUiState,
    repo: GuardianRepository,
    onEditChildAvatar: (ChildProfile) -> Unit,
    onDeleteChild: (ChildProfile) -> Unit,
    onOpenInAppMap: () -> Unit = {}
) {
    val context = LocalContext.current
    var showCountdownPicker by remember { mutableStateOf(false) }
    var showMoreControls by remember { mutableStateOf(false) }

    val activeChild = remember(state.children, state.childId) {
        state.children.find { it.childId == state.childId }
    }
    val batteryPercent = remember(state.childDevices, state.childId, state.selectedDeviceId) {
        val activeDevs = if (state.childId.isNotBlank()) {
            state.childDevices.filter { it.childId == state.childId }
        } else state.childDevices
        val targetDev = activeDevs.find { it.deviceId == state.selectedDeviceId }
            ?: activeDevs.firstOrNull { it.online }
            ?: activeDevs.firstOrNull()
        targetDev?.batteryPercent ?: 85
    }

    val baseLiveSec = if (state.countdownEndMs > 0L) {
        ((state.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
    } else {
        state.liveRemainingSeconds
    }
    var displayedSec by remember(
        baseLiveSec,
        state.countdownEndMs,
        state.isDeviceLocked,
        state.isManualUnlocked,
        state.childId,
        state.selectedDeviceId
    ) {
        mutableIntStateOf(baseLiveSec)
    }
    val hasOnlineDevice = state.isLiveOnline || state.childDevices.any { it.childId == state.childId && it.online }
    LaunchedEffect(baseLiveSec, state.isDeviceLocked, state.isManualUnlocked, state.isProtectionActive, state.countdownEndMs, hasOnlineDevice) {
        displayedSec = baseLiveSec
        val shouldTick = (state.countdownEndMs > 0L || (state.isProtectionActive && !state.isManualUnlocked && !state.isDeviceLocked)) && hasOnlineDevice
        while (shouldTick && displayedSec > 0) {
            delay(1000L)
            displayedSec = if (state.countdownEndMs > 0L) {
                ((state.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
            } else {
                (displayedSec - 1).coerceAtLeast(0)
            }
        }
    }
    val liveClock = if (displayedSec >= 3600) {
        "%d:%02d:%02d".format(displayedSec / 3600, (displayedSec % 3600) / 60, displayedSec % 60)
    } else {
        "%02d:%02d".format(displayedSec / 60, displayedSec % 60)
    }

    val soundIcon = when (state.soundMode) {
        SoundProfileMode.NORMAL -> "🔊 Sesli"
        SoundProfileMode.VIBRATE -> "📳 Titreşim"
        SoundProfileMode.SILENT -> "🔇 Sessiz"
    }
    val soundBg = when (state.soundMode) {
        SoundProfileMode.NORMAL -> SafeGreen
        SoundProfileMode.VIBRATE -> AmberGold
        SoundProfileMode.SILENT -> AlertRed
    }
    val batteryColor = when {
        batteryPercent <= 20 -> AlertRed
        batteryPercent <= 40 -> AmberGold
        else -> SafeGreen
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Üst Findmykids Gradyan Şeridi: Avatar + Konum/Durum Özeti + Pil + Ses Modu
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFF0F2942), Color(0xFF134E4A))
                        )
                    )
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.clickable(enabled = activeChild != null) {
                                activeChild?.let(onEditChildAvatar)
                            }
                        ) {
                            ProfileAvatarView(
                                emoji = state.avatarEmoji,
                                imageUri = state.avatarImageUri,
                                size = 56.dp,
                                backgroundColor = Color.White,
                                borderColor = if (hasOnlineDevice) SafeGreen else AmberGold
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AutoSizeText(
                                    text = state.childName,
                                    maxFontSize = 18.sp,
                                    minFontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    color = if (hasOnlineDevice) SafeGreen.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.wrapContentWidth()
                                ) {
                                    Text(
                                        text = if (hasOnlineDevice) "Çevrimiçi" else "Beklemede",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (hasOnlineDevice) Color(0xFF86EFAC) else Color(0xFFE2E8F0),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Surface(
                                color = Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                onClick = {
                                    val loc = state.currentLocation
                                    val geoUri = Uri.parse(
                                        "geo:${loc.latitude},${loc.longitude}?q=${loc.latitude},${loc.longitude}(${Uri.encode(state.childName.ifBlank { "Çocuk" })})"
                                    )
                                    val openedExternal = runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
                                        true
                                    }.getOrDefault(false)
                                    if (!openedExternal) {
                                        onOpenInAppMap()
                                    }
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "📍 ${state.placeStatusSummary()}",
                                        fontSize = 12.sp,
                                        color = Color(0xFFCCFBF1),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = "Haritada Aç ↗",
                                        fontSize = 10.sp,
                                        color = AmberGold,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                            Text(
                                text = "${state.gradeLevel}. Sınıf • ${state.securityLevel.label} • ⭐ ${state.totalStars}",
                                fontSize = 11.sp,
                                color = Color(0xFFCBD5E1)
                            )
                        }
                        if (activeChild != null) {
                            IconButton(
                                onClick = { onDeleteChild(activeChild) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "Çocuğu Sil",
                                    tint = Color(0xFFFCA5A5),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // Durum rozetleri: Pil %, Ses Modu, Ortak Kalan Süre
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(batteryColor)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    "🔋 %${batteryPercent}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                        Surface(
                            color = soundBg.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1.15f)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = soundIcon,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1.25f)
                                .clickable { showCountdownPicker = true }
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "⏱️ $liveClock",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Akıllı Eğitim / Fiziksel Görev Onay Şeridi (aktif yönlendirme varsa)
            if (state.eduRedirectGateActive || state.physicalTaskCompletedRequested) {
                Surface(
                    color = Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, AmberGold),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.physicalTaskCompletedRequested) "📚 Görev Onayı Bekleniyor!" else "🎓 Eğitim Yönlendirmesi Aktif",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp,
                                color = NavyPrimary
                            )
                            Text(
                                text = "İlerleme: ${state.eduRedirectProgressSeconds / 60}/${state.educationTask.requiredEduMinutes} dk",
                                fontSize = 11.sp,
                                color = MutedText
                            )
                        }
                        Button(
                            onClick = { repo.approveEducationTaskForChild(state.childId) },
                            colors = ButtonDefaults.buttonColors(containerColor = SafeGreen),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Görevi Onayla / Ekranı Aç", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Sesli SOS playback bilgisi (canlı arama yerine kaydedilmiş acil mesaj)
            val activePlayingSosId by repo.playingSosAlertId.collectAsState()
            if (activePlayingSosId != null) {
                Surface(
                    color = Color(0xFFFEF2F2),
                    border = BorderStroke(1.dp, AlertRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "🎙️ Acil Sesli Mesaj Dinleniyor",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp,
                            color = AlertRed
                        )
                        Button(
                            onClick = { repo.stopSosVoicePlayback() },
                            colors = ButtonDefaults.buttonColors(containerColor = AlertRed),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Durdur", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Alt Beyaz Alan: Süper Sinyal + Hızlı Ebeveyn Aksiyonları
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tek dokunuşla Süper Sinyal (Sessiz modu aşan siren) & Seslen
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { repo.sendLoudSignal() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .height(42.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Süper Sinyal", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            if (state.voiceState.active) repo.stopVoiceCall() else repo.startParentVoiceCall()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.voiceState.active) AlertRed else TealSecondary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(
                            if (state.voiceState.active) Icons.Default.CallEnd else Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (state.voiceState.active) "Bitir" else "Seslen",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                // Ekranı Aç / Kilitle / Süre Ayarı
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { repo.setManualUnlock(!state.isManualUnlocked) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isManualUnlocked) NavyPrimary else SafeGreen
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1.1f)
                            .height(36.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Text(
                            if (state.isManualUnlocked) "🛡️ Koruma Aç" else "🔓 Serbest Mod",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = { repo.toggleDeviceLock(!state.isDeviceLocked) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isDeviceLocked) SafeGreen else AlertRed
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(0.9f)
                            .height(36.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Text(
                            if (state.isDeviceLocked) "Aç" else "🔒 Kilitle",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = { showCountdownPicker = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Text("⏳ Sayaç", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }

                // Hızlı Süre (-15 / +15) ve Genişletme
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { repo.adjustChildScreenMinutes(-15) },
                        modifier = Modifier.weight(0.8f).height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) { Text("-15dk", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    FilledTonalButton(
                        onClick = { repo.adjustChildScreenMinutes(15) },
                        modifier = Modifier.weight(0.8f).height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) { Text("+15dk", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    TextButton(
                        onClick = { showMoreControls = !showMoreControls },
                        modifier = Modifier.weight(1.2f).height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text(
                            if (showMoreControls) "▲ Ekstraları Gizle" else "▼ Ekran Kapat & Yıldız",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                if (showMoreControls) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                repo.toggleDeviceLock(
                                    lock = true,
                                    reason = state.countdownEndMessage.ifBlank { "Veli ekranı kapattı" },
                                    turnOffScreen = true
                                )
                            },
                            modifier = Modifier.weight(1f).height(32.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            border = BorderStroke(1.dp, AlertRed)
                        ) {
                            Text("⏻ Ekranı Kapat", fontSize = 11.sp, color = AlertRed, fontWeight = FontWeight.Bold)
                        }
                        Surface(
                            color = Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalIconButton(
                                    onClick = { repo.adjustChildStars(-5, "Veli Puan Düşümü") },
                                    modifier = Modifier.size(26.dp)
                                ) { Text("-", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }
                                Text("⭐ ${state.totalStars}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                                FilledTonalIconButton(
                                    onClick = { repo.adjustChildStars(5, "Veli Puan Ödülü") },
                                    modifier = Modifier.size(26.dp)
                                ) { Text("+", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCountdownPicker) {
        CountdownTemplateDialog(
            currentEndMessage = state.countdownEndMessage,
            onStartCountdown = { mins, msg ->
                repo.startRemoteCountdown(mins, endMessage = msg)
                showCountdownPicker = false
            },
            onSaveMessage = { msg ->
                repo.setCountdownEndMessage(msg)
                showCountdownPicker = false
            },
            onDismiss = { showCountdownPicker = false }
        )
    }
}

@Composable
fun CountdownTemplateDialog(
    currentEndMessage: String,
    onStartCountdown: (Int, String) -> Unit,
    onSaveMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedEndMsg by remember(currentEndMessage) {
        mutableStateOf(currentEndMessage.ifBlank { "Ekran molası zamanı" })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Geri Sayım & Süre Sonu Uyarısı", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Serbest modda bile sayaç geriye akar; 00:00 olduğunda ekran kilitlenir ve seçilen mesaj büyük puntolarla gösterilip sesli okunur.",
                    fontSize = 12.sp,
                    color = MutedText
                )
                Text("Hazır Uyarı Şablonu Seç:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = NavyPrimary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    COUNTDOWN_END_TEMPLATES.forEach { tpl ->
                        FilterChip(
                            selected = selectedEndMsg == tpl,
                            onClick = { selectedEndMsg = tpl },
                            label = { Text(tpl, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = selectedEndMsg,
                    onValueChange = { selectedEndMsg = it },
                    label = { Text("Özel veya seçili süre sonu mesajı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Süre Başlat:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = NavyPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 15, 30, 60).forEach { mins ->
                        Button(
                            onClick = { onStartCountdown(mins, selectedEndMsg) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) { Text("${mins}dk", fontSize = 11.sp) }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSaveMessage(selectedEndMsg) }) { Text("Mesajı Kaydet") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        }
    )
}

/**
 * Findmykids standartlarında Harita + Güvenli Alan (Geofence) Tanımlama + Kronolojik Rota Çizelgesi Kartı.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ParentSafeZoneAndMapCard(
    state: GuardianUiState,
    repo: GuardianRepository
) {
    val context = LocalContext.current
    val loc = state.currentLocation
    var showMap by remember { mutableStateOf(true) }
    var showAddZoneSheet by remember { mutableStateOf(false) }
    var showRouteTimeline by remember { mutableStateOf(false) }
    var pickedLat by remember(loc.latitude) { mutableDoubleStateOf(loc.latitude) }
    var pickedLon by remember(loc.longitude) { mutableDoubleStateOf(loc.longitude) }
    var hasPickedCoordinate by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "🗺️ Canlı Harita & Güvenli Alanlar",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        color = NavyPrimary
                    )
                    Text(
                        "${loc.addressLabel} • ${formatTime(loc.timestamp)}",
                        fontSize = 11.sp,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { showMap = !showMap },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            if (showMap) Icons.Default.VisibilityOff else Icons.Default.Map,
                            contentDescription = "Haritayı Aç/Kapat",
                            tint = NavyPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    TextButton(
                        onClick = {
                            val uri = Uri.parse(
                                "geo:${loc.latitude},${loc.longitude}?q=${loc.latitude},${loc.longitude}(${Uri.encode(state.childName)})"
                            )
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Text("Haritalar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (showMap) {
                val mapHtml = remember(
                    loc.latitude,
                    loc.longitude,
                    state.childName,
                    state.safeZones,
                    state.locationHistory
                ) {
                    buildLeafletMapHtml(
                        childLat = loc.latitude,
                        childLon = loc.longitude,
                        childName = state.childName,
                        zones = state.safeZones,
                        history = state.locationHistory
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFE2E8F0))
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.cacheMode = WebSettings.LOAD_DEFAULT
                                webViewClient = WebViewClient()
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onMapPicked(lat: Double, lon: Double) {
                                            post {
                                                pickedLat = lat
                                                pickedLon = lon
                                                hasPickedCoordinate = true
                                                showAddZoneSheet = true
                                            }
                                        }
                                    },
                                    "AndroidMap"
                                )
                                tag = mapHtml
                                loadDataWithBaseURL("https://unpkg.com/", mapHtml, "text/html", "UTF-8", null)
                            }
                        },
                        update = { webView ->
                            if (webView.tag != mapHtml) {
                                webView.tag = mapHtml
                                webView.loadDataWithBaseURL("https://unpkg.com/", mapHtml, "text/html", "UTF-8", null)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            "Haritaya dokunarak Güvenli/Riskli Alan noktası seçebilirsiniz",
                            fontSize = 10.sp,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Hızlı Bölge Ekleme ve Rota Çizelgesi Aç/Kapat butonları
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        if (!hasPickedCoordinate) {
                            pickedLat = loc.latitude
                            pickedLon = loc.longitude
                        }
                        showAddZoneSheet = true
                    },
                    modifier = Modifier.weight(1f).height(36.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Güvenli Alan Ekle", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showRouteTimeline = !showRouteTimeline },
                    modifier = Modifier.weight(1f).height(36.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.Timeline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Rota (${state.locationHistory.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            // Tanımlı Güvenli / Riskli Bölgeler listesi
            if (state.safeZones.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.safeZones.forEach { zone ->
                        val isInside = zone.id in state.insideSafeZoneIds
                        InputChip(
                            selected = isInside,
                            onClick = { },
                            label = {
                                Text(
                                    "${if (zone.isRiskyZone) "⚠️" else "📍"} ${zone.name} (${zone.radiusMeters.toInt()}m)" +
                                        if (isInside) " • İçerde" else "",
                                    fontSize = 11.sp
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Sil",
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clickable { repo.removeSafeZone(zone.id) }
                                )
                            }
                        )
                    }
                }
            }

            // Kronolojik Rota & Konum Geçmişi Çizelgesi
            if (showRouteTimeline) {
                HorizontalDivider(color = BorderSubtle)
                Text(
                    "Gün İçi Konum Geçmişi & Rota Çizelgesi",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = NavyPrimary
                )
                if (state.locationHistory.isEmpty()) {
                    Text("Henüz rota noktası birikmedi.", fontSize = 11.sp, color = MutedText)
                } else {
                    val chronological = remember(state.locationHistory) {
                        state.locationHistory.asReversed().take(12)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        chronological.forEachIndexed { idx, pt ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (idx == 0) SafeGreen else TealSecondary)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    val zonePrefix = if (pt.zoneName.isNotBlank()) "[${pt.zoneName}] " else ""
                                    Text(
                                        "$zonePrefix${pt.addressLabel}",
                                        fontSize = 12.sp,
                                        fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium,
                                        color = NavyPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${formatTime(pt.timestamp)} • Hassasiyet ±${pt.accuracyMeters.toInt()}m",
                                        fontSize = 10.sp,
                                        color = MutedText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddZoneSheet) {
        var zoneName by remember { mutableStateOf("Okul") }
        var radiusMeters by remember { mutableFloatStateOf(200f) }
        var isRiskyZone by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAddZoneSheet = false },
            title = {
                Text(
                    if (isRiskyZone) "⚠️ Riskli Bölge Tanımla" else "📍 Güvenli Alan Tanımla",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(
                            selected = !isRiskyZone,
                            onClick = {
                                isRiskyZone = false
                                if (zoneName == "Riskli Alan") zoneName = "Ev"
                            },
                            label = { Text("📍 Güvenli Alan", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = isRiskyZone,
                            onClick = {
                                isRiskyZone = true
                                if (zoneName in listOf("Ev", "Okul", "Kurs")) zoneName = "Riskli Alan"
                            },
                            label = { Text("⚠️ Riskli Bölge", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (!isRiskyZone) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Ev", "Okul", "Kurs", "Spor").forEach { preset ->
                                FilterChip(
                                    selected = zoneName == preset,
                                    onClick = { zoneName = preset },
                                    label = { Text(preset, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = zoneName,
                        onValueChange = { zoneName = it },
                        label = { Text("Alan Adı") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Yarıçap: ${radiusMeters.toInt()} metre", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = radiusMeters,
                        onValueChange = { radiusMeters = it },
                        valueRange = 80f..1000f
                    )
                    Text(
                        "Merkez: %.5f, %.5f".format(pickedLat, pickedLon),
                        fontSize = 11.sp,
                        color = MutedText
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    repo.addSafeZone(
                        name = zoneName.ifBlank { "Güvenli Alan" },
                        lat = pickedLat,
                        lon = pickedLon,
                        radiusMeters = radiusMeters,
                        isRiskyZone = isRiskyZone
                    )
                    hasPickedCoordinate = false
                    showAddZoneSheet = false
                }) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { showAddZoneSheet = false }) { Text("İptal") }
            }
        )
    }
}

/**
 * Findmykids tarzı görsel Uygulama Kullanım İstatistikleri ve Tek Dokunuşluk Engelleme/Süre Yönetimi Listesi.
 */
@Composable
fun VisualAppUsageList(
    appRules: List<AppRule>,
    onToggleBlocked: (String) -> Unit,
    onSetLimit: (String, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val sorted = remember(appRules) {
        appRules.sortedByDescending { it.usedMinutesToday }
    }
    val maxUsage = remember(sorted) {
        (sorted.maxOfOrNull { it.usedMinutesToday } ?: 1).coerceAtLeast(30)
    }
    val totalMinutes = remember(sorted) {
        sorted.sumOf { it.usedMinutesToday.coerceAtLeast(0) }
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF0FDFA)),
                border = BorderStroke(1.dp, TealSecondary.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Bugünkü Uygulama Kullanımı",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            color = NavyPrimary
                        )
                        Text(
                            "${sorted.size} uygulama takip ediliyor • Toplam $totalMinutes dk",
                            fontSize = 11.sp,
                            color = MutedText
                        )
                    }
                    StatusPill("CANLI İSTATİSTİK", TealSecondary)
                }
            }
        }
        items(sorted, key = { it.packageName }) { app ->
            val targetMax = if (app.dailyLimitMinutes > 0) app.dailyLimitMinutes else maxUsage
            val ratio = (app.usedMinutesToday.toFloat() / targetMax.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            val barColor = when {
                app.isBlocked -> AlertRed
                app.dailyLimitMinutes > 0 && app.usedMinutesToday >= app.dailyLimitMinutes -> AlertRed
                ratio >= 0.75f -> AmberGold
                else -> TealSecondary
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, if (app.isBlocked) AlertRed.copy(alpha = 0.35f) else BorderSubtle),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val appBitmap = remember(app.packageName, app.iconBase64) {
                        if (app.iconBase64.isBlank()) null
                        else runCatching {
                            val bytes = Base64.decode(app.iconBase64, Base64.DEFAULT)
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }.getOrNull()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (appBitmap != null) {
                            androidx.compose.foundation.Image(
                                bitmap = appBitmap,
                                contentDescription = app.appName,
                                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                            val limitDesc = if (app.dailyLimitMinutes > 0) "/ ${app.dailyLimitMinutes} dk" else "Sınırsız"
                            Text(
                                "${app.category.label} • ${app.usedMinutesToday} dk ($limitDesc)",
                                fontSize = 11.sp,
                                color = if (app.isBlocked) AlertRed else MutedText,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Switch(
                            checked = !app.isBlocked,
                            onCheckedChange = { onToggleBlocked(app.packageName) }
                        )
                    }

                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = barColor,
                        trackColor = Color(0xFFE2E8F0)
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 15, 30, 60).forEach { limit ->
                            FilterChip(
                                selected = app.dailyLimitMinutes == limit,
                                onClick = { onSetLimit(app.packageName, limit) },
                                label = { Text(if (limit == 0) "Sınırsız" else "${limit}dk", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildLeafletMapHtml(
    childLat: Double,
    childLon: Double,
    childName: String,
    zones: List<SafeZone>,
    history: List<LocationPoint>
): String {
    val safeName = childName.replace("\"", "").replace("'", "")
    val zoneJs = zones.joinToString("\n") { z ->
        val zn = z.name.replace("\"", "").replace("'", "")
        val color = if (z.isRiskyZone) "#dc2626" else "#0d9488"
        """L.circle([${z.latitude}, ${z.longitude}], {radius: ${z.radiusMeters}, color: '$color', fillColor: '$color', fillOpacity: 0.16}).addTo(map).bindPopup('${zn}');"""
    }
    val routeCoords = history.map { "[${it.latitude}, ${it.longitude}]" }.joinToString(",")
    val routeJs = if (history.size >= 2) {
        """L.polyline([$routeCoords], {color: '#0f172a', weight: 3, dashArray: '6,6'}).addTo(map);"""
    } else ""

    return """
<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no"/>
  <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>
  <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
  <style>html, body, #map { height: 100%; width: 100%; margin: 0; padding: 0; }</style>
</head>
<body>
  <div id="map"></div>
  <script>
    var map = L.map('map', {zoomControl: false}).setView([$childLat, $childLon], 15);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 19}).addTo(map);
    L.marker([$childLat, $childLon]).addTo(map).bindPopup('$safeName').openPopup();
    $zoneJs
    $routeJs
    map.on('click', function(e) {
      if (window.AndroidMap && window.AndroidMap.onMapPicked) {
        window.AndroidMap.onMapPicked(e.latlng.lat, e.latlng.lng);
      }
    });
  </script>
</body>
</html>
    """.trimIndent()
}

/**
 * Minimalist Lacivert-Turkuaz Ana Ekran (Zero-Clutter UX):
 * Üstte yan yana kompakt çocuk seçici, altında seçili çocuğun özet kartı + tıklanabilir Canlı GPS,
 * altında 4 adet açılır menülü (Dropdown) işlevsel buton — tek ekrana sığar, taşma yapmaz.
 */
@Composable
fun Kids360ParentHomeOverview(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenChildDetail: (ChildProfile) -> Unit,
    onEditChildAvatar: (ChildProfile) -> Unit,
    onAddChild: () -> Unit,
    onShowChildQr: () -> Unit,
    onOpenPlanTab: () -> Unit = {},
    onOpenAppsTab: () -> Unit = {}
) {
    val selectedChild = remember(state.children, state.childId) {
        state.children.find { it.childId == state.childId } ?: state.children.firstOrNull()
    }
    var activeHomeTool by remember(selectedChild?.childId) { mutableStateOf("NONE") }
    var childPendingDelete by remember { mutableStateOf<ChildProfile?>(null) }
    var devicePendingDelete by remember { mutableStateOf<ChildDeviceInfo?>(null) }
    var showGradePickerDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Üst Çocuk Seçici: Tek satırda kaydırmasız tüm çocuk isimleri (AutoSizeText) + ekleme butonu
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val useDenseLayout = state.children.size >= 3
            state.children.forEach { child ->
                CompactChildChipCard(
                    child = child,
                    isSelected = selectedChild?.childId == child.childId,
                    dense = useDenseLayout,
                    onClick = { repo.selectChildProfile(child.childId) },
                    modifier = Modifier.weight(1f)
                )
            }
            FilledTonalIconButton(
                onClick = onAddChild,
                modifier = Modifier.size(34.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color(0xFFE0F2FE),
                    contentColor = NavyPrimary
                )
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = "Çocuk Ekle", modifier = Modifier.size(17.dp))
            }
        }

        // Bağlı Veli Özeti (1. & 2. Veli görünürlüğü + hızlı senkron)
        if (state.connectedParents.isNotEmpty()) {
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val parentNames = state.connectedParents.joinToString(" • ") {
                        "${if (it.online) "🟢" else "⚪"} ${it.parentTitle}"
                    }
                    Text(
                        text = "👨‍👩‍👧 Veliler (${state.connectedParents.size}): $parentNames",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = NavyPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "↻ Yenile",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TealSecondary,
                        modifier = Modifier.clickable { repo.requestServerSync() }
                    )
                }
            }
        }

        // Kısa tek satır durum mesajı (varsa)
        if (state.statusBanner.isNotBlank()) {
            Surface(
                color = TealSecondary.copy(alpha = 0.12f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.statusBanner,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    color = NavyPrimary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 2. Seçili Çocuk Minimalist Özet Kartı + Tek Tuş Kilit & Açılır Menü Yönetimi
        if (selectedChild != null) {
            MinimalistSelectedChildCard(
                child = selectedChild,
                selectedDeviceId = state.selectedDeviceId,
                isVoiceActive = state.childId == selectedChild.childId && state.voiceState.active,
                activeHomeTool = activeHomeTool,
                repo = repo,
                onSelectHomeTool = { tool ->
                    activeHomeTool = if (activeHomeTool == tool) "NONE" else tool
                },
                onRequestDeleteChild = { childPendingDelete = selectedChild },
                onEditAvatar = { onEditChildAvatar(selectedChild) },
                onShowChildQr = onShowChildQr
            )

            // Açılır Menüden Seçilen Yönetim Aracı (Ayrı Detaylar sayfası yerine doğrudan ana ekranda)
            if (activeHomeTool != "NONE") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, TealSecondary.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val sectionTitle = when (activeHomeTool) {
                                "GRADE" -> "🎓 ${selectedChild.name} • Sınıf, Güvenlik & Ders"
                                "EDU" -> "📚 ${selectedChild.name} • Eğitim Kilidi (30 Dk Görev)"
                                "APPS" -> "📊 ${selectedChild.name} • Uygulama Kullanım Özeti"
                                "MAP" -> "📍 ${selectedChild.name} • Canlı Harita & Güvenli Alanlar"
                                "DEVICES" -> "📱 ${selectedChild.name} • Bağlı Cihaz Yönetimi"
                                else -> "Yönetim"
                            }
                            Text(
                                sectionTitle,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                color = NavyPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { activeHomeTool = "NONE" },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("✕ Kapat", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MutedText)
                            }
                        }

                        when (activeHomeTool) {
                            "GRADE" -> {
                                Surface(
                                    color = Color(0xFFEFF6FF),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, BorderSubtle)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Sınıf Düzeyi: ${state.gradeLevel}. Sınıf", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = NavyPrimary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            FilledTonalIconButton(
                                                onClick = { repo.setChildGradeLevel((state.gradeLevel - 1).coerceAtLeast(1)) },
                                                modifier = Modifier.size(30.dp)
                                            ) { Text("-", fontWeight = FontWeight.Bold) }
                                            FilledTonalIconButton(
                                                onClick = { repo.setChildGradeLevel((state.gradeLevel + 1).coerceAtMost(12)) },
                                                modifier = Modifier.size(30.dp)
                                            ) { Text("+", fontWeight = FontWeight.Bold) }
                                            Button(
                                                onClick = { showGradePickerDialog = true },
                                                contentPadding = PaddingValues(horizontal = 10.dp),
                                                modifier = Modifier.height(30.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary)
                                            ) { Text("Seç", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SecurityLevel.entries.forEach { lvl ->
                                        FilterChip(
                                            selected = state.securityLevel == lvl,
                                            onClick = { repo.setChildSecurityLevel(lvl) },
                                            label = { Text(lvl.label, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Ders / Odaklanma Modu", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                                        Text("Açıkken yalnızca eğitim uygulamalarına izin verilir", fontSize = 10.5.sp, color = MutedText)
                                    }
                                    Switch(checked = state.studyModeActive, onCheckedChange = { repo.setStudyMode(it) })
                                }
                            }
                            "EDU" -> {
                                EducationTaskConfigCard(state = state, repo = repo)
                            }
                            "APPS" -> {
                                Kids360AppUsagePreviewCard(
                                    appRules = state.appRules,
                                    onToggleBlocked = { repo.toggleAppBlocked(it) },
                                    onOpenAllApps = {
                                        activeHomeTool = "NONE"
                                        onOpenAppsTab()
                                    }
                                )
                            }
                            "MAP" -> {
                                ParentSafeZoneAndMapCard(state = state, repo = repo)
                            }
                            "DEVICES" -> {
                                val ownedDevices = remember(selectedChild.childId, selectedChild.devices) {
                                    selectedChild.devices
                                        .filter { it.childId.isBlank() || it.childId == selectedChild.childId }
                                        .distinctBy { it.deviceId }
                                }
                                if (ownedDevices.isEmpty()) {
                                    Text("Henüz bağlı cihaz yok.", fontSize = 12.sp, color = MutedText)
                                } else {
                                    ownedDevices.forEach { dev ->
                                        Surface(
                                            color = if (state.selectedDeviceId == dev.deviceId) Color(0xFFE0F2FE) else Color(0xFFF8FAFC),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, BorderSubtle),
                                            onClick = { repo.selectChildDevice(dev.deviceId) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        "${if (dev.online) "🟢" else "⚪"} ${dev.deviceName}",
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 12.5.sp,
                                                        color = NavyPrimary
                                                    )
                                                    val sec = dev.liveRemainingSeconds
                                                    Text(
                                                        "Pil: %${dev.batteryPercent} • Kalan: ${"%02d:%02d".format(sec / 60, sec % 60)}",
                                                        fontSize = 11.sp,
                                                        color = MutedText
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { devicePendingDelete = dev },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Cihazı Kaldır", tint = AlertRed, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                                OutlinedButton(
                                    onClick = onShowChildQr,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Yeni Çocuk Cihazı Bağla (Karekod)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

        // 3. Günlük & Haftalık Planım (İlk Açılışta Düzenlenebilir Kompakt Kart)
        DailyAndWeeklyPlanOverviewCard(
            dailyRoutine = state.dailyRoutine,
            weeklySchedules = state.weeklySchedules,
            schoolTimetable = state.schoolTimetable,
            title = "📅 ${selectedChild.name} • Günlük & Haftalık Plan",
            onEditClick = onOpenPlanTab,
            onUpdateDailyRoutine = { repo.updateDailyRoutineConfig(it) },
            onUpdateWeeklySchedule = { day, sched -> repo.updateWeeklySchedule(day, sched) }
        )

        // 4. 30 Dk Eğitim Dışı -> 30 Dk Eğitim Kilidi Hızlı Erişim Özeti (Doğrudan ana ekranda açılır)
        val taskCfg = state.educationTask
        Surface(
            color = if (state.eduRedirectGateActive) Color(0xFFFEF3C7) else Color(0xFFF0FDFA),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (state.eduRedirectGateActive) AmberGold else TealSecondary.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { activeHomeTool = if (activeHomeTool == "EDU") "NONE" else "EDU" }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (taskCfg.enabled) {
                            "🎓 Eğitim Kilidi • ${taskCfg.entertainmentThresholdMinutes} dk oyun sonrası ${taskCfg.requiredEduMinutes} dk ders"
                        } else {
                            "🎓 Otomatik Eğitim Kilidi: Kapalı"
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = NavyPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Bugün eğlence: ${selectedChild.entertainmentMinutesToday} dk • Eşik aşılınca eğitim görevi açılır",
                        fontSize = 10.sp,
                        color = MutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = TealSecondary.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (activeHomeTool == "EDU") "Gizle" else "Düzenle",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TealSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
        }
    }

    if (showGradePickerDialog) {
        AlertDialog(
            onDismissRequest = { showGradePickerDialog = false },
            title = { Text("Öğrenci Sınıf Düzeyi (1-12)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Seçtiğiniz sınıf eğitim seviyesi ve soruları anında günceller:", fontSize = 12.sp, color = MutedText)
                    listOf(1..4, 5..8, 9..12).forEach { rowGrades ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowGrades.forEach { g ->
                                Button(
                                    onClick = {
                                        repo.setChildGradeLevel(g)
                                        showGradePickerDialog = false
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 2.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (state.gradeLevel == g) TealSecondary else NavyPrimary
                                    )
                                ) { Text("$g.", fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGradePickerDialog = false }) { Text("Kapat") } }
        )
    }

    childPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { childPendingDelete = null },
            title = { Text("Çocuk Profilini Sil", fontWeight = FontWeight.Bold) },
            text = { Text("${target.name} ve bağlı cihazları veli panelinden kaldırılsın mı?") },
            confirmButton = {
                Button(
                    onClick = {
                        repo.removeChildProfile(target.childId)
                        childPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRed)
                ) { Text("Sil") }
            },
            dismissButton = { TextButton(onClick = { childPendingDelete = null }) { Text("İptal") } }
        )
    }

    devicePendingDelete?.let { dev ->
        AlertDialog(
            onDismissRequest = { devicePendingDelete = null },
            title = { Text("Cihazı Sil", fontWeight = FontWeight.Bold) },
            text = { Text("${dev.deviceName} veli panelinden kaldırılsın mı?") },
            confirmButton = {
                Button(
                    onClick = {
                        repo.removeChildDevice(dev.deviceId)
                        devicePendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRed)
                ) { Text("Kaldır") }
            },
            dismissButton = { TextButton(onClick = { devicePendingDelete = null }) { Text("İptal") } }
        )
    }
}

@Composable
private fun CompactChildChipCard(
    child: ChildProfile,
    isSelected: Boolean,
    dense: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ownedDevices = remember(child.childId, child.devices) {
        child.devices.filter { it.childId.isBlank() || it.childId == child.childId }
    }
    val anyOnline = ownedDevices.any { it.online }
    val battery = (ownedDevices.firstOrNull { it.online } ?: ownedDevices.firstOrNull())?.batteryPercent ?: 85
    Surface(
        onClick = onClick,
        color = if (isSelected) NavyPrimary else Color.White,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) TealSecondary else BorderSubtle
        ),
        shadowElevation = if (isSelected) 3.dp else 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (dense) 4.dp else 7.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (dense) 4.dp else 6.dp)
        ) {
            ProfileAvatarView(
                emoji = child.avatarEmoji,
                imageUri = child.avatarImageUri,
                size = if (dense) 22.dp else 26.dp,
                borderColor = if (anyOnline) SafeGreen else AmberGold
            )
            Column(modifier = Modifier.weight(1f)) {
                val hasMultiWordName = child.name.trim().contains(' ')
                AutoSizeText(
                    text = child.name,
                    maxFontSize = if (dense) 11.sp else 12.5.sp,
                    minFontSize = 7.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.2).sp,
                    color = if (isSelected) Color.White else NavyPrimary,
                    maxLines = if (hasMultiWordName) 2 else 1,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "${if (anyOnline) "🟢" else "⚪"} %$battery",
                    fontSize = 10.sp,
                    color = if (isSelected) Color(0xFFCCFBF1) else MutedText,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun MinimalistSelectedChildCard(
    child: ChildProfile,
    selectedDeviceId: String,
    isVoiceActive: Boolean,
    activeHomeTool: String,
    repo: GuardianRepository,
    onSelectHomeTool: (String) -> Unit,
    onRequestDeleteChild: () -> Unit,
    onEditAvatar: () -> Unit,
    onShowChildQr: () -> Unit
) {
    val context = LocalContext.current
    var showTimeMenu by remember { mutableStateOf(false) }
    var showLockMenu by remember { mutableStateOf(false) }
    var showVoiceMenu by remember { mutableStateOf(false) }
    var showDevicesMenu by remember { mutableStateOf(false) }
    var showManageMenu by remember { mutableStateOf(false) }
    var showCustomTimeDialog by remember { mutableStateOf(false) }
    var showTtsDialog by remember { mutableStateOf(false) }
    var customMinInput by remember { mutableStateOf("") }
    var customMinErr by remember { mutableStateOf(false) }
    var ttsInput by remember { mutableStateOf("") }

    val devices = remember(child.childId, child.devices) {
        child.devices
            .filter { it.childId.isBlank() || it.childId == child.childId }
            .distinctBy { it.deviceId }
    }
    val targetDev = remember(devices, selectedDeviceId) {
        if (selectedDeviceId.isNotBlank() && selectedDeviceId != "ALL") {
            devices.find { it.deviceId == selectedDeviceId }
        } else {
            devices.firstOrNull { it.online } ?: devices.firstOrNull()
        }
    }
    val anyOnline = targetDev?.online ?: devices.any { it.online }
    val battery = targetDev?.batteryPercent ?: 85
    val soundMode = targetDev?.soundMode ?: child.soundMode
    val soundLabel = when (soundMode) {
        SoundProfileMode.NORMAL -> "Sesli"
        SoundProfileMode.VIBRATE -> "Titreşim"
        SoundProfileMode.SILENT -> "Sessiz"
    }
    val isLockedNow = targetDev?.isLocked ?: child.isDeviceLocked
    val isFreeNow = targetDev?.isManualUnlocked ?: child.isManualUnlocked
    val isProtected = targetDev?.isProtectionActive ?: child.isProtectionActive
    val cdEnd = targetDev?.countdownEndMs ?: 0L
    val totalAllowedMin = (child.dailyLimitMinutes + child.bonusMinutesToday).coerceAtLeast(0)

    val baseLiveSec = remember(child, targetDev) {
        when {
            cdEnd > 0L -> ((cdEnd - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
            targetDev != null && targetDev.remainingSecondsToday >= 0 -> targetDev.remainingSecondsToday
            child.remainingSecondsToday >= 0 -> child.remainingSecondsToday
            else -> ((totalAllowedMin - child.usedMinutesToday).coerceAtLeast(0)) * 60
        }
    }
    var displayedSec by remember(child.childId, targetDev?.deviceId, baseLiveSec, cdEnd, isLockedNow, isFreeNow) {
        mutableIntStateOf(baseLiveSec)
    }
    LaunchedEffect(child.childId, targetDev?.deviceId, baseLiveSec, cdEnd, isLockedNow, isFreeNow, isProtected, anyOnline) {
        displayedSec = baseLiveSec
        val shouldTick = (cdEnd > 0L || (isProtected && !isFreeNow && !isLockedNow)) && anyOnline
        while (shouldTick && displayedSec > 0) {
            delay(1000L)
            displayedSec = if (cdEnd > 0L) {
                ((cdEnd - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
            } else {
                (displayedSec - 1).coerceAtLeast(0)
            }
        }
    }
    val liveClock = if (displayedSec >= 3600) {
        "%d:%02d:%02d".format(displayedSec / 3600, (displayedSec % 3600) / 60, displayedSec % 60)
    } else {
        "%02d:%02d".format(displayedSec / 60, displayedSec % 60)
    }

    val loc = child.currentLocation
    val placeSummary = if (child.currentPlaceLabel.isNotBlank() && child.placeEnteredAtMs > 0L) {
        val mins = ((System.currentTimeMillis() - child.placeEnteredAtMs) / 60_000L).coerceAtLeast(0)
        if (mins > 0) "${child.currentPlaceLabel} • $mins dk" else child.currentPlaceLabel
    } else {
        loc.addressLabel.ifBlank { "Konum bekleniyor" }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Lacivert-Turkuaz Üst Özet Başlığı
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(listOf(NavyPrimary, Color(0xFF0F766E)))
                    )
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.clickable { onEditAvatar() }) {
                            ProfileAvatarView(
                                emoji = child.avatarEmoji,
                                imageUri = child.avatarImageUri,
                                size = 50.dp,
                                backgroundColor = Color.White,
                                borderColor = if (anyOnline) SafeGreen else AmberGold
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            AutoSizeText(
                                text = child.name,
                                maxFontSize = 18.sp,
                                minFontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                StatusPill(
                                    text = when {
                                        isLockedNow -> "Kilitli"
                                        isFreeNow -> "Serbest"
                                        anyOnline -> "Aktif"
                                        else -> "Beklemede"
                                    },
                                    bgColor = when {
                                        isLockedNow -> AlertRed
                                        isFreeNow || anyOnline -> SafeGreen
                                        else -> Color(0xFF64748B)
                                    }
                                )
                                AutoSizeText(
                                    text = "${child.gradeLevel}. Sınıf • 🔋 %$battery • $soundLabel",
                                    maxFontSize = 11.sp,
                                    minFontSize = 8.5.sp,
                                    color = Color(0xFFCCFBF1),
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Box {
                            Surface(
                                onClick = { showManageMenu = true },
                                color = Color.White.copy(alpha = 0.20f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.wrapContentWidth()
                            ) {
                                Text(
                                    text = "⚙️ Yönet ▾",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            DropdownMenu(expanded = showManageMenu, onDismissRequest = { showManageMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("🎓 Sınıf & Güvenlik & Ders") },
                                    onClick = { showManageMenu = false; onSelectHomeTool("GRADE") }
                                )
                                DropdownMenuItem(
                                    text = { Text("📚 Eğitim Kilidi (30 Dk Görev)") },
                                    onClick = { showManageMenu = false; onSelectHomeTool("EDU") }
                                )
                                DropdownMenuItem(
                                    text = { Text("📊 Hızlı Uygulama Özeti") },
                                    onClick = { showManageMenu = false; onSelectHomeTool("APPS") }
                                )
                                DropdownMenuItem(
                                    text = { Text("📍 Canlı Harita & Güvenli Alan") },
                                    onClick = { showManageMenu = false; onSelectHomeTool("MAP") }
                                )
                                DropdownMenuItem(
                                    text = { Text("📱 Cihazları Yönet & Sil") },
                                    onClick = { showManageMenu = false; onSelectHomeTool("DEVICES") }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("🗑️ Çocuk Profilini Sil", color = AlertRed) },
                                    onClick = { showManageMenu = false; onRequestDeleteChild() }
                                )
                            }
                        }
                    }

                    // Canlı Kalan Süre + Hızlı Durum Kutusu
                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Kalan Süre", fontSize = 11.sp, color = Color(0xFFCBD5E1))
                                Text(
                                    text = liveClock,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (isLockedNow) Color(0xFFFCA5A5) else Color.White
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                val scopeName = if (selectedDeviceId != "ALL" && targetDev != null) targetDev.deviceName else "Ortak Havuz"
                                Text(scopeName, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF99F6E4), maxLines = 1)
                                Text("Toplam: $totalAllowedMin dk", fontSize = 11.sp, color = Color(0xFFE2E8F0))
                            }
                        }
                    }

                    // Tıklanabilir Canlı GPS Satırı
                    Surface(
                        color = Color.White.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(12.dp),
                        onClick = {
                            val uri = Uri.parse("geo:${loc.latitude},${loc.longitude}?q=${loc.latitude},${loc.longitude}(${Uri.encode(child.name)})")
                            val opened = runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                true
                            }.getOrDefault(false)
                            if (!opened) onSelectHomeTool("MAP")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "$placeSummary (${formatTime(loc.timestamp)})",
                                    fontSize = 12.sp,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Haritada Aç ↗", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = AmberGold, maxLines = 1)
                        }
                    }
                }
            }

            // Varsa Görev Onayı Bekleyen Tek Satırlık Şerit
            if (child.eduRedirectGateActive || child.physicalTaskCompletedRequested) {
                Surface(
                    color = Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, AmberGold),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (child.physicalTaskCompletedRequested) "📚 Görev onayı bekleniyor" else "🎓 Eğitimde (${child.eduRedirectProgressSeconds / 60}/30 dk)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = NavyPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Button(
                            onClick = { repo.approveEducationTaskForChild(child.childId) },
                            colors = ButtonDefaults.buttonColors(containerColor = SafeGreen),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("Onayla / Aç", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }

            // Akıllı Cihaz Seçici Barı (Tam Genişlik — Kesilmesiz) + Açılır Menülü Hızlı Eylemler
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tam genişlikli Cihazlar Seçici Çubuğu
                Box(modifier = Modifier.fillMaxWidth()) {
                    val selectedLabel = if (selectedDeviceId != "ALL" && targetDev != null) {
                        val stateDot = if (targetDev.online) "🟢" else "⚪"
                        "$stateDot Seçili Cihaz: ${targetDev.deviceName} (%${targetDev.batteryPercent})"
                    } else {
                        val activeNames = devices.joinToString(", ") { it.deviceName }
                        if (devices.size == 1 && activeNames.isNotBlank()) {
                            "📱 ${devices.first().deviceName} (1 Cihaz)"
                        } else if (activeNames.isNotBlank()) {
                            "📱 Tüm Cihazlar (${devices.size}): $activeNames"
                        } else {
                            "📱 Cihazlar (0) — Yeni Cihaz Bağla"
                        }
                    }
                    Surface(
                        onClick = { showDevicesMenu = true },
                        color = Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, NavyPrimary.copy(alpha = 0.30f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            AutoSizeText(
                                text = selectedLabel,
                                maxFontSize = 12.5.sp,
                                minFontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = NavyPrimary,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("▾", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
                        }
                    }
                    DropdownMenu(expanded = showDevicesMenu, onDismissRequest = { showDevicesMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("📱 Tüm Cihazlar (${devices.size})") },
                            onClick = {
                                showDevicesMenu = false
                                repo.selectChildDevice("ALL")
                            }
                        )
                        if (devices.isNotEmpty()) {
                            HorizontalDivider()
                            devices.forEach { dev ->
                                val devSec = dev.liveRemainingSeconds
                                val devClock = "%02d:%02d".format(devSec / 60, devSec % 60)
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "${if (dev.online) "🟢" else "⚪"} ${dev.deviceName} • %${dev.batteryPercent} • $devClock",
                                            fontWeight = if (selectedDeviceId == dev.deviceId) FontWeight.ExtraBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        showDevicesMenu = false
                                        repo.selectChildDevice(dev.deviceId)
                                    }
                                )
                            }
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("📷 Yeni Cihaz Bağla (Karekod)") },
                            onClick = {
                                showDevicesMenu = false
                                onShowChildQr()
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 1. Süre & Sayaç ▾
                    Box(modifier = Modifier.weight(1f)) {
                        Button(
                            onClick = { showTimeMenu = true },
                            colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            AutoSizeText(
                                text = "⏱ Süre & Sayaç ▾",
                                maxFontSize = 12.sp,
                                minFontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    DropdownMenu(expanded = showTimeMenu, onDismissRequest = { showTimeMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("💬 Süre Sonu Yazılı/Sesli Mesaj: “${child.countdownEndMessage.ifBlank { "Ekran molası zamanı" }}”", maxLines = 2) },
                            onClick = {
                                showTimeMenu = false
                                customMinInput = "15"
                                customMinErr = false
                                showCustomTimeDialog = true
                            }
                        )
                        HorizontalDivider()
                        listOf(5, 15, 30, 60).forEach { mins ->
                            DropdownMenuItem(
                                text = { Text("⏳ $mins dk sayaç başlat") },
                                onClick = {
                                    showTimeMenu = false
                                    repo.startRemoteCountdown(mins)
                                }
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("➕ +5 dk hızlı ekle") },
                            onClick = {
                                showTimeMenu = false
                                repo.adjustChildScreenMinutes(5)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("➕ +15 dk ekle") },
                            onClick = {
                                showTimeMenu = false
                                repo.adjustChildScreenMinutes(15)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("➖ -15 dk düşür") },
                            onClick = {
                                showTimeMenu = false
                                repo.adjustChildScreenMinutes(-15)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("✏️ Özel süre ve uyarı mesajı...") },
                            onClick = {
                                showTimeMenu = false
                                customMinInput = ""
                                customMinErr = false
                                showCustomTimeDialog = true
                            }
                        )
                    }
                    }

                    // 2. Kilitle / Aç ▾ (Tek dokunuşla kilitler/açar + okla alt menü)
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            color = if (isLockedNow) SafeGreen else AlertRed,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable { repo.toggleLockForChild(child.childId, lock = !isLockedNow) }
                                        .padding(start = 8.dp, end = 2.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AutoSizeText(
                                        text = if (isLockedNow) "🔓 Kilidi Aç" else "🔒 Kilitle",
                                        maxFontSize = 12.sp,
                                        minFontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .width(34.dp)
                                        .fillMaxHeight()
                                        .background(Color.Black.copy(alpha = 0.16f))
                                        .clickable { showLockMenu = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("▾", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        DropdownMenu(expanded = showLockMenu, onDismissRequest = { showLockMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (isLockedNow) "🔓 Ekran Kilidini Aç" else "🔒 Ekranı Kilitle") },
                                onClick = {
                                    showLockMenu = false
                                    repo.toggleLockForChild(child.childId, lock = !isLockedNow)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("⏻ Ekran Kapatma Modu") },
                                onClick = {
                                    showLockMenu = false
                                    repo.toggleDeviceLock(
                                        lock = true,
                                        reason = child.countdownEndMessage.ifBlank { "Ekran dinlenme zamanı" },
                                        turnOffScreen = true
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("🎓 Eğitim Yönlendirme") },
                                onClick = {
                                    showLockMenu = false
                                    repo.triggerEducationRedirectForChild(child.childId)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (isFreeNow) "🛡️ Korumayı Aç" else "🔓 Serbest Modu Aç") },
                                onClick = {
                                    showLockMenu = false
                                    repo.setManualUnlock(!isFreeNow)
                                }
                            )
                        }
                    }
                }

                // 3. Seslen / Süper Sinyal ▾ (Tam genişlikli net iletişim butonu)
                Box(modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { showVoiceMenu = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isVoiceActive) AlertRed else TealSecondary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        AutoSizeText(
                            text = if (isVoiceActive) "🎙 Sesli Görüşme Aktif ▾" else "📢 Seslen / Süper Sinyal ▾",
                            maxFontSize = 13.sp,
                            minFontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                    DropdownMenu(expanded = showVoiceMenu, onDismissRequest = { showVoiceMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("📢 Süper Sinyal Gönder") },
                            onClick = {
                                showVoiceMenu = false
                                repo.sendLoudSignal()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isVoiceActive) "📵 Sesli Görüşmeyi Bitir" else "🎙️ Canlı Seslen") },
                            onClick = {
                                showVoiceMenu = false
                                repo.startVoiceOrSignalForChild(child.childId, loudSignal = false)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("🗣️ Sesli Mesaj Gönder...") },
                            onClick = {
                                showVoiceMenu = false
                                ttsInput = ""
                                showTtsDialog = true
                            }
                        )
                    }
                }

                // 4. Doğrudan Ana Ekrandan Yönetim: 2'şerli Yatay & Dikey Büyük Kolay Butonlar
                val quickTiles = listOf(
                    Triple("GRADE", "🎓 Sınıf & Ders", Color(0xFFE0F2FE)),
                    Triple("EDU", "📚 Eğitim Kilidi", Color(0xFFF0FDFA)),
                    Triple("APPS", "📊 Uygulamalar", Color(0xFFFEF3C7)),
                    Triple("MAP", "📍 Harita & Alan", Color(0xFFF1F5F9)),
                    Triple("DEVICES", "📱 Cihazlar (${devices.size})", Color(0xFFEFF6FF)),
                    Triple("SYNC", "🔄 Yenile & Senkron", Color(0xFFECFDF5))
                )
                quickTiles.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { (key, label, tintBg) ->
                            val isActiveTile = activeHomeTool == key
                            Surface(
                                onClick = {
                                    if (key == "SYNC") {
                                        repo.requestServerSync()
                                    } else {
                                        onSelectHomeTool(key)
                                    }
                                },
                                color = if (isActiveTile) NavyPrimary else tintBg,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    width = if (isActiveTile) 2.dp else 1.dp,
                                    color = if (isActiveTile) TealSecondary else NavyPrimary.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)
                                ) {
                                    AutoSizeText(
                                        text = label,
                                        maxFontSize = 12.5.sp,
                                        minFontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isActiveTile) Color.White else NavyPrimary,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomTimeDialog) {
        var selectedEndMsg by remember(child.countdownEndMessage, showCustomTimeDialog) {
            mutableStateOf(child.countdownEndMessage.ifBlank { "Ekran molası zamanı" })
        }
        AlertDialog(
            onDismissRequest = { showCustomTimeDialog = false },
            title = { Text("Sayaç & Süre Sonu Yazılı/Sesli Mesaj", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Süre bittiğinde ekran kilitlenir, bu mesaj çocuk ekranına yazılı düşer ve sesli okunur:", fontSize = 11.5.sp, color = MutedText)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        COUNTDOWN_END_TEMPLATES.forEach { tpl ->
                            FilterChip(
                                selected = selectedEndMsg == tpl,
                                onClick = { selectedEndMsg = tpl },
                                label = { Text(tpl, fontSize = 10.5.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = selectedEndMsg,
                        onValueChange = { selectedEndMsg = it },
                        label = { Text("Süre sonu yazılı/sesli mesajı") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customMinInput,
                        onValueChange = { customMinInput = it.filter(Char::isDigit).take(3); customMinErr = false },
                        label = { Text("Süre (1-180 dk, boş bırakılırsa yalnız mesaj kaydedilir)") },
                        singleLine = true,
                        isError = customMinErr,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (customMinErr) {
                        Text("Lütfen 1-180 arası bir sayı girin.", color = AlertRed, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val trimmedMin = customMinInput.trim()
                    if (trimmedMin.isEmpty()) {
                        repo.setCountdownEndMessage(selectedEndMsg)
                        showCustomTimeDialog = false
                    } else {
                        val m = trimmedMin.toIntOrNull()
                        if (m != null && m in 1..180) {
                            repo.startRemoteCountdown(m, endMessage = selectedEndMsg)
                            showCustomTimeDialog = false
                        } else {
                            customMinErr = true
                        }
                    }
                }) { Text(if (customMinInput.isBlank()) "Mesajı Kaydet" else "Sayacı Başlat") }
            },
            dismissButton = { TextButton(onClick = { showCustomTimeDialog = false }) { Text("İptal") } }
        )
    }

    if (showTtsDialog) {
        AlertDialog(
            onDismissRequest = { showTtsDialog = false },
            title = { Text("Sesli Mesaj Gönder", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = ttsInput,
                    onValueChange = { ttsInput = it },
                    label = { Text("Çocuk cihazında yüksek sesle okunacak mesaj") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (ttsInput.isNotBlank()) {
                        repo.sendVoiceAnnouncement(ttsInput.trim())
                        showTtsDialog = false
                    }
                }) { Text("Gönder") }
            },
            dismissButton = { TextButton(onClick = { showTtsDialog = false }) { Text("İptal") } }
        )
    }
}

/**
 * Veli Detay Sayfası: Yüksek eğlence kullanımı sonrası Akıllı Eğitim & Fiziksel Görev Atama Kartı.
 */
@Composable
fun EducationTaskConfigCard(
    state: GuardianUiState,
    repo: GuardianRepository
) {
    val cfg = state.educationTask
    var enabled by remember(state.childId) { mutableStateOf(cfg.enabled) }
    var thresholdMin by remember(state.childId) { mutableIntStateOf(cfg.entertainmentThresholdMinutes) }
    var selectedPlatforms by remember(state.childId) { mutableStateOf(cfg.selectedPlatformIds.toSet()) }
    var allowedPackages by remember(state.childId) { mutableStateOf(cfg.allowedEduPackages.toSet()) }
    var customUrl by remember(state.childId) { mutableStateOf(cfg.customEduUrl) }
    var physicalEnabled by remember(state.childId) { mutableStateOf(cfg.physicalTaskEnabled) }
    var physicalTitle by remember(state.childId) { mutableStateOf(cfg.physicalTaskTitle) }
    var showInstalledAppsPicker by remember { mutableStateOf(false) }
    var saveFeedback by remember(state.childId) { mutableStateOf<Pair<Boolean, String>?>(null) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("🎓 Akıllı Eğitim & Görev Yönlendirmesi", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyPrimary)
                    Text(
                        "Eğlence eşiği (${thresholdMin} dk) aşılınca ${cfg.requiredEduMinutes} dk eğitim/görev açılır.",
                        fontSize = 11.sp,
                        color = MutedText
                    )
                }
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            if (enabled) {
                Text("Eğlence Eşiği (Oyun / Video / Tarayıcı):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NavyPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        FilterChip(
                            selected = thresholdMin == mins,
                            onClick = { thresholdMin = mins },
                            label = { Text("${mins}dk", fontSize = 11.sp) }
                        )
                    }
                }

                Text("Dijital Eğitim Platformları (30 Dk Otomatik Dönüş):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NavyPrimary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    STANDARD_EDU_PLATFORMS.forEach { plat ->
                        val active = plat.id in selectedPlatforms
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedPlatforms = if (active && selectedPlatforms.size > 1) selectedPlatforms - plat.id else selectedPlatforms + plat.id
                            },
                            label = { Text(plat.id.uppercase(), fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    label = { Text("Özel Eğitim Web Linki (https://...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Yüklü Eğitim Uygulamaları (${allowedPackages.size} seçili)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { showInstalledAppsPicker = !showInstalledAppsPicker }) {
                        Text(if (showInstalledAppsPicker) "Gizle ▲" else "Uygulama Seç ▼", fontSize = 11.sp)
                    }
                }
                if (showInstalledAppsPicker && state.appRules.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.appRules.take(10).forEach { app ->
                            val picked = app.packageName in allowedPackages
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        allowedPackages = if (picked) allowedPackages - app.packageName else allowedPackages + app.packageName
                                    }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(app.appName, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Checkbox(
                                    checked = picked,
                                    onCheckedChange = { checked ->
                                        allowedPackages = if (checked) allowedPackages + app.packageName else allowedPackages - app.packageName
                                    }
                                )
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Fiziksel / Aile İçi Görev (Veli Onaylı)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Switch(checked = physicalEnabled, onCheckedChange = { physicalEnabled = it })
                }
                if (physicalEnabled) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PHYSICAL_TASK_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = physicalTitle == preset,
                                onClick = { physicalTitle = preset },
                                label = { Text(preset, fontSize = 10.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = physicalTitle,
                        onValueChange = { physicalTitle = it },
                        label = { Text("Atanan Fiziksel Görev") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Button(
                onClick = {
                    val result = repo.updateEducationTaskConfig(
                        EducationTaskConfig(
                            enabled = enabled,
                            entertainmentThresholdMinutes = thresholdMin,
                            requiredEduMinutes = 30,
                            selectedPlatformIds = selectedPlatforms.toList(),
                            allowedEduPackages = allowedPackages.toList(),
                            customEduUrl = customUrl.trim(),
                            physicalTaskEnabled = physicalEnabled,
                            physicalTaskTitle = physicalTitle.trim()
                        )
                    )
                    saveFeedback = result
                },
                colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Eğitim & Görev Planını Kaydet", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            saveFeedback?.let { (ok, feedbackText) ->
                Surface(
                    color = if (ok) Color(0xFFDCFCE7) else Color(0xFFFEE2E2),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (ok) SafeGreen.copy(alpha = 0.5f) else AlertRed.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (ok) "✅ $feedbackText" else "⚠️ $feedbackText",
                        color = if (ok) Color(0xFF166534) else AlertRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

/**
 * Çocuk Detay Sayfası içinde ilk 4 uygulamanın görsel kullanım çubuklarını gösterir.
 */
@Composable
fun Kids360AppUsagePreviewCard(
    appRules: List<AppRule>,
    onToggleBlocked: (String) -> Unit,
    onOpenAllApps: () -> Unit
) {
    val topApps = remember(appRules) {
        appRules.sortedByDescending { it.usedMinutesToday }.take(4)
    }
    val maxMin = remember(topApps) {
        (topApps.maxOfOrNull { it.usedMinutesToday } ?: 1).coerceAtLeast(30)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📊 Bugünkü Uygulama Kullanımı", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyPrimary)
                TextButton(onClick = onOpenAllApps, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("Tümünü Yönet →", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (topApps.isEmpty()) {
                Text("Çocuk cihazından uygulama istatistikleri bekleniyor...", fontSize = 12.sp, color = MutedText)
            } else {
                topApps.forEach { app ->
                    val target = if (app.dailyLimitMinutes > 0) app.dailyLimitMinutes else maxMin
                    val ratio = (app.usedMinutesToday.toFloat() / target.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${app.appName} • ${app.usedMinutesToday} dk",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (app.isBlocked) AlertRed else NavyPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = !app.isBlocked,
                                onCheckedChange = { onToggleBlocked(app.packageName) }
                            )
                        }
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                            color = if (app.isBlocked) AlertRed else TealSecondary,
                            trackColor = Color(0xFFE2E8F0)
                        )
                    }
                }
            }
        }
    }
}
