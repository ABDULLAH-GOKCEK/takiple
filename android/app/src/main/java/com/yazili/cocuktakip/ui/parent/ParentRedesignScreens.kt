package com.yazili.cocuktakip.ui.parent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.service.GuardianVoiceService
import com.yazili.cocuktakip.ui.components.AutoSizeText
import com.yazili.cocuktakip.ui.components.ProfileAvatarView
import com.yazili.cocuktakip.ui.components.StatusPill
import com.yazili.cocuktakip.ui.components.formatTime
import com.yazili.cocuktakip.ui.theme.*
import com.yazili.cocuktakip.util.OtaUpdateManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun copyTextWithToast(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label kopyalandı", Toast.LENGTH_SHORT).show()
}

internal fun openExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

// ============================================================================
// EKRAN 2: UYGULAMA AÇ / KAPA (2_uygulama_ac_kapa.png)
// ============================================================================
@Composable
fun ParentAppControlSubScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    onBack: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filterTab by remember { mutableStateOf("ALL") }
    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val selectedChild = state.children.find { it.childId == state.childId }
    val activeDev = state.childDevices.find { it.deviceId == state.selectedDeviceId } ?: state.childDevices.firstOrNull()

    val rules = state.appRules
    val filtered = remember(rules, search, filterTab) {
        rules.filter { r ->
            val q = search.trim()
            val matchQuery = q.isBlank() || r.appName.contains(q, ignoreCase = true) || r.packageName.contains(q, ignoreCase = true)
            val matchCat = when (filterTab) {
                "ALLOWED" -> !r.isBlocked
                "BLOCKED" -> r.isBlocked
                "EDU" -> r.category == AppCategory.EDUCATION
                "GAME" -> r.category == AppCategory.GAME
                else -> true
            }
            matchQuery && matchCat
        }
    }

    Scaffold(
        containerColor = SoftBackground,
        topBar = {
            Surface(color = Color.White, shadowElevation = 2.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = NavyDeep)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Uygulama Aç / Kapa", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = NavyDeep)
                        Text(
                            "${selectedChild?.name ?: state.childName.ifBlank { "Çocuk" }} • ${activeDev?.deviceName ?: "Cihaz"}",
                            fontSize = 11.sp,
                            color = MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { feedback = repo.blockAllNonEducationalApps() },
                        colors = ButtonDefaults.buttonColors(containerColor = AlertRed, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tümünü Kilitle", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 6.dp) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    feedback?.let { (ok, msg) ->
                        Surface(
                            color = if (ok) Color(0xFFDCFCE7) else Color(0xFFFEE2E2),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (ok) "✅ $msg" else "⚠️ $msg",
                                fontSize = 11.5.sp,
                                color = if (ok) Color(0xFF166534) else AlertRed,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Button(
                        onClick = { feedback = repo.commitAppChangesToChild() },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Değişiklikleri Kaydet ve Cihaza Gönder", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Uygulama ara...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val cats = listOf(
                    "ALL" to "Tümü (${rules.size})",
                    "ALLOWED" to "İzinli (${rules.count { !it.isBlocked }})",
                    "BLOCKED" to "Engelli (${rules.count { it.isBlocked }})",
                    "EDU" to "Eğitim (${rules.count { it.category == AppCategory.EDUCATION }})",
                    "GAME" to "Oyun (${rules.count { it.category == AppCategory.GAME }})"
                )
                cats.forEach { (key, label) ->
                    FilterChip(
                        selected = filterTab == key,
                        onClick = { filterTab = key },
                        label = { Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { feedback = repo.setAllAppsBlocked(false) },
                    colors = ButtonDefaults.buttonColors(containerColor = SafeGreen, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(42.dp)
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tümünü Aç", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
                Button(
                    onClick = { feedback = repo.setAllAppsBlocked(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRed, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(42.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tümünü Kapat", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
            }

            // Yeni Kurulan Uygulamaları Otomatik Engelle anahtarı
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, if (state.autoBlockNewApps) TealSecondary.copy(alpha = 0.5f) else BorderSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("🛡️ Yeni Kurulan Uygulamaları Otomatik Engelle", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = NavyDeep)
                        Text("Çocuk gizlice yeni oyun/sosyal medya indirirse anında engeller.", fontSize = 11.sp, color = MutedText)
                    }
                    Switch(
                        checked = state.autoBlockNewApps,
                        onCheckedChange = { repo.setAutoBlockNewApps(it) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Apps, contentDescription = null, tint = MutedText, modifier = Modifier.size(34.dp))
                        Text("Listelenecek uygulama bulunamadı", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = NavyDeep)
                        Text("Çocuk cihazı çevrimiçi olduğunda yüklü uygulamalar otomatik eşitlenir.", fontSize = 11.5.sp, color = MutedText, textAlign = TextAlign.Center)
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(filtered, key = { it.packageName }) { rule ->
                        val catBg = when (rule.category) {
                            AppCategory.EDUCATION -> Color(0xFFE0E7FF)
                            AppCategory.GAME -> Color(0xFFFEE2E2)
                            AppCategory.SOCIAL -> Color(0xFFFCE7F3)
                            AppCategory.VIDEO -> Color(0xFFFEF3C7)
                            else -> Color(0xFFF1F5F9)
                        }
                        val catColor = when (rule.category) {
                            AppCategory.EDUCATION -> NavyPrimary
                            AppCategory.GAME -> AlertRed
                            AppCategory.SOCIAL -> Color(0xFFBE185D)
                            AppCategory.VIDEO -> Color(0xFFB45309)
                            else -> MutedText
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, BorderSubtle),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val decodedIcon = remember(rule.packageName, rule.iconBase64) {
                                    if (rule.iconBase64.isBlank()) null
                                    else runCatching {
                                        val bytes = Base64.decode(rule.iconBase64, Base64.DEFAULT)
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    }.getOrNull()
                                }
                                Surface(color = if (decodedIcon != null) Color.Transparent else catBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(40.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (decodedIcon != null) {
                                            Image(bitmap = decodedIcon, contentDescription = rule.appName, modifier = Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)))
                                        } else {
                                            Text(
                                                rule.appName.take(2).uppercase(),
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 13.sp,
                                                color = catColor
                                            )
                                        }
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rule.appName, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = NavyDeep, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("Bugün ${rule.usedMinutesToday} dk", fontSize = 11.sp, color = MutedText)
                                        Surface(color = catBg, shape = RoundedCornerShape(6.dp)) {
                                            Text(rule.category.label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = catColor, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                    }
                                }
                                Text(
                                    if (rule.isBlocked) "KAPALI" else "AÇIK",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (rule.isBlocked) AlertRed else SafeGreenDark
                                )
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
    }
}

// ============================================================================
// Birlesik Haftalik Calisma Programi tablosu WeeklyScheduleGridComponents.kt uzerinden sunulur.
// ============================================================================
// EKRAN 5: KULLANIM RAPORLARI (5_kullanim_raporlari.png)
// ============================================================================
@Composable
fun ParentUsageReportsTab(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenNotifications: () -> Unit
) {
    var periodIdx by remember { mutableIntStateOf(1) } // 0:Günlük, 1:Haftalık, 2:Aylık, 3:Yıllık
    var showChildDropdown by remember { mutableStateOf(false) }
    val activeChild = state.children.find { it.childId == state.childId }

    val dayRecords = remember(state.dailyCategoryUsage, state.appRules, periodIdx) {
        val factor = when (periodIdx) {
            0 -> 1
            1 -> 1
            2 -> 4
            else -> 12
        }
        val entries = state.dailyCategoryUsage.values.toList()
        if (entries.isNotEmpty()) {
            entries.takeLast(7).map { r ->
                r.copy(
                    educationMinutes = r.educationMinutes * factor,
                    gameMinutes = r.gameMinutes * factor,
                    socialMinutes = r.socialMinutes * factor,
                    videoMinutes = r.videoMinutes * factor
                )
            }
        } else emptyList()
    }

    val appEdu = state.appRules.filter { it.category == AppCategory.EDUCATION }.sumOf { it.usedMinutesToday }
    val appGame = state.appRules.filter { it.category == AppCategory.GAME }.sumOf { it.usedMinutesToday }
    val appFun = state.appRules.filter { it.category == AppCategory.VIDEO || it.category == AppCategory.SOCIAL }.sumOf { it.usedMinutesToday }

    val totalEdu = (dayRecords.sumOf { it.educationMinutes }).coerceAtLeast(appEdu)
    val totalFun = (dayRecords.sumOf { it.videoMinutes + it.socialMinutes }).coerceAtLeast(appFun)
    val totalGame = (dayRecords.sumOf { it.gameMinutes }).coerceAtLeast(appGame)
    val topApps = remember(state.appRules) {
        state.appRules.filter { it.usedMinutesToday > 0 }.sortedByDescending { it.usedMinutesToday }.take(6)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBackground)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Kullanım Raporları", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = NavyDeep)
            IconButton(onClick = onOpenNotifications) {
                BadgedBox(badge = { if (state.unreadAlertCount > 0) Badge { Text("${state.unreadAlertCount}") } }) {
                    Icon(Icons.Default.NotificationsNone, contentDescription = "Bildirimler", tint = NavyDeep)
                }
            }
        }

        // Çocuk seçici dropdown
        Box {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().clickable { showChildDropdown = true }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileAvatarView(emoji = activeChild?.avatarEmoji ?: state.avatarEmoji, imageUri = activeChild?.avatarImageUri ?: state.avatarImageUri, size = 30.dp)
                        Text("${activeChild?.name ?: state.childName.ifBlank { "Çocuk Seç" }} (Tüm Cihazlar)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyDeep)
                    }
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = MutedText)
                }
            }
            DropdownMenu(expanded = showChildDropdown, onDismissRequest = { showChildDropdown = false }) {
                state.children.forEach { cp ->
                    DropdownMenuItem(
                        text = { Text("${cp.name} (${cp.devices.size} cihaz)") },
                        onClick = {
                            repo.selectChildProfile(cp.childId)
                            showChildDropdown = false
                        }
                    )
                }
            }
        }

        // Periyot sekmeleri
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Günlük", "Haftalık", "Aylık", "Yıllık").forEachIndexed { idx, lbl ->
                val sel = periodIdx == idx
                Surface(
                    color = if (sel) NavyPrimary else Color.White,
                    border = BorderStroke(1.dp, if (sel) NavyPrimary else BorderSubtle),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.weight(1f).clickable { periodIdx = idx }
                ) {
                    Text(
                        lbl,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (sel) Color.White else MutedText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }

        // 3 kategori özet kartı
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryDurationCard("🟢 Eğitim", formatMinsHm(totalEdu), "Çalışma / Ders", SafeGreenDark, Modifier.weight(1f))
            SummaryDurationCard("🟡 Eğlence", formatMinsHm(totalFun), "Video / Medya", AmberGold, Modifier.weight(1f))
            SummaryDurationCard("🔴 Oyun", formatMinsHm(totalGame), "Mobil Oyunlar", AlertRed, Modifier.weight(1f))
        }

        // Renk kodlu yığılmış dikey sütun grafik kartı
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Kullanım Dağılımı", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyDeep)
                    Text("🟢 Eğitim  🟡 Eğlence  🔴 Oyun", fontSize = 10.sp, color = MutedText)
                }
                val bars = if (dayRecords.isNotEmpty()) {
                    dayRecords
                } else {
                    listOf(
                        CategoryUsageRecord("Bugün", totalEdu, totalGame, totalFun / 2, totalFun - totalFun / 2)
                    )
                }
                val maxBar = (bars.maxOfOrNull { it.educationMinutes + it.videoMinutes + it.socialMinutes + it.gameMinutes } ?: 0).coerceAtLeast(1)
                if (totalEdu + totalFun + totalGame == 0) {
                    Surface(color = SoftBackground, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Henüz kayıtlı kullanım verisi oluşmadı. Çocuk cihazı kullanıldıkça grafik otomatik dolacaktır.",
                            fontSize = 12.sp,
                            color = MutedText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    Canvas(modifier = Modifier.fillMaxWidth().height(130.dp)) {
                        val count = bars.size.coerceAtLeast(1)
                        val slotW = size.width / count
                        val barW = (slotW * 0.45f).coerceAtMost(42f)
                        bars.forEachIndexed { i, rec ->
                            val x = i * slotW + (slotW - barW) / 2f
                            val eduH = (rec.educationMinutes / maxBar.toFloat()) * (size.height - 16f)
                            val funH = ((rec.videoMinutes + rec.socialMinutes) / maxBar.toFloat()) * (size.height - 16f)
                            val gameH = (rec.gameMinutes / maxBar.toFloat()) * (size.height - 16f)
                            var yCursor = size.height
                            if (eduH > 0f) {
                                yCursor -= eduH
                                drawRoundRect(SafeGreen, topLeft = Offset(x, yCursor), size = Size(barW, eduH), cornerRadius = CornerRadius(6f, 6f))
                            }
                            if (funH > 0f) {
                                yCursor -= funH
                                drawRoundRect(AmberGold, topLeft = Offset(x, yCursor), size = Size(barW, funH), cornerRadius = CornerRadius(6f, 6f))
                            }
                            if (gameH > 0f) {
                                yCursor -= gameH
                                drawRoundRect(AlertRed, topLeft = Offset(x, yCursor), size = Size(barW, gameH), cornerRadius = CornerRadius(6f, 6f))
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        bars.forEach { rec ->
                            Text(rec.label.take(5), fontSize = 10.sp, color = MutedText, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        }
                    }
                }
                Text("Toplam Süre: ${formatMinsHm(totalEdu + totalFun + totalGame)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
            }
        }

        // En Çok Kullanılan Uygulamalar
        Text("En Çok Kullanılan Uygulamalar", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp, color = NavyDeep)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (topApps.isEmpty()) {
                Text(
                    "Bugün için uygulama kullanım kaydı henüz yok.",
                    fontSize = 12.sp,
                    color = MutedText,
                    modifier = Modifier.padding(16.dp)
                )
            } else {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    topApps.forEachIndexed { idx, app ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.appName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyDeep)
                                Text(app.category.label, fontSize = 10.5.sp, color = MutedText)
                            }
                            Text(formatMinsHm(app.usedMinutesToday), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = NavyPrimary)
                        }
                        if (idx < topApps.lastIndex) HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryDurationCard(title: String, value: String, subtitle: String, color: Color, modifier: Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
            Text(value, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = color)
            Text(subtitle, fontSize = 10.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal fun formatMinsHm(totalMinutes: Int): String {
    val safe = totalMinutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return if (h > 0) "$h sa ${m.toString().padStart(2, '0')} dk" else "$m dk"
}

// ============================================================================
// EKRAN 6: CANLI KONUM & HARİTA (6_harita_canli_konum.png)
// ============================================================================
@Composable
fun ParentLiveMapTab(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenNotifications: () -> Unit
) {
    val context = LocalContext.current
    var zoomLevel by remember { mutableFloatStateOf(1f) }
    var showAddSafeZoneDialog by remember { mutableStateOf(false) }
    val activeChild = state.children.find { it.childId == state.childId }
    val activeDev = state.childDevices.find { it.deviceId == state.selectedDeviceId } ?: state.childDevices.firstOrNull()
    val loc = state.currentLocation
    val safeZones = state.safeZones

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBackground)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Üst başlık + çocuk seçici chips
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("EvlatGüvende", fontSize = 11.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                        Text("Canlı Konum Takibi", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = NavyDeep)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { repo.requestLocationFromChild() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Konumu Yenile", tint = NavyPrimary)
                        }
                        IconButton(onClick = onOpenNotifications) {
                            Icon(Icons.Default.NotificationsNone, contentDescription = "Bildirimler", tint = NavyDeep)
                        }
                    }
                }
                if (state.children.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.children.forEach { cp ->
                            val sel = cp.childId == state.childId
                            Surface(
                                color = if (sel) SafeGreen else Color(0xFFF1F5F9),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.clickable { repo.selectChildProfile(cp.childId) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    ProfileAvatarView(emoji = cp.avatarEmoji, imageUri = cp.avatarImageUri, size = 22.dp)
                                    Text(
                                        if (sel) "${cp.name} (Aktif)" else cp.name,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (sel) Color.White else NavyDeep
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Harita Canvas kartı + Güvenli Alan Çemberi + Çocuk Marker + Zoom
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF6FF)),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().height(250.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 44f * zoomLevel
                    var gx = 0f
                    while (gx < size.width) {
                        drawLine(Color.White.copy(alpha = 0.7f), Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 2f)
                        gx += step
                    }
                    var gy = 0f
                    while (gy < size.height) {
                        drawLine(Color.White.copy(alpha = 0.7f), Offset(0f, gy), Offset(size.width, gy), strokeWidth = 2f)
                        gy += step
                    }
                    val zoneCenter = Offset(size.width * 0.34f, size.height * 0.44f)
                    val zoneR = 74f * zoomLevel.coerceIn(0.75f, 1.35f)
                    drawCircle(SafeGreen.copy(alpha = 0.16f), radius = zoneR, center = zoneCenter)
                    drawCircle(SafeGreen, radius = zoneR, center = zoneCenter, style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
                    val pinCenter = Offset(size.width * 0.56f, size.height * 0.48f)
                    drawCircle(NavyPrimary.copy(alpha = 0.18f), radius = 34f, center = pinCenter)
                }

                // Güvenli Alan Rozeti
                val firstSafe = safeZones.firstOrNull { !it.isRiskyZone }
                Surface(
                    color = SafeGreen,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                ) {
                    Text(
                        "✓ Güvenli Alan: ${firstSafe?.name ?: "Okul / Ev"}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                // Çocuk Avatar Konum Pin
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    ProfileAvatarView(
                        emoji = activeChild?.avatarEmoji ?: state.avatarEmoji,
                        imageUri = activeChild?.avatarImageUri ?: state.avatarImageUri,
                        size = 48.dp,
                        borderColor = NavyPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(color = Color.White, shape = RoundedCornerShape(10.dp), shadowElevation = 3.dp) {
                        val batt = activeDev?.batteryPercent ?: 85
                        val onlineLbl = if (state.isLiveOnline) "Çevrimiçi" else "Son Konum"
                        Text(
                            "📱 ${activeDev?.deviceName ?: "Cihaz"} · $onlineLbl · 🔋%$batt Pil",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = NavyDeep,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Sağ kontrol sütunu (Zoom + Güvenli Bölge Ekle)
                Column(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = { zoomLevel = (zoomLevel + 0.15f).coerceAtMost(1.5f) },
                        containerColor = Color.White,
                        contentColor = NavyDeep
                    ) { Text("+", fontWeight = FontWeight.ExtraBold) }
                    SmallFloatingActionButton(
                        onClick = { zoomLevel = (zoomLevel - 0.15f).coerceAtLeast(0.75f) },
                        containerColor = Color.White,
                        contentColor = NavyDeep
                    ) { Text("-", fontWeight = FontWeight.ExtraBold) }
                    SmallFloatingActionButton(
                        onClick = { showAddSafeZoneDialog = true },
                        containerColor = TealSecondary,
                        contentColor = Color.White
                    ) { Icon(Icons.Default.AddLocationAlt, contentDescription = "Güvenli Alan", modifier = Modifier.size(18.dp)) }
                }
            }
        }

        // Alt Adres + Haritalar & Süper Sinyal Kartı
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("📍 Son Görülen Adres", fontSize = 11.5.sp, color = MutedText, fontWeight = FontWeight.SemiBold)
                Text(loc.addressLabel.ifBlank { "Konum verisi bekleniyor" }, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = NavyDeep)
                val zoneSummary = if (loc.zoneName.isNotBlank()) "Güvenli Bölgede (${loc.zoneName})" else "Koordinat: ${"%.5f".format(loc.latitude)}, ${"%.5f".format(loc.longitude)}"
                Text("🛡️ $zoneSummary · Son güncelleme: ${formatTime(loc.timestamp)}", fontSize = 11.5.sp, color = SafeGreenDark, fontWeight = FontWeight.SemiBold)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val lat = loc.latitude
                            val lng = loc.longitude
                            val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(activeChild?.name ?: "Çocuk")})")
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, geoUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure {
                                openExternalUrl(context, "https://maps.google.com/?q=$lat,$lng")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Text("Haritalarda Aç", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { repo.sendLoudSignal(activeDev?.deviceId) },
                        border = BorderStroke(1.dp, TealSecondary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Text("🔔 Süper Sinyal Çaldır", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TealSecondary)
                    }
                }
            }
        }

        // Bugünkü Konum Geçmişi Zaman Çizelgesi
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🕒 Bugünkü Konum Geçmişi", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyDeep)
                if (state.locationHistory.isEmpty()) {
                    Text("Çocuk hareket ettikçe konum durakları burada kronolojik olarak sıralanır.", fontSize = 12.sp, color = MutedText)
                } else {
                    state.locationHistory.take(8).forEachIndexed { idx, pt ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(formatTime(pt.timestamp), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                            Text(pt.zoneName.ifBlank { pt.addressLabel }, fontSize = 12.sp, color = NavyDeep, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (idx < minOf(7, state.locationHistory.lastIndex)) HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }

    if (showAddSafeZoneDialog) {
        var zName by remember { mutableStateOf("Okul") }
        var zRadius by remember { mutableStateOf("250") }
        AlertDialog(
            onDismissRequest = { showAddSafeZoneDialog = false },
            title = { Text("Mevcut Konumu Güvenli Alan Yap", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = zName, onValueChange = { zName = it }, label = { Text("Bölge Adı (Örn: Okul, Ev)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = zRadius, onValueChange = { zRadius = it.filter(Char::isDigit) }, label = { Text("Yarıçap (metre)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    repo.addSafeZone(zName, loc.latitude, loc.longitude, (zRadius.toFloatOrNull() ?: 250f))
                    showAddSafeZoneDialog = false
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { showAddSafeZoneDialog = false }) { Text("İptal") } }
        )
    }
}

// ============================================================================
// EKRAN 7: AYARLAR VE AİLE YÖNETİMİ (7_ayarlar_yonetim.png)
// ============================================================================
@Composable
fun ParentSettingsAndFamilyTab(
    state: GuardianUiState,
    repo: GuardianRepository,
    onOpenQrForRole: (String) -> Unit,
    onOpenCreateChild: () -> Unit,
    onOpenUpdateCenter: () -> Unit
) {
    val context = LocalContext.current
    val baseHttp = remember(state.serverUrl) { OtaUpdateManager.wsToHttpBase(state.serverUrl) }
    val installedName = remember(context) { OtaUpdateManager.currentVersionName(context).ifBlank { "1.0.0" } }
    val installedCode = remember(context) { OtaUpdateManager.currentVersionCode(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBackground)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Ayarlar ve Aile Yönetimi", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = NavyDeep)
                Text("EvlatGüvende · Yönetici Paneli", fontSize = 11.5.sp, color = MutedText)
            }
            Surface(
                color = Color(0xFFEFF6FF),
                border = BorderStroke(1.dp, NavyPrimary.copy(alpha = 0.25f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.clickable { copyTextWithToast(context, "Aile Kodu", state.familyCode) }
            ) {
                Text(
                    "Aile Kodu: ${state.familyCode} ❐",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = NavyPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // 1. Uygulama Güncelleme & Durum
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🔄 Uygulama Güncelleme & Durum", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyDeep)
                    StatusPill(
                        text = if (state.availableUpdate != null) "Yeni Sürüm Var" else "✓ Güncel",
                        bgColor = if (state.availableUpdate != null) AmberGold else Color(0xFFDCFCE7),
                        textColor = if (state.availableUpdate != null) Color.White else Color(0xFF166534)
                    )
                }
                Text("Mevcut Sürüm: v$installedName (Yapı $installedCode)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NavyDeep)
                Button(
                    onClick = onOpenUpdateCenter,
                    colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (state.availableUpdate != null) "Uygulamayı Güncelle (v${state.availableUpdate.versionName})" else "Uygulamayı Güncelle / Kontrol Et",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 2. Uygulama Bağlantıları & Paylaşım
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🔗 Uygulama Bağlantıları & Paylaşım", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyDeep)
                LinkShareRow("Resmi Web & İndirme Sayfası", baseHttp, onCopy = { copyTextWithToast(context, "Web Linki", baseHttp) }, onOpen = { openExternalUrl(context, baseHttp) })
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))
                val apkLink = "$baseHttp/download/kalkanrehber.apk"
                LinkShareRow("Çocuk Cihazı APK İndirme Linki", apkLink, onCopy = { copyTextWithToast(context, "APK Linki", apkLink) }, onOpen = { openExternalUrl(context, apkLink) })
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))
                val guideLink = "$baseHttp/kilavuz"
                LinkShareRow("Kullanım Kılavuzu & Video Rehberi", guideLink, onCopy = { copyTextWithToast(context, "Kılavuz", guideLink) }, onOpen = { openExternalUrl(context, guideLink) })
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))
                val privacyLink = "$baseHttp/privacy"
                LinkShareRow("Gizlilik Politikası (KVKK)", privacyLink, onCopy = { copyTextWithToast(context, "Gizlilik Linki", privacyLink) }, onOpen = { openExternalUrl(context, privacyLink) })
            }
        }

        // 3. Veli, Çocuk ve Cihaz Yönetimi
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("👨‍👩‍👧‍👦 Veli, Çocuk ve Cihaz Yönetimi", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = NavyDeep)
                Text("VELİLER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MutedText)
                val parentsList = state.connectedParents.ifEmpty {
                    listOf(ConnectedParentInfo(state.thisDeviceId, state.thisDeviceName, state.parentTitle, state.parentContact, true))
                }
                parentsList.forEach { p ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileAvatarView(emoji = p.avatarEmoji, imageUri = p.avatarImageUri, size = 32.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${p.parentTitle} (${p.deviceName})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyDeep)
                            Text(if (p.deviceId == state.thisDeviceId) "Bu Cihaz • Yönetici" else "Senkron Veli", fontSize = 11.sp, color = MutedText)
                        }
                    }
                }
                OutlinedButton(onClick = { onOpenQrForRole("PARENT") }, shape = RoundedCornerShape(10.dp)) {
                    Text("+ Veli Ekle (QR)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                HorizontalDivider(color = BorderSubtle)
                Text("ÇOCUKLAR & CİHAZLAR", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MutedText)
                state.children.forEach { cp ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileAvatarView(emoji = cp.avatarEmoji, imageUri = cp.avatarImageUri, size = 32.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${cp.name} • ${cp.gradeLevel}. Sınıf", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyDeep)
                            val devsStr = cp.devices.joinToString(", ") { it.deviceName }.ifBlank { "Cihaz bekleniyor" }
                            Text(devsStr, fontSize = 11.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { repo.removeChildProfile(cp.childId) }) {
                            Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Çocuğu Kaldır", tint = AlertRed)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onOpenQrForRole("CHILD") }, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                        Text("+ QR ile Cihaz Ekle", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onOpenCreateChild, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                        Text("+ Manuel Çocuk Ekle", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkShareRow(title: String, url: String, onCopy: () -> Unit, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = NavyDeep)
            Text(url, fontSize = 11.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row {
            IconButton(onClick = onCopy) { Icon(Icons.Default.ContentCopy, contentDescription = "Kopyala", tint = NavyPrimary, modifier = Modifier.size(18.dp)) }
            IconButton(onClick = onOpen) { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Aç", tint = TealSecondary, modifier = Modifier.size(18.dp)) }
        }
    }
}
