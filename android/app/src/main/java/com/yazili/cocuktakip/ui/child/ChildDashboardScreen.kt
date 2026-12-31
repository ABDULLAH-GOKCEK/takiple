package com.yazili.cocuktakip.ui.child

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yazili.cocuktakip.R
import com.yazili.cocuktakip.data.EducationalCatalog
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.service.GuardianMonitorService
import com.yazili.cocuktakip.service.GuardianVpnService
import com.yazili.cocuktakip.ui.components.PinVerificationDialog
import com.yazili.cocuktakip.ui.components.ProfileAvatarPickerDialog
import com.yazili.cocuktakip.ui.components.ProfileAvatarView
import com.yazili.cocuktakip.ui.components.StatusPill
import com.yazili.cocuktakip.ui.components.UsageStatisticsCard
import com.yazili.cocuktakip.ui.components.formatTime
import com.yazili.cocuktakip.ui.license.LicenseStatusBanner
import com.yazili.cocuktakip.ui.theme.*
import com.yazili.cocuktakip.util.OtaUpdateManager
import com.yazili.cocuktakip.util.PermissionHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChildDashboardScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenPortal: (EduPortalSite) -> Unit
) {
    var parentAdminUnlocked by remember { mutableStateOf(false) }
    var showParentPinDialog by remember { mutableStateOf(false) }
    var showChildAvatarPicker by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Çocuk uygulamayı arka plana atıp geri döndüğünde Veli Yönetim Konsolu otomatik kilitlenir
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                parentAdminUnlocked = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!parentAdminUnlocked) {
        ChildMinimalGhostScreen(
            state = state,
            onRequestParentLogin = { showParentPinDialog = true },
            onTriggerUpdate = { repo.checkForAppUpdate(notifyIfAvailable = true, forceManual = true) }
        )
    } else {
        ChildParentAdminConsole(
            state = state,
            repo = repo,
            onOpenAvatarPicker = { showChildAvatarPicker = true },
            onOpenPortal = onOpenPortal,
            onTriggerUpdate = { repo.checkForAppUpdate(notifyIfAvailable = true, forceManual = true) },
            onLockConsole = { parentAdminUnlocked = false }
        )
    }

    if (showParentPinDialog) {
        PinVerificationDialog(
            title = "Veli Girişi (Ayarlar & İzinler)",
            expectedPin = state.parentPin,
            onDismiss = { showParentPinDialog = false },
            onVerified = {
                showParentPinDialog = false
                parentAdminUnlocked = true
                repo.grantSetupPermissionGraceWindow(2 * 60_000L)
            }
        )
    }

    if (state.pendingPermissionWizard && !state.initialSetupPermissionsCompleted) {
        PermissionWizardDialog(
            state = state,
            repo = repo,
            onGoToProtectionTab = {
                repo.dismissPermissionWizard()
                showParentPinDialog = true
            },
            onDismiss = { repo.dismissPermissionWizard() }
        )
    }

    if (showChildAvatarPicker && parentAdminUnlocked) {
        ProfileAvatarPickerDialog(
            title = "Profil Görselimi Seç",
            currentEmoji = state.avatarEmoji,
            currentImageUri = state.avatarImageUri,
            onSave = { emoji, imageUri ->
                if (imageUri.isNotBlank()) {
                    repo.setChildAvatarImageUri(state.childId, imageUri)
                } else {
                    repo.setChildAvatarEmoji(state.childId, emoji)
                }
            },
            onDismiss = { showChildAvatarPicker = false }
        )
    }
}

@Composable
fun UnifiedChildProtectionScreen(
    state: GuardianUiState,
    lockedMode: Boolean,
    lockReason: String = "",
    onRequestParentLogin: () -> Unit = {},
    onUnlockWithPin: (String) -> Boolean = { false },
    onSos: () -> Unit = {},
    onRequestExtraTime: (() -> Unit)? = null,
    onTriggerUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    val protectionOn = state.isProtectionActive && !state.isManualUnlocked
    var pinInput by remember(lockedMode) { mutableStateOf("") }
    var pinError by remember(lockedMode) { mutableStateOf(false) }
    var sosConfirmPending by remember(lockedMode) { mutableStateOf(false) }
    var sosNoticeText by remember(lockedMode) { mutableStateOf("") }
    val openedAtMs = remember(lockedMode) { android.os.SystemClock.elapsedRealtime() }

    LaunchedEffect(sosConfirmPending) {
        if (sosConfirmPending) {
            kotlinx.coroutines.delay(5000L)
            sosConfirmPending = false
        }
    }

    val appLogoBitmap = remember(context) {
        runCatching {
            val drw = AppCompatResources.getDrawable(context, R.mipmap.ic_launcher_round)
                ?: AppCompatResources.getDrawable(context, R.mipmap.ic_launcher)
                ?: context.packageManager.getApplicationIcon(context.packageName)
            drw.toBitmap(256, 256).asImageBitmap()
        }.getOrNull()
    }

    Surface(
        color = Color(0xFFF6FBF9),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(modifier = Modifier.fillMaxSize().imePadding()) {
            // Sağ üstte kalıcı "Veli Girişi (PIN)" butonu -> sunucusuz yerel Veli Yönetimini açar
            if (!lockedMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopEnd)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color(state.activeScheduleActivity.colorHex).copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color(state.activeScheduleActivity.colorHex)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "🕒 ${state.activeScheduleActivity.label}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = NavyPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                    Button(
                        onClick = onRequestParentLogin,
                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Veli Girişi (PIN)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(
                    width = if (lockedMode) 1.5.dp else 1.dp,
                    color = if (lockedMode) AlertRed.copy(alpha = 0.45f) else BorderSubtle
                ),
                shape = RoundedCornerShape(24.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = Color.White,
                        shape = CircleShape,
                        border = BorderStroke(
                            2.5.dp,
                            when {
                                lockedMode -> AlertRed.copy(alpha = 0.7f)
                                protectionOn -> SafeGreen.copy(alpha = 0.6f)
                                else -> TealSecondary.copy(alpha = 0.6f)
                            }
                        ),
                        shadowElevation = 4.dp,
                        modifier = Modifier.size(86.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(4.dp)) {
                            if (appLogoBitmap != null) {
                                Image(
                                    bitmap = appLogoBitmap,
                                    contentDescription = "EvlatGüvende Logosu",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.VerifiedUser,
                                    contentDescription = "EvlatGüvende Logosu",
                                    tint = if (lockedMode) AlertRed else if (protectionOn) SafeGreen else NavyPrimary,
                                    modifier = Modifier.size(42.dp)
                                )
                            }
                        }
                    }

                    val installedVersion = remember(context) { OtaUpdateManager.currentVersionName(context).ifBlank { "1.0.0" } }
                    Text(
                        text = "EvlatGüvende • v$installedVersion",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = NavyPrimary
                    )

                    StatusPill(
                        text = when {
                            lockedMode -> "🔒 Ekran Kilitli"
                            !protectionOn -> "✅ Serbest Mod (Kullanıma Açık)"
                            else -> "🛡️ ${state.activeScheduleActivity.label} · Kalan ${state.remainingMinutes} dk"
                        },
                        bgColor = when {
                            lockedMode -> AlertRed
                            !protectionOn -> TealSecondary
                            else -> Color(state.activeScheduleActivity.colorHex)
                        },
                        textColor = Color.White
                    )

                    if (lockedMode) {
                        Surface(
                            color = Color(0xFFFEF2F2),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = lockReason.ifBlank { "Ekran molası zamanı." },
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = NavyPrimary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }

                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(6); pinError = false },
                            label = { Text("Veli PIN veya Kurtarma Kodu") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            isError = pinError,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (pinError) {
                            Text("Hatalı Veli PIN kodu.", fontSize = 11.5.sp, color = AlertRed, fontWeight = FontWeight.SemiBold)
                        }

                        Button(
                            onClick = { if (!onUnlockWithPin(pinInput)) pinError = true },
                            colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Veli PIN ile Kilidi Aç", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }

                        if (onRequestExtraTime != null) {
                            var extraTimeSent by remember(lockedMode) { mutableStateOf(false) }
                            OutlinedButton(
                                onClick = {
                                    if (!extraTimeSent) {
                                        extraTimeSent = true
                                        onRequestExtraTime()
                                    }
                                },
                                enabled = !extraTimeSent,
                                border = BorderStroke(1.dp, TealSecondary),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Text(
                                    if (extraTimeSent) "✅ +15 dk Talebi Veliye İletildi" else "⏳ Veliden +15 dk Ek Süre İste",
                                    color = TealSecondary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        val sosNowMs by produceState(initialValue = System.currentTimeMillis(), state.sosCooldownUntilMs) {
                            value = System.currentTimeMillis()
                            while (value < state.sosCooldownUntilMs) {
                                kotlinx.coroutines.delay(1000L)
                                value = System.currentTimeMillis()
                            }
                        }
                        val sosCooldownSecLeft = ((state.sosCooldownUntilMs - sosNowMs) / 1000L).toInt().coerceAtLeast(0)
                        val sosDisabled = state.sosRecordingActive || sosCooldownSecLeft > 0
                        OutlinedButton(
                            onClick = {
                                if (sosDisabled) return@OutlinedButton
                                if (android.os.SystemClock.elapsedRealtime() - openedAtMs < 2000L) return@OutlinedButton
                                if (!sosConfirmPending) {
                                    sosConfirmPending = true
                                    sosNoticeText = "Gerçek acil durumsa sesli SOS için tekrar dokunun"
                                } else {
                                    sosConfirmPending = false
                                    sosNoticeText = "Sesli acil durum mesajı veliye gönderiliyor"
                                    onSos()
                                }
                            },
                            enabled = !sosDisabled,
                            border = BorderStroke(1.dp, if (sosConfirmPending) AmberGold else AlertRed),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (sosConfirmPending) Color(0xFFFEF3C7) else Color.White,
                                contentColor = if (sosConfirmPending) Color(0xFF92400E) else AlertRed
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Text(
                                when {
                                    state.sosRecordingActive -> "🎙️ Acil Sesli Mesaj Kaydediliyor..."
                                    sosCooldownSecLeft > 0 -> "⏳ SOS Bekleme (%02d:%02d)".format(sosCooldownSecLeft / 60, sosCooldownSecLeft % 60)
                                    sosConfirmPending -> "⚠️ Onaylamak İçin Tekrar Dokunun"
                                    else -> "🚨 Acil Durumda Veliye Seslen"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        if (sosNoticeText.isNotBlank()) {
                            Text(sosNoticeText, fontSize = 11.sp, color = Color(0xFF92400E), textAlign = TextAlign.Center)
                        }
                    } else {
                        Text(
                            text = "Cihaz şu an kullanıma açık ve arka planda güvenle korunmaktadır.",
                            fontSize = 12.5.sp,
                            color = MutedText,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        Button(
                            onClick = {
                                runCatching {
                                    val home = Intent(Intent.ACTION_MAIN).apply {
                                        addCategory(Intent.CATEGORY_HOME)
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                    context.startActivity(home)
                                    (context as? Activity)?.moveTaskToBack(true)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SafeGreen, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Default.Home, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Ana Ekrana Geç (Cihazı Kullan)", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }

                        OutlinedButton(
                            onClick = onRequestParentLogin,
                            border = BorderStroke(1.dp, NavyPrimary.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, tint = NavyPrimary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Veli Ayarları & İzinler (PIN)", color = NavyPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }

                    state.availableUpdate?.let { update ->
                        OutlinedButton(
                            onClick = onTriggerUpdate,
                            border = BorderStroke(1.dp, AmberGold),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = Color(0xFFB45309),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Güncelleme Mevcut (v${update.versionName})",
                                color = Color(0xFFB45309),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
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
private fun ChildLocalAppRulesTab(
    state: GuardianUiState,
    repo: GuardianRepository,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    val filtered = remember(state.appRules, query) {
        val q = query.trim()
        if (q.isBlank()) state.appRules
        else state.appRules.filter { it.appName.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true) }
    }
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Uygulama ara...", fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { feedback = repo.setAllAppsBlocked(false).second },
                colors = ButtonDefaults.buttonColors(containerColor = SafeGreen, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(38.dp)
            ) { Text("Tümünü Aç", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = { feedback = repo.setAllAppsBlocked(true).second },
                colors = ButtonDefaults.buttonColors(containerColor = AlertRed, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(38.dp)
            ) { Text("Tümünü Kapat", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
        }
        feedback?.let { msg ->
            Text("✅ $msg", fontSize = 11.sp, color = SafeGreen, fontWeight = FontWeight.SemiBold)
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered, key = { it.packageName }) { rule ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.appName, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = NavyPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (rule.isBlocked) "Kalıcı Yasaklı" else "Serbest Zaman Açık · Bugün ${rule.usedMinutesToday} dk",
                                fontSize = 10.5.sp,
                                color = if (rule.isBlocked) AlertRed else MutedText
                            )
                        }
                        Switch(
                            checked = !rule.isBlocked,
                            onCheckedChange = { repo.toggleAppBlocked(rule.packageName) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChildMinimalGhostScreen(
    state: GuardianUiState,
    onRequestParentLogin: () -> Unit,
    onTriggerUpdate: () -> Unit
) {
    UnifiedChildProtectionScreen(
        state = state,
        lockedMode = false,
        onRequestParentLogin = onRequestParentLogin,
        onTriggerUpdate = onTriggerUpdate
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChildParentAdminConsole(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenAvatarPicker: () -> Unit,
    onOpenPortal: (EduPortalSite) -> Unit,
    onTriggerUpdate: () -> Unit,
    onLockConsole: () -> Unit
) {
    val context = LocalContext.current
    val installedName = remember(context) { OtaUpdateManager.currentVersionName(context).ifBlank { "1.2.1" } }
    val installedCode = remember(context) { OtaUpdateManager.currentVersionCode(context) }
    var selectedLocalTab by remember { mutableIntStateOf(0) } // 0: Haftalık Program & 90 Dk, 1: Uygulama İzinleri, 2: Sistem & Güncelleme
    var showChildAlertsDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color(0xFFF6FBF9),
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.clickable { onOpenAvatarPicker() }
                    ) {
                        ProfileAvatarView(
                            emoji = state.avatarEmoji,
                            imageUri = state.avatarImageUri,
                            size = 34.dp,
                            borderColor = Color.White
                        )
                        Column {
                            Text(
                                "Yerel Veli Yönetimi",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${state.childName.ifBlank { "Çocuk" }} • v$installedName (#$installedCode)",
                                fontSize = 11.sp,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showChildAlertsDialog = true }) {
                        BadgedBox(badge = { if (state.riskAlerts.isNotEmpty()) Badge { Text("${state.riskAlerts.size}") } }) {
                            Icon(Icons.Default.Notifications, contentDescription = "Bildirimler", tint = Color.White)
                        }
                    }
                    TextButton(onClick = onLockConsole) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Kapat", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NavyPrimary,
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 3 Sekmeli Çift Yönetim Çubuğu: Haftalık Program & 90 Dk | Uygulamalar | İzin & Güncelleme
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to "📅 Program & 90 Dk",
                    1 to "📱 Uygulamalar",
                    2 to "🛡️ İzinler"
                ).forEach { (idx, title) ->
                    val sel = selectedLocalTab == idx
                    Surface(
                        color = if (sel) NavyPrimary else Color.White,
                        border = BorderStroke(1.dp, if (sel) NavyPrimary else BorderSubtle),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).clickable { selectedLocalTab = idx }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                            Text(
                                text = title,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sel) Color.White else NavyPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            when (selectedLocalTab) {
                0 -> com.yazili.cocuktakip.ui.components.UnifiedWeeklyScheduleGridSection(
                    state = state,
                    repo = repo,
                    modifier = Modifier.weight(1f)
                )
                1 -> ChildLocalAppRulesTab(
                    state = state,
                    repo = repo,
                    modifier = Modifier.weight(1f)
                )
                else -> {
                    Surface(
                        color = Color.White,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                LicenseStatusBanner(repo = repo, onClick = {})
                                Text(
                                    text = if (state.serverConnected) "Bağlantı Aktif • ${state.thisDeviceName}" else "Çevrimdışı / Yerel LWW Kayıt",
                                    fontSize = 11.sp,
                                    color = MutedText
                                )
                            }
                            OutlinedButton(
                                onClick = onTriggerUpdate,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(14.dp), tint = if (state.availableUpdate != null) AmberGold else NavyPrimary)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    if (state.availableUpdate != null) "Güncelle" else "Güncelleme",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyPrimary
                                )
                            }
                        }
                    }
                    ChildProtectionTab(state, repo)
                }
            }
        }
    }

    if (showChildAlertsDialog) {
        AlertDialog(
            onDismissRequest = { showChildAlertsDialog = false },
            title = { Text("🔔 Cihaz Bildirimleri", fontWeight = FontWeight.Bold, color = NavyPrimary) },
            text = {
                Column(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.riskAlerts.isEmpty()) {
                        Text("Kayıtlı bildirim yok.", fontSize = 12.sp, color = MutedText)
                    } else {
                        OutlinedButton(
                            onClick = { repo.clearAllRiskAlerts() },
                            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth().height(34.dp)
                        ) {
                            Text("🗑️ Tümünü Temizle (${state.riskAlerts.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AlertRed)
                        }
                        state.riskAlerts.take(10).forEach { al ->
                            Surface(color = Color(0xFFF8FAFC), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(al.title, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(formatTime(al.timestamp), fontSize = 10.sp, color = MutedText)
                                    }
                                    TextButton(onClick = { repo.deleteRiskAlert(al.id) }) {
                                        Text("Sil", fontSize = 11.sp, color = AlertRed)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showChildAlertsDialog = false }) { Text("Kapat") } }
        )
    }
}

@Composable
private fun PermissionWizardDialog(
    state: GuardianUiState,
    repo: GuardianRepository,
    onGoToProtectionTab: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val perms = state.permissions

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        repo.refreshPermissions()
        GuardianMonitorService.start(context)
    }
    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) GuardianVpnService.start(context)
        repo.refreshPermissions()
    }
    val adminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { repo.refreshPermissions() }

    val completedCount = listOf(
        perms.locationGranted && perms.recordAudioGranted,
        perms.usageStatsGranted,
        perms.overlayGranted,
        perms.deviceAdminEnabled,
        perms.accessibilityEnabled,
        perms.notificationListenerEnabled,
        perms.vpnPrepared
    ).count { it }

    var disclosureAccepted by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zorunlu Koruma İzinleri ($completedCount/7)", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Veli kodu (${state.familyCode}) ile cihaz aktifleştirildi. EvlatGüvende'nin tam çalışması ve izinsiz kaldırılamaması için sıradaki ayarları onaylayın:",
                    fontSize = 12.sp
                )
                LinearProgressIndicator(progress = { completedCount / 7f }, modifier = Modifier.fillMaxWidth())

                // Mağaza politikaları (Galaxy Store / AppGallery / Google Play) için Açık Rıza (Prominent Disclosure)
                Surface(
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("🛡️ Veri Kullanımı ve Açık Rıza Bildirimi", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, color = NavyPrimary)
                        Text(
                            "• Erişilebilirlik Servisi: Ders/Okul modunda engelli uygulamaları ve zararlı web alan adlarını durdurmak için kullanılır.\n" +
                                "• Konum (Arka Plan): Sadece eşleşmiş velinin harita ve güvenli bölge takibi yapabilmesi için iletilir.\n" +
                                "• Kullanım İstatistikleri & Bildirimler: Süre limiti ve risk uyarısı içindir; veriler asla reklama/3. kişilere satılmaz.",
                            fontSize = 10.5.sp,
                            color = MutedText,
                            lineHeight = 14.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { disclosureAccepted = !disclosureAccepted }
                        ) {
                            Checkbox(checked = disclosureAccepted, onCheckedChange = { disclosureAccepted = it })
                            Text("Açık Rıza ve KVKK metnini okudum, onaylıyorum", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = NavyPrimary, modifier = Modifier.weight(1f))
                        }
                        TextButton(
                            onClick = {
                                val base = OtaUpdateManager.wsToHttpBase(state.serverUrl.ifBlank { "https://gokcekag-evlatguvende.hf.space" })
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$base/privacy")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Gizlilik Politikasını İncele (/privacy) ↗", fontSize = 10.5.sp, color = TealSecondary, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (!disclosureAccepted && completedCount < 7) {
                    Text("⚠️ İzin adımlarını başlatmak için yukarıdaki Açık Rıza kutusunu işaretleyin.", fontSize = 11.sp, color = Color(0xFFB45309), fontWeight = FontWeight.SemiBold)
                }

                if (!perms.locationGranted || !perms.recordAudioGranted || !perms.postNotificationsGranted) {
                    Button(
                        onClick = {
                            val reqs = mutableListOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.RECORD_AUDIO
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                reqs.add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            repo.grantSetupPermissionGraceWindow()
                            runtimePermLauncher.launch(reqs.toTypedArray())
                        },
                        enabled = disclosureAccepted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("1. Konum, Mikrofon ve Bildirim İzni Ver") }
                } else if (!perms.deviceAdminEnabled) {
                    Button(
                        onClick = {
                            repo.grantSetupPermissionGraceWindow()
                            adminLauncher.launch(PermissionHelper.createDeviceAdminIntent(context))
                        },
                        enabled = disclosureAccepted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("2. Cihaz Yöneticisi (Kaldırma Koruması) Aç") }
                } else if (!perms.overlayGranted) {
                    Button(
                        onClick = {
                            repo.grantSetupPermissionGraceWindow()
                            PermissionHelper.openOverlaySettings(context)
                        },
                        enabled = disclosureAccepted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("3. Ekran Üstü Kilit İznini Aç") }
                } else if (!perms.usageStatsGranted) {
                    Button(
                        onClick = {
                            repo.grantSetupPermissionGraceWindow()
                            PermissionHelper.openUsageStatsSettings(context)
                        },
                        enabled = disclosureAccepted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("4. Uygulama Kullanım İznini Aç") }
                } else if (!perms.accessibilityEnabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Surface(
                            color = Color(0xFFFFFBEB),
                            border = BorderStroke(1.dp, AmberGold),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Android 13+ Kısıtlı Ayar Kılavuzu: Erişilebilirlik anahtarı gri/kilitliyse önce 1. Adım butonuna basıp sağ üst (⋮) menüden 'Kısıtlı ayarlara izin ver' onaylayın, ardından 2. Adım ile servisi açın.",
                                fontSize = 10.5.sp,
                                color = Color(0xFF92400E),
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                repo.grantSetupPermissionGraceWindow()
                                PermissionHelper.openAppDetailsSettings(context)
                            },
                            enabled = disclosureAccepted,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("1. Adım: Uygulama Bilgisi (⋮ Kısıtlı Ayar İzni)", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                    Button(
                        onClick = {
                            repo.grantSetupPermissionGraceWindow()
                            PermissionHelper.openAccessibilitySettings(context)
                        },
                        enabled = disclosureAccepted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "2. Adım: Erişilebilirlik Koruma Servisini Aç" else "5. Erişilebilirlik Koruma Servisini Aç") }
                } else if (!perms.notificationListenerEnabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = {
                                repo.grantSetupPermissionGraceWindow()
                                PermissionHelper.openAppDetailsSettings(context)
                            },
                            enabled = disclosureAccepted,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Kilitliyse: Uygulama Bilgisi (⋮ Kısıtlı Ayar İzni)", fontSize = 11.sp) }
                    }
                    Button(
                        onClick = {
                            repo.grantSetupPermissionGraceWindow()
                            PermissionHelper.openNotificationListenerSettings(context)
                        },
                        enabled = disclosureAccepted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("6. Bildirim Analiz İznini Aç") }
                } else if (!perms.vpnPrepared) {
                    Button(
                        onClick = {
                            repo.grantSetupPermissionGraceWindow()
                            val prep = VpnService.prepare(context)
                            if (prep != null) vpnLauncher.launch(prep) else {
                                GuardianVpnService.start(context)
                                repo.refreshPermissions()
                            }
                        },
                        enabled = disclosureAccepted,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("7. Güvenli İnternet VPN Filtresini Aç") }
                } else {
                    Text("Harika! Tüm koruma izinleri eksiksiz etkinleştirildi.", color = SafeGreen, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onGoToProtectionTab) { Text("Tüm İzin Listesi") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        }
    )
}

@Composable
private fun ChildHomeTab(
    state: GuardianUiState,
    repo: GuardianRepository,
    onGoToDevelopment: () -> Unit,
    onGoToHomeworkCoach: () -> Unit,
    onGoToGoals: () -> Unit,
    onOpenMaarifReading: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF6FBF9))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.sosRecordingActive) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)),
                border = BorderStroke(1.dp, AlertRed),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "🎙️ Acil sesli mesaj kaydedilip veliye gönderiliyor...",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        color = AlertRed,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        if (state.countdownEndMs > 0L) {
            val childCdNowMs by produceState(initialValue = System.currentTimeMillis(), state.countdownEndMs) {
                value = System.currentTimeMillis()
                while (value < state.countdownEndMs) {
                    kotlinx.coroutines.delay(1000L)
                    value = System.currentTimeMillis()
                }
            }
            val activeCdSec = ((state.countdownEndMs - childCdNowMs) / 1000L).toInt().coerceAtLeast(0)
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)), border = BorderStroke(1.dp, AlertRed), shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val m = activeCdSec / 60
                    val s = activeCdSec % 60
                    Text("⏳ Süre Sonu Kilit: %02d:%02d kaldı".format(m, s), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = AlertRed)
                    StatusPill("CANLI", AlertRed)
                }
            }
        }
        if (state.isManualUnlocked || !state.isProtectionActive) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFECFDF5)),
                border = BorderStroke(1.dp, Color(0xFF6EE7B7)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    "🔓 Veli Serbest Zamanı Aktif! Tüm uygulamalar şu an serbest.",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF047857)
                )
            }
        }
        if (state.eyeRestReminderVisible) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFBEB)), shape = RoundedCornerShape(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("👀 20-20-20 Göz Molası: 20 sn uzağa bak!", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NavyPrimary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { repo.dismissEyeRestReminder() }) { Text("Tamam ✓", fontSize = 11.sp) }
                }
            }
        }

        if (state.voiceState.active || state.voiceState.lastAnnouncement.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2FE)), shape = RoundedCornerShape(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = NavyPrimary, modifier = Modifier.size(20.dp))
                    Text(
                        if (state.voiceState.active) "Veli ile Canlı Sesli Bağlantı Aktif"
                        else "Veli Mesajı: “${state.voiceState.lastAnnouncement}”",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = NavyPrimary
                    )
                }
            }
        }

        // 1. Pastel Pedagojik Kalan Ekran Süresi Kartı (Tek bakışta net bilgi)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFECFDF5)),
            border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val cardSec = if (state.countdownEndMs > 0L) state.countdownRemainingSeconds else state.liveRemainingSeconds
                    val cardClock = if (cardSec >= 3600) "%d:%02d:%02d".format(cardSec / 3600, (cardSec % 3600) / 60, cardSec % 60) else "%02d:%02d".format(cardSec / 60, cardSec % 60)
                    Column {
                        Text("Kalan Ekran Süren", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Color(0xFF065F46))
                        Text(
                            "$cardClock kaldı",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (cardSec <= 60 && state.isProtectionActive) AlertRed else Color(0xFF0F766E)
                        )
                    }
                    StatusPill(
                        text = if (state.isManualUnlocked || !state.isProtectionActive) "SERBEST" else if (state.studyModeActive) "DERS MODU" else if (state.isDeviceLocked) "KİLİTLİ" else "AKTİF",
                        bgColor = if (state.isManualUnlocked || !state.isProtectionActive) Color(0xFF059669) else if (state.isDeviceLocked) AlertRed else if (state.studyModeActive) AmberGold else Color(0xFF0D9488)
                    )
                }
                val total = (state.dailyLimitMinutes + state.bonusMinutesToday).coerceAtLeast(1)
                LinearProgressIndicator(
                    progress = { (state.usedMinutesToday.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(7.dp),
                    color = Color(0xFF0D9488),
                    trackColor = Color(0xFFD1FAE5)
                )
                Text("Kullanılan: ${state.usedMinutesToday} dk / Toplam: $total dk (+${state.bonusMinutesToday} dk ödül)", fontSize = 11.sp, color = Color(0xFF065F46))
            }
        }

        // 2.5 Günlük & Haftalık Planım (Kompakt Tek Ekran)
        com.yazili.cocuktakip.ui.components.DailyAndWeeklyPlanOverviewCard(
            dailyRoutine = state.dailyRoutine,
            weeklySchedules = state.weeklySchedules,
            schoolTimetable = state.schoolTimetable,
            title = "📅 Günlük & Haftalık Planım",
            onEditClick = onGoToDevelopment
        )

        // 3. Yumuşak Hızlı Aksiyonlar (Tek bakışta ferah 2'li satır + Kompakt SOS)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = onOpenMaarifReading,
                modifier = Modifier.weight(1f).height(46.dp),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFFE0F2FE),
                    contentColor = NavyPrimary
                )
            ) {
                Text("📘 Maarif (+5 dk)", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = onGoToHomeworkCoach,
                modifier = Modifier.weight(1f).height(46.dp),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFFCCFBF1),
                    contentColor = Color(0xFF0F766E)
                )
            ) {
                Text("📷 Ödev Lens", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onGoToDevelopment,
                modifier = Modifier.weight(1f).height(42.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color(0xFF99F6E4)),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text("🎓 Eğitim", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF0F766E), maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onGoToGoals,
                modifier = Modifier.weight(1f).height(42.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text("🎯 Hedefler", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF92400E), maxLines = 1, softWrap = false)
            }
            val homeSosNowMs by produceState(initialValue = System.currentTimeMillis(), state.sosCooldownUntilMs) {
                value = System.currentTimeMillis()
                while (value < state.sosCooldownUntilMs) {
                    kotlinx.coroutines.delay(1000L)
                    value = System.currentTimeMillis()
                }
            }
            val homeSosLeftSec = ((state.sosCooldownUntilMs - homeSosNowMs) / 1000L).toInt().coerceAtLeast(0)
            Button(
                onClick = { repo.sendChildSos() },
                enabled = !state.sosRecordingActive && homeSosLeftSec <= 0,
                modifier = Modifier.weight(0.95f).height(42.dp),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
            ) {
                Text(
                    when {
                        state.sosRecordingActive -> "🎙️ Kayıt"
                        homeSosLeftSec > 0 -> "⏳ %02d:%02d".format(homeSosLeftSec / 60, homeSosLeftSec % 60)
                        else -> "🆘 SOS"
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        // Acil Çağrı Geldi — PARENT_LOCATION kartı + Konumu Haritada Aç butonu
        val latestParentLoc = state.parentLocations.firstOrNull()
        if (latestParentLoc != null) {
            val context = LocalContext.current
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)),
                border = BorderStroke(1.dp, AlertRed),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("🆘 Acil Çağrı Geldi", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = AlertRed)
                    Text(
                        "📍 ${latestParentLoc.parentTitle}: ${latestParentLoc.addressLabel} (${formatTime(latestParentLoc.timestamp)})",
                        fontSize = 12.sp,
                        color = NavyPrimary
                    )
                    Button(
                        onClick = {
                            val uri = Uri.parse("geo:${latestParentLoc.latitude},${latestParentLoc.longitude}?q=${latestParentLoc.latitude},${latestParentLoc.longitude}(${Uri.encode(latestParentLoc.parentTitle)})")
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AlertRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Konumu Haritada Aç", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChildDevelopmentTab(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenPortal: (EduPortalSite) -> Unit
) {
    var selectedCategory by remember { mutableStateOf<EduCategory?>(null) }
    val sites = remember(state.childAgeGroup, selectedCategory) {
        val ageSites = EducationalCatalog.forAgeGroup(state.childAgeGroup)
        if (selectedCategory == null) ageSites else ageSites.filter { it.category == selectedCategory }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Güvenli Eğitim & Gelişim Dünyası", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = NavyPrimary)
        if (state.schoolTimetable.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0FDFA)), border = BorderStroke(1.dp, TealSecondary.copy(alpha = 0.35f)), shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("📚 Haftalık Ders Programım (${state.schoolTimetable.size} Ders)", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NavyPrimary)
                    val days = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
                    state.schoolTimetable.take(4).forEach { c ->
                        Text("${days.getOrElse(c.dayOfWeek - 1) { "Gün" }} ${c.timeRange} • ${c.subject}", fontSize = 11.sp, color = MutedText)
                    }
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("Tümü", fontSize = 11.sp) }) }
            items(EduCategory.entries) { cat ->
                FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat.label, fontSize = 11.sp) })
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sites, key = { it.id }) { site ->
                val isRewarded = repo.isRewardedSite(site.domain)
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(site.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            StatusPill(
                                text = if (isRewarded) "🏆 30dk=+10dk" else site.badge,
                                bgColor = if (isRewarded) AmberGold else NavyPrimary,
                                textColor = if (isRewarded) Color.Black else Color.White
                            )
                        }
                        Text(site.description, fontSize = 12.sp, color = MutedText)
                        Button(
                            onClick = { onOpenPortal(site) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = TealSecondary)
                        ) { Text("Güvenli Tarayıcıda Aç", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChildRewardsTab(state: GuardianUiState, repo: GuardianRepository) {
    var subTab by remember { mutableIntStateOf(0) } // 0: Ödül Mağazası, 1: Hedeflerim, 2: Grafik & Geçmiş
    var goalCategory by remember { mutableStateOf("Kitap Okuma") }
    var goalTitle by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = NavyPrimary), shape = RoundedCornerShape(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Biriken Yıldızlarım", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                    Text("⭐ ${state.totalStars} Yıldız", color = AmberGold, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                }
                Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = AmberGold, modifier = Modifier.size(36.dp))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("Ödül Mağazası", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
            FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("Hedeflerim (${state.childGoals.size})", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
            FilterChip(selected = subTab == 2, onClick = { subTab = 2 }, label = { Text("İstatistik", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
        }

        if (subTab == 0) {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.rewardItems, key = { it.id }) { item ->
                    val canAfford = state.totalStars >= item.costStars
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(item.description, fontSize = 11.sp, color = MutedText)
                            }
                            Button(onClick = { repo.requestRewardRedemption(item) }, enabled = canAfford) {
                                Text("${item.costStars} ⭐", fontSize = 12.sp)
                            }
                        }
                    }
                }
                items(state.rewardRequests, key = { "req_${it.id}" }) { req ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(req.rewardTitle, fontSize = 12.sp)
                            StatusPill(req.status.label, when (req.status) {
                                RewardStatus.PENDING -> AmberGold
                                RewardStatus.APPROVED -> SafeGreen
                                RewardStatus.REJECTED -> AlertRed
                            })
                        }
                    }
                }
            }
        } else if (subTab == 1) {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("🎯 Yeni Kişisel Hedef Belirle", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf("Kitap Okuma", "Ders Çalışma", "Ev İşlerine Yardım")) { cat ->
                                    FilterChip(selected = goalCategory == cat, onClick = { goalCategory = cat }, label = { Text(cat, fontSize = 11.sp) })
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = goalTitle,
                                    onValueChange = { goalTitle = it },
                                    label = { Text("Örn: 20 sayfa kitap bitir") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(onClick = {
                                    if (goalTitle.isNotBlank()) {
                                        repo.addChildGoal(goalCategory, goalTitle, 30, 15)
                                        goalTitle = ""
                                    }
                                }) { Text("Ekle") }
                            }
                        }
                    }
                }
                items(state.childGoals, key = { "cgoal_${it.id}" }) { g ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${g.category}: ${g.title}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
                                Text("Ödül talebi: +${g.requestedRewardMinutes} dk", fontSize = 11.sp, color = MutedText)
                            }
                            if (g.completedAt == 0L) {
                                Button(
                                    onClick = { repo.completeChildGoal(g.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = SafeGreen),
                                    contentPadding = PaddingValues(horizontal = 10.dp)
                                ) { Text("Tamamladım", fontSize = 11.sp) }
                            } else {
                                StatusPill(
                                    text = when (g.status) {
                                        RewardStatus.PENDING -> "Onay Bekliyor"
                                        RewardStatus.APPROVED -> "+${g.requestedRewardMinutes}dk Onaylı"
                                        RewardStatus.REJECTED -> "Reddedildi"
                                    },
                                    bgColor = when (g.status) {
                                        RewardStatus.PENDING -> AmberGold
                                        RewardStatus.APPROVED -> SafeGreen
                                        RewardStatus.REJECTED -> AlertRed
                                    }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { UsageStatisticsCard(state) }
                items(state.autoRewardLogs, key = { it.id }) { log ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${log.sourceTitle} (${formatTime(log.timestamp)})", fontSize = 12.sp)
                            StatusPill("+${log.bonusMinutesGranted} dk", SafeGreen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChildProtectionTab(state: GuardianUiState, repo: GuardianRepository) {
    val context = LocalContext.current
    val perms = state.permissions
    var pinAction by remember { mutableStateOf<String?>(null) }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        repo.refreshPermissions()
        GuardianMonitorService.start(context)
    }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            GuardianVpnService.start(context)
        }
        repo.refreshPermissions()
    }

    val adminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { repo.refreshPermissions() }

    LaunchedEffect(Unit) { repo.refreshPermissions() }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF6FF)), shape = RoundedCornerShape(14.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("PIN Korumalı Cihaz Güvenliği", fontWeight = FontWeight.Bold, color = NavyPrimary, fontSize = 14.sp)
                    StatusPill(
                        text = if (repo.isTamperProtectedNow()) "KİLİT KORUMALI" else "BAKIM AÇIK",
                        bgColor = if (repo.isTamperProtectedNow()) SafeGreen else AmberGold
                    )
                }
                Text("Bu cihaz (${state.thisDeviceName}) Veli Kodu (${state.familyCode}) ile korunur.", fontSize = 11.sp, color = MutedText)
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (!perms.accessibilityEnabled || !perms.notificationListenerEnabled)) {
                item {
                    OutlinedButton(onClick = { PermissionHelper.openAppDetailsSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Android 13+: Kısıtlı Ayarlara İzin Ver", fontSize = 11.sp)
                    }
                }
            }
            item {
                Button(
                    onClick = {
                        val list = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) list.add(Manifest.permission.POST_NOTIFICATIONS)
                        runtimePermLauncher.launch(list.toTypedArray())
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Konum, Mikrofon ve Bildirim İzni Ver", fontSize = 12.sp) }
            }
            item { PermissionRow("Kullanım İstatistikleri", perms.usageStatsGranted) { PermissionHelper.openUsageStatsSettings(context) } }
            item { PermissionRow("Ekran Üstü Kilit (Overlay)", perms.overlayGranted) { PermissionHelper.openOverlaySettings(context) } }
            item { PermissionRow("Erişilebilirlik Koruması", perms.accessibilityEnabled) { PermissionHelper.openAccessibilitySettings(context) } }
            item { PermissionRow("Bildirim Risk Analizi", perms.notificationListenerEnabled) { PermissionHelper.openNotificationListenerSettings(context) } }
            item { PermissionRow("Cihaz Yöneticisi (Kaldırma Koruması)", perms.deviceAdminEnabled) { adminLauncher.launch(PermissionHelper.createDeviceAdminIntent(context)) } }
            item {
                PermissionRow("Güvenli İnternet VPN", perms.vpnPrepared) {
                    val prepare = VpnService.prepare(context)
                    if (prepare != null) vpnLauncher.launch(prepare) else {
                        GuardianVpnService.start(context)
                        repo.refreshPermissions()
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = { pinAction = "PAUSE" },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)
            ) { Text("PIN: Korumayı Durdur", fontWeight = FontWeight.Bold, fontSize = 10.sp) }
            Button(
                onClick = { pinAction = "MAINTENANCE" },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold)
            ) { Text("PIN: 2 Dk İzin", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 10.sp) }
            OutlinedButton(
                onClick = { pinAction = "RESET" },
                modifier = Modifier.weight(1f)
            ) { Text("PIN: Sıfırla", color = AlertRed, fontSize = 10.sp) }
        }
    }

    pinAction?.let { action ->
        PinVerificationDialog(
            title = when (action) {
                "RESET" -> "Kurulumu Sıfırla (Veli PIN)"
                "PAUSE" -> "Korumayı Devre Dışı Bırak (Veli PIN)"
                else -> "Bakım / Ayar İzni (Veli PIN)"
            },
            expectedPin = state.parentPin,
            onDismiss = { pinAction = null },
            onVerified = {
                pinAction = null
                when (action) {
                    "RESET" -> repo.resetSetupWithPin(state.parentPin)
                    "PAUSE" -> repo.unlockByParentPin(state.parentPin)
                    else -> repo.unlockTamperWithPin(state.parentPin)
                }
            }
        )
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, onEnable: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, BorderSubtle), shape = RoundedCornerShape(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (granted) StatusPill("Aktif ✓", SafeGreen) else TextButton(onClick = onEnable) { Text("Etkinleştir", fontSize = 11.sp) }
        }
    }
}
