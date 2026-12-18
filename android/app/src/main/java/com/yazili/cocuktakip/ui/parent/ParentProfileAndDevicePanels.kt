package com.yazili.cocuktakip.ui.parent

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.TabletMac
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.COUNTDOWN_END_TEMPLATES
import com.yazili.cocuktakip.model.DeviceFormFactor
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.model.SecurityLevel
import com.yazili.cocuktakip.ui.components.ProfileAvatarPickerDialog
import com.yazili.cocuktakip.ui.components.ProfileAvatarView
import com.yazili.cocuktakip.ui.components.savePickedAvatarToInternalFile
import com.yazili.cocuktakip.ui.theme.AlertRed
import com.yazili.cocuktakip.ui.theme.BorderSubtle
import com.yazili.cocuktakip.ui.theme.MutedText
import com.yazili.cocuktakip.ui.theme.NavyPrimary
import com.yazili.cocuktakip.ui.theme.SafeGreen
import com.yazili.cocuktakip.ui.theme.TealSecondary
import java.io.File

/** Madde 8: Görsel çocuk seçim ekranı (uygulama girişinde ilk gösterilir). */
@Composable
fun ChildProfilePickerOverlay(
    state: GuardianUiState,
    repo: GuardianRepository,
    onSelect: (String) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Çocuk Profili Seç", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Yönetmek istediğiniz çocuğun profiline dokunun. Seçime göre panel yüklenir.", fontSize = 12.sp, color = MutedText)
                state.children.forEach { child ->
                    val isSel = child.childId == state.childId
                    Surface(
                        color = if (isSel) Color(0xFFF0FDFA) else Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isSel) TealSecondary else BorderSubtle),
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(child.childId) }
                    ) {
                        Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProfileAvatarView(
                                emoji = child.avatarEmoji,
                                imageUri = child.avatarImageUri,
                                size = 40.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(child.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                                Text("${child.gradeLevel}. Sınıf • ${child.devices.size} cihaz", fontSize = 11.sp, color = MutedText)
                            }
                            Text("Seç →", fontSize = 11.sp, color = TealSecondary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                OutlinedButton(onClick = onCreateNew, modifier = Modifier.fillMaxWidth()) {
                    Text("+ Yeni Çocuk Profili Oluştur", fontSize = 12.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}

/** Madde 8: Çocuk profili oluşturma — avatar/galeri/kamera + cihaz türü. */
@Composable
fun CreateChildProfileDialog(repo: GuardianRepository, onDismiss: () -> Unit, onCreated: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var grade by remember { mutableIntStateOf(5) }
    var security by remember { mutableStateOf(SecurityLevel.BALANCED) }
    var emoji by remember { mutableStateOf("🧒") }
    var imageUriStr by remember { mutableStateOf("") }
    var ff by remember { mutableStateOf(DeviceFormFactor.PHONE) }
    var pendingCamUri by remember { mutableStateOf<Uri?>(null) }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) imageUriStr = savePickedAvatarToInternalFile(context, uri, "child_gal")
    }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) pendingCamUri?.let { imageUriStr = savePickedAvatarToInternalFile(context, it, "child_cam") }
    }
    fun launchCamera() {
        try {
            val dir = File(context.cacheDir, "avatars").apply { mkdirs() }
            val f = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
            pendingCamUri = uri
            camLauncher.launch(uri)
        } catch (_: Exception) { }
    }
    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Yeni Çocuk Profili", fontWeight = FontWeight.Bold) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Çocuğun Adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Avatar Seç", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("🧒","👧","👦","🧑","👩","👨","🦸","🤖").forEach { e ->
                    FilterChip(selected = emoji == e && imageUriStr.isBlank(), onClick = { emoji = e; imageUriStr = "" }, label = { Text(e, fontSize = 14.sp) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { galleryLauncher.launch("image/*") }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Galeriden", fontSize = 11.sp) }
                OutlinedButton(onClick = {
                    val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (hasCam) launchCamera() else camPermLauncher.launch(Manifest.permission.CAMERA)
                }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Selfie", fontSize = 11.sp) }
            }
            if (imageUriStr.isNotBlank()) Text("Fotoğraf seçildi ✓", fontSize = 11.sp, color = SafeGreen)
            Text("Sınıf: $grade. Sınıf", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { (1..12).forEach { g -> FilterChip(selected = grade == g, onClick = { grade = g }, label = { Text("$g", fontSize = 11.sp) }) } }
            Text("Güvenlik Düzeyi", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { SecurityLevel.entries.forEach { lvl -> FilterChip(selected = security == lvl, onClick = { security = lvl }, label = { Text(lvl.label, fontSize = 11.sp) }) } }
            Text("Cihaz Görseli", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DeviceFormFactor.entries.forEach { f ->
                    FilterChip(selected = ff == f, onClick = { ff = f }, label = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) { Icon(when (f) { DeviceFormFactor.PHONE -> Icons.Default.PhoneAndroid; DeviceFormFactor.TABLET -> Icons.Default.TabletMac; DeviceFormFactor.DESKTOP -> Icons.Default.Computer }, contentDescription = null, modifier = Modifier.size(14.dp)); Text(f.label, fontSize = 10.sp) } })
                }
            }
        }
    }, confirmButton = {
        Button(onClick = {
            val created = repo.createChildProfileManually(name = name, gradeLevel = grade, securityLevel = security, avatarEmoji = emoji, avatarImageUri = imageUriStr, deviceFormFactor = ff)
            if (created != null) onCreated() else onDismiss()
        }, enabled = name.isNotBlank()) { Text("Profili Oluştur") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("İptal") } })
}

/** Madde 9 + v3.6.0: Cihaza özel canlı sayaç, toplam/kalan süre ve sesli/yazılı süre sonu mesajlı hızlı sayaç paneli. */
@Composable
fun DeviceDetailPanel(state: GuardianUiState, repo: GuardianRepository, onClose: () -> Unit) {
    val deviceId = state.selectedDevicePanelId
    val device = state.childDevices.find { it.deviceId == deviceId } ?: state.children.flatMap { it.devices }.find { it.deviceId == deviceId } ?: return
    val ownerChild = state.children.find { it.childId == device.childId }
    val totalAllowedMin = ((ownerChild?.dailyLimitMinutes ?: state.dailyLimitMinutes) + (ownerChild?.bonusMinutesToday ?: state.bonusMinutesToday)).coerceAtLeast(0)
    val baseLiveSec = if (device.countdownEndMs > 0L) {
        ((device.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
    } else if (device.remainingSecondsToday >= 0) {
        device.remainingSecondsToday
    } else {
        ((totalAllowedMin - device.usedMinutesToday).coerceAtLeast(0)) * 60
    }
    var liveSec by remember(device.deviceId, baseLiveSec, device.countdownEndMs, device.isLocked, device.isManualUnlocked) {
        mutableIntStateOf(baseLiveSec)
    }
    LaunchedEffect(device.deviceId, baseLiveSec, device.countdownEndMs, device.isLocked, device.isManualUnlocked, device.isProtectionActive, device.online) {
        liveSec = baseLiveSec
        val shouldTick = (device.countdownEndMs > 0L || (device.isProtectionActive && !device.isManualUnlocked && !device.isLocked)) && device.online
        while (shouldTick && liveSec > 0) {
            kotlinx.coroutines.delay(1000L)
            liveSec = if (device.countdownEndMs > 0L) {
                ((device.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
            } else {
                (liveSec - 1).coerceAtLeast(0)
            }
        }
    }
    val liveLabel = if (liveSec >= 3600) {
        "%d:%02d:%02d".format(liveSec / 3600, (liveSec % 3600) / 60, liveSec % 60)
    } else {
        "%02d:%02d".format(liveSec / 60, liveSec % 60)
    }

    AlertDialog(onDismissRequest = onClose, title = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(when (device.formFactor) { DeviceFormFactor.PHONE -> Icons.Default.PhoneAndroid; DeviceFormFactor.TABLET -> Icons.Default.TabletMac; DeviceFormFactor.DESKTOP -> Icons.Default.Computer }, contentDescription = null, tint = TealSecondary, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f)) { Text(device.deviceName, fontWeight = FontWeight.Bold, fontSize = 15.sp); Text(device.formFactor.label, fontSize = 11.sp, color = MutedText) }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Kapat") }
        }
    }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
            Text("Canlı Kalan: $liveLabel • Pil %${device.batteryPercent}", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
            Text("Toplam Tanımlı: $totalAllowedMin dk • Ortak Kullanılan: ${device.usedMinutesToday} dk", fontSize = 12.sp, color = MutedText)
            if (device.countdownEndMs > 0L) {
                Text("⏳ Aktif Geri Sayım: $liveLabel (00:00 olunca otomatik kilitlenir)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AlertRed)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { repo.toggleDeviceLockForDevice(device.deviceId, true, "Veli tarafından kilitlendi") }, colors = ButtonDefaults.buttonColors(containerColor = AlertRed), modifier = Modifier.weight(1f)) { Text("Kilitle", fontSize = 11.sp) }
                Button(onClick = { repo.setManualUnlock(true, device.deviceId) }, colors = ButtonDefaults.buttonColors(containerColor = SafeGreen), modifier = Modifier.weight(1f)) { Text("Ekranı Aç", fontSize = 11.sp) }
            }
            Text("Dinamik Süre Ekle / Çıkar", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { repo.adjustChildScreenMinutesForDevice(device.deviceId, 5) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("+5dk", fontSize = 11.sp) }
                OutlinedButton(onClick = { repo.adjustChildScreenMinutesForDevice(device.deviceId, -5) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("-5dk", fontSize = 11.sp) }
                OutlinedButton(onClick = { repo.adjustChildScreenMinutesForDevice(device.deviceId, 15) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("+15dk", fontSize = 11.sp) }
                OutlinedButton(onClick = { repo.adjustChildScreenMinutesForDevice(device.deviceId, -15) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("-15dk", fontSize = 11.sp) }
            }
            Text("Hızlı Sayaç Başlat (Süre Sonu Sesli & Yazılı Kilit)", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            var endMsgDraft by remember(device.deviceId, state.countdownEndMessage) {
                mutableStateOf(device.countdownEndMessage.ifBlank { state.countdownEndMessage })
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                COUNTDOWN_END_TEMPLATES.forEach { tpl ->
                    FilterChip(
                        selected = endMsgDraft == tpl,
                        onClick = { endMsgDraft = tpl },
                        label = { Text(tpl, fontSize = 10.sp) }
                    )
                }
            }
            OutlinedTextField(
                value = endMsgDraft,
                onValueChange = { endMsgDraft = it },
                label = { Text("Süre bitiminde okunacak uyarı mesajı") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(5, 15, 30, 60).forEach { mins ->
                    Button(
                        onClick = { repo.startRemoteCountdown(mins, device.deviceId, endMsgDraft) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 2.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TealSecondary)
                    ) { Text("${mins}dk", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                }
            }
            Text("Cihaz Görseli Türü", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { DeviceFormFactor.entries.forEach { f -> FilterChip(selected = device.formFactor == f, onClick = { repo.setDeviceFormFactor(device.deviceId, f, device.childId) }, label = { Text(f.label, fontSize = 10.sp) }) } }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("Kapat") } })
}

/** Madde 2+5: Profil ayarlarında veli rolünü ve avatarını değiştirme. */
@Composable
fun ParentRoleEditor(state: GuardianUiState, repo: GuardianRepository) {
    var expanded by remember { mutableStateOf(false) }
    var showAvatarDialog by remember { mutableStateOf(false) }
    var draftTitle by remember(state.parentTitle) { mutableStateOf(state.parentTitle) }
    var draftContact by remember(state.parentContact) { mutableStateOf(state.parentContact) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileAvatarView(
                    emoji = state.parentAvatarEmoji,
                    imageUri = state.parentAvatarImageUri,
                    size = 34.dp,
                    modifier = Modifier.clickable { showAvatarDialog = true }
                )
                Text("Rolüm: " + state.parentTitle, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
            }
            Row {
                TextButton(onClick = { showAvatarDialog = true }) { Text("Foto/Emoji", fontSize = 11.sp) }
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Kapat" else "Değiştir", fontSize = 11.sp) }
            }
        }
        if (expanded) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Anne", "Baba", "Vasi", "Veli").forEach { t -> FilterChip(selected = draftTitle == t, onClick = { draftTitle = t }, label = { Text(t, fontSize = 11.sp) }) }
            }
            OutlinedTextField(value = draftContact, onValueChange = { draftContact = it }, label = { Text("E-posta / Telefon") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = { repo.updateMyParentTitle(draftTitle); repo.updateMyParentContact(draftContact); expanded = false }, modifier = Modifier.fillMaxWidth()) { Text("Kaydet ve Senkronize Et", fontSize = 12.sp) }
        }
    }
    if (showAvatarDialog) {
        ProfileAvatarPickerDialog(
            title = "Veli Profil Görseli",
            currentEmoji = state.parentAvatarEmoji,
            currentImageUri = state.parentAvatarImageUri,
            onSave = { e, uri -> repo.setParentAvatar(e, uri) },
            onDismiss = { showAvatarDialog = false }
        )
    }
}
