package com.yazili.cocuktakip.ui.parent

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.service.GuardianVoiceService
import com.yazili.cocuktakip.ui.components.AutoSizeText
import com.yazili.cocuktakip.ui.components.ProfileAvatarPickerDialog
import com.yazili.cocuktakip.ui.components.ProfileAvatarView
import com.yazili.cocuktakip.ui.components.StatusPill
import com.yazili.cocuktakip.ui.components.formatTime
import com.yazili.cocuktakip.ui.theme.*
import com.yazili.cocuktakip.util.LicenseStatus
import com.yazili.cocuktakip.util.OtaUpdateManager
import com.yazili.cocuktakip.util.QrHelper
import kotlinx.coroutines.launch

private enum class ParentSubScreen {
    APP_CONTROL,
    STUDY_MODE,
    ROUTINES
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ParentDashboardScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenPortalPreview: (EduPortalSite) -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) } // 0: Ana Sayfa, 1: Raporlar, 2: Harita, 3: Ayarlar
    var activeSubScreen by remember { mutableStateOf<ParentSubScreen?>(null) }
    val context = LocalContext.current

    val latestSosAlert = remember(state.riskAlerts) {
        state.riskAlerts.filter { it.category == "Acil Durum / SOS" }.maxByOrNull { it.timestamp }
    }
    LaunchedEffect(latestSosAlert?.id) {
        latestSosAlert?.let { alert ->
            GuardianVoiceService.speakAnnouncement(
                context,
                "${alert.title}. Çocuğunuz acil durumda; konum bilgisini uygulamadan kontrol edin."
            )
        }
    }

    val playingSosAlertId by repo.playingSosAlertId.collectAsState()
    var showQrDialogRole by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30 * 60_000L)
            repo.checkForAppUpdateIfStale(25 * 60_000L)
        }
    }
    var showAddMenu by remember { mutableStateOf(false) }
    var showCreateChildDialog by remember { mutableStateOf(false) }
    var showParentAvatarPicker by remember { mutableStateOf(false) }
    var childForAvatarEdit by remember { mutableStateOf<ChildProfile?>(null) }
    var showUpdateCenterDialog by remember { mutableStateOf(false) }
    var showLockAllConfirm by remember { mutableStateOf(false) }
    var showSosHistoryDialog by remember { mutableStateOf(false) }
    var showTimeRequestsDialog by remember { mutableStateOf(false) }
    var showPermissionGuideDialog by remember { mutableStateOf(false) }
    var countdownTargetChildId by remember { mutableStateOf<String?>(null) }
    var voiceMessageTargetChildId by remember { mutableStateOf<String?>(null) }

    val pendingUrgentAlert = remember(state.riskAlerts) {
        state.riskAlerts.firstOrNull {
            !it.isAcknowledged && (it.severity == AlertSeverity.CRITICAL || it.severity == AlertSeverity.HIGH)
        }
    }

    // Tam ekran alt sayfalar (2: Uygulama Aç/Kapa, 3: Ders Modu, 4: Uyku & Okul Rutini)
    when (activeSubScreen) {
        ParentSubScreen.APP_CONTROL -> {
            ParentAppControlSubScreen(state = state, repo = repo, onBack = { activeSubScreen = null })
            return
        }
        ParentSubScreen.STUDY_MODE -> {
            ParentStudyModeSubScreen(state = state, repo = repo, onBack = { activeSubScreen = null })
            return
        }
        ParentSubScreen.ROUTINES -> {
            ParentSleepAndSchoolRoutineSubScreen(state = state, repo = repo, onBack = { activeSubScreen = null })
            return
        }
        null -> Unit
    }

    val licStatus by repo.licenseStatusState.collectAsState()
    val renewalWarning = remember(licStatus, state.familyCode) { repo.getLicenseRenewalWarning() }
    val pendingTimeReqCount = remember(state.extraTimeRequests, state.rewardRequests) {
        state.extraTimeRequests.count { it.status == RewardStatus.PENDING } +
            state.rewardRequests.count { it.status == RewardStatus.PENDING }
    }

    Scaffold(
        containerColor = SoftBackground,
        topBar = {
            MasterParentTopBar(
                state = state,
                licStatus = licStatus,
                hasRenewalWarning = renewalWarning != null,
                onAvatarClick = { showParentAvatarPicker = true },
                onLicenseClick = {
                    val base = OtaUpdateManager.wsToHttpBase(state.serverUrl.ifBlank { "https://gokcekag-evlatguvende.hf.space" })
                    openExternalUrl(context, "$base/checkout?familyCode=${Uri.encode(state.familyCode)}")
                },
                onSosClick = { showSosHistoryDialog = true },
                onQrClick = { showQrDialogRole = "CHILD" },
                onAddClick = { showAddMenu = true },
                addMenuExpanded = showAddMenu,
                onDismissAddMenu = { showAddMenu = false },
                onAddParentQr = { showAddMenu = false; showQrDialogRole = "PARENT" },
                onAddChildQr = { showAddMenu = false; showQrDialogRole = "CHILD" },
                onAddChildManual = { showAddMenu = false; showCreateChildDialog = true }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                val navItems = listOf(
                    Triple(0, Icons.Default.Home, "Ana Sayfa"),
                    Triple(1, Icons.Default.BarChart, "Raporlar"),
                    Triple(2, Icons.Default.LocationOn, "Harita"),
                    Triple(3, Icons.Default.Settings, "Ayarlar")
                )
                navItems.forEach { (idx, icon, label) ->
                    NavigationBarItem(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NavyPrimary,
                            selectedTextColor = NavyPrimary,
                            indicatorColor = Color(0xFFE0E7FF),
                            unselectedIconColor = MutedText,
                            unselectedTextColor = MutedText
                        )
                    )
                }
            }
        }
    ) { pad ->
        Box(modifier = Modifier.fillMaxSize().padding(pad)) {
            when (activeTab) {
                0 -> MasterDashboardHomeContent(
                    state = state,
                    repo = repo,
                    pendingTimeReqCount = pendingTimeReqCount,
                    onOpenPermissionGuide = { showPermissionGuideDialog = true },
                    onLockAllClick = { showLockAllConfirm = true },
                    onOpenSosHistory = { showSosHistoryDialog = true },
                    onOpenTimeRequests = { showTimeRequestsDialog = true },
                    onAddChildQr = { showQrDialogRole = "CHILD" },
                    onAddChildManual = { showCreateChildDialog = true },
                    onEditChildAvatar = { childForAvatarEdit = it },
                    onOpenCountdown = { cId ->
                        repo.selectChildProfile(cId)
                        countdownTargetChildId = cId
                    },
                    onOpenStudyMode = { cId ->
                        repo.selectChildProfile(cId)
                        activeSubScreen = ParentSubScreen.STUDY_MODE
                    },
                    onOpenAppControl = { cId ->
                        repo.selectChildProfile(cId)
                        activeSubScreen = ParentSubScreen.APP_CONTROL
                    },
                    onOpenRoutines = { cId ->
                        repo.selectChildProfile(cId)
                        activeSubScreen = ParentSubScreen.ROUTINES
                    },
                    onOpenVoiceMessage = { cId ->
                        repo.selectChildProfile(cId)
                        voiceMessageTargetChildId = cId
                    }
                )
                1 -> ParentUsageReportsTab(state = state, repo = repo, onOpenNotifications = { showSosHistoryDialog = true })
                2 -> ParentLiveMapTab(state = state, repo = repo, onOpenNotifications = { showSosHistoryDialog = true })
                else -> ParentSettingsAndFamilyTab(
                    state = state,
                    repo = repo,
                    onOpenQrForRole = { showQrDialogRole = it },
                    onOpenCreateChild = { showCreateChildDialog = true },
                    onOpenUpdateCenter = {
                        showUpdateCenterDialog = true
                        repo.checkForAppUpdate(notifyIfAvailable = false, forceManual = true)
                    }
                )
            }
        }
    }

    // --- DİYALOGLAR ---
    if (showLockAllConfirm) {
        AlertDialog(
            onDismissRequest = { showLockAllConfirm = false },
            title = { Text("🔒 Tüm Cihazları Kilitle?", fontWeight = FontWeight.Bold, color = AlertRed) },
            text = { Text("Ailedeki tüm bağlı çocuk cihazları anında kilitlenecek. Onaylıyor musunuz?") },
            confirmButton = {
                Button(
                    onClick = {
                        showLockAllConfirm = false
                        repo.lockAllFamilyDevices()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRed)
                ) { Text("Evet, Tümünü Kilitle") }
            },
            dismissButton = { TextButton(onClick = { showLockAllConfirm = false }) { Text("İptal") } }
        )
    }

    if (showPermissionGuideDialog) {
        PermissionRepairGuideDialog(state = state, onDismiss = { showPermissionGuideDialog = false })
    }

    if (showSosHistoryDialog) {
        SosAndAlertsHistoryDialog(
            state = state,
            playingAlertId = playingSosAlertId,
            onPlaySosVoice = { alert -> repo.playSosVoiceMessage(alert.id, alert.voiceAudioBase64) },
            onAcknowledge = { repo.acknowledgeAlert(it) },
            onDeleteAlert = { repo.deleteRiskAlert(it) },
            onClearAcknowledged = { repo.clearAcknowledgedAlerts() },
            onDismiss = { showSosHistoryDialog = false }
        )
    }

    if (showTimeRequestsDialog) {
        TimeRequestsApprovalDialog(
            state = state,
            repo = repo,
            onDismiss = { showTimeRequestsDialog = false }
        )
    }

    countdownTargetChildId?.let { cId ->
        QuickCountdownAndMessageDialog(
            state = state,
            repo = repo,
            childId = cId,
            onDismiss = { countdownTargetChildId = null }
        )
    }

    voiceMessageTargetChildId?.let { cId ->
        VoiceAndTtsMessageDialog(
            state = state,
            repo = repo,
            childId = cId,
            onDismiss = { voiceMessageTargetChildId = null }
        )
    }

    LaunchedEffect(state.showOtaDialog) {
        if (state.showOtaDialog && showUpdateCenterDialog) {
            showUpdateCenterDialog = false
        }
    }

    if (showUpdateCenterDialog) {
        OtaUpdateCenterDialog(state = state, repo = repo, onDismiss = { showUpdateCenterDialog = false })
    }

    showQrDialogRole?.let { qrRole ->
        AddDeviceOrParentQrDialog(state = state, targetRole = qrRole, onDismiss = { showQrDialogRole = null })
    }

    if (showCreateChildDialog) {
        CreateChildProfileDialog(
            repo = repo,
            onDismiss = { showCreateChildDialog = false },
            onCreated = { showCreateChildDialog = false }
        )
    }

    if (state.selectedDevicePanelId.isNotBlank()) {
        DeviceDetailPanel(state = state, repo = repo, onClose = { repo.closeDevicePanel() })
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
            isPlayingVoice = playingSosAlertId == urgentAlert.id,
            onTogglePlayVoice = { repo.playSosVoiceMessage(urgentAlert.id, urgentAlert.voiceAudioBase64) },
            onAcknowledge = {
                repo.stopSosVoicePlayback()
                repo.acknowledgeAlert(urgentAlert.id)
            }
        )
    }
}

@Composable
private fun MasterParentTopBar(
    state: GuardianUiState,
    licStatus: LicenseStatus,
    hasRenewalWarning: Boolean,
    onAvatarClick: () -> Unit,
    onLicenseClick: () -> Unit,
    onSosClick: () -> Unit,
    onQrClick: () -> Unit,
    onAddClick: () -> Unit,
    addMenuExpanded: Boolean,
    onDismissAddMenu: () -> Unit,
    onAddParentQr: () -> Unit,
    onAddChildQr: () -> Unit,
    onAddChildManual: () -> Unit
) {
    val nowMs = System.currentTimeMillis()
    val licText = when (licStatus) {
        is LicenseStatus.Licensed -> {
            val d = ((licStatus.expiresUtcMs - nowMs) / 86_400_000L).coerceAtLeast(0L)
            "★ Pro · $d Gün"
        }
        is LicenseStatus.TrialActive -> {
            val d = ((licStatus.expiresMs - nowMs) / 86_400_000L).coerceAtLeast(0L)
            "★ Deneme · $d Gün"
        }
        LicenseStatus.TrialExpired, LicenseStatus.NoLicense -> "⚠️ Süre Doldu · Yenile"
    }
    val licBg = when {
        licStatus is LicenseStatus.TrialExpired || licStatus is LicenseStatus.NoLicense -> AlertRed
        hasRenewalWarning -> Color(0xFFD97706)
        else -> NavyPrimary
    }

    Surface(color = Color.White, shadowElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.clickable(onClick = onAvatarClick)) {
                ProfileAvatarView(
                    emoji = state.parentAvatarEmoji,
                    imageUri = state.parentAvatarImageUri,
                    size = 42.dp,
                    borderColor = NavyPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                AutoSizeText(
                    text = "EvlatGüvende",
                    maxFontSize = 16.sp,
                    minFontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = NavyDeep
                )
                Spacer(modifier = Modifier.height(2.dp))
                Surface(
                    color = licBg,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.clickable(onClick = onLicenseClick)
                ) {
                    Text(
                        text = licText,
                        color = Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // SOS Zili
            TopActionTile(
                icon = Icons.Default.NotificationsActive,
                label = "SOS",
                badgeCount = state.unreadAlertCount,
                tint = if (state.unreadAlertCount > 0) AlertRed else NavyDeep,
                onClick = onSosClick
            )
            // Karekod
            TopActionTile(
                icon = Icons.Default.QrCode2,
                label = "Karekod",
                badgeCount = 0,
                tint = NavyDeep,
                onClick = onQrClick
            )
            // + Ekle
            Box {
                TopActionTile(
                    icon = Icons.Default.Add,
                    label = "Ekle",
                    badgeCount = 0,
                    tint = NavyPrimary,
                    onClick = onAddClick
                )
                DropdownMenu(expanded = addMenuExpanded, onDismissRequest = onDismissAddMenu) {
                    DropdownMenuItem(
                        text = { Text("📱 Karekod ile Çocuk Cihazı Bağla") },
                        onClick = onAddChildQr
                    )
                    DropdownMenuItem(
                        text = { Text("👨‍👩‍👧 2. Veli (Anne/Baba) Davet Et") },
                        onClick = onAddParentQr
                    )
                    DropdownMenuItem(
                        text = { Text("✏️ Manuel Çocuk Profili Ekle") },
                        onClick = onAddChildManual
                    )
                }
            }
        }
    }
}

@Composable
private fun TopActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    badgeCount: Int,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        color = SoftBackground,
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
        ) {
            BadgedBox(badge = {
                if (badgeCount > 0) Badge(containerColor = AlertRed) { Text("$badgeCount", fontSize = 9.sp) }
            }) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
            }
            Text(label, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = NavyDeep, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MasterDashboardHomeContent(
    state: GuardianUiState,
    repo: GuardianRepository,
    pendingTimeReqCount: Int,
    onOpenPermissionGuide: () -> Unit,
    onLockAllClick: () -> Unit,
    onOpenSosHistory: () -> Unit,
    onOpenTimeRequests: () -> Unit,
    onAddChildQr: () -> Unit,
    onAddChildManual: () -> Unit,
    onEditChildAvatar: (ChildProfile) -> Unit,
    onOpenCountdown: (String) -> Unit,
    onOpenStudyMode: (String) -> Unit,
    onOpenAppControl: (String) -> Unit,
    onOpenRoutines: (String) -> Unit,
    onOpenVoiceMessage: (String) -> Unit
) {
    val activeDev = state.childDevices.find { it.deviceId == state.selectedDeviceId } ?: state.childDevices.firstOrNull()
    val missingPerms = buildList {
        if (activeDev != null) {
            if (!activeDev.accessibilityOk) add("Erişilebilirlik")
            if (!activeDev.locationOk) add("Konum")
            if (!activeDev.batteryOptOk) add("Pil")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Süre <= 3 gün yenileme uyarı şeridi
        LicenseRenewalWarningCard(state = state, repo = repo)

        // 2. Canlı İzin & Sağlık Şeridi
        if (state.children.isNotEmpty()) {
            val hasMissing = missingPerms.isNotEmpty()
            val stripBg = if (hasMissing) Color(0xFFFEF2F2) else Color(0xFFFFFBEB)
            val stripBorder = if (hasMissing) AlertRed.copy(alpha = 0.55f) else AmberGold.copy(alpha = 0.65f)
            Surface(
                color = stripBg,
                border = BorderStroke(1.dp, stripBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().clickable { onOpenPermissionGuide() }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val text = if (hasMissing) {
                        "⚠️ ${activeDev?.deviceName ?: "Cihaz"}: Eksik İzin (${missingPerms.joinToString(", ")})"
                    } else if (activeDev != null) {
                        val onl = if (activeDev.online) "Çevrimiçi" else "Son Durum"
                        "🛡️ ${activeDev.deviceName} %${activeDev.batteryPercent}: Erişilebilirlik, Konum & Pil Aktif • $onl"
                    } else {
                        "🛡️ Çocuk cihazından canlı izin ve pil verisi bekleniyor"
                    }
                    Text(
                        text = text,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hasMissing) AlertRed else NavyDeep,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (hasMissing) "Nasıl Açılır?" else "Detay ›",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (hasMissing) AlertRed else SafeGreenDark
                    )
                }
            }
        }

        // 3. Hızlı Aile Kontrolleri Barı
        Text("HIZLI AİLE KONTROLLERİ", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = MutedText)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = onLockAllClick,
                colors = ButtonDefaults.buttonColors(containerColor = AlertRed, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f).height(42.dp)
            ) {
                AutoSizeText("🔒 Tümünü Kilitle", maxFontSize = 11.5.sp, minFontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Button(
                onClick = onOpenSosHistory,
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = NavyDeep),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f).height(42.dp)
            ) {
                AutoSizeText("🚨 Acil SOS", maxFontSize = 11.5.sp, minFontSize = 9.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
            }
            BadgedBox(
                badge = {
                    if (pendingTimeReqCount > 0) {
                        Badge(containerColor = AlertRed) { Text("$pendingTimeReqCount") }
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Button(
                    onClick = onOpenTimeRequests,
                    colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    AutoSizeText("🕒 İstek ($pendingTimeReqCount)", maxFontSize = 11.5.sp, minFontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }

        // Aktif fiziksel görev onayı bekliyorsa tek dokunuşluk şerit
        val pendingPhysicalChild = state.children.firstOrNull { it.physicalTaskCompletedRequested }
        pendingPhysicalChild?.let { child ->
            Surface(
                color = Color(0xFFF0FDFA),
                border = BorderStroke(1.dp, TealSecondary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "📚 ${child.name} görev onayı bekliyor: ${child.educationTask.physicalTaskTitle}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = NavyDeep,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { repo.approveEducationTaskForChild(child.childId) },
                        colors = ButtonDefaults.buttonColors(containerColor = SafeGreenDark),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("Onayla / Aç", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // ÇOCUKLAR Başlık Hapı
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(color = Color(0xFFE0E7FF), shape = RoundedCornerShape(16.dp)) {
                Text(
                    "ÇOCUKLAR (${state.children.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = NavyPrimary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 5.dp)
                )
            }
        }

        // 4. DİNAMİK ÇOCUK VE CİHAZ YERLEŞİMİ (0, 1, 2, 3+)
        when (state.children.size) {
            0 -> {
                // İlk Kurulum / Boş Durum (Empty State)
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.5.dp, TealSecondary.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = NavyPrimary, modifier = Modifier.size(48.dp))
                        Text("Henüz Çocuk Cihazı Bağlanmadı", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = NavyDeep, textAlign = TextAlign.Center)
                        Text(
                            "Çocuğunuzun telefon veya tabletinden EvlatGüvende'yi açıp 'Çocuk Cihazı' seçin ve veli karekodunuzu okutun.",
                            fontSize = 12.5.sp,
                            color = MutedText,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onAddChildQr,
                            colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Karekod ile Çocuk Cihazı Bağla", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        }
                        OutlinedButton(
                            onClick = onAddChildManual,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Text("Manuel Çocuk Profili Oluştur", fontWeight = FontWeight.SemiBold, color = NavyPrimary)
                        }
                    }
                }
            }

            1 -> {
                // 1 Çocuk: %100 tam genişlik
                val child = state.children.first()
                FullChildControlCard(
                    child = child,
                    state = state,
                    repo = repo,
                    useTwoColumnsForTwoDevices = true,
                    onEditAvatar = { onEditChildAvatar(child) },
                    onOpenCountdown = { onOpenCountdown(child.childId) },
                    onOpenStudyMode = { onOpenStudyMode(child.childId) },
                    onOpenAppControl = { onOpenAppControl(child.childId) },
                    onOpenRoutines = { onOpenRoutines(child.childId) },
                    onOpenVoiceMessage = { onOpenVoiceMessage(child.childId) }
                )
            }

            2 -> {
                // 2 Çocuk: Üstte 50%-50% özet profil kartları + altta segmente cihaz sekmeli tam genişlik kart
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.children.forEach { child ->
                        val isSelected = child.childId == state.childId
                        val firstDev = child.devices.firstOrNull()
                        val remMins = if (child.childId == state.childId) (state.liveRemainingSeconds / 60) else ((child.dailyLimitMinutes + child.bonusMinutesToday - child.usedMinutesToday).coerceAtLeast(0))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = if (isSelected) Color.White else Color(0xFFF1F5F9)),
                            border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) NavyPrimary else BorderSubtle),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).clickable { repo.selectChildProfile(child.childId) }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ProfileAvatarView(emoji = child.avatarEmoji, imageUri = child.avatarImageUri, size = 34.dp, borderColor = if (isSelected) NavyPrimary else BorderSubtle)
                                    Column(modifier = Modifier.weight(1f)) {
                                        AutoSizeText(child.name, maxFontSize = 13.5.sp, minFontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = NavyDeep)
                                        Text("${child.gradeLevel}. Sınıf", fontSize = 10.sp, color = MutedText)
                                    }
                                }
                                Text(
                                    "🔋 %${firstDev?.batteryPercent ?: 85} · ${if (child.isDeviceLocked) "Kilitli" else "Aktif"}",
                                    fontSize = 10.5.sp,
                                    color = if (child.isDeviceLocked) AlertRed else SafeGreenDark,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${remMins} dk", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = NavyPrimary)
                                    Surface(
                                        color = NavyPrimary,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.clickable { repo.addMinutesQuickForChild(child.childId, 15) }
                                    ) {
                                        Text("+15 dk", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                val selectedChild = state.children.find { it.childId == state.childId } ?: state.children.first()
                FullChildControlCard(
                    child = selectedChild,
                    state = state,
                    repo = repo,
                    useTwoColumnsForTwoDevices = false, // 2 çocukta cihazlar dar sıkışma yapmaması için segmente sekme olarak sunulur
                    onEditAvatar = { onEditChildAvatar(selectedChild) },
                    onOpenCountdown = { onOpenCountdown(selectedChild.childId) },
                    onOpenStudyMode = { onOpenStudyMode(selectedChild.childId) },
                    onOpenAppControl = { onOpenAppControl(selectedChild.childId) },
                    onOpenRoutines = { onOpenRoutines(selectedChild.childId) },
                    onOpenVoiceMessage = { onOpenVoiceMessage(selectedChild.childId) }
                )
            }

            else -> {
                // 3 veya Daha Fazla Çocuk: Hızlı avatar seçim şeridi + Yatay kaydırılabilir HorizontalPager (sekme dönüşünde seçili çocuk korunur)
                val initialPage = remember(state.children.size) {
                    state.children.indexOfFirst { it.childId == state.childId }.coerceAtLeast(0)
                }
                val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { state.children.size })
                val scope = rememberCoroutineScope()
                LaunchedEffect(state.childId, state.children.size) {
                    val idx = state.children.indexOfFirst { it.childId == state.childId }
                    if (idx >= 0 && pagerState.currentPage != idx && !pagerState.isScrollInProgress) {
                        pagerState.scrollToPage(idx)
                    }
                }
                LaunchedEffect(pagerState.settledPage) {
                    val target = state.children.getOrNull(pagerState.settledPage)
                    if (target != null && target.childId != state.childId && !pagerState.isScrollInProgress) {
                        repo.selectChildProfile(target.childId)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.children.forEachIndexed { idx, cp ->
                        val isSel = pagerState.currentPage == idx
                        Surface(
                            color = if (isSel) NavyPrimary else Color.White,
                            border = BorderStroke(1.dp, if (isSel) NavyPrimary else BorderSubtle),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.clickable {
                                scope.launch { pagerState.animateScrollToPage(idx) }
                                repo.selectChildProfile(cp.childId)
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                ProfileAvatarView(emoji = cp.avatarEmoji, imageUri = cp.avatarImageUri, size = 24.dp)
                                Text(cp.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (isSel) Color.White else NavyDeep)
                            }
                        }
                    }
                }
                HorizontalPager(state = pagerState, pageSpacing = 10.dp, modifier = Modifier.fillMaxWidth()) { pageIdx ->
                    val cp = state.children[pageIdx]
                    FullChildControlCard(
                        child = cp,
                        state = state,
                        repo = repo,
                        useTwoColumnsForTwoDevices = false,
                        onEditAvatar = { onEditChildAvatar(cp) },
                        onOpenCountdown = { onOpenCountdown(cp.childId) },
                        onOpenStudyMode = { onOpenStudyMode(cp.childId) },
                        onOpenAppControl = { onOpenAppControl(cp.childId) },
                        onOpenRoutines = { onOpenRoutines(cp.childId) },
                        onOpenVoiceMessage = { onOpenVoiceMessage(cp.childId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FullChildControlCard(
    child: ChildProfile,
    state: GuardianUiState,
    repo: GuardianRepository,
    useTwoColumnsForTwoDevices: Boolean,
    onEditAvatar: () -> Unit,
    onOpenCountdown: () -> Unit,
    onOpenStudyMode: () -> Unit,
    onOpenAppControl: () -> Unit,
    onOpenRoutines: () -> Unit,
    onOpenVoiceMessage: () -> Unit
) {
    val devices = child.devices.ifEmpty {
        listOf(
            ChildDeviceInfo(
                deviceId = "ALL",
                childId = child.childId,
                deviceName = "${child.name} Cihazı",
                online = state.peerOnline,
                isLocked = child.isDeviceLocked,
                batteryPercent = 85
            )
        )
    }
    val selectedDevIdx = devices.indexOfFirst { it.deviceId == state.selectedDeviceId }.let { if (it >= 0) it else 0 }
    val focusedDev = devices.getOrNull(selectedDevIdx) ?: devices.first()
    val hasActiveCountdown = devices.any { it.countdownEndMs > System.currentTimeMillis() } ||
        (child.childId == state.childId && state.countdownEndMs > System.currentTimeMillis())
    val nowTickMs by produceState(initialValue = System.currentTimeMillis(), hasActiveCountdown, focusedDev.countdownEndMs, state.countdownEndMs) {
        value = System.currentTimeMillis()
        while (hasActiveCountdown) {
            kotlinx.coroutines.delay(1000L)
            value = System.currentTimeMillis()
        }
    }
    val countdownSecNow = if (focusedDev.countdownEndMs > nowTickMs) {
        ((focusedDev.countdownEndMs - nowTickMs) / 1000L).toInt().coerceAtLeast(0)
    } else if (child.childId == state.childId && state.countdownEndMs > nowTickMs) {
        ((state.countdownEndMs - nowTickMs) / 1000L).toInt().coerceAtLeast(0)
    } else {
        -1
    }
    val remSec = when {
        countdownSecNow >= 0 -> countdownSecNow
        focusedDev.remainingSecondsToday >= 0 -> focusedDev.remainingSecondsToday
        child.childId == state.childId -> state.liveRemainingSeconds
        else -> ((child.dailyLimitMinutes + child.bonusMinutesToday - child.usedMinutesToday).coerceAtLeast(0) * 60)
    }
    val remH = remSec / 3600
    val remM = (remSec % 3600) / 60
    val remS = remSec % 60
    val remFormatted = if (remH > 0) "%d:%02d:%02d".format(remH, remM, remS) else "%02d:%02d".format(remM, remS)
    val (actionTitle, actionMeta, actionGuide) = remember(child, focusedDev, state, nowTickMs / 5000L, countdownSecNow >= 0) {
        GuardianRepository.describeDeviceAction(child, focusedDev, state, nowTickMs)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Çocuk Başlık + Sınıf + Kalan Süre +15 dk
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.clickable(onClick = onEditAvatar)) {
                    ProfileAvatarView(emoji = child.avatarEmoji, imageUri = child.avatarImageUri, size = 46.dp, borderColor = NavyPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("${child.name} · ${child.gradeLevel}. Sınıf", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = NavyDeep)
                    Text(
                        "🔋 %${focusedDev.batteryPercent} · ${if (focusedDev.online) "Çevrimiçi" else "Beklemede"}",
                        fontSize = 11.5.sp,
                        color = if (focusedDev.online) SafeGreenDark else MutedText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Kalan: $remFormatted", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = NavyPrimary)
                    Spacer(modifier = Modifier.height(3.dp))
                    Button(
                        onClick = { repo.addMinutesQuickForChild(child.childId, 15) },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("+15 dk", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Ortak Veli Aktif Hedef, İşlem ve "Ne Yapılmalı?" Rehber Kartı
            Surface(
                color = Color(0xFFF8FAFC),
                border = BorderStroke(1.dp, NavyPrimary.copy(alpha = 0.18f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "🎯 Seçili: ${child.name} · ${focusedDev.deviceName}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = NavyPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            actionTitle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TealSecondary
                        )
                    }
                    Text(actionMeta, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = NavyDeep)
                    Text("💡 $actionGuide", fontSize = 10.5.sp, color = MutedText)
                }
            }

            // Cihazlar: 1 çocuk 2 cihazsa 2 sütun; aksi durumda segmente sekme + ferah 44dp+ kontroller
            if (useTwoColumnsForTwoDevices && devices.size == 2) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    devices.forEach { dev ->
                        val isDevSelected = dev.deviceId == focusedDev.deviceId
                        DeviceControlBlock(
                            device = dev,
                            nowTickMs = nowTickMs,
                            isSelectedDevice = isDevSelected,
                            onSelectDevice = { repo.selectChildDevice(dev.deviceId) },
                            repo = repo,
                            compactHeader = true,
                            onOpenCountdown = { repo.selectChildDevice(dev.deviceId); onOpenCountdown() },
                            onOpenStudyMode = { repo.selectChildDevice(dev.deviceId); onOpenStudyMode() },
                            onOpenAppControl = { repo.selectChildDevice(dev.deviceId); onOpenAppControl() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                if (devices.size > 1) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        devices.forEachIndexed { idx, dev ->
                            val isSel = selectedDevIdx == idx
                            Surface(
                                color = if (isSel) NavyPrimary else SoftBackground,
                                border = BorderStroke(1.dp, if (isSel) NavyPrimary else BorderSubtle),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.clickable {
                                    repo.selectChildDevice(dev.deviceId)
                                }
                            ) {
                                Text(
                                    "📱 ${dev.deviceName}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSel) Color.White else NavyDeep,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
                DeviceControlBlock(
                    device = focusedDev,
                    nowTickMs = nowTickMs,
                    isSelectedDevice = true,
                    onSelectDevice = { repo.selectChildDevice(focusedDev.deviceId) },
                    repo = repo,
                    compactHeader = false,
                    onOpenCountdown = { repo.selectChildDevice(focusedDev.deviceId); onOpenCountdown() },
                    onOpenStudyMode = { repo.selectChildDevice(focusedDev.deviceId); onOpenStudyMode() },
                    onOpenAppControl = { repo.selectChildDevice(focusedDev.deviceId); onOpenAppControl() },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Alt Hızlı Eylemler: Canlı Seslen, Sesli Mesaj, Uyku ve Okul Rutini
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { repo.startVoiceOrSignalForChild(child.childId, loudSignal = false) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    AutoSizeText(
                        if (state.voiceState.active) "🔊 Durdur" else "🎙️ Canlı Seslen",
                        maxFontSize = 11.5.sp,
                        minFontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = NavyDeep
                    )
                }
                OutlinedButton(
                    onClick = onOpenVoiceMessage,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    AutoSizeText("💬 Sesli Mesaj", maxFontSize = 11.5.sp, minFontSize = 9.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                }
                OutlinedButton(
                    onClick = onOpenRoutines,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    AutoSizeText("🌙 Uyku/Okul", maxFontSize = 11.5.sp, minFontSize = 9.sp, fontWeight = FontWeight.Bold, color = TealSecondary)
                }
            }

            // Tehlikeli Ses Algılama (Çığlık / Kavga) — Tek Ekranda Kaydırmasız 3 Seviye Seçici
            val curAudioSens = if (child.childId == state.childId) state.audioDangerSensitivity else child.audioDangerSensitivity
            Surface(
                color = SoftBackground,
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "🎙️ Tehlikeli Ses Algılama",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = NavyDeep
                        )
                        Text(
                            curAudioSens.shortLabel,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (curAudioSens == AudioDangerSensitivity.OFF) MutedText else SafeGreenDark
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AudioDangerSensitivity.entries.forEach { level ->
                            val isSelected = curAudioSens == level
                            val chipBg = when {
                                isSelected && level == AudioDangerSensitivity.OFF -> Color(0xFF64748B)
                                isSelected && level == AudioDangerSensitivity.HIGH -> AmberGold
                                isSelected -> NavyPrimary
                                else -> Color.White
                            }
                            val chipTextColor = when {
                                isSelected && level == AudioDangerSensitivity.HIGH -> NavyDeep
                                isSelected -> Color.White
                                else -> NavyDeep
                            }
                            Surface(
                                color = chipBg,
                                border = BorderStroke(1.dp, if (isSelected) chipBg else BorderSubtle),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clickable { repo.setAudioDangerSensitivity(child.childId, level) }
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                    AutoSizeText(
                                        text = when (level) {
                                            AudioDangerSensitivity.OFF -> "Kapalı"
                                            AudioDangerSensitivity.BALANCED -> "Dengeli"
                                            AudioDangerSensitivity.HIGH -> "Yüksek"
                                        },
                                        maxFontSize = 11.5.sp,
                                        minFontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = chipTextColor
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = curAudioSens.description + if (curAudioSens == AudioDangerSensitivity.BALANCED) " (Önerilen)" else "",
                        fontSize = 10.5.sp,
                        color = MutedText
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceControlBlock(
    device: ChildDeviceInfo,
    nowTickMs: Long,
    isSelectedDevice: Boolean,
    onSelectDevice: () -> Unit,
    repo: GuardianRepository,
    compactHeader: Boolean,
    onOpenCountdown: () -> Unit,
    onOpenStudyMode: () -> Unit,
    onOpenAppControl: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SoftBackground,
        border = BorderStroke(if (isSelectedDevice) 1.8.dp else 1.dp, if (isSelectedDevice) NavyPrimary else BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.clickable(onClick = onSelectDevice)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (compactHeader) device.deviceName else "📱 ${device.deviceName}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.5.sp,
                    color = NavyDeep,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (device.isLocked) "KİLİTLİ" else "AÇIK",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (device.isLocked) AlertRed else SafeGreenDark
                )
            }

            // KİLİTLE / AÇ çifti (>= 44.dp) + anlık 1 saniyelik sayaç şeridi
            if (device.countdownEndMs > nowTickMs) {
                val cdSecLeft = ((device.countdownEndMs - nowTickMs) / 1000L).toInt().coerceAtLeast(0)
                val cdFormatted = "%02d:%02d".format(cdSecLeft / 60, cdSecLeft % 60)
                Surface(
                    color = Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "⏱ Sayaç: $cdFormatted • Rutinler geçici durduruldu",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF92400E),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { repo.toggleDeviceLockForDevice(device.deviceId, lock = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRed, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    AutoSizeText("KİLİTLE", maxFontSize = 11.5.sp, minFontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                }
                Button(
                    onClick = { repo.toggleDeviceLockForDevice(device.deviceId, lock = false) },
                    colors = ButtonDefaults.buttonColors(containerColor = SafeGreen, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    AutoSizeText("AÇ", maxFontSize = 11.5.sp, minFontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                }
            }

            OutlinedButton(
                onClick = onOpenCountdown,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                AutoSizeText("⏱ SAYAÇ", maxFontSize = 12.sp, minFontSize = 10.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
            }

            Button(
                onClick = onOpenStudyMode,
                colors = ButtonDefaults.buttonColors(containerColor = StudyPurple, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                AutoSizeText("📚 DERS MODU", maxFontSize = 12.sp, minFontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }

            Button(
                onClick = onOpenAppControl,
                colors = ButtonDefaults.buttonColors(containerColor = TealSecondary, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                AutoSizeText("📱 UYGULAMA AÇ/KAPA", maxFontSize = 11.5.sp, minFontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

// ============================================================================
// YARDIMCI DİYALOGLAR (İzin Rehberi, SOS Geçmişi, Süre İstekleri, Sayaç, Sesli Mesaj)
// ============================================================================
@Composable
private fun PermissionRepairGuideDialog(state: GuardianUiState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🛡️ Çocuk Cihazı İzin Sağlığı & Rehber", fontWeight = FontWeight.Bold, color = NavyDeep) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Android 13/14/15 cihazlarda Erişilebilirlik izni kilitli görünüyorsa:\n" +
                        "1. Çocuk cihazında Ayarlar > Uygulamalar > EvlatGüvende'yi açın.\n" +
                        "2. Sağ üst 3 nokta (⋮) > 'Kısıtlı ayarlara izin ver' dokunun.\n" +
                        "3. Ardından EvlatGüvende içinden Veli PIN'i girip Erişilebilirlik, Konum (Her Zaman) ve Pil Kısıtlamasız izinlerini açın.",
                    fontSize = 12.sp,
                    color = NavyDeep
                )
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Anladım") } }
    )
}

@Composable
private fun SosAndAlertsHistoryDialog(
    state: GuardianUiState,
    playingAlertId: String?,
    onPlaySosVoice: (RiskAlert) -> Unit,
    onAcknowledge: (String) -> Unit,
    onDeleteAlert: (String) -> Unit,
    onClearAcknowledged: () -> Unit,
    onDismiss: () -> Unit
) {
    val hasAck = state.riskAlerts.any { it.isAcknowledged }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🚨 Acil SOS & Bildirim Geçmişi", fontWeight = FontWeight.Bold, color = NavyDeep) },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.riskAlerts.isEmpty()) {
                    Text("Henüz acil SOS veya risk uyarısı kaydedilmedi.", fontSize = 12.5.sp, color = MutedText)
                } else {
                    if (hasAck) {
                        OutlinedButton(
                            onClick = onClearAcknowledged,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(34.dp)
                        ) {
                            Text("🧹 Okunan Bildirimleri Temizle", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                        }
                    }
                    state.riskAlerts.take(20).forEach { alert ->
                        Surface(
                            color = if (!alert.isAcknowledged) Color(0xFFFEF2F2) else SoftBackground,
                            border = BorderStroke(1.dp, if (!alert.isAcknowledged) AlertRed.copy(alpha = 0.5f) else BorderSubtle),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(alert.title, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = NavyDeep)
                                Text(alert.detail, fontSize = 11.sp, color = MutedText)
                                if (alert.voiceAudioBase64.isNotBlank()) {
                                    val isPlaying = playingAlertId == alert.id
                                    OutlinedButton(
                                        onClick = { onPlaySosVoice(alert) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Text(
                                            if (isPlaying) "⏹️ Ses Kaydını Durdur" else "🎙️ Sesli Mesajı Dinle (${alert.voiceDurationSec.coerceAtLeast(1)} sn)",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(formatTime(alert.timestamp), fontSize = 10.sp, color = MutedText)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (!alert.isAcknowledged) {
                                            TextButton(onClick = { onAcknowledge(alert.id) }) {
                                                Text("Onayla", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        } else {
                                            Text("✓ Onaylandı", fontSize = 10.5.sp, color = SafeGreenDark, fontWeight = FontWeight.Bold)
                                        }
                                        TextButton(onClick = { onDeleteAlert(alert.id) }) {
                                            Text("Temizle", fontSize = 11.sp, color = AlertRed, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Kapat") } }
    )
}

@Composable
private fun TimeRequestsApprovalDialog(
    state: GuardianUiState,
    repo: GuardianRepository,
    onDismiss: () -> Unit
) {
    val pendingExtra = state.extraTimeRequests.filter { it.status == RewardStatus.PENDING }
    val pendingRewards = state.rewardRequests.filter { it.status == RewardStatus.PENDING }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🕒 Ek Süre & Ödül İstekleri", fontWeight = FontWeight.Bold, color = NavyDeep) },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pendingExtra.isEmpty() && pendingRewards.isEmpty()) {
                    Text("Şu anda onay bekleyen süre veya ödül isteği yok.", fontSize = 12.5.sp, color = MutedText)
                }
                pendingExtra.forEach { req ->
                    Surface(color = Color(0xFFF0FDFA), border = BorderStroke(1.dp, TealSecondary), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${req.childName} • +${req.requestedMinutes} dk istedi", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = NavyDeep)
                            Text(req.reason, fontSize = 11.5.sp, color = MutedText)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { repo.resolveExtraTimeRequest(req.id, true) }, colors = ButtonDefaults.buttonColors(containerColor = SafeGreenDark), modifier = Modifier.weight(1f)) {
                                    Text("Onayla", fontSize = 11.5.sp)
                                }
                                OutlinedButton(onClick = { repo.resolveExtraTimeRequest(req.id, false) }, modifier = Modifier.weight(1f)) {
                                    Text("Reddet", fontSize = 11.5.sp, color = AlertRed)
                                }
                            }
                        }
                    }
                }
                pendingRewards.forEach { req ->
                    Surface(color = Color(0xFFFFFBEB), border = BorderStroke(1.dp, AmberGold), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("🎁 ${req.rewardTitle} (+${req.bonusMinutes} dk)", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = NavyDeep)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { repo.resolveRewardRequest(req.id, true) }, colors = ButtonDefaults.buttonColors(containerColor = SafeGreenDark), modifier = Modifier.weight(1f)) {
                                    Text("Onayla", fontSize = 11.5.sp)
                                }
                                OutlinedButton(onClick = { repo.resolveRewardRequest(req.id, false) }, modifier = Modifier.weight(1f)) {
                                    Text("Reddet", fontSize = 11.5.sp, color = AlertRed)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Kapat") } }
    )
}

@Composable
private fun QuickCountdownAndMessageDialog(
    state: GuardianUiState,
    repo: GuardianRepository,
    childId: String,
    onDismiss: () -> Unit
) {
    var selectedMin by remember { mutableIntStateOf(15) }
    var endMessage by remember { mutableStateOf(state.countdownEndMessage.ifBlank { "Ekran molası zamanı" }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("⏱ Geri Sayım Sayacı Başlat", fontWeight = FontWeight.Bold, color = NavyDeep) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Süre bitince çocuğa yazılı ve sesli uyarı gönderilir:", fontSize = 12.sp, color = MutedText)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 15, 30, 60).forEach { m ->
                        FilterChip(selected = selectedMin == m, onClick = { selectedMin = m }, label = { Text("$m dk", fontSize = 11.sp) })
                    }
                }
                OutlinedTextField(
                    value = endMessage,
                    onValueChange = { endMessage = it },
                    label = { Text("Süre Bitiş Mesajı (Sesli & Yazılı)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                repo.startRemoteCountdown(selectedMin, state.selectedDeviceId, endMessage.trim())
                onDismiss()
            }) { Text("Başlat ($selectedMin dk)") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("İptal") } }
    )
}

@Composable
private fun VoiceAndTtsMessageDialog(
    state: GuardianUiState,
    repo: GuardianRepository,
    childId: String,
    onDismiss: () -> Unit
) {
    var msgText by remember { mutableStateOf("Dersine odaklanma vakti canım, seni seviyorum.") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("💬 Çocuk Cihazına Sesli Mesaj", fontWeight = FontWeight.Bold, color = NavyDeep) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Yazdığınız mesaj çocuğun cihazında sesli (TTS) olarak okunur:", fontSize = 12.sp, color = MutedText)
                OutlinedTextField(
                    value = msgText,
                    onValueChange = { msgText = it },
                    label = { Text("Mesajınız") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { repo.sendLoudSignal(); onDismiss() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("📢 Yüksek Sesli Süper Sinyal Gönder", fontSize = 12.sp, color = AmberGold.copy(alpha = 1f), fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (msgText.isNotBlank()) repo.sendVoiceAnnouncement(msgText.trim())
                onDismiss()
            }) { Text("Sesli Gönder") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("İptal") } }
    )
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
    val accentColor = if (urgent) AlertRed else Color(0xFFD97706)
    val checkoutBase = OtaUpdateManager.wsToHttpBase(state.serverUrl.ifBlank { "https://gokcekag-evlatguvende.hf.space" })
    val checkoutUrl = "$checkoutBase/checkout?familyCode=${Uri.encode(state.familyCode)}"

    Surface(
        color = if (urgent) Color(0xFFFEF2F2) else Color(0xFFFFF7ED),
        border = BorderStroke(1.5.dp, accentColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Schedule, contentDescription = null, tint = accentColor)
            Text(
                text = if (urgent) "Paketiniz bugün sona eriyor! Kesintisiz koruma için uzatın." else "Paket bitimine ${warning.remainingDays} gün kaldı.",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = NavyDeep,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { openExternalUrl(context, checkoutUrl) },
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Şimdi Yenile", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun UrgentRiskAlertFullScreenDialog(
    alert: RiskAlert,
    isPlayingVoice: Boolean,
    onTogglePlayVoice: () -> Unit,
    onAcknowledge: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF7F1D1D)) {
            Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("🚨", fontSize = 56.sp)
                    StatusPill(alert.severity.label.uppercase(), AlertRed)
                    Text(alert.title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, textAlign = TextAlign.Center)
                    Text("${alert.category} • ${alert.sourceApp} • ${formatTime(alert.timestamp)}", fontSize = 13.sp, color = Color(0xFFFECACA), textAlign = TextAlign.Center)
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.12f)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(alert.detail, fontSize = 15.sp, color = Color.White, modifier = Modifier.padding(16.dp))
                    }
                    if (alert.voiceAudioBase64.isNotBlank()) {
                        Button(
                            onClick = onTogglePlayVoice,
                            colors = ButtonDefaults.buttonColors(containerColor = if (isPlayingVoice) AmberGold else NavyDeep),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                if (isPlayingVoice) "⏹️ Sesli Mesajı Durdur" else "🎙️ Sesli Acil Mesajı Dinle (${alert.voiceDurationSec.coerceAtLeast(1)} sn)",
                                color = if (isPlayingVoice) NavyDeep else AmberGold,
                                fontWeight = FontWeight.Bold
                            )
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
                            Text("Konumu Haritada Göster", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Button(onClick = onAcknowledge, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)) {
                    Text("Okudum / Durumdan Haberdarım", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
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
    var bindToSelectedChild by remember(targetRole) { mutableStateOf(false) }
    val qrChildId = if (!isSecondParent && bindToSelectedChild) state.childId else ""
    val qrChildName = if (!isSecondParent && bindToSelectedChild) state.childName else ""
    val installUrl = remember(state.serverUrl, state.familyCode, qrChildId, qrChildName, targetRole, state.thisDeviceId) {
        QrHelper.buildInstallUrl(state.serverUrl, state.familyCode, qrChildId, qrChildName, targetRole, state.thisDeviceId)
    }
    val qrBitmap = remember(installUrl) { QrHelper.generateQrBitmap(installUrl, 440) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isSecondParent) "2. Veli Cihazı Ekle" else "Çocuk / Cihaz Ekle", fontWeight = FontWeight.Bold) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isSecondParent && state.childId.isNotBlank() && state.children.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = !bindToSelectedChild, onClick = { bindToSelectedChild = false }, label = { Text("Yeni Çocuk", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = bindToSelectedChild, onClick = { bindToSelectedChild = true }, label = { Text("${state.childName} Cihazı", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    }
                }
                if (qrBitmap != null) Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR", modifier = Modifier.size(180.dp))
                Surface(color = Color(0xFFECFEFF), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("AİLE KODU", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TealSecondary)
                        Text(state.familyCode, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
                    }
                }
                OutlinedButton(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "EvlatGüvende Kurulum: $installUrl\nAile Kodu: ${state.familyCode}")
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Paylaş"))
                }, modifier = Modifier.fillMaxWidth()) { Text("Linki & Kodu Paylaş", fontSize = 12.sp) }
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
    val installedName = remember(context) { OtaUpdateManager.currentVersionName(context).ifBlank { "1.0.0" } }
    val installedCode = remember(context) { OtaUpdateManager.currentVersionCode(context) }
    val update = state.availableUpdate
    val isChecking = state.otaCheckStatus == OtaCheckStatus.CHECKING
    var showObtainiumMissingDialog by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🔄 Güncelleme Kontrol Merkezi", fontWeight = FontWeight.Bold, color = NavyPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Kurulu Sürüm: v$installedName (Yapı $installedCode)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
                Text(state.otaCheckMessage.ifBlank { if (update != null) "Yeni sürüm hazır: v${update.versionName} (Yapı ${update.versionCode})" else "Güncel sürüm kullanılıyor." }, fontSize = 12.sp, color = MutedText)
                if (isChecking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (update != null) {
                    Button(onClick = { onDismiss(); repo.openAvailableUpdateDialog() }, colors = ButtonDefaults.buttonColors(containerColor = TealSecondary), modifier = Modifier.fillMaxWidth()) {
                        Text("Uygulama İçi İndir & Kur (Yapı ${update.versionCode})", fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(onClick = { repo.checkForAppUpdate(notifyIfAvailable = true, forceManual = true) }, enabled = !isChecking, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isChecking) "Kontrol Ediliyor..." else "🔍 Şimdi Kontrol Et")
                }
                OutlinedButton(onClick = { repo.broadcastUpdateToDevices() }, enabled = !isChecking, modifier = Modifier.fillMaxWidth()) {
                    Text("📢 Bağlı Cihazlara Güncelleme Bildir", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = {
                        val outcome = OtaUpdateManager.openObtainiumAutoUpdate(context)
                        if (outcome == OtaUpdateManager.ObtainiumLaunchOutcome.NOT_INSTALLED) {
                            showObtainiumMissingDialog = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("🔄 Obtainium ile Otomatik Güncelle", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat") } }
    )

    if (showObtainiumMissingDialog) {
        AlertDialog(
            onDismissRequest = { showObtainiumMissingDialog = false },
            title = { Text("Obtainium Yüklü Değil", fontWeight = FontWeight.Bold, color = NavyPrimary) },
            text = {
                Text(
                    "Otomatik sürüm takibi için cihazınızda Obtainium uygulaması bulunamadı. Obtainium'u resmi sayfasından kurabilir veya en güncel APK dosyasını GitHub Releases üzerinden doğrudan indirebilirsiniz.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showObtainiumMissingDialog = false
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(OtaUpdateManager.OBTAINIUM_WEBSITE_URL))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White)
                ) {
                    Text("Obtainium İndir")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showObtainiumMissingDialog = false }) { Text("Kapat") }
                    TextButton(
                        onClick = {
                            showObtainiumMissingDialog = false
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(OtaUpdateManager.GITHUB_RELEASES_PAGE_URL))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    ) { Text("GitHub'dan APK İndir") }
                }
            }
        )
    }
}
