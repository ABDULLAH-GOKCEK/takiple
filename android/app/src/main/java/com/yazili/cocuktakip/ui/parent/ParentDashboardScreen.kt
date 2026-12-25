package com.yazili.cocuktakip.ui.parent

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yazili.cocuktakip.data.EducationalCatalog
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.service.GuardianVoiceService
import com.yazili.cocuktakip.ui.components.ProfileAvatarPickerDialog
import com.yazili.cocuktakip.ui.components.ProfileAvatarView
import com.yazili.cocuktakip.ui.components.SectionHeader
import com.yazili.cocuktakip.ui.components.StatusPill
import com.yazili.cocuktakip.ui.components.UsageStatisticsCard
import com.yazili.cocuktakip.ui.components.formatTime
import com.yazili.cocuktakip.ui.license.LicenseStatusBanner
import com.yazili.cocuktakip.ui.theme.*
import com.yazili.cocuktakip.util.OtaUpdateManager
import com.yazili.cocuktakip.util.QrHelper
import androidx.core.content.FileProvider
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentDashboardScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenPortalPreview: (EduPortalSite) -> Unit
) {
    var activePage by remember { mutableIntStateOf(0) }
    var detailChildId by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val latestSosAlert = remember(state.riskAlerts) {
        state.riskAlerts
            .filter { it.category == "Acil Durum / SOS" }
            .maxByOrNull { it.timestamp }
    }
    LaunchedEffect(latestSosAlert?.id) {
        latestSosAlert?.let { alert ->
            GuardianVoiceService.speakAnnouncement(
                context,
                "${alert.title}. Çocuğunuz acil durumda; konum bilgisini uygulamadan kontrol edin."
            )
        }
    }
    LaunchedEffect(state.children, detailChildId) {
        if (detailChildId != null && state.children.none { it.childId == detailChildId }) {
            detailChildId = null
        }
    }
    var showQrDialogRole by remember { mutableStateOf<String?>(null) } // "CHILD" veya "PARENT"
    var showChildPicker by remember { mutableStateOf(state.children.isNotEmpty() && state.selectedChildId.isBlank()) }
    var showCreateChildDialog by remember { mutableStateOf(false) }
    var showParentAvatarPicker by remember { mutableStateOf(false) }
    var childForAvatarEdit by remember { mutableStateOf<ChildProfile?>(null) }
    var showUpdateCenterDialog by remember { mutableStateOf(false) }

    val pendingUrgentAlert = remember(state.riskAlerts) {
        state.riskAlerts.firstOrNull {
            !it.isAcknowledged && (it.severity == AlertSeverity.CRITICAL || it.severity == AlertSeverity.HIGH)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.clickable { showParentAvatarPicker = true }
                    ) {
                        ProfileAvatarView(
                            emoji = state.parentAvatarEmoji,
                            imageUri = state.parentAvatarImageUri,
                            size = 36.dp,
                            borderColor = Color.White
                        )
                        Column {
                            val installedVer = remember(context) { OtaUpdateManager.currentVersionName(context).ifBlank { "1.2.7" } }
                            Text("EvlatGüvende • ${state.parentTitle}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                            val connDot = if (state.peerOnline) "🟢 Çocuk Çevrimiçi" else if (state.serverConnected) "🟡 Hazır" else "⚪ Bağlanıyor"
                            val pCount = state.connectedParents.size.coerceAtLeast(1)
                            Text("$connDot • ${state.familyCode} • $pCount Veli • v$installedVer", fontSize = 10.sp, color = Color(0xFFCBD5E1))
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        showUpdateCenterDialog = true
                        repo.checkForAppUpdate(notifyIfAvailable = false, forceManual = true)
                    }) {
                        BadgedBox(
                            badge = {
                                if (state.availableUpdate != null) {
                                    Badge(containerColor = AmberGold)
                                }
                            }
                        ) {
                            Icon(
                                Icons.Default.SystemUpdate,
                                contentDescription = "Güncelleme Kontrol",
                                tint = if (state.availableUpdate != null) AmberGold else Color.White
                            )
                        }
                    }
                    IconButton(onClick = { showQrDialogRole = "PARENT" }) {
                        Icon(Icons.Default.GroupAdd, contentDescription = "2. Veli Ekle", tint = Color.White)
                    }
                    IconButton(onClick = { showQrDialogRole = "CHILD" }) {
                        Icon(Icons.Default.QrCode2, contentDescription = "Çocuk Ekle", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NavyPrimary,
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                val navItems = listOf(
                    Triple(0, Icons.Default.Home, "Ana Sayfa"),
                    Triple(1, Icons.Default.BarChart, "Gelişim"),
                    Triple(2, Icons.Default.Apps, "Uygulama"),
                    Triple(3, Icons.Default.Language, "Web"),
                    Triple(4, Icons.Default.NotificationsActive, "Bildirim")
                )
                navItems.forEach { (idx, icon, label) ->
                    NavigationBarItem(
                        selected = activePage == idx,
                        onClick = {
                            if (idx == 0) {
                                activePage = 0
                                detailChildId = null
                            } else {
                                activePage = idx
                            }
                        },
                        icon = {
                            if (idx == 4 && state.unreadAlertCount > 0) {
                                BadgedBox(badge = { Badge { Text("${state.unreadAlertCount}") } }) {
                                    Icon(icon, contentDescription = null)
                                }
                            } else {
                                Icon(icon, contentDescription = null)
                            }
                        },
                        label = {
                            Text(
                                label,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LicenseRenewalWarningCard(state = state, repo = repo)
            if (state.children.isNotEmpty() && activePage != 0) {
                LiveChildSelectorBar(
                    state = state,
                    onSelectChild = {
                        repo.selectChildProfile(it)
                        if (detailChildId != null) detailChildId = it
                    },
                    onEditChildAvatar = { childForAvatarEdit = it },
                    onAddChild = { showCreateChildDialog = true }
                )
                if (activePage != 0) {
                    StickyParentControlBar(state = state, repo = repo)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (activePage) {
                    0 -> ParentHomePage(
                        state = state,
                        repo = repo,
                        detailChildId = detailChildId,
                        onOpenChildDetail = { child ->
                            repo.selectChildProfile(child.childId)
                            detailChildId = child.childId
                        },
                        onCloseChildDetail = { detailChildId = null },
                        onAddChild = { showCreateChildDialog = true },
                        onOpenAppsTab = { activePage = 2 },
                        onOpenPlanTab = { activePage = 1 },
                        onShowChildQr = { showQrDialogRole = "CHILD" },
                        onShowParentQr = { showQrDialogRole = "PARENT" },
                        onEditChildAvatar = { childForAvatarEdit = it }
                    )
                    1 -> ParentStatsAndSchedulePage(state = state, repo = repo)
                    2 -> ParentAppsTab(state = state, repo = repo)
                    3 -> ParentWebAndEduTab(state = state, repo = repo, onOpenPortalPreview = onOpenPortalPreview)
                    else -> ParentAlertsAndSettingsPage(
                        state = state,
                        repo = repo,
                        onShowParentQr = { showQrDialogRole = "PARENT" },
                        onOpenUpdateCenter = {
                            showUpdateCenterDialog = true
                            repo.checkForAppUpdate(notifyIfAvailable = false, forceManual = true)
                        }
                    )
                }
            }
        }
    }

    if (showUpdateCenterDialog) {
        OtaUpdateCenterDialog(
            state = state,
            repo = repo,
            onDismiss = { showUpdateCenterDialog = false }
        )
    }

    showQrDialogRole?.let { qrRole ->
        val totalPairedCount = remember(state.children) {
            state.children.size + state.children.sumOf { it.devices.size }
        }
        val initialPairedCount = remember(qrRole) { totalPairedCount }
        LaunchedEffect(totalPairedCount, qrRole) {
            if (qrRole == "CHILD" && totalPairedCount > initialPairedCount) {
                showQrDialogRole = null
            }
        }
        AddDeviceOrParentQrDialog(
            state = state,
            targetRole = qrRole,
            onDismiss = { showQrDialogRole = null }
        )
    }

    // Madde 8+9: Çocuk profil seçim ekranı ve profil oluşturma + cihaza özel panel
    if (showChildPicker && state.children.isNotEmpty()) {
        ChildProfilePickerOverlay(
            state = state,
            repo = repo,
            onSelect = { childId ->
                repo.confirmChildSelection(childId)
                showChildPicker = false
            },
            onCreateNew = {
                showChildPicker = false
                showCreateChildDialog = true
            },
            onDismiss = { showChildPicker = false }
        )
    }
    if (showCreateChildDialog) {
        CreateChildProfileDialog(
            repo = repo,
            onDismiss = { showCreateChildDialog = false },
            onCreated = { showCreateChildDialog = false }
        )
    }
    if (state.selectedDevicePanelId.isNotBlank()) {
        DeviceDetailPanel(
            state = state,
            repo = repo,
            onClose = { repo.closeDevicePanel() }
        )
    }

    if (showParentAvatarPicker) {
        ProfileAvatarPickerDialog(
            title = "Veli Profil Görselini Seç",
            currentEmoji = state.parentAvatarEmoji,
            currentImageUri = state.parentAvatarImageUri,
            onSave = { emoji, uri -> repo.setParentAvatar(emoji, uri) },
            onDismiss = { showParentAvatarPicker = false }
        )
    }

    childForAvatarEdit?.let { targetChild ->
        ProfileAvatarPickerDialog(
            title = "${targetChild.name} Profil Görseli",
            currentEmoji = targetChild.avatarEmoji,
            currentImageUri = targetChild.avatarImageUri,
            onSave = { emoji, uri ->
                if (uri.isNotBlank()) repo.setChildAvatarImageUri(targetChild.childId, uri)
                else repo.setChildAvatarEmoji(targetChild.childId, emoji)
            },
            onDismiss = { childForAvatarEdit = null }
        )
    }

    pendingUrgentAlert?.let { urgentAlert ->
        UrgentRiskAlertFullScreenDialog(
            alert = urgentAlert,
            sosAudioActive = state.sosAudioActive,
            onStopSosAudio = { repo.stopSosAudio() },
            onAcknowledge = { repo.acknowledgeAlert(urgentAlert.id) }
        )
    }
}

@Composable
private fun LiveChildSelectorBar(
    state: GuardianUiState,
    onSelectChild: (String) -> Unit,
    onEditChildAvatar: (ChildProfile) -> Unit,
    onAddChild: () -> Unit
) {
    Surface(
        color = NavyPrimary.copy(alpha = 0.96f),
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(state.children, key = { it.childId }) { child ->
                val isSelected = child.childId == state.childId
                val anyOnline = child.devices.any { it.online }
                Surface(
                    color = if (isSelected) TealSecondary else Color(0xFF1E3A5F),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) AmberGold else Color.White.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.clickable { onSelectChild(child.childId) }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 6.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ProfileAvatarView(
                            emoji = child.avatarEmoji,
                            imageUri = child.avatarImageUri,
                            size = 34.dp,
                            borderColor = if (isSelected) AmberGold else Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.clickable { onEditChildAvatar(child) }
                        )
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    child.name,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    color = Color.White,
                                    maxLines = 1
                                )
                                Text(if (anyOnline) "🟢" else "⚪", fontSize = 9.sp)
                            }
                            Text(
                                "${child.gradeLevel}. Sınıf • ${child.devices.size} cihaz",
                                fontSize = 10.sp,
                                color = Color(0xFFE2E8F0),
                                maxLines = 1
                            )
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Profil Görseli",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp).clickable { onEditChildAvatar(child) }
                            )
                        }
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = onAddChild,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text("+ Çocuk", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun UrgentRiskAlertFullScreenDialog(
    alert: RiskAlert,
    sosAudioActive: Boolean,
    onStopSosAudio: () -> Unit,
    onAcknowledge: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = { /* Zorunlu veli onayı verilene kadar kapanmaz */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF7F1D1D)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                ) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("🚨", fontSize = 56.sp)
                    StatusPill(alert.severity.label.uppercase(), AlertRed)
                    Text(
                        text = alert.title,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "${alert.category} • ${alert.sourceApp} • ${formatTime(alert.timestamp)}",
                        fontSize = 13.sp,
                        color = Color(0xFFFECACA),
                        textAlign = TextAlign.Center
                    )
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.12f)),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = alert.detail,
                                fontSize = 15.sp,
                                color = Color.White,
                                lineHeight = 22.sp
                            )
                            if (alert.matchedKeywords.isNotEmpty()) {
                                Text(
                                    text = "Tespit: ${alert.matchedKeywords.joinToString(", ")}",
                                    fontSize = 12.sp,
                                    color = AmberGold,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    if (sosAudioActive) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A).copy(alpha = 0.72f)),
                            border = BorderStroke(1.dp, AmberGold),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "🔊 Çevre Sesi Dinleniyor",
                                    color = AmberGold,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                                TextButton(onClick = onStopSosAudio) {
                                    Text("Sesi Durdur", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    if (alert.latitude != null && alert.longitude != null) {
                        OutlinedButton(
                            onClick = {
                                val uri = Uri.parse("geo:${alert.latitude},${alert.longitude}?q=${alert.latitude},${alert.longitude}(${Uri.encode(alert.title)})")
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            },
                            border = BorderStroke(1.dp, Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text("Konumu Haritada Göster", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Button(
                    onClick = onAcknowledge,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Okudum / Durumdan Haberdarım",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
private fun ParentGridChoiceTile(
    title: String,
    subtitle: String = "",
    selected: Boolean = false,
    accentColor: Color = NavyPrimary,
    showBadge: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) accentColor else Color.White,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) accentColor else BorderSubtle
        ),
        shadowElevation = if (selected) 3.dp else 1.dp,
        modifier = modifier.height(if (subtitle.isNotBlank()) 64.dp else 50.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Column(
                modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (selected) Color.White else NavyPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 10.5.sp,
                        color = if (selected) Color.White.copy(alpha = 0.85f) else MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (showBadge) {
                Badge(
                    containerColor = AmberGold,
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
        }
    }
}

@Composable
private fun StickyParentControlBar(state: GuardianUiState, repo: GuardianRepository) {
    var showCountdownPicker by remember { mutableStateOf(false) }
    var showAdvancedControls by remember { mutableStateOf(false) }
    Surface(
        color = Color(0xFFF8FAFC),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Satır 1: Kilitle / Aç + Serbest / Korumalı (2 geniş buton, kesilme yok)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        repo.toggleDeviceLock(
                            lock = !state.isDeviceLocked,
                            reason = if (!state.isDeviceLocked) "Veli tarafından kilitlendi" else "Veli kilidi açtı",
                            turnOffScreen = false
                        )
                    },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isDeviceLocked) SafeGreen else AlertRed
                    )
                ) {
                    Icon(
                        if (state.isDeviceLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isDeviceLocked) "Kilidi Aç" else "Ekranı Kilitle", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }

                Button(
                    onClick = { repo.setManualUnlock(!state.isManualUnlocked) },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isManualUnlocked) SafeGreen else TealSecondary
                    )
                ) {
                    Text(
                        if (state.isManualUnlocked) "🔓 Serbest Açık" else "🛡️ Korumalı Mod",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            // Satır 2: Sayaç + Seslen + Süre/Puan açıcı (kesilme yok)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showCountdownPicker = true },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    border = BorderStroke(1.dp, TealSecondary)
                ) {
                    val activeSec = if (state.countdownEndMs > 0L) {
                        ((state.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                    } else {
                        state.countdownRemainingSeconds
                    }
                    Text(
                        if (activeSec > 0) "⏳ %02d:%02d".format(activeSec / 60, activeSec % 60) else "⏳ Sayaç Kur",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = NavyPrimary,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = {
                        if (state.voiceState.active) repo.stopVoiceCall() else repo.startParentVoiceCall()
                    },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.voiceState.active) AlertRed else NavyPrimary
                    )
                ) {
                    Icon(
                        if (state.voiceState.active) Icons.Default.CallEnd else Icons.Default.RecordVoiceOver,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.voiceState.active) "Seslemeyi Bitir" else "Canlı Seslen", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }

                FilledTonalIconButton(
                    onClick = { showAdvancedControls = !showAdvancedControls },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        if (showAdvancedControls) Icons.Default.ExpandLess else Icons.Default.Tune,
                        contentDescription = "Süre ve Puan",
                        modifier = Modifier.size(18.dp),
                        tint = NavyPrimary
                    )
                }
            }

            if (showAdvancedControls) {
            // Satır 2: Ortak Çocuk Süresi (-15 / +15) & Sayaç
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.weight(1.4f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { repo.adjustChildScreenMinutes(-15) },
                            modifier = Modifier.size(26.dp)
                        ) { Text("-", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp) }
                        val totalAllowedMin = (state.dailyLimitMinutes + state.bonusMinutesToday).coerceAtLeast(0)
                        val baseLiveSec = if (state.countdownEndMs > 0L) {
                            ((state.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                        } else {
                            state.liveRemainingSeconds
                        }
                        var displayedSec by remember(baseLiveSec, state.countdownEndMs, state.isDeviceLocked, state.isManualUnlocked, state.childId, state.selectedDeviceId) {
                            mutableIntStateOf(baseLiveSec)
                        }
                        val hasOnlineDevice = state.isLiveOnline || state.childDevices.any { it.childId == state.childId && it.online }
                        LaunchedEffect(baseLiveSec, state.isDeviceLocked, state.isManualUnlocked, state.isProtectionActive, state.countdownEndMs, hasOnlineDevice) {
                            displayedSec = baseLiveSec
                            val shouldTick = (state.countdownEndMs > 0L || (state.isProtectionActive && !state.isManualUnlocked && !state.isDeviceLocked)) && hasOnlineDevice
                            while (shouldTick && displayedSec > 0) {
                                kotlinx.coroutines.delay(1000L)
                                displayedSec = if (state.countdownEndMs > 0L) {
                                    ((state.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                                } else {
                                    (displayedSec - 1).coerceAtLeast(0)
                                }
                            }
                        }
                        val liveText = if (displayedSec >= 3600) {
                            "%d:%02d:%02d".format(displayedSec / 3600, (displayedSec % 3600) / 60, displayedSec % 60)
                        } else {
                            "%02d:%02d".format(displayedSec / 60, displayedSec % 60)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("⏱️ $liveText", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
                            Text("Ortak $totalAllowedMin dk", fontSize = 9.sp, color = MutedText)
                        }
                        FilledTonalIconButton(
                            onClick = { repo.adjustChildScreenMinutes(15) },
                            modifier = Modifier.size(26.dp)
                        ) { Text("+", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp) }
                    }
                }
            }

            // Gelişmiş Kontroller Alt Menüsü (Hızlı Sayaçlar, Ekranı Kapat, Puan)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sayaç:", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MutedText)
                    listOf(5, 15, 30, 60).forEach { mins ->
                        FilledTonalButton(
                            onClick = { repo.startRemoteCountdown(mins) },
                            modifier = Modifier.weight(1f).height(28.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)
                        ) {
                            Text("${mins}dk", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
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
                        modifier = Modifier.weight(1f).height(30.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        border = BorderStroke(1.dp, AlertRed)
                    ) {
                        Text("⏻ Ekranı Kapat", fontSize = 10.sp, color = AlertRed, fontWeight = FontWeight.Bold)
                    }
                    Surface(
                        color = Color.White,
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
                                modifier = Modifier.size(24.dp)
                            ) { Text("-", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }
                            Text("⭐ ${state.totalStars}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                            FilledTonalIconButton(
                                onClick = { repo.adjustChildStars(5, "Veli Puan Ödülü") },
                                modifier = Modifier.size(24.dp)
                            ) { Text("+", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }

    if (showCountdownPicker) {
        var selectedEndMsg by remember(state.countdownEndMessage) {
            mutableStateOf(state.countdownEndMessage.ifBlank { "Ekran molası zamanı" })
        }
        AlertDialog(
            onDismissRequest = { showCountdownPicker = false },
            title = { Text("Geri Sayım & Süre Sonu Uyarısı", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Serbest modda bile sayaç geriye akar; 00:00 olduğunda ekran kilitlenir ve seçilen mesaj büyük puntolarla gösterilip sesli okunur.",
                        fontSize = 12.sp,
                        color = MutedText
                    )
                    Text("Hazır Uyarı Şablonu Seç:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = NavyPrimary)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                onClick = {
                                    repo.startRemoteCountdown(mins, endMessage = selectedEndMsg)
                                    showCountdownPicker = false
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) { Text("${mins}dk", fontSize = 11.sp) }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    repo.setCountdownEndMessage(selectedEndMsg)
                    showCountdownPicker = false
                }) { Text("Mesajı Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { showCountdownPicker = false }) { Text("Kapat") }
            }
        )
    }
}

@Composable
private fun ChildDevicesControlCard(
    state: GuardianUiState,
    repo: GuardianRepository,
    onDeleteDevice: (ChildDeviceInfo) -> Unit
) {
    val devices = state.childDevices.filter { it.childId == state.childId }
    var focusedDeviceId by remember(state.childId, devices.size) {
        mutableStateOf(
            devices.firstOrNull { it.deviceId == state.selectedDeviceId }?.deviceId
                ?: devices.firstOrNull()?.deviceId
        )
    }
    LaunchedEffect(devices, state.selectedDeviceId) {
        if (devices.none { it.deviceId == focusedDeviceId }) {
            focusedDeviceId = devices.firstOrNull { it.deviceId == state.selectedDeviceId }?.deviceId
                ?: devices.firstOrNull()?.deviceId
        }
    }
    var customDeviceId by remember(state.childId) { mutableStateOf<String?>(null) }
    var customMinutes by remember(state.childId) { mutableStateOf("") }
    var customMinutesError by remember(state.childId) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "📱 Bağlı Cihazlar (${devices.size})",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                color = NavyPrimary
            )
            if (devices.isEmpty()) {
                Text("Bu çocuk için bağlı cihaz bulunamadı.", fontSize = 12.sp, color = MutedText)
            } else {
                // Horizontal compact device cards/chips at the top of Child Detail
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(devices, key = { it.deviceId }) { device ->
                        val isFocused = device.deviceId == focusedDeviceId
                        val chipRemainMin = (device.liveRemainingSeconds / 60).coerceAtLeast(0)
                        Surface(
                            color = if (isFocused) NavyPrimary else Color(0xFFF8FAFC),
                            contentColor = if (isFocused) Color.White else NavyPrimary,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (isFocused) TealSecondary else BorderSubtle),
                            onClick = {
                                focusedDeviceId = device.deviceId
                                repo.openDevicePanel(device.deviceId)
                            }
                        ) {
                            Column(
                                modifier = Modifier.widthIn(min = 132.dp, max = 180.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    "${if (device.online) "🟢" else "⚪"} ${device.deviceName}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "🔋 %${device.batteryPercent} • ⏱ $chipRemainMin dk",
                                    fontSize = 10.sp,
                                    color = if (isFocused) Color(0xFFBAE6FD) else MutedText,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                val focusedDevice = devices.firstOrNull { it.deviceId == focusedDeviceId } ?: devices.first()
                val baseRemainingSeconds = if (focusedDevice.countdownEndMs > 0L) {
                    ((focusedDevice.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                } else {
                    focusedDevice.liveRemainingSeconds
                }
                var displayedRemainingSeconds by remember(
                    focusedDevice.deviceId,
                    baseRemainingSeconds,
                    focusedDevice.countdownEndMs,
                    focusedDevice.isLocked
                ) { mutableIntStateOf(baseRemainingSeconds) }
                LaunchedEffect(
                    focusedDevice.deviceId,
                    baseRemainingSeconds,
                    focusedDevice.countdownEndMs,
                    focusedDevice.isLocked,
                    focusedDevice.online
                ) {
                    displayedRemainingSeconds = baseRemainingSeconds
                    val shouldTick = focusedDevice.online &&
                        (focusedDevice.countdownEndMs > 0L || (focusedDevice.isProtectionActive && !focusedDevice.isManualUnlocked && !focusedDevice.isLocked))
                    while (shouldTick && displayedRemainingSeconds > 0) {
                        kotlinx.coroutines.delay(1000L)
                        displayedRemainingSeconds = if (focusedDevice.countdownEndMs > 0L) {
                            ((focusedDevice.countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                        } else {
                            (displayedRemainingSeconds - 1).coerceAtLeast(0)
                        }
                    }
                }

                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${if (focusedDevice.online) "🟢 Çevrimiçi" else "⚪ Çevrimdışı"} • ${focusedDevice.deviceName}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = NavyPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "🔋 %${focusedDevice.batteryPercent} • ${focusedDevice.usedMinutesToday} dk kullanıldı • Kalan ${displayedRemainingSeconds / 60}:${(displayedRemainingSeconds % 60).toString().padStart(2, '0')}",
                                    fontSize = 11.sp,
                                    color = MutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onDeleteDevice(focusedDevice) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Cihazı Kaldır", tint = AlertRed)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = { repo.toggleDeviceLockForDevice(focusedDevice.deviceId, true) },
                                modifier = Modifier.weight(1f).height(36.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AlertRed)
                            ) { Text("Kilitle", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                            Button(
                                onClick = { repo.setManualUnlock(true, focusedDevice.deviceId) },
                                modifier = Modifier.weight(1f).height(36.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)
                            ) { Text("Ekranı Aç", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                            FilledTonalButton(
                                onClick = { repo.adjustChildScreenMinutesForDevice(focusedDevice.deviceId, 15) },
                                modifier = Modifier.weight(1f).height(36.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) { Text("+15 dk", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                            FilledTonalButton(
                                onClick = { repo.adjustChildScreenMinutesForDevice(focusedDevice.deviceId, -15) },
                                modifier = Modifier.weight(1f).height(36.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) { Text("-15 dk", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(5, 15, 30, 60).forEach { minutes ->
                                FilledTonalButton(
                                    onClick = {
                                        repo.startRemoteCountdown(minutes, focusedDevice.deviceId)
                                    },
                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp)
                                ) { Text("${minutes} dk", fontSize = 11.sp, maxLines = 1, softWrap = false) }
                            }
                            OutlinedButton(
                                onClick = {
                                    customDeviceId = focusedDevice.deviceId
                                    customMinutes = ""
                                    customMinutesError = false
                                },
                                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp)
                            ) { Text("Özel", fontSize = 11.sp, maxLines = 1, softWrap = false) }
                        }
                    }
                }
            }
        }
    }

    customDeviceId?.let { targetDeviceId ->
        AlertDialog(
            onDismissRequest = { customDeviceId = null },
            title = { Text("Özel geri sayım", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("1-180 dakika arasında süre girin.", fontSize = 12.sp, color = MutedText)
                    OutlinedTextField(
                        value = customMinutes,
                        onValueChange = { customMinutes = it.filter(Char::isDigit).take(3); customMinutesError = false },
                        label = { Text("Dakika") },
                        isError = customMinutesError,
                        singleLine = true
                    )
                    if (customMinutesError) {
                        Text("Süre 1-180 dakika arasında olmalı.", color = AlertRed, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val minutes = customMinutes.toIntOrNull()
                    if (minutes != null && minutes in 1..180) {
                        repo.startRemoteCountdown(minutes, targetDeviceId)
                        customDeviceId = null
                    } else {
                        customMinutesError = true
                    }
                }) { Text("Başlat") }
            },
            dismissButton = { TextButton(onClick = { customDeviceId = null }) { Text("İptal") } }
        )
    }
}

@Composable
private fun DailyRoutineCard(state: GuardianUiState, repo: GuardianRepository) {
    var expanded by remember(state.childId) { mutableStateOf(false) }
    val cfg = state.dailyRoutine
    var bedtimeEnabled by remember(cfg) { mutableStateOf(cfg.bedtimeEnabled) }
    var weekdaySleepStart by remember(cfg) { mutableStateOf("%02d:%02d".format(cfg.weekdayBedStartHour, cfg.weekdayBedStartMinute)) }
    var weekdaySleepEnd by remember(cfg) { mutableStateOf("%02d:%02d".format(cfg.weekdayBedEndHour, cfg.weekdayBedEndMinute)) }
    var weekendSleepStart by remember(cfg) { mutableStateOf("%02d:%02d".format(cfg.weekendBedStartHour, cfg.weekendBedStartMinute)) }
    var weekendSleepEnd by remember(cfg) { mutableStateOf("%02d:%02d".format(cfg.weekendBedEndHour, cfg.weekendBedEndMinute)) }
    var schoolEnabled by remember(cfg) { mutableStateOf(cfg.schoolEnabled) }
    var weekdaySchoolStart by remember(cfg) { mutableStateOf("%02d:%02d".format(cfg.weekdaySchoolStartHour, cfg.weekdaySchoolStartMinute)) }
    var weekdaySchoolEnd by remember(cfg) { mutableStateOf("%02d:%02d".format(cfg.weekdaySchoolEndHour, cfg.weekdaySchoolEndMinute)) }

    fun parseTime(text: String): Pair<Int, Int>? {
        val parts = text.trim().split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull()?.coerceIn(0, 23) ?: return null
        val minute = parts[1].toIntOrNull()?.coerceIn(0, 59) ?: return null
        if (parts[0].length !in 1..2 || parts[1].length != 2) return null
        return hour to minute
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("📅 Otomatik Rutin (Uyku & Okul)", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyPrimary)
                    Text(
                        if (expanded) "Saatleri düzenleyin" else "Uyku ve okul saatlerini tek dokunuşla açın",
                        fontSize = 10.sp,
                        color = MutedText
                    )
                }
                Text(if (expanded) "Kapat ▲" else "Aç ▾", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TealSecondary)
            }

            if (expanded) {
                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("🌙 Uyku Vakti Modu", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
                            Switch(checked = bedtimeEnabled, onCheckedChange = { bedtimeEnabled = it })
                        }
                        Text("Hafta İçi", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MutedText)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = weekdaySleepStart, onValueChange = { weekdaySleepStart = it.take(5) }, label = { Text("Başlangıç") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = weekdaySleepEnd, onValueChange = { weekdaySleepEnd = it.take(5) }, label = { Text("Bitiş") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Text("Hafta Sonu", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MutedText)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = weekendSleepStart, onValueChange = { weekendSleepStart = it.take(5) }, label = { Text("Başlangıç") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = weekendSleepEnd, onValueChange = { weekendSleepEnd = it.take(5) }, label = { Text("Bitiş") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }
                }

                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("🏫 Okul / Ders Vakti Modu", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
                            Switch(checked = schoolEnabled, onCheckedChange = { schoolEnabled = it })
                        }
                        Text("Hafta içi 08:30 - 15:30 • Hafta sonu otomatik pasif", fontSize = 10.sp, color = MutedText)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = weekdaySchoolStart, onValueChange = { weekdaySchoolStart = it.take(5) }, label = { Text("Başlangıç") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = weekdaySchoolEnd, onValueChange = { weekdaySchoolEnd = it.take(5) }, label = { Text("Bitiş") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }
                }

                Button(
                    onClick = {
                        val wdStart = parseTime(weekdaySleepStart)
                        val wdEnd = parseTime(weekdaySleepEnd)
                        val weStart = parseTime(weekendSleepStart)
                        val weEnd = parseTime(weekendSleepEnd)
                        val schoolStart = parseTime(weekdaySchoolStart)
                        val schoolEnd = parseTime(weekdaySchoolEnd)
                        if (wdStart == null || wdEnd == null || weStart == null || weEnd == null || schoolStart == null || schoolEnd == null) return@Button
                        repo.updateDailyRoutineConfig(
                            DailyRoutineConfig(
                                bedtimeEnabled = bedtimeEnabled,
                                weekdayBedStartHour = wdStart.first,
                                weekdayBedStartMinute = wdStart.second,
                                weekdayBedEndHour = wdEnd.first,
                                weekdayBedEndMinute = wdEnd.second,
                                weekendBedStartHour = weStart.first,
                                weekendBedStartMinute = weStart.second,
                                weekendBedEndHour = weEnd.first,
                                weekendBedEndMinute = weEnd.second,
                                schoolEnabled = schoolEnabled,
                                weekdaySchoolStartHour = schoolStart.first,
                                weekdaySchoolStartMinute = schoolStart.second,
                                weekdaySchoolEndHour = schoolEnd.first,
                                weekdaySchoolEndMinute = schoolEnd.second
                            )
                        )
                        expanded = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = TealSecondary)
                ) {
                    Text("Rutini Kaydet", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LicenseRenewalWarningCard(
    state: GuardianUiState,
    repo: GuardianRepository
) {
    val context = LocalContext.current
    val licStatus by repo.licenseStatusState.collectAsState()
    val warning = remember(licStatus, state.familyCode) { repo.getLicenseRenewalWarning() } ?: return

    val urgent = warning.isUrgent24h
    val bgColor = if (urgent) Color(0xFFFEF2F2) else Color(0xFFFFF7ED)
    val borderColor = if (urgent) AlertRed else AmberGold
    val accentColor = if (urgent) AlertRed else Color(0xFFD97706)
    val msgText = if (urgent) {
        "Paketiniz bugün sona eriyor! Kesintisiz koruma için şimdi uzatın."
    } else {
        "Paketinizin bitmesine ${warning.remainingDays} gün kaldı. Kalan günleriniz yanmadan şimdi yenileyin."
    }

    val checkoutBase = OtaUpdateManager.wsToHttpBase(
        state.serverUrl.ifBlank { "https://gokcekag-evlatguvende.hf.space" }
    )
    val checkoutUrl = "$checkoutBase/checkout?familyCode=${Uri.encode(state.familyCode)}"

    Surface(
        color = bgColor,
        border = BorderStroke(1.5.dp, borderColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (urgent) Icons.Default.Warning else Icons.Default.Schedule,
                contentDescription = "Lisans Yenileme",
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (urgent) "Son 24 Saat • Acil Yenileme" else "Yenileme Hatırlatıcısı",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = accentColor
                )
                Text(
                    text = msgText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NavyPrimary,
                    lineHeight = 15.sp
                )
            }
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(checkoutUrl))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Şimdi Yenile", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ParentHomePage(
    state: GuardianUiState,
    repo: GuardianRepository,
    detailChildId: String?,
    onOpenChildDetail: (ChildProfile) -> Unit,
    onCloseChildDetail: () -> Unit,
    onAddChild: () -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenPlanTab: () -> Unit,
    onShowChildQr: () -> Unit,
    onShowParentQr: () -> Unit,
    onEditChildAvatar: (ChildProfile) -> Unit
) {
    val context = LocalContext.current
    val detailScrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var voiceAnnouncementText by remember { mutableStateOf("") }
    var childPendingDelete by remember { mutableStateOf<ChildProfile?>(null) }
    var devicePendingDelete by remember { mutableStateOf<ChildDeviceInfo?>(null) }
    var showGradePickerDialog by remember { mutableStateOf(false) }
    var showQuickChildSettings by remember { mutableStateOf(false) }

    // İlk Açılış (Ana Ekran): Çocuk varsa doğrudan tek ekrandan yönetim + planlar gösterilir (ayrı Detaylar sayfası yok)
    if (state.children.isNotEmpty()) {
        Kids360ParentHomeOverview(
            state = state,
            repo = repo,
            onOpenChildDetail = onOpenChildDetail,
            onEditChildAvatar = onEditChildAvatar,
            onAddChild = onAddChild,
            onShowChildQr = onShowChildQr,
            onOpenPlanTab = onOpenPlanTab,
            onOpenAppsTab = onOpenAppsTab
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(detailScrollState)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.children.isNotEmpty()) {
            // Çocuk Detay Sayfası Geri Dönüş Başlığı
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onCloseChildDetail,
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tüm Çocuklar", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                StatusPill("${state.childName} Yönetimi", NavyPrimary)
            }

            ChildDevicesControlCard(
                state = state,
                repo = repo,
                onDeleteDevice = { devicePendingDelete = it }
            )

            DailyRoutineCard(state = state, repo = repo)

            // Findmykids standartlarında "Aile Çevresi" Üst Durum & Süper Sinyal Kartı (tıklanabilir canlı konum)
            FamilyCircleHeroCard(
                state = state,
                repo = repo,
                onEditChildAvatar = onEditChildAvatar,
                onDeleteChild = { childPendingDelete = it },
                onOpenInAppMap = { scope.launch { detailScrollState.animateScrollTo(700) } }
            )

            // Akıllı Eğitim Yönlendirmesi & 30 Dk / Fiziksel Görev Atama Kartı
            EducationTaskConfigCard(state = state, repo = repo)

            // Uygulama Kullanım Çubukları (Kids360 önizleme)
            Kids360AppUsagePreviewCard(
                appRules = state.appRules,
                onToggleBlocked = { repo.toggleAppBlocked(it) },
                onOpenAllApps = onOpenAppsTab
            )

            // Canlı Harita + Güvenli Alan (Geofence) + Kronolojik Rota / Zaman Çizelgesi
            ParentSafeZoneAndMapCard(state = state, repo = repo)
        }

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
                    fontSize = 12.sp,
                    maxLines = 2
                )
            }
        }

        if (state.children.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.ChildCare, contentDescription = null, tint = TealSecondary, modifier = Modifier.size(44.dp))
                        Text("Henüz Bağlı Çocuk Yok", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = NavyPrimary)
                        Text(
                            "Çocuğun telefon/tabletinde uygulamayı açıp 'Çocuk Cihazı'nı seçin. Karekodu okutup çocuğun adı, yaşı ve güvenlik düzeyini girdiğinizde panel otomatik dolacaktır.",
                            fontSize = 12.sp,
                            color = MutedText
                        )
                    }

                    Surface(
                        color = Color(0xFFECFEFF),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("AİLE KODU", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealSecondary)
                            Text(state.familyCode, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = NavyPrimary)
                        }
                    }

                    if (state.connectedParents.isNotEmpty()) {
                        Surface(
                            color = Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Bağlı Aile Velileri (${state.connectedParents.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NavyPrimary)
                                state.connectedParents.forEach { p ->
                                    Text("${if (p.online) "🟢" else "⚪"} ${p.parentTitle} • ${p.deviceName}", fontSize = 11.sp, color = MutedText)
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { repo.requestServerSync() },
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) {
                        Text("🔄 Sunucudan Senkronize Et", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onShowChildQr,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary)
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Çocuk Cihazı İçin Karekod Göster", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onShowParentQr,
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Default.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("2. Veli (Anne/Baba) Ekle", fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            // Çocuk ve Doğrudan Görünür Cihaz Kartları + Tek Dokunuş Sınıf & Koruma Kontrolü
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Sadeleştirilmiş Profil & Hızlı Gelişmiş Ayarlar Başlığı (Çocuk seçimi üst canlı barda!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${state.childName} • ${state.gradeLevel}. Sınıf • ${state.securityLevel.label}",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            color = NavyPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showQuickChildSettings = !showQuickChildSettings },
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text(if (showQuickChildSettings) "Ayarları Gizle ▲" else "⚙️ Sınıf & Güvenlik ▼", fontSize = 11.sp)
                        }
                        val activeChild = state.children.find { it.childId == state.childId }
                        if (activeChild != null) {
                            IconButton(onClick = { childPendingDelete = activeChild }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Çocuğu Sil", tint = AlertRed, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    if (showQuickChildSettings) {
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
                                Text("🎓 Sınıf: ${state.gradeLevel}. Sınıf", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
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
                                        modifier = Modifier.height(32.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary)
                                    ) { Text("Seç", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SecurityLevel.entries.forEach { lvl ->
                                FilterChip(
                                    selected = state.securityLevel == lvl,
                                    onClick = { repo.setChildSecurityLevel(lvl) },
                                    label = { Text(lvl.label, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    val total = (state.dailyLimitMinutes + state.bonusMinutesToday).coerceAtLeast(1)
                    LinearProgressIndicator(
                        progress = { (state.usedMinutesToday.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = if (state.remainingMinutes < 15) AlertRed else TealSecondary
                    )
                    // Madde 1+15: Canlı sayaç ve çevrimiçi durumu (snapshot damgasıyla)
                    val liveSec2 = state.liveRemainingSeconds
                    val liveLabel2 = if (liveSec2 >= 3600) "${liveSec2 / 3600}sa ${(liveSec2 % 3600) / 60}dk ${liveSec2 % 60}sn" else if (liveSec2 >= 60) "${liveSec2 / 60}dk ${liveSec2 % 60}sn" else "${liveSec2}sn"
                    Text(
                        "Canlı kalan süre: $liveLabel2 • ${if (state.isLiveOnline) "🟢 Çevrimiçi" else "⚪ Çevrimdışı"}",
                        fontSize = 11.sp,
                        color = if (state.isLiveOnline) SafeGreen else MutedText,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Ders / Odaklanma Modu", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Switch(checked = state.studyModeActive, onCheckedChange = { repo.setStudyMode(it) })
                    }
                }
            }

            // Hızlı Sesli Mesaj & Canlı Konum Kartı (Sabit alta oturur)
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = voiceAnnouncementText,
                            onValueChange = { voiceAnnouncementText = it },
                            label = { Text("Cihazdan sesli okut (TTS)", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledIconButton(
                            onClick = {
                                if (voiceAnnouncementText.isNotBlank()) {
                                    repo.sendVoiceAnnouncement(voiceAnnouncementText)
                                    voiceAnnouncementText = ""
                                }
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TealSecondary)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Sesli Gönder")
                        }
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
                    Text("Seçtiğiniz sınıf çocuğun Maarif soruları ve okuduğunu anlama seviyesini anında günceller:", fontSize = 12.sp, color = MutedText)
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
            confirmButton = {
                TextButton(onClick = { showGradePickerDialog = false }) { Text("Kapat") }
            }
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
private fun ParentStatsAndSchedulePage(state: GuardianUiState, repo: GuardianRepository) {
    var subTab by remember { mutableIntStateOf(0) } // 0: İstatistik, 1: Plan & Alanlar, 2: Sınıf & Davranış, 3: Rutin Özeti
    var selectedClassDay by remember { mutableIntStateOf(1) }
    var classTimeText by remember { mutableStateOf("09:00 - 09:40") }
    var classSubjectText by remember { mutableStateOf("") }
    var customBehaviorNote by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 2x2 Büyük, Görünür Gelişim Seçim Kartları
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParentGridChoiceTile(
                    title = "📊 Kullanım Grafikleri",
                    subtitle = "Günlük & haftalık denge",
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    modifier = Modifier.weight(1f)
                )
                ParentGridChoiceTile(
                    title = "📅 Plan & Alanlar",
                    subtitle = "${state.schedules.size} plan • ${state.safeZones.size} bölge",
                    selected = subTab == 1,
                    accentColor = TealSecondary,
                    onClick = { subTab = 1 },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParentGridChoiceTile(
                    title = "🎓 Sınıf & Davranış",
                    subtitle = "${state.gradeLevel}. Sınıf • ⭐ ${state.totalStars}",
                    selected = subTab == 2,
                    accentColor = Color(0xFF0F766E),
                    onClick = { subTab = 2 },
                    modifier = Modifier.weight(1f)
                )
                ParentGridChoiceTile(
                    title = "🌙 Uyku & Okul Rutini",
                    subtitle = "Haftalık saat & dersler",
                    selected = subTab == 3,
                    accentColor = Color(0xFF1E3A5F),
                    onClick = { subTab = 3 },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        when (subTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item { UsageStatisticsCard(state) }
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = Color(0xFFF0FDFA),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, TealSecondary.copy(alpha = 0.35f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("📚 Eğitim Süresi", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                                    Text("${state.eduStudySecondsToday / 60} dk", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = TealSecondary)
                                }
                            }
                            Surface(
                                color = Color(0xFFFEF3C7),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.45f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("🎮 Eğlence Süresi", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                                    Text("${state.entertainmentMinutesToday} dk", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFB45309))
                                }
                            }
                        }
                    }
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("⭐ Biriken Yıldız", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                                    Text("${state.totalStars} Yıldız", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
                                }
                            }
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("⏱️ Günlük Limit", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                                    Text("${state.dailyLimitMinutes + state.bonusMinutesToday} dk", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item { Text("Saat Planları & Güvenli Alanlar", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary) }
                        items(state.schedules, key = { it.id }) { rule ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rule.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("%02d:%02d - %02d:%02d".format(rule.startHour, rule.startMinute, rule.endHour, rule.endMinute), fontSize = 11.sp, color = MutedText)
                                }
                                Switch(checked = rule.enabled, onCheckedChange = { repo.toggleSchedule(rule.id) })
                            }
                        }
                        items(state.safeZones, key = { it.id }) { zone ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${if (zone.isRiskyZone) "⚠️ [Riskli]" else "📍 [Güvenli]"} ${zone.name} (${zone.radiusMeters.toInt()}m)",
                                    fontSize = 12.sp,
                                    color = if (zone.isRiskyZone) AlertRed else NavyPrimary
                                )
                                IconButton(onClick = { repo.removeSafeZone(zone.id) }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Sil", tint = AlertRed, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        val pending = state.rewardRequests.filter { it.status == RewardStatus.PENDING }
                        items(pending, key = { "req_${it.id}" }) { req ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("🎁 ${req.rewardTitle} (${req.costStars}⭐)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = { repo.resolveRewardRequest(req.id, true) }) { Text("Onayla", color = SafeGreen, fontSize = 11.sp) }
                                TextButton(onClick = { repo.resolveRewardRequest(req.id, false) }) { Text("Reddet", color = AlertRed, fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
            2 -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        parentGradeAndBehaviorItems(
                            state = state,
                            repo = repo,
                            customBehaviorNote = customBehaviorNote,
                            onCustomBehaviorNoteChange = { customBehaviorNote = it }
                        )
                    }
                }
            }
            else -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            DailyRoutineCard(state = state, repo = repo)
                        }
                        parentSchedulePlanningItems(
                            state = state,
                            repo = repo,
                            selectedClassDay = selectedClassDay,
                            onSelectClassDay = { selectedClassDay = it },
                            classTimeText = classTimeText,
                            onClassTimeChange = { classTimeText = it },
                            classSubjectText = classSubjectText,
                            onClassSubjectChange = { classSubjectText = it }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentAppsTab(state: GuardianUiState, repo: GuardianRepository) {
    var query by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") }
    val filtered = remember(state.appRules, query, filterMode) {
        state.appRules.filter { app ->
            val matchesQuery = query.isBlank() ||
                app.appName.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
            val matchesCategory = when (filterMode) {
                "BLOCKED" -> app.isBlocked
                "EDU" -> app.category == AppCategory.EDUCATION
                "GAME" -> app.category == AppCategory.GAME
                "SOCIAL" -> app.category == AppCategory.SOCIAL
                "VIDEO" -> app.category == AppCategory.VIDEO
                else -> true
            }
            matchesQuery && matchesCategory
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Uygulama Ara") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { repo.scanInstalledApps() },
                colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(52.dp)
            ) { Text("🔄 Tara", fontWeight = FontWeight.Bold) }
        }

        // 2'şerli 3 Satırlı Büyük Kategori Seçim Butonları
        val catTiles = listOf(
            "ALL" to "📱 Tümü (${state.appRules.size})",
            "BLOCKED" to "🚫 Engelli (${state.appRules.count { it.isBlocked }})",
            "EDU" to "🎓 Eğitim (${state.appRules.count { it.category == AppCategory.EDUCATION }})",
            "GAME" to "🎮 Oyun (${state.appRules.count { it.category == AppCategory.GAME }})",
            "SOCIAL" to "💬 Sosyal (${state.appRules.count { it.category == AppCategory.SOCIAL }})",
            "VIDEO" to "🎬 Video (${state.appRules.count { it.category == AppCategory.VIDEO }})"
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            catTiles.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (key, label) ->
                        ParentGridChoiceTile(
                            title = label,
                            selected = filterMode == key,
                            accentColor = if (key == "BLOCKED") AlertRed else TealSecondary,
                            onClick = { filterMode = key },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Apps, contentDescription = null, tint = TealSecondary, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (state.appRules.isEmpty()) "Henüz Uygulama Verisi Gelmedi" else "Seçili Kategoride Uygulama Yok",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = NavyPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (state.appRules.isEmpty()) "Çocuk cihazı çevrimiçi olduğunda yüklü uygulamalar ve günlük kullanım süreleri burada listelenir."
                        else "Diğer kategorileri seçerek veya uygulamaları yeniden tarayarak listeleyebilirsiniz.",
                        fontSize = 12.sp,
                        color = MutedText,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            filterMode = "ALL"
                            repo.scanInstalledApps()
                            repo.requestServerSync()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("🔄 Uygulamaları Şimdi Yenile & Tara", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            VisualAppUsageList(
                appRules = filtered,
                onToggleBlocked = { repo.toggleAppBlocked(it) },
                onSetLimit = { pkg, mins -> repo.setAppDailyLimit(pkg, mins) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ParentWebAndEduTab(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenPortalPreview: (EduPortalSite) -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0: Filtre & Kara Liste, 1: Eğitim Siteleri
    var newDomain by remember { mutableStateOf("") }
    val recommendedSites = remember(state.childAgeGroup) { EducationalCatalog.forAgeGroup(state.childAgeGroup) }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ParentGridChoiceTile(
                title = "🛡️ Web İçerik Filtresi",
                subtitle = if (state.webFilter.vpnFilterEnabled) "VPN Filtre Aktif" else "VPN Filtre Kapalı",
                selected = subTab == 0,
                onClick = { subTab = 0 },
                modifier = Modifier.weight(1f)
            )
            ParentGridChoiceTile(
                title = "🎓 Eğitim & Görev",
                subtitle = "${state.educationTask.requiredEduMinutes} dk eğitim kilidi",
                selected = subTab == 1,
                accentColor = TealSecondary,
                onClick = { subTab = 1 },
                modifier = Modifier.weight(1f)
            )
        }

        if (subTab == 0) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterToggleRow("Yerel VPN DNS Koruması", state.webFilter.vpnFilterEnabled) { repo.updateWebFilter { c -> c.copy(vpnFilterEnabled = it) } } }
                    item { FilterToggleRow("Yetişkin / +18 Engelle", state.webFilter.blockAdult) { repo.updateWebFilter { c -> c.copy(blockAdult = it) } } }
                    item { FilterToggleRow("Bahis & Kumar Engelle", state.webFilter.blockGambling) { repo.updateWebFilter { c -> c.copy(blockGambling = it) } } }
                    item { FilterToggleRow("Şiddet & Korku Engelle", state.webFilter.blockViolence) { repo.updateWebFilter { c -> c.copy(blockViolence = it) } } }
                    item { FilterToggleRow("Sosyal Medya Engelle", state.webFilter.blockSocialDistractions) { repo.updateWebFilter { c -> c.copy(blockSocialDistractions = it) } } }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newDomain,
                                onValueChange = { newDomain = it },
                                label = { Text("Alan adı engelle") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = {
                                repo.addCustomBlockedDomain(newDomain)
                                newDomain = ""
                            }) { Text("Ekle") }
                        }
                    }
                    items(state.webFilter.customBlockedDomains, key = { it }) { d ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("🚫 $d", fontSize = 12.sp)
                            TextButton(onClick = { repo.removeCustomBlockedDomain(d) }) { Text("Kaldır", fontSize = 11.sp) }
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    EducationTaskConfigCard(state = state, repo = repo)
                }
                items(recommendedSites, key = { it.id }) { site ->
                    val isRewarded = repo.isRewardedSite(site.domain)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, BorderSubtle),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(site.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                StatusPill(site.badge, TealSecondary)
                            }
                            Text(site.description, fontSize = 11.sp, color = MutedText)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { onOpenPortalPreview(site) }) { Text("İncele", fontSize = 11.sp) }
                                FilterChip(
                                    selected = isRewarded,
                                    onClick = { repo.toggleRewardedDomain(site.domain) },
                                    label = { Text(if (isRewarded) "🏆 30dk=+10dk" else "Ödül Dışı", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ParentAlertsAndSettingsPage(
    state: GuardianUiState,
    repo: GuardianRepository,
    onShowParentQr: () -> Unit,
    onOpenUpdateCenter: () -> Unit
) {
    val context = LocalContext.current
    var section by remember { mutableIntStateOf(0) } // 0: Risk, 1: Ebeveyn İletişim, 2: Günlük, 3: Ayar & Güncelleme

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 2x2 Büyük, Görünür ve Taşmayan Sekme Kartları (Sağdan taşma ve boş ekran yok)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParentGridChoiceTile(
                    title = "🚨 Risk Uyarıları",
                    subtitle = "${state.riskAlerts.size} kayıt • Anlık takip",
                    selected = section == 0,
                    accentColor = AlertRed,
                    showBadge = state.unreadAlertCount > 0,
                    onClick = { section = 0 },
                    modifier = Modifier.weight(1f)
                )
                ParentGridChoiceTile(
                    title = "💬 Ebeveyn İletişim",
                    subtitle = "${state.connectedParents.size.coerceAtLeast(1)} veli bağlı",
                    selected = section == 1,
                    accentColor = TealSecondary,
                    onClick = { section = 1 },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParentGridChoiceTile(
                    title = "📋 Aktivite Günlüğü",
                    subtitle = "${state.activityLogs.size} işlem kaydı",
                    selected = section == 2,
                    accentColor = Color(0xFF0F766E),
                    onClick = { section = 2 },
                    modifier = Modifier.weight(1f)
                )
                ParentGridChoiceTile(
                    title = "⚙️ Ayarlar & Güncelleme",
                    subtitle = if (state.availableUpdate != null) "Yeni sürüm hazır!" else "Sürüm, Aile Kodu & PIN",
                    selected = section == 3,
                    accentColor = NavyPrimary,
                    showBadge = state.availableUpdate != null,
                    onClick = { section = 3 },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                0 -> {
                    if (state.riskAlerts.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFF0FDF4)),
                                border = BorderStroke(1.dp, SafeGreen.copy(alpha = 0.45f)),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = SafeGreen, modifier = Modifier.size(38.dp))
                                    Text("Her Şey Güvenli Görünüyor", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = NavyPrimary)
                                    Text(
                                        "Riskli web sitesi, VPN müdahalesi, acil durum (SOS) veya düşük pil (%20 altı) uyarısı olduğunda burada görünür.",
                                        fontSize = 12.sp,
                                        color = MutedText,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParentGridChoiceTile(
                                    title = "🔄 Güncelleme Kontrol",
                                    subtitle = "Yeni sürümü denetle",
                                    accentColor = TealSecondary,
                                    showBadge = state.availableUpdate != null,
                                    onClick = onOpenUpdateCenter,
                                    modifier = Modifier.weight(1f)
                                )
                                ParentGridChoiceTile(
                                    title = "⚙️ Aile Ayarları",
                                    subtitle = "PIN, Kod & 2. Veli",
                                    accentColor = NavyPrimary,
                                    onClick = { section = 3 },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParentGridChoiceTile(
                                    title = "💬 Eşime Mesaj",
                                    subtitle = "Veli sohbet & konum",
                                    accentColor = Color(0xFF0F766E),
                                    onClick = { section = 1 },
                                    modifier = Modifier.weight(1f)
                                )
                                ParentGridChoiceTile(
                                    title = "📋 Günlük Kayıtları",
                                    subtitle = "Son hareketleri gör",
                                    accentColor = Color(0xFF1E3A5F),
                                    onClick = { section = 2 },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.riskAlerts, key = { it.id }) { alert ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = if (alert.isAcknowledged) Color.White else Color(0xFFFEF2F2)),
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            StatusPill(alert.severity.label, if (alert.severity == AlertSeverity.CRITICAL) AlertRed else Color(0xFFEA580C))
                                            Text("${formatTime(alert.timestamp)} • ${alert.sourceApp}", fontSize = 11.sp, color = MutedText)
                                        }
                                        Text(alert.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(alert.detail, fontSize = 12.sp)
                                        if (alert.latitude != null && alert.longitude != null) {
                                            Surface(
                                                color = Color(0xFFE0F2FE),
                                                shape = RoundedCornerShape(10.dp),
                                                onClick = {
                                                    val uri = Uri.parse("geo:${alert.latitude},${alert.longitude}?q=${alert.latitude},${alert.longitude}(${Uri.encode(alert.title)})")
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(10.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text("🗺️ Tıklanabilir Harita Önizlemesi", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NavyPrimary)
                                                        Text(
                                                            "Konum: %.5f, %.5f".format(java.util.Locale.US, alert.latitude, alert.longitude),
                                                            fontSize = 11.sp,
                                                            color = MutedText
                                                        )
                                                    }
                                                    Text("Haritada Aç →", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, color = TealSecondary)
                                                }
                                            }
                                        }
                                        if (!alert.isAcknowledged) {
                                            Button(
                                                onClick = { repo.acknowledgeAlert(alert.id) },
                                                colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)
                                            ) { Text("Okudum / Durumdan Haberdarım", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                        } else if (alert.acknowledgedByTitle.isNotBlank()) {
                                            Text(
                                                "✅ ${alert.acknowledgedByTitle} bu uyarıyı onayladı",
                                                fontSize = 11.sp,
                                                color = SafeGreen,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> ParentCoParentPanel(state = state, repo = repo)
                2 -> {
                    if (state.activityLogs.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                border = BorderStroke(1.dp, BorderSubtle),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.History, contentDescription = null, tint = NavyPrimary, modifier = Modifier.size(36.dp))
                                    Text("Henüz Aktivite Kaydı Yok", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = NavyPrimary)
                                    Text("Uygulama kullanımı, kilit işlemleri ve site ziyaretleri burada kronolojik listelenir.", fontSize = 12.sp, color = MutedText, textAlign = TextAlign.Center)
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParentGridChoiceTile(
                                    title = "🔄 Sunucudan Yenile",
                                    subtitle = "Son logları çek",
                                    accentColor = TealSecondary,
                                    onClick = { repo.requestServerSync() },
                                    modifier = Modifier.weight(1f)
                                )
                                ParentGridChoiceTile(
                                    title = "⚙️ Ayarlar",
                                    subtitle = "Güncelleme & Aile PIN",
                                    accentColor = NavyPrimary,
                                    onClick = { section = 3 },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.activityLogs, key = { it.id }) { log ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(10.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${log.type.label}: ${log.title}", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                            Text(log.detail, fontSize = 11.sp, color = MutedText)
                                        }
                                        Text(formatTime(log.timestamp), fontSize = 10.sp, color = MutedText)
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, if (state.availableUpdate != null) AmberGold else BorderSubtle),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("🔄 Uygulama Güncellemesi", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                                    val installedName = remember(context) { OtaUpdateManager.currentVersionName(context).ifBlank { "1.2.4" } }
                                    val installedCode = remember(context) { OtaUpdateManager.currentVersionCode(context) }
                                    StatusPill(
                                        text = if (state.availableUpdate != null) "v${state.availableUpdate.versionName} Hazır" else "v$installedName (#$installedCode)",
                                        bgColor = if (state.availableUpdate != null) AmberGold else SafeGreen,
                                        textColor = if (state.availableUpdate != null) Color.Black else Color.White
                                    )
                                }
                                if (state.otaCheckMessage.isNotBlank()) {
                                    Text(state.otaCheckMessage, fontSize = 11.sp, color = MutedText)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = onOpenUpdateCenter,
                                        colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Güncelleme Kontrol", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = { repo.broadcastUpdateToDevices() },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Cihazlara Bildir", fontSize = 11.5.sp, maxLines = 1)
                                    }
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(14.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Veli & Aile Bilgileri", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = NavyPrimary)
                                Text("Aile Kodu: ${state.familyCode} • Veli PIN: ${state.parentPin}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Çevrimdışı Kurtarma Kodu: ${computeEmergencyRecoveryCode(state.familyCode)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AmberGold)
                                Text("Aktif Veli Cihazları: ${state.connectedParents.size.coerceAtLeast(1)}", fontSize = 12.sp, color = TealSecondary)
                                state.connectedParents.forEach { p ->
                                    Text(
                                        "  ${if (p.online) "🟢" else "⚪"} ${p.parentTitle} • ${p.deviceName}",
                                        fontSize = 11.sp,
                                        color = NavyPrimary
                                    )
                                }
                                Text("Sunucu: ${state.serverUrl}", fontSize = 11.sp, color = MutedText)
                                LicenseStatusBanner(
                                    repo = repo,
                                    onClick = { /* lisans durumu bilgi chipi */ }
                                )
                                ParentRoleEditor(state = state, repo = repo)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onShowParentQr,
                                colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(52.dp)
                            ) {
                                Text("👥 2. Veli Ekle", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { repo.connectRelay() },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(52.dp)
                            ) {
                                Text("🔄 Yeniden Bağlan", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (state.children.isNotEmpty()) repo.grantTemporaryMaintenanceFromParent()
                                },
                                enabled = state.children.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = AmberGold),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(52.dp)
                            ) {
                                Text("🔓 2 Dk Ayar İzni", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { repo.resetSetup() },
                                border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(52.dp)
                            ) {
                                Text("♻️ Kurulumu Sıfırla", color = AlertRed, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddDeviceOrParentQrDialog(
    state: GuardianUiState,
    targetRole: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isSecondParent = targetRole == "PARENT"
    var bindToSelectedChild by remember(targetRole) {
        mutableStateOf(false)
    }
    val qrChildId = if (!isSecondParent && bindToSelectedChild) state.childId else ""
    val qrChildName = if (!isSecondParent && bindToSelectedChild) state.childName else ""
    val installUrl = remember(state.serverUrl, state.familyCode, qrChildId, qrChildName, targetRole, state.thisDeviceId) {
        QrHelper.buildInstallUrl(
            serverWsUrl = state.serverUrl,
            familyCode = state.familyCode,
            childId = qrChildId,
            childName = qrChildName,
            role = targetRole,
            parentId = state.thisDeviceId
        )
    }
    val qrBitmap = remember(installUrl) { QrHelper.generateQrBitmap(installUrl, 440) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (isSecondParent) "2. Veli Cihazı Ekle" else "Çocuk / Cihaz Ekle",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isSecondParent && state.childId.isNotBlank() && state.children.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = !bindToSelectedChild,
                            onClick = { bindToSelectedChild = false },
                            label = { Text("Yeni Çocuk", fontSize = 11.sp, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = bindToSelectedChild,
                            onClick = { bindToSelectedChild = true },
                            label = { Text("${state.childName} Cihazı", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    if (isSecondParent) {
                        "Eşinizin/ikinci velinin telefonunda '2. Veli Cihazı' seçip bu karekodu taratın veya Aile Kodu + PIN girin. İki veli farklı çocukları aynı anda yönetebilir."
                    } else if (bindToSelectedChild && state.childName.isNotBlank()) {
                        "Çocuğun yeni telefon/tabletinden bu karekodu okutun; cihaz doğrudan ${state.childName} profiline bağlanır."
                    } else {
                        "Çocuğun cihazından bu karekodu taratın; çocuğun adı, yaşı ve güvenlik düzeyini seçtiğinizde panelinize otomatik eklenecektir."
                    },
                    fontSize = 12.sp
                )
                if (qrBitmap != null) {
                    Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR", modifier = Modifier.size(180.dp))
                }
                Surface(color = Color(0xFFECFEFF), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("AİLE KODU", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TealSecondary)
                        Text(state.familyCode, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
                    }
                }
                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "EvlatGüvende Kurulum: $installUrl\nAile Kodu: ${state.familyCode}")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Paylaş"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Linki & Kodu Paylaş", fontSize = 12.sp) }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Tamam") } }
    )
}

@Composable
private fun OtaUpdateCenterDialog(
    state: GuardianUiState,
    repo: GuardianRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val installedName = remember(context) { OtaUpdateManager.currentVersionName(context).ifBlank { "1.2.4" } }
    val installedCode = remember(context) { OtaUpdateManager.currentVersionCode(context) }
    val update = state.availableUpdate
    val isChecking = state.otaCheckStatus == OtaCheckStatus.CHECKING

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🔄 Güncelleme Kontrol Merkezi", fontWeight = FontWeight.Bold, color = NavyPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Kurulu Sürüm: v$installedName (Yapı $installedCode)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
                        val statusText = state.otaCheckMessage.ifBlank {
                            if (update != null) "Yeni sürüm hazır: v${update.versionName} (Yapı ${update.versionCode})"
                            else "Sunucudan en son sürümü kontrol edebilirsiniz."
                        }
                        Text(
                            statusText,
                            fontSize = 12.sp,
                            color = when (state.otaCheckStatus) {
                                OtaCheckStatus.UPDATE_AVAILABLE -> Color(0xFFB45309)
                                OtaCheckStatus.UP_TO_DATE -> Color(0xFF166534)
                                OtaCheckStatus.ERROR -> AlertRed
                                else -> MutedText
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (isChecking) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (update != null) {
                    Surface(
                        color = Color(0xFFFFFBEB),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("🚀 Yeni Sürüm: v${update.versionName} (Yapı ${update.versionCode})", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = NavyPrimary)
                            Text(update.releaseNotes, fontSize = 11.5.sp, color = MutedText)
                            Button(
                                onClick = {
                                    onDismiss()
                                    repo.openAvailableUpdateDialog()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Uygulama İçi İndir & Kur", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("🌐 Tarayıcıdan APK İndir", fontSize = 11.5.sp)
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { repo.checkForAppUpdate(notifyIfAvailable = true, forceManual = true) },
                    enabled = !isChecking,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isChecking) "Kontrol Ediliyor..." else "🔍 Şimdi Yeniden Kontrol Et", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { repo.broadcastUpdateToDevices() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("📱 Bağlı Aile Cihazlarına Güncelleme Gönder", fontSize = 11.5.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        }
    )
}
