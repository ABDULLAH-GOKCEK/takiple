package com.yazili.cocuktakip.ui.setup

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.yazili.cocuktakip.model.AgeGroup
import com.yazili.cocuktakip.model.DeviceRole
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.model.SecurityLevel
import com.yazili.cocuktakip.ui.theme.BorderSubtle
import com.yazili.cocuktakip.ui.theme.MutedText
import com.yazili.cocuktakip.ui.theme.NavyPrimary
import com.yazili.cocuktakip.ui.theme.TealSecondary
import com.yazili.cocuktakip.util.QrHelper

@Composable
fun SetupAndPairingScreen(
    state: GuardianUiState,
    onCompleteSetup: (
        role: DeviceRole,
        childName: String,
        ageGroup: AgeGroup,
        securityLevel: SecurityLevel,
        familyCode: String,
        parentPin: String,
        serverUrl: String,
        deviceName: String,
        parentTitle: String,
        parentContact: String,
        gradeLevel: Int,
        preferredChildId: String
    ) -> Unit
) {
    var currentStep by rememberSaveable { mutableIntStateOf(0) }

    var selectedRoleName by rememberSaveable { mutableStateOf(DeviceRole.PARENT.name) }
    val selectedRole = runCatching { DeviceRole.valueOf(selectedRoleName) }.getOrDefault(DeviceRole.PARENT)
    var isSecondParentJoin by rememberSaveable { mutableStateOf(false) }
    var childName by rememberSaveable { mutableStateOf("") }
    var scannedChildId by rememberSaveable { mutableStateOf("") }
    var scannedChildNameHint by rememberSaveable { mutableStateOf("") }
    var deviceName by rememberSaveable { mutableStateOf(Build.MODEL ?: "Tablet / Telefon") }
    // Madde 2: Unvan varsayılanı kaldırıldı — kullanıcı Anne/Baba/Vasi seçiminden birini
    // işaretlemeden "Veli Panelini Aç" butonu aktif olmaz (canSubmit parentTitle kontrolü).
    var parentTitle by rememberSaveable { mutableStateOf("") }
    var parentContact by rememberSaveable { mutableStateOf("") }
    var gradeLevel by rememberSaveable { mutableIntStateOf(5) }
    var ageGroupName by rememberSaveable { mutableStateOf(AgeGroup.MIDDLE_11_14.name) }
    val ageGroup = runCatching { AgeGroup.valueOf(ageGroupName) }.getOrDefault(AgeGroup.MIDDLE_11_14)
    var securityLevelName by rememberSaveable { mutableStateOf(SecurityLevel.BALANCED.name) }
    val securityLevel = runCatching { SecurityLevel.valueOf(securityLevelName) }.getOrDefault(SecurityLevel.BALANCED)
    var qrLockedFamilyCode by rememberSaveable { mutableStateOf("") }
    var familyCode by rememberSaveable { mutableStateOf(state.familyCode) }
    var parentPin by rememberSaveable { mutableStateOf("") }
    var serverUrl by rememberSaveable { mutableStateOf(QrHelper.normalizeWsUrl(state.serverUrl)) }
    var showServerField by rememberSaveable { mutableStateOf(false) }
    var qrStatus by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state.familyCode, qrLockedFamilyCode) {
        if (qrLockedFamilyCode.isNotBlank()) {
            familyCode = qrLockedFamilyCode
        } else if (familyCode.isBlank() && state.familyCode.isNotBlank()) {
            familyCode = state.familyCode
        }
    }

    val qrScannerLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) {
            val parsed = QrHelper.parseScannedText(contents)
            if (parsed != null) {
                qrLockedFamilyCode = parsed.familyCode
                familyCode = parsed.familyCode
                if (parsed.role == "PARENT") {
                    selectedRoleName = DeviceRole.PARENT.name
                    isSecondParentJoin = true
                } else if (parsed.role == "CHILD" || !isSecondParentJoin) {
                    selectedRoleName = DeviceRole.CHILD.name
                    isSecondParentJoin = false
                }
                scannedChildId = parsed.childId
                scannedChildNameHint = parsed.childName
                if (parsed.childId.isNotBlank() && parsed.childName.isNotBlank() && childName.isBlank() && selectedRoleName == DeviceRole.CHILD.name) {
                    childName = parsed.childName
                } else if (parsed.childId.isBlank()) {
                    childName = ""
                }
                if (parsed.serverWsUrl.isNotBlank()) {
                    serverUrl = QrHelper.normalizeWsUrl(parsed.serverWsUrl)
                }
                qrStatus = "🔒 Veli karekodu okundu! Aile Kodu kilitlendi: ${parsed.familyCode}"
                currentStep = 1
            } else {
                qrStatus = "Karekod geçersiz formatta."
            }
        }
    }

    val effectiveFamilyCode = qrLockedFamilyCode.ifBlank { familyCode }.trim()
    val canSubmit = effectiveFamilyCode.length >= 4 &&
        parentPin.trim().length >= 4 &&
        (selectedRole == DeviceRole.CHILD || parentTitle.isNotBlank()) &&
        (selectedRole == DeviceRole.CHILD || (parentContact.trim().contains("@") || parentContact.filter { it.isDigit() }.length >= 10)) &&
        (selectedRole == DeviceRole.PARENT || childName.trim().isNotBlank())

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Sabit Üst Başlık & Adım Göstergesi
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = RoundedCornerShape(14.dp), color = NavyPrimary, modifier = Modifier.size(44.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Shield, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                    }
                    Column {
                        Text("EvlatGüvende", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = NavyPrimary)
                        Text("Adım ${currentStep + 1} / 2 • Butonlarla İlerleyin", fontSize = 11.sp, color = MutedText)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { currentStep = 0 },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (currentStep == 0) NavyPrimary else Color(0xFFE2E8F0),
                        contentColor = if (currentStep == 0) Color.White else NavyPrimary
                    )
                ) { Text("1. Rol Seçimi", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                Button(
                    onClick = { currentStep = 1 },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (currentStep == 1) TealSecondary else Color(0xFFE2E8F0),
                        contentColor = if (currentStep == 1) Color.White else NavyPrimary
                    )
                ) { Text("2. Bilgiler & Başlat", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (currentStep == 0) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Bu cihaz hangi rolde kullanılacak?", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = NavyPrimary)

                            RoleCard(
                                title = "1. Veli Cihazı (Ana Yönetici)",
                                subtitle = "Yeni Aile Kodu oluştur, çocuk & 2. veli ekle",
                                icon = Icons.Default.SupervisorAccount,
                                selected = selectedRole == DeviceRole.PARENT && !isSecondParentJoin,
                                onClick = {
                                    selectedRoleName = DeviceRole.PARENT.name
                                    isSecondParentJoin = false
                                }
                            )

                            RoleCard(
                                title = "2. Veli Cihazı (Anne / Baba Ekle)",
                                subtitle = "Mevcut Aile Kodu veya Karekodla eş zamanlı yönet",
                                icon = Icons.Default.GroupAdd,
                                selected = selectedRole == DeviceRole.PARENT && isSecondParentJoin,
                                onClick = {
                                    selectedRoleName = DeviceRole.PARENT.name
                                    isSecondParentJoin = true
                                }
                            )

                            RoleCard(
                                title = "Çocuk / Öğrenci Cihazı",
                                subtitle = "Veli kodu veya karekod ile koruma & gelişim koçunu başlat",
                                icon = Icons.Default.ChildCare,
                                selected = selectedRole == DeviceRole.CHILD,
                                onClick = {
                                    selectedRoleName = DeviceRole.CHILD.name
                                    isSecondParentJoin = false
                                }
                            )

                            OutlinedButton(
                                onClick = {
                                    val opts = ScanOptions().apply {
                                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                        setPrompt("Ana Veli cihazındaki EvlatGüvende karekodunu okutun")
                                        setBeepEnabled(true)
                                        setOrientationLocked(false)
                                    }
                                    qrScannerLauncher.launch(opts)
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = TealSecondary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Veli Karekodunu Tara (Hızlı Bağlan)", fontWeight = FontWeight.Bold)
                            }
                        }

                        Button(
                            onClick = { currentStep = 1 },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary)
                        ) {
                            Text("Devam Et", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!qrStatus.isNullOrBlank()) {
                                Surface(color = TealSecondary.copy(alpha = 0.14f), shape = RoundedCornerShape(10.dp)) {
                                    Text(qrStatus!!, modifier = Modifier.padding(8.dp), fontSize = 12.sp, color = NavyPrimary)
                                }
                            }

                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                border = BorderStroke(1.dp, BorderSubtle),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (selectedRole == DeviceRole.PARENT) {
                                        Text(
                                            if (isSecondParentJoin) "İkinci Veli Katılım & Kimlik" else "Veli Hesap, Kimlik & Güvenlik PIN'i",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
                                        Text("Veli Unvanı", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NavyPrimary)
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf("Anne", "Baba", "Vasi").forEach { titleOption ->
                                                FilterChip(
                                                    selected = parentTitle == titleOption,
                                                    onClick = { parentTitle = titleOption },
                                                    label = { Text(titleOption, fontSize = 11.sp) },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                        OutlinedTextField(
                                            value = parentContact,
                                            onValueChange = { parentContact = it },
                                            label = { Text("E-posta veya Telefon (Benzersiz Doğrulama)") },
                                            placeholder = { Text("ornek@mail.com veya 05xx...") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text(
                                            if (isSecondParentJoin) {
                                                "Ana veli cihazındaki Aile Kodu'nu ve ortak Veli PIN'ini girin. Tüm veriler eş zamanlı senkronize olur."
                                            } else {
                                                "Benzersiz UUID Aile Kodu oluşturuldu. Paneliniz boş başlar; kurulum sonrası karekod/kodla çocuk ekleyin."
                                            },
                                            fontSize = 11.sp,
                                            color = MutedText
                                        )
                                    } else {
                                        Text("Öğrenci, Sınıf & Güvenlik Düzeyi", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        OutlinedTextField(
                                            value = childName,
                                            onValueChange = { childName = it },
                                            label = { Text("Çocuğun Adı (Zorunlu)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = deviceName,
                                            onValueChange = { deviceName = it },
                                            label = { Text("Cihaz Adı (Örn: Zeynep Tablet)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text("Sınıf Düzeyi (1-12. Sınıf • Maarif Müfredatı): $gradeLevel. Sınıf", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NavyPrimary)
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf(1, 2, 3, 4, 5, 6).forEach { g ->
                                                FilterChip(
                                                    selected = gradeLevel == g,
                                                    onClick = {
                                                        gradeLevel = g
                                                        ageGroupName = AgeGroup.PRIMARY_7_10.name
                                                    },
                                                    label = { Text("$g", fontSize = 11.sp) },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf(7, 8, 9, 10, 11, 12).forEach { g ->
                                                FilterChip(
                                                    selected = gradeLevel == g,
                                                    onClick = {
                                                        gradeLevel = g
                                                        ageGroupName = if (g <= 8) AgeGroup.MIDDLE_11_14.name else AgeGroup.TEEN_15_17.name
                                                    },
                                                    label = { Text("$g", fontSize = 11.sp) },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            SecurityLevel.entries.forEach { lvl ->
                                                FilterChip(
                                                    selected = securityLevel == lvl,
                                                    onClick = { securityLevelName = lvl.name },
                                                    label = { Text(lvl.label, fontSize = 11.sp) },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = effectiveFamilyCode,
                                            onValueChange = {
                                                if (qrLockedFamilyCode.isBlank()) {
                                                    familyCode = it.take(36)
                                                }
                                            },
                                            readOnly = qrLockedFamilyCode.isNotBlank(),
                                            label = {
                                                Text(
                                                    if (qrLockedFamilyCode.isNotBlank()) "Karekod Aile Kodu (Kilitli)" else "Aile UUID / Kodu",
                                                    fontSize = 11.sp
                                                )
                                            },
                                            trailingIcon = if (qrLockedFamilyCode.isNotBlank()) {
                                                {
                                                    TextButton(onClick = { qrLockedFamilyCode = "" }) {
                                                        Text("Düzenle", fontSize = 10.sp)
                                                    }
                                                }
                                            } else null,
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = parentPin,
                                            onValueChange = { parentPin = it.filter { c -> c.isDigit() }.take(6) },
                                            label = { Text("Veli PIN (4-6)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Sunucu: $serverUrl", fontSize = 11.sp, color = MutedText, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { showServerField = !showServerField }) {
                                            Text(if (showServerField) "Gizle" else "Sunucu", fontSize = 11.sp)
                                        }
                                    }
                                    if (showServerField) {
                                        OutlinedTextField(
                                            value = serverUrl,
                                            onValueChange = { serverUrl = it },
                                            label = { Text("WebSocket Sunucu") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { currentStep = 0 },
                                modifier = Modifier.height(50.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                            }
                            Button(
                                onClick = {
                                    val effectivePreferredChildId = if (
                                        selectedRole == DeviceRole.CHILD &&
                                        scannedChildId.isNotBlank() &&
                                        (scannedChildNameHint.isBlank() || scannedChildNameHint.equals(childName.trim(), ignoreCase = true))
                                    ) scannedChildId else ""
                                    onCompleteSetup(
                                        selectedRole,
                                        childName,
                                        ageGroup,
                                        securityLevel,
                                        effectiveFamilyCode,
                                        parentPin,
                                        serverUrl,
                                        if (selectedRole == DeviceRole.PARENT) {
                                            "$parentTitle (${Build.MODEL})"
                                        } else deviceName,
                                        parentTitle,
                                        parentContact,
                                        gradeLevel,
                                        effectivePreferredChildId
                                    )
                                },
                                enabled = canSubmit,
                                modifier = Modifier.weight(1f).height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TealSecondary)
                            ) {
                                Text(
                                    if (selectedRole == DeviceRole.PARENT) "Veli Panelini Aç" else "Korumayı Başlat",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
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
private fun RoleCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) TealSecondary.copy(alpha = 0.12f) else Color.White,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) TealSecondary else BorderSubtle
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) TealSecondary else NavyPrimary, modifier = Modifier.size(26.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                Text(subtitle, fontSize = 11.sp, color = MutedText)
            }
        }
    }
}
