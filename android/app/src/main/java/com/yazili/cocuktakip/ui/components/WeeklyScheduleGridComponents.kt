package com.yazili.cocuktakip.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.ui.theme.*

private val WEEKDAY_SHORT_LABELS = listOf(
    1 to "Pzt",
    2 to "Sal",
    3 to "Çar",
    4 to "Per",
    5 to "Cum",
    6 to "Cmt",
    7 to "Paz"
)

/**
 * Tek Ekran (No-Scroll) Birleşik "Haftalık Çalışma Programı" Tablosu + 90 Dk Günlük Süre Kontrolü.
 * Hem Uzaktan Veli Paneli'nde hem de Çocuk Cihazı Yerel Veli Yönetimi'nde ortak kullanılır.
 */
@Composable
fun UnifiedWeeklyScheduleGridSection(
    state: GuardianUiState,
    repo: GuardianRepository,
    modifier: Modifier = Modifier
) {
    val grid = state.weeklyGrid
    val slots = grid.timeSlots.ifEmpty { DEFAULT_WEEKLY_TIME_SLOTS }
    val cells = grid.cells.ifEmpty { DEFAULT_WEEKLY_GRID_CELLS }

    var editingCell by remember { mutableStateOf<Pair<Int, ScheduleTimeSlot>?>(null) }
    var editingSlotTime by remember { mutableStateOf<ScheduleTimeSlot?>(null) }
    var bulkBlockTarget by remember { mutableStateOf<Boolean?>(null) } // false = Hafta İçi, true = Hafta Sonu
    var permissionActivity by remember { mutableStateOf<ScheduleActivityType?>(null) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }

    val totalPoolLimit = state.dailyLimitMinutes
    val remMins = ((totalPoolLimit + state.bonusMinutesToday) - state.usedMinutesToday).coerceAtLeast(0)

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 1. Günlük Ortak Kullanım Süresi (-15 dk / 90 dk / +15 dk)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "⏱ Günlük Ortak Süre (00:00 → 90 dk)",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = NavyDeep,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "Hak: $totalPoolLimit dk · Kalan: $remMins dk (Kullanılan ${state.usedMinutesToday} dk)",
                        fontSize = 10.sp,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = {
                            repo.adjustDailyLimitMinutes(-15)
                            feedbackMsg = "Günlük süre -15 dk güncellendi"
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("-15 dk", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = AlertRed)
                    }
                    FilledTonalButton(
                        onClick = {
                            repo.adjustDailyLimitMinutes(15)
                            feedbackMsg = "Günlük süre +15 dk artırıldı"
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFDCFCE7)),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("+15 dk", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = SafeGreenDark)
                    }
                }
            }
        }

        // 2. Tek Dokunuşla Toplu Blok Planlama + Etkinlik İzin Ayarları Şeridi
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = { bulkBlockTarget = false },
                colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(36.dp)
            ) {
                Icon(Icons.Default.WorkOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                AutoSizeText("Hafta İçi Bloğu Uygula", maxFontSize = 11.sp, minFontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Button(
                onClick = { bulkBlockTarget = true },
                colors = ButtonDefaults.buttonColors(containerColor = TealSecondary, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(36.dp)
            ) {
                Icon(Icons.Default.Weekend, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                AutoSizeText("Hafta Sonu Bloğu Uygula", maxFontSize = 11.sp, minFontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }

        // 3. Renk Kodlu Açıklama + Hızlı İzin Seçim Çipleri
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            ScheduleActivityType.entries.forEach { act ->
                val bg = Color(act.colorHex)
                Surface(
                    color = bg.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, bg),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.clickable {
                        if (act != ScheduleActivityType.FREE_TIME) {
                            permissionActivity = act
                        } else {
                            feedbackMsg = "Serbest Zaman: Kalıcı yasaklılar dışındaki tüm uygulamalar açıktır."
                        }
                    }
                ) {
                    Text(
                        text = if (act == ScheduleActivityType.FREE_TIME) "● ${act.shortLabel}" else "⚙ ${act.shortLabel}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (act == ScheduleActivityType.SLEEP_TIME) NavyDeep else bg,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
            }
        }

        feedbackMsg?.let { msg ->
            Text(
                text = "✅ $msg",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SafeGreenDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 4. Tek Ekran Renk Kodlu Matris: Yatay = Günler (Pzt–Paz), Dikey = Saat Dilimleri (Kaydırmasız)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Başlık Satırı: Saat | Pzt Sal Çar Per Cum Cmt Paz
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Saat",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MutedText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(46.dp)
                    )
                    WEEKDAY_SHORT_LABELS.forEach { (_, label) ->
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = NavyDeep,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

                // 6 Saat Dilimi Satırı -> Viewport içine tam sığar (weight(1f))
                slots.forEach { slot ->
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = SoftBackground,
                            border = BorderStroke(1.dp, BorderSubtle),
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier
                                .width(46.dp)
                                .fillMaxHeight()
                                .clickable { editingSlotTime = slot }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                                AutoSizeText(
                                    text = slot.label,
                                    maxFontSize = 10.sp,
                                    minFontSize = 7.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyDeep
                                )
                            }
                        }

                        WEEKDAY_SHORT_LABELS.forEach { (dow, _) ->
                            val act = cells.firstOrNull { it.dayOfWeek == dow && it.slotId == slot.slotId }?.activity
                                ?: ScheduleActivityType.FREE_TIME
                            val cellBg = Color(act.colorHex)
                            val cellFg = Color(act.textOnColorHex)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(cellBg.copy(alpha = 0.90f))
                                    .border(0.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
                                    .clickable { editingCell = dow to slot }
                                    .padding(horizontal = 2.dp)
                            ) {
                                AutoSizeText(
                                    text = act.shortLabel,
                                    maxFontSize = 9.5.sp,
                                    minFontSize = 7.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = cellFg
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Hücre Düzenleme Diyaloğu
    editingCell?.let { (dow, slot) ->
        val dayName = WEEKDAY_SHORT_LABELS.firstOrNull { it.first == dow }?.second ?: "Gün"
        val currentAct = cells.firstOrNull { it.dayOfWeek == dow && it.slotId == slot.slotId }?.activity
            ?: ScheduleActivityType.FREE_TIME
        var chosenAct by remember(dow, slot.slotId) { mutableStateOf(currentAct) }
        AlertDialog(
            onDismissRequest = { editingCell = null },
            title = { Text("$dayName · ${slot.label} Etkinliği", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Serbest Zaman'da yasaklı olmayan tüm uygulamalar açılır; diğerlerinde yalnızca izin verilenler çalışır.",
                        fontSize = 11.sp,
                        color = MutedText
                    )
                    ScheduleActivityType.entries.forEach { act ->
                        val bg = Color(act.colorHex)
                        val isSel = chosenAct == act
                        Surface(
                            color = if (isSel) bg else SoftBackground,
                            border = BorderStroke(1.dp, if (isSel) bg else BorderSubtle),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable { chosenAct = act }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    act.label,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSel) Color.White else NavyDeep
                                )
                                if (act != ScheduleActivityType.FREE_TIME) {
                                    TextButton(
                                        onClick = {
                                            editingCell = null
                                            permissionActivity = act
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            "İzinler",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSel) Color.White else TealSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    repo.setWeeklyGridCell(dow, slot.slotId, chosenAct)
                    feedbackMsg = "$dayName (${slot.label}) -> ${chosenAct.label}"
                    editingCell = null
                }) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { editingCell = null }) { Text("İptal") }
            }
        )
    }

    // Saat Dilimi Aralığı Düzenleme Diyaloğu
    editingSlotTime?.let { slot ->
        var sH by remember(slot.slotId) { mutableIntStateOf(slot.startHour) }
        var sM by remember(slot.slotId) { mutableIntStateOf(slot.startMinute) }
        var eH by remember(slot.slotId) { mutableIntStateOf(slot.endHour) }
        var eM by remember(slot.slotId) { mutableIntStateOf(slot.endMinute) }
        AlertDialog(
            onDismissRequest = { editingSlotTime = null },
            title = { Text("⏰ Saat Dilimini Düzenle (${slot.label})", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TimeSpinnerRow("Başlangıç", sH, sM, onHourDelta = { sH = (sH + it + 24) % 24 }, onMinDelta = { sM = (sM + it + 60) % 60 })
                    TimeSpinnerRow("Bitiş", eH, eM, onHourDelta = { eH = (eH + it + 24) % 24 }, onMinDelta = { eM = (eM + it + 60) % 60 })
                }
            },
            confirmButton = {
                Button(onClick = {
                    repo.updateScheduleTimeSlot(slot.slotId, sH, sM, eH, eM)
                    feedbackMsg = "Saat aralığı güncellendi"
                    editingSlotTime = null
                }) { Text("Güncelle") }
            },
            dismissButton = { TextButton(onClick = { editingSlotTime = null }) { Text("İptal") } }
        )
    }

    // Hafta İçi / Hafta Sonu Toplu Blok Uygulama Diyaloğu
    bulkBlockTarget?.let { isWeekend ->
        val daysSet = if (isWeekend) setOf(6, 7) else setOf(1, 2, 3, 4, 5)
        val blockName = if (isWeekend) "Hafta Sonu (Cmt-Paz)" else "Hafta İçi (Pzt-Cum)"
        var selectedSlotIds by remember(isWeekend) { mutableStateOf(slots.map { it.slotId }.toSet()) }
        var chosenAct by remember(isWeekend) {
            mutableStateOf(if (isWeekend) ScheduleActivityType.FREE_TIME else ScheduleActivityType.SCHOOL_TIME)
        }
        AlertDialog(
            onDismissRequest = { bulkBlockTarget = null },
            title = { Text("$blockName Bloğu Uygula", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saat Dilimleri:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        slots.forEach { sl ->
                            val sel = sl.slotId in selectedSlotIds
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    selectedSlotIds = if (sel && selectedSlotIds.size > 1) selectedSlotIds - sl.slotId else selectedSlotIds + sl.slotId
                                },
                                label = { Text(sl.label, fontSize = 10.5.sp) }
                            )
                        }
                    }
                    Text("Atanacak Etkinlik:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ScheduleActivityType.entries.forEach { act ->
                            val bg = Color(act.colorHex)
                            val isSel = chosenAct == act
                            Surface(
                                color = if (isSel) bg else SoftBackground,
                                border = BorderStroke(1.dp, if (isSel) bg else BorderSubtle),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().clickable { chosenAct = act }
                            ) {
                                Text(
                                    act.label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSel) Color.White else NavyDeep,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val (_, msg) = repo.applyActivityToDayBlock(daysSet, chosenAct, selectedSlotIds)
                    feedbackMsg = msg
                    bulkBlockTarget = null
                }) { Text("Bloka Uygula") }
            },
            dismissButton = { TextButton(onClick = { bulkBlockTarget = null }) { Text("İptal") } }
        )
    }

    // Seçili Etkinlik İçin İzinli Uygulama & Site Seçimi Diyaloğu
    permissionActivity?.let { targetAct ->
        val existingPerm = grid.activityPermissions.firstOrNull { it.activity == targetAct }
            ?: ActivityPermissionConfig(targetAct)
        var pickedPkgs by remember(targetAct) { mutableStateOf(existingPerm.allowedPackages.toSet()) }
        var domainText by remember(targetAct) { mutableStateOf(existingPerm.allowedDomains.joinToString(", ")) }
        AlertDialog(
            onDismissRequest = { permissionActivity = null },
            title = { Text("⚙ ${targetAct.label} İzinleri", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Bu saat diliminde çocuk yalnızca aşağıda işaretlenen uygulama ve siteleri açabilir:",
                        fontSize = 11.sp,
                        color = MutedText
                    )
                    OutlinedTextField(
                        value = domainText,
                        onValueChange = { domainText = it },
                        label = { Text("İzinli Siteler (virgülle)") },
                        placeholder = { Text("eba.gov.tr, mebi.eba.gov.tr") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("İzinli Uygulamalar (${pickedPkgs.size} seçili):", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                    LazyColumn(modifier = Modifier.weight(1f, fill = false).heightIn(max = 200.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(state.appRules, key = { it.packageName }) { rule ->
                            val checked = rule.packageName in pickedPkgs
                            Surface(
                                color = if (checked) Color(0xFFDCFCE7) else SoftBackground,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (checked) SafeGreen else BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    pickedPkgs = if (checked) pickedPkgs - rule.packageName else pickedPkgs + rule.packageName
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(rule.appName, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = NavyDeep, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Checkbox(checked = checked, onCheckedChange = {
                                        pickedPkgs = if (it) pickedPkgs + rule.packageName else pickedPkgs - rule.packageName
                                    })
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val domains = domainText.split(",", ";", " ").map { it.trim() }.filter { it.isNotBlank() }
                    repo.updateActivityPermission(targetAct, pickedPkgs.toList(), domains)
                    feedbackMsg = "${targetAct.label} izinleri kaydedildi"
                    permissionActivity = null
                }) { Text("İzinleri Kaydet") }
            },
            dismissButton = { TextButton(onClick = { permissionActivity = null }) { Text("İptal") } }
        )
    }
}

@Composable
private fun TimeSpinnerRow(
    label: String,
    hour: Int,
    minute: Int,
    onHourDelta: (Int) -> Unit,
    onMinDelta: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { onHourDelta(-1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(30.dp)) { Text("-") }
            Text("%02d".format(hour), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = NavyPrimary)
            OutlinedButton(onClick = { onHourDelta(1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(30.dp)) { Text("+") }
            Text(":", fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { onMinDelta(-15) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(30.dp)) { Text("-") }
            Text("%02d".format(minute), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = NavyPrimary)
            OutlinedButton(onClick = { onMinDelta(15) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(30.dp)) { Text("+") }
        }
    }
}

@Composable
fun ParentWeeklyScheduleSubScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    onBack: () -> Unit
) {
    val selectedChild = state.children.find { it.childId == state.childId }
    Scaffold(
        containerColor = SoftBackground,
        topBar = {
            Surface(color = Color.White, shadowElevation = 2.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = NavyDeep)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Haftalık Çalışma Programı", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp, color = NavyDeep)
                        Text(
                            "${selectedChild?.name ?: state.childName.ifBlank { "Çocuk" }} • Tek Ekran Plan & 90 Dk Süre",
                            fontSize = 11.sp,
                            color = MutedText
                        )
                    }
                }
            }
        }
    ) { pad ->
        UnifiedWeeklyScheduleGridSection(
            state = state,
            repo = repo,
            modifier = Modifier.padding(pad)
        )
    }
}
