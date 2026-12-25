package com.yazili.cocuktakip

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.EducationalCatalog
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.ui.browser.SafeBrowserScreen
import com.yazili.cocuktakip.ui.child.ChildDashboardScreen
import com.yazili.cocuktakip.ui.license.LicenseGateScreen
import com.yazili.cocuktakip.ui.child.MaarifAndReadingGateScreen
import com.yazili.cocuktakip.ui.parent.ParentDashboardScreen
import com.yazili.cocuktakip.ui.setup.SetupAndPairingScreen
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import com.yazili.cocuktakip.service.OverlayLockManager
import com.yazili.cocuktakip.ui.theme.*
import com.yazili.cocuktakip.util.OtaDownloadHandle
import com.yazili.cocuktakip.util.OtaDownloadProgress
import com.yazili.cocuktakip.util.OtaInstallCallback
import com.yazili.cocuktakip.util.OtaUpdateManager
import com.yazili.cocuktakip.util.LicenseStatus

class MainActivity : ComponentActivity() {

    private lateinit var repo: GuardianRepository
    private val pendingUpdateFromIntent = mutableStateOf<OtaUpdateInfo?>(null)
    private val pendingRedeemCodeFromIntent = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v3.2.1: Repository başlatılamazsa açılış yerine güvenli hata ekranı göster;
        // kullanıcı "Yeniden Başlat" ile uygulamayı tazeleyebilir (veriler silinmez).
        val resolvedRepo = runCatching { GuardianRepository.get(this) }.getOrNull()
        if (resolvedRepo == null) {
            setContent {
                KalkanRehberTheme {
                    SafeErrorFallback(onRetry = { recreate() })
                }
            }
            return
        }
        repo = resolvedRepo
        extractOtaIntent(intent)

        setContent {
            KalkanRehberTheme {
                // Not (v3.2.1): Compose icinde try-catch desteklenmedigi icin hata
                // siniri global crash handler + repository fallback ile saglanir.
                val state by repo.state.collectAsState()
                var activeBrowserSite by remember { mutableStateOf<EduPortalSite?>(null) }
                val otaFromNotif by pendingUpdateFromIntent
                val redeemFromIntent by pendingRedeemCodeFromIntent
                val updateToShow = otaFromNotif ?: if (state.showOtaDialog) state.availableUpdate else null

                LaunchedEffect(redeemFromIntent) {
                    if (redeemFromIntent.isNotBlank()) {
                        repo.redeemCodeOnServer(redeemFromIntent) { ok, _ ->
                            if (ok) pendingRedeemCodeFromIntent.value = ""
                        }
                    }
                }

                val browserSite = activeBrowserSite
                DisposableEffect(browserSite) {
                    repo.setActiveInAppEduPortal(browserSite != null)
                    onDispose { repo.setActiveInAppEduPortal(false) }
                }
                if (browserSite != null) {
                    SafeBrowserScreen(
                        site = browserSite,
                        webFilter = state.webFilter,
                        isRewardedSite = repo.isRewardedSite(browserSite.domain) || state.eduRedirectGateActive,
                        eduStudySecondsToday = if (state.eduRedirectGateActive) state.eduRedirectProgressSeconds else state.eduStudySecondsToday,
                        autoRewardsEarnedToday = state.autoRewardsEarnedToday,
                        onBlockedAttempt = { domain, reason ->
                            repo.recordBlockedDomain(domain, reason)
                        },
                        onStudySecondTick = { sourceTitle ->
                            repo.recordEducationalStudySeconds(1, sourceTitle)
                        },
                        onClose = { activeBrowserSite = null }
                    )
                } else {
                    // v1.1.1: Lisans paywall — kurulum sonrası geçerli anahtar / aktif deneme
                    // olana kadar ana paneller engellenir (UNSET kurulum ekranı hariç).
                    val licStatus by repo.licenseStatusState.collectAsState()
                    val isLicensed = state.role == DeviceRole.UNSET ||
                        licStatus is LicenseStatus.Licensed ||
                        licStatus is LicenseStatus.TrialActive

                    if (!isLicensed) {
                        LicenseGateScreen(
                            state = state,
                            repo = repo,
                            onUnlocked = { pendingRedeemCodeFromIntent.value = "" },
                            initialPrefillCode = redeemFromIntent,
                            onOpenCheckoutWeb = {
                                val httpUrl = com.yazili.cocuktakip.util.OtaUpdateManager.wsToHttpBase(
                                    state.serverUrl.ifBlank { com.yazili.cocuktakip.util.QrHelper.DEFAULT_WS_URL }
                                )
                                val checkoutUri = Uri.parse("$httpUrl/checkout?familyCode=${Uri.encode(state.familyCode)}")
                                startActivity(Intent(Intent.ACTION_VIEW, checkoutUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        )
                    } else {
                        when (state.role) {
                            DeviceRole.UNSET -> {
                                SetupAndPairingScreen(
                                    state = state,
                                    onCompleteSetup = { role, childName, ageGroup, securityLevel, code, pin, url, devName, parentTitle, parentContact, gradeLevel, preferredChildId ->
                                        repo.completeSetup(role, childName, ageGroup, securityLevel, code, pin, url, devName, parentTitle, parentContact, gradeLevel, preferredChildId)
                                    }
                                )
                            }
                            DeviceRole.PARENT -> {
                                ParentDashboardScreen(
                                    state = state,
                                    repo = repo,
                                    onOpenPortalPreview = { activeBrowserSite = it }
                                )
                            }
                            DeviceRole.CHILD -> {
                                // v3.6.0 & v1.0.0: Zorunlu sınav kilidi yok; eğlence eşiği aşılınca Akıllı Eğitim Yönlendirme açılır.
                                if (state.isDeviceLocked && !state.isManualUnlocked) {
                                    DeviceLockedScreen(
                                        reason = state.lockReason.ifBlank { "Ekran süreniz doldu veya cihaz veli tarafından kilitlendi." },
                                        expectedPin = state.parentPin,
                                        onUnlockWithPin = { pin -> repo.unlockByParentPin(pin) },
                                        onSos = { repo.sendChildSos() }
                                    )
                                } else if (state.eduRedirectGateActive && !state.isManualUnlocked && state.isProtectionActive) {
                                    EducationRedirectGateScreen(
                                        state = state,
                                        onOpenPortal = { activeBrowserSite = it },
                                        onRequestPhysicalApproval = { repo.requestPhysicalTaskApproval() },
                                        onUnlockWithPin = { pin -> repo.unlockByParentPin(pin) },
                                        onSos = { repo.sendChildSos() }
                                    )
                                } else {
                                    ChildDashboardScreen(
                                        state = state,
                                        repo = repo,
                                        onOpenPortal = { activeBrowserSite = it }
                                    )
                                }
                            }
                        }
                    }
                }

                updateToShow?.let { info ->
                    OtaUpdateDialog(
                        info = info,
                        onDismiss = { installLaunched ->
                            pendingUpdateFromIntent.value = null
                            repo.dismissAvailableUpdate(installLaunched = installLaunched)
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractOtaIntent(intent)
    }

    private fun extractOtaIntent(intent: Intent?) {
        val data = intent?.data
        if (data != null && (data.host.equals("redeem", true) || data.path?.contains("redeem", true) == true)) {
            val code = data.getQueryParameter("code")?.trim().orEmpty()
            if (code.isNotBlank()) pendingRedeemCodeFromIntent.value = code
        }
        val url = intent?.getStringExtra("ota_apk_url")
        val verName = intent?.getStringExtra("ota_version_name")
        val verCode = intent?.getLongExtra("ota_version_code", 0L) ?: 0L
        val notes = intent?.getStringExtra("ota_release_notes") ?: "Yeni sürüm hazır."
        intent?.removeExtra("ota_apk_url")
        intent?.removeExtra("ota_version_name")
        intent?.removeExtra("ota_version_code")
        intent?.removeExtra("ota_release_notes")

        if (!url.isNullOrBlank() && !verName.isNullOrBlank()) {
            val installedCode = OtaUpdateManager.currentVersionCode(this)
            val installedName = OtaUpdateManager.currentVersionName(this)
            val isNewer = if (verCode > 0L) {
                verCode > installedCode && (installedName.isBlank() || OtaUpdateManager.compareVersionNames(verName, installedName) >= 0)
            } else {
                installedName.isNotBlank() && OtaUpdateManager.compareVersionNames(verName, installedName) > 0
            }
            if (isNewer) {
                pendingUpdateFromIntent.value = OtaUpdateInfo(
                    versionCode = if (verCode > 0L) verCode else installedCode + 1L,
                    versionName = verName,
                    downloadUrl = url,
                    releaseNotes = notes
                )
            } else {
                com.yazili.cocuktakip.util.NotificationHelper.cancelUpdateNotification(this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::repo.isInitialized) {
            repo.isAppInForeground = true
            OverlayLockManager.hideIfNotTamper(this)
            runCatching { repo.refreshPermissions() }
            runCatching { repo.checkDailyLicenseRenewalNotification() }
        }
    }

    override fun onPause() {
        if (::repo.isInitialized) {
            repo.isAppInForeground = false
        }
        super.onPause()
    }
}

/**
 * v3.2.1: Açılış/composition hatası durumunda gösterilen güvenli fallback ekranı.
 * Veriler silinmez; kullanıcı tek dokunuşla uygulamayı yeniden başlatabilir.
 */
@Composable
private fun SafeErrorFallback(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "EvlatGüvende geçici olarak açılamadı",
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = NavyPrimary
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Verileriniz silinmedi. Lütfen tekrar denemek için aşağıdaki düğmeye dokunun. Sorun sürerse uygulamayı kapatıp yeniden açın.",
            fontSize = 13.sp,
            color = TealSecondary
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(onClick = onRetry) {
            Text("Yeniden Başlat")
        }
    }
}

@Composable
private fun DeviceLockedScreen(
    reason: String,
    expectedPin: String,
    onUnlockWithPin: (String) -> Boolean,
    onSos: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    var sosConfirmPending by remember { mutableStateOf(false) }
    var sosNoticeText by remember { mutableStateOf("") }
    val openedAtMs = remember { android.os.SystemClock.elapsedRealtime() }

    LaunchedEffect(sosConfirmPending) {
        if (sosConfirmPending) {
            kotlinx.coroutines.delay(5000L)
            sosConfirmPending = false
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = NavyPrimary) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("🛡️", fontSize = 52.sp)
            Spacer(modifier = Modifier.height(12.dp))
            Text("Ekran Koruması Aktif", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = reason,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AmberGold,
                textAlign = TextAlign.Center,
                lineHeight = 30.sp
            )
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedTextField(
                value = pinInput,
                onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(6); pinError = false },
                label = { Text("Veli PIN (Korumayı Duraklat)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = pinError,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = TealSecondary,
                    unfocusedBorderColor = Color(0xFF64748B),
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = Color(0xFFCBD5E1)
                )
            )
            if (pinError) {
                Text("Hatalı PIN ($expectedPin uzunluğu ${expectedPin.length} haneli)", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { if (!onUnlockWithPin(pinInput)) pinError = true },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TealSecondary)
            ) {
                Text("Veli PIN ile Kilidi Aç", fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    if (android.os.SystemClock.elapsedRealtime() - openedAtMs < 2000L) return@Button
                    if (!sosConfirmPending) {
                        sosConfirmPending = true
                        sosNoticeText = "Gerçek acil durumsa onaylamak için tekrar dokunun"
                    } else {
                        sosConfirmPending = false
                        sosNoticeText = "Acil durum sinyali veliye gönderildi"
                        onSos()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (sosConfirmPending) AmberGold else Color(0xFFDC2626))
            ) {
                Text(
                    if (sosConfirmPending) "⚠️ Onaylamak İçin Tekrar Dokunun (SOS)" else "🚨 Acil Durumda Veliye Seslen",
                    fontWeight = FontWeight.Bold,
                    color = if (sosConfirmPending) Color.Black else Color.White
                )
            }
            if (sosNoticeText.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(sosNoticeText, fontSize = 11.sp, color = Color(0xFFFDE68A), textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * v1.0.0: Yüksek oyun/sosyal medya/YouTube kullanımı sonrası öğrenciyi körü körüne kilitlemek yerine
 * seçili dijital eğitim platformuna (30 dk otomatik dönüş) veya fiziksel aile görevine yönlendirir.
 */
@Composable
private fun EducationRedirectGateScreen(
    state: GuardianUiState,
    onOpenPortal: (EduPortalSite) -> Unit,
    onRequestPhysicalApproval: () -> Unit,
    onUnlockWithPin: (String) -> Boolean,
    onSos: () -> Unit
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }

    val task = state.educationTask
    val targetSec = (task.requiredEduMinutes.coerceAtLeast(5)) * 60
    val progressSec = state.eduRedirectProgressSeconds.coerceIn(0, targetSec)
    val ratio = (progressSec.toFloat() / targetSec.toFloat()).coerceIn(0f, 1f)
    val remMin = ((targetSec - progressSec + 59) / 60).coerceAtLeast(0)

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF0FDFA)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = NavyPrimary),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🎓 Akıllı Eğitim & Görev Zamanı", fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, color = AmberGold)
                    Text(
                        "Eğlence kullanımın (${state.entertainmentMinutesToday} dk) günlük denge eşiğine ulaştı. " +
                            "Ekranın otomatik açılması için seçili dijital platformda ${task.requiredEduMinutes} dk çalışabilir " +
                            "veya belirlenen görevi tamamlayabilirsin.",
                        color = Color.White,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth().height(9.dp),
                        color = SafeGreen,
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                    Text(
                        text = "İlerleme: ${progressSec / 60} / ${task.requiredEduMinutes} dk (Kalan: $remMin dk)",
                        color = Color(0xFFCCFBF1),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Veli Seçimli Dijital Eğitim Platformları (MEBİ, EBA, Derslig, Okul Akademi)
            Text("Dijital Öğrenme Platformları (30 Dk Otomatik Dönüş)", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyPrimary)
            STANDARD_EDU_PLATFORMS.filter { it.id in task.selectedPlatformIds }.forEach { preset ->
                val portalSite = EducationalCatalog.allSites.find { it.id == preset.id } ?: EduPortalSite(
                    id = preset.id,
                    title = preset.title,
                    url = preset.url,
                    domain = preset.domain,
                    category = EduCategory.SCHOOL,
                    ageGroups = listOf(state.childAgeGroup),
                    description = "Resmi / izinli eğitim platformu",
                    badge = "Eğitim"
                )
                Button(
                    onClick = { onOpenPortal(portalSite) },
                    colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("📚 ${preset.title} Aç", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            if (task.customEduUrl.startsWith("http", ignoreCase = true)) {
                val customDomain = runCatching { android.net.Uri.parse(task.customEduUrl).host.orEmpty() }.getOrDefault("ozel-egitim")
                Button(
                    onClick = {
                        onOpenPortal(
                            EduPortalSite(
                                id = "custom_parent",
                                title = "Veli Özel Eğitim Bağlantısı",
                                url = task.customEduUrl,
                                domain = customDomain,
                                category = EduCategory.SCHOOL,
                                ageGroups = listOf(state.childAgeGroup),
                                description = "Velinizin belirlediği özel eğitim bağlantısı",
                                badge = "Özel Link"
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("🌐 Özel Eğitim Sitesini Aç", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            task.allowedEduPackages.forEach { pkg ->
                val appLabel = state.appRules.find { it.packageName == pkg }?.appName ?: pkg
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                            if (launch != null) context.startActivity(launch)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text("📱 $appLabel Uygulamasını Aç", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            // Fiziksel / Aile İçi Görev (Veli Onaylı)
            if (task.physicalTaskEnabled && task.physicalTaskTitle.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, AmberGold),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("🏡 Aile İçi / Fiziksel Görev", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                        Text(task.physicalTaskTitle, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = TealSecondary)
                        if (state.physicalTaskCompletedRequested) {
                            Text("⏳ Tamamlama bildirimin veliye iletildi. Velinin onaylaması bekleniyor...", fontSize = 12.sp, color = AmberGold, fontWeight = FontWeight.Bold)
                        } else {
                            Button(
                                onClick = onRequestPhysicalApproval,
                                colors = ButtonDefaults.buttonColors(containerColor = SafeGreen),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("✅ Görevi Tamamladım (Veliye Bildir)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showPinDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("🔑 Veli PIN ile Aç", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onSos,
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRed),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("🚨 Veliye Seslen (SOS)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Veli PIN Doğrulaması", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(6); pinError = false },
                        label = { Text("Veli PIN veya Kurtarma Kodu") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        isError = pinError
                    )
                    if (pinError) Text("Hatalı PIN veya kurtarma kodu.", fontSize = 11.sp, color = AlertRed)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (onUnlockWithPin(pinInput)) {
                        showPinDialog = false
                    } else {
                        pinError = true
                    }
                }) { Text("Kilidi Aç") }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("İptal") }
            }
        )
    }
}

@Composable
private fun OtaUpdateDialog(
    info: OtaUpdateInfo,
    onDismiss: (installLaunched: Boolean) -> Unit
) {
    val context = LocalContext.current
    var downloading by remember { mutableStateOf(false) }
    var progressState by remember { mutableStateOf<OtaDownloadProgress?>(null) }
    var installStatusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var activeHandle by remember { mutableStateOf<OtaDownloadHandle?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeHandle?.cancel()
            OtaUpdateManager.clearInstallCallback()
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (downloading) {
                activeHandle?.cancel()
                downloading = false
            }
            OtaUpdateManager.clearInstallCallback()
            onDismiss(false)
        },
        title = { Text("🚀 Güncelleme Mevcut (v${info.versionName})", fontWeight = FontWeight.Bold, color = NavyPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(info.releaseNotes, fontSize = 13.sp)
                Text(
                    "Mevcut verileriniz, aile kodunuz ve çocuklarınızın ayarları silinmeden üzerine güncellenecektir.",
                    fontSize = 12.sp,
                    color = TealSecondary
                )
                if (downloading) {
                    val p = progressState
                    val pct = p?.percent
                    if (pct != null && (p.totalBytes > 0L)) {
                        LinearProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "İndiriliyor: %$pct (${OtaUpdateManager.formatByteSizeMb(p.downloadedBytes)} / ${OtaUpdateManager.formatByteSizeMb(p.totalBytes)})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NavyPrimary
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        val dlMb = if (p != null && p.downloadedBytes > 0L) {
                            "${OtaUpdateManager.formatByteSizeMb(p.downloadedBytes)} indirildi..."
                        } else {
                            "Bağlanılıyor, lütfen bekleyin..."
                        }
                        Text("İndiriliyor: $dlMb", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NavyPrimary)
                    }
                }
                if (!installStatusMsg.isNullOrBlank()) {
                    Text(installStatusMsg!!, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SafeGreen)
                }
                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                TextButton(
                    onClick = {
                        activeHandle?.cancel()
                        downloading = false
                        OtaUpdateManager.clearInstallCallback()
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        onDismiss(false)
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text("🌐 Tarayıcıdan İndir (v${info.versionName} APK)", fontSize = 11.5.sp, color = NavyPrimary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    downloading = true
                    progressState = null
                    installStatusMsg = null
                    errorMsg = null
                    activeHandle = OtaUpdateManager.downloadAndInstall(
                        context = context,
                        apkUrl = info.downloadUrl,
                        expectedVersionCode = info.versionCode,
                        onProgress = { prog -> progressState = prog },
                        installCallback = object : OtaInstallCallback {
                            override fun onStatusMessage(message: String) {
                                downloading = false
                                installStatusMsg = message
                            }

                            override fun onInstalled() {
                                downloading = false
                                activeHandle = null
                                installStatusMsg = "✅ Güncelleme kuruldu (v${info.versionName})."
                                onDismiss(true)
                            }

                            override fun onAwaitingExternalInstaller(message: String) {
                                downloading = false
                                activeHandle = null
                                installStatusMsg = message
                            }

                            override fun onFailed(errorMessage: String) {
                                downloading = false
                                activeHandle = null
                                installStatusMsg = null
                                errorMsg = errorMessage
                            }
                        },
                        onCancelled = {
                            downloading = false
                            activeHandle = null
                            installStatusMsg = null
                        }
                    )
                },
                enabled = !downloading
            ) {
                Text(if (downloading) "İndiriliyor..." else "İndir ve Güncelle")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (downloading) {
                        activeHandle?.cancel()
                        downloading = false
                    }
                    OtaUpdateManager.clearInstallCallback()
                    onDismiss(false)
                }
            ) {
                Text(if (downloading) "İptal Et" else "Sonra")
            }
        }
    )
}
