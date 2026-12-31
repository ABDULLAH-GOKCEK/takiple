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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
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
 * Tek Ekran 7 Gün x 10 Oda (Sütun) Birleşik "Haftalık Çalışma Programı" Tablosu + 90 Dk Günlük Serbest Süre Kartı.
 * Hem Uzaktan Veli Paneli'nde hem Çocuk Cihazı PIN'li Yerel Veli Yönetimi'nde ortak kullanılır.
 */
@Composable
fun UnifiedWeeklyScheduleGridSection(
    state: GuardianUiState,
    repo: GuardianRepository,
    modifier: Modifier = Modifier
) {
    val grid = state.weeklyGrid
    val roomsByDay = remember(grid.rooms) {
        (1..7).associateWith { d ->
            grid.rooms.filter { it.dayOfWeek == d }.associateBy { it.roomIndex }
        }
    }

    var selectedBrushActivity by remember { mutableStateOf(ScheduleActivityType.STUDY_TIME) }
    var editingRoomTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) } // (dayOfWeek, roomIndex)
    var dayCopyDialogTarget by remember { mutableStateOf<Int?>(null) }
    var bulkBlockTarget by remember { mutableStateOf<Boolean?>(null) } // false = Hafta İçi, true = Hafta Sonu
    var showCopyToChildrenDialog by remember { mutableStateOf(false) }
    var permissionActivity by remember { mutableStateOf<ScheduleActivityType?>(null) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }

    val horizontalScrollState = rememberScrollState()
    val totalPoolLimit = state.dailyLimitMinutes
    val remMins = ((totalPoolLimit + state.bonusMinutesToday) - state.usedMinutesToday).coerceAtLeast(0)
    val otherChildren = remember(state.children, state.childId) {
        state.children.filter { it.childId != state.childId && it.name.isNotBlank() }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 1. Üst Başlık & Kota Kartı (Günlük Serbest Zaman Süresi: 90 dk, -15 / +15 dk, 00:00 yenileme)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "⏱ Günlük Serbest Zaman Süresi",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = NavyDeep,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Kota: $totalPoolLimit dk · Kalan: $remMins dk",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = NavyPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = {
                            repo.adjustDailyLimitMinutes(-15)
                            feedbackMsg = "Günlük serbest süre -15 dk güncellendi"
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFFEE2E2)),
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f).defaultMinSize(minWidth = 1.dp, minHeight = 1.dp).height(32.dp)
                    ) {
                        Text("-15 dk", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = AlertRed, maxLines = 1, softWrap = false)
                    }
                    FilledTonalButton(
                        onClick = {
                            repo.adjustDailyLimitMinutes(-5)
                            feedbackMsg = "Günlük serbest süre -5 dk güncellendi"
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFFEF2F2)),
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f).defaultMinSize(minWidth = 1.dp, minHeight = 1.dp).height(32.dp)
                    ) {
                        Text("-5 dk", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = AlertRed, maxLines = 1, softWrap = false)
                    }
                    FilledTonalButton(
                        onClick = {
                            repo.adjustDailyLimitMinutes(5)
                            feedbackMsg = "Günlük serbest süre +5 dk artırıldı"
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFECFDF5)),
                        modifier = Modifier.weight(1f).defaultMinSize(minWidth = 1.dp, minHeight = 1.dp).height(32.dp)
                    ) {
                        Text("+5 dk", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = SafeGreenDark, maxLines = 1, softWrap = false)
                    }
                    FilledTonalButton(
                        onClick = {
                            repo.adjustDailyLimitMinutes(15)
                            feedbackMsg = "Günlük serbest süre +15 dk artırıldı"
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFDCFCE7)),
                        modifier = Modifier.weight(1f).defaultMinSize(minWidth = 1.dp, minHeight = 1.dp).height(32.dp)
                    ) {
                        Text("+15 dk", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = SafeGreenDark, maxLines = 1, softWrap = false)
                    }
                }
                Text(
                    "Kullanım: ${state.usedMinutesToday} dk · Gece Otomatik Sıfırlama: 00:00",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NavyPrimary
                )
            }
        }

        // 2. Hızlı Blok Uygulama & Çocuklar Arası Plan Aktarımı
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = { bulkBlockTarget = false },
                colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(34.dp)
            ) {
                Icon(Icons.Default.WorkOutline, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(modifier = Modifier.width(3.dp))
                AutoSizeText("Hafta İçi Blok", maxFontSize = 10.5.sp, minFontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Button(
                onClick = { bulkBlockTarget = true },
                colors = ButtonDefaults.buttonColors(containerColor = TealSecondary, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(34.dp)
            ) {
                Icon(Icons.Default.Weekend, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(modifier = Modifier.width(3.dp))
                AutoSizeText("Hafta Sonu Blok", maxFontSize = 10.5.sp, minFontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            if (otherChildren.isNotEmpty()) {
                OutlinedButton(
                    onClick = { showCopyToChildrenDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = NavyPrimary, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    AutoSizeText("Çocuklara Aktar", maxFontSize = 10.5.sp, minFontSize = 8.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
                }
            }
        }

        // 3. Yatay Etkinlik Seçici Üst Bar (Ders Çalışma, Ödev, Online Ders, Okul, Kitap Okuma, Uyku)
        // Boş/seçilmeyen tüm saatler otomatik Serbest Zaman sayılır.
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PRIMARY_SCHEDULE_ACTIVITIES.forEach { act ->
                val bg = Color(act.colorHex)
                val isSelected = selectedBrushActivity == act
                Surface(
                    color = if (isSelected) bg else Color.White,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, bg),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clickable { selectedBrushActivity = act }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                        if (isSelected) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                        }
                        Text(
                            text = act.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) Color.White else if (act == ScheduleActivityType.SLEEP_TIME) NavyDeep else bg,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Text(
            text = "⏰ Plana girilmeyen saatler otomatik Serbest Zaman sayılır (Kara Liste + Günlük Kota).",
            fontSize = 10.sp,
            color = MutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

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

        // 4. Dikey Günler (Pzt–Paz) + Yatay 10 Oda (Sütun) Tablosu
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Başlık Satırı: Sabit "Saat" | Yatay Kaydırılabilir Oda 1 .. Oda 10
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Gün",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MutedText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(42.dp)
                    )
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(horizontalScrollState),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (roomIdx in 0 until MAX_WEEKLY_ROOMS_PER_DAY) {
                            Text(
                                text = "Oda ${roomIdx + 1}",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MutedText,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(86.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

                // 7 Dikey Gün Satırı (Pzt - Paz) — her birinin sağında yatay 10 oda
                WEEKDAY_SHORT_LABELS.forEach { (dow, dayLabel) ->
                    val dayRooms = roomsByDay[dow].orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Gün etiketi — dokunulursa o gün satırını hafta içine / tüm haftaya kopyalar
                        Surface(
                            color = SoftBackground,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier
                                .width(42.dp)
                                .fillMaxHeight()
                                .clickable { dayCopyDialogTarget = dow }
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            ) {
                                Text(
                                    text = dayLabel,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = NavyDeep
                                )
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Günü Kopyala",
                                    tint = MutedText,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        Row(
                            modifier = Modifier.weight(1f).fillMaxHeight().horizontalScroll(horizontalScrollState),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (roomIdx in 0 until MAX_WEEKLY_ROOMS_PER_DAY) {
                                val room = dayRooms[roomIdx]
                                val act = room?.activity
                                if (room != null && act != null) {
                                    val cellBg = Color(act.colorHex)
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .width(86.dp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(cellBg)
                                            .clickable { editingRoomTarget = dow to roomIdx }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            AutoSizeText(
                                                text = room.timeRangeLabel,
                                                maxFontSize = 9.5.sp,
                                                minFontSize = 7.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White
                                            )
                                            AutoSizeText(
                                                text = act.shortLabel,
                                                maxFontSize = 10.5.sp,
                                                minFontSize = 8.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .width(86.dp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(SoftBackground)
                                            .border(1.dp, BorderSubtle, RoundedCornerShape(9.dp))
                                            .clickable { editingRoomTarget = dow to roomIdx }
                                    ) {
                                        Text(
                                            text = "+ Ekle",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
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

        // 5. Alt Etkinlik Kural Özeti & İzinli Liste (Beyaz/Kara Liste) Hızlı Erişim Şeridi
        Surface(
            color = Color.White,
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "✏️ Seçili Etkinlik: ${selectedBrushActivity.label}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = NavyDeep,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (selectedBrushActivity == ScheduleActivityType.FREE_TIME) {
                            "Kara listedeki uygulamalar/siteler dışında her şey açık (90 dk kota)."
                        } else {
                            "Sadece İzinli (Beyaz Liste) uygulamalar & web siteleri açık."
                        },
                        fontSize = 10.sp,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (selectedBrushActivity != ScheduleActivityType.FREE_TIME) {
                    Button(
                        onClick = { permissionActivity = selectedBrushActivity },
                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("İzinler", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Oda Düzenleme / Saat:Dakika Girişi & Temizleme Diyaloğu
    editingRoomTarget?.let { (dow, roomIdx) ->
        val dayName = WEEKDAY_SHORT_LABELS.firstOrNull { it.first == dow }?.second ?: "Gün"
        val existingRoom = roomsByDay[dow]?.get(roomIdx)
        val prevRoom = if (roomIdx > 0) roomsByDay[dow]?.get(roomIdx - 1) else null
        val defaultStartH = existingRoom?.startHour ?: prevRoom?.endHour ?: 17
        val defaultStartM = existingRoom?.startMinute ?: prevRoom?.endMinute ?: 0
        val defaultEndH = existingRoom?.endHour ?: ((defaultStartH + 1) % 24)
        val defaultEndM = existingRoom?.endMinute ?: defaultStartM

        var chosenAct by remember(dow, roomIdx) {
            mutableStateOf(existingRoom?.activity ?: selectedBrushActivity)
        }
        var sH by remember(dow, roomIdx) { mutableIntStateOf(defaultStartH) }
        var sM by remember(dow, roomIdx) { mutableIntStateOf(defaultStartM) }
        var eH by remember(dow, roomIdx) { mutableIntStateOf(defaultEndH) }
        var eM by remember(dow, roomIdx) { mutableIntStateOf(defaultEndM) }

        AlertDialog(
            onDismissRequest = { editingRoomTarget = null },
            title = {
                Text(
                    "$dayName · Oda ${roomIdx + 1}",
                    fontWeight = FontWeight.Bold,
                    color = NavyDeep
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Etkinlik seçici (yatay)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PRIMARY_SCHEDULE_ACTIVITIES.forEach { act ->
                            val bg = Color(act.colorHex)
                            val isSel = chosenAct == act
                            Surface(
                                color = if (isSel) bg else SoftBackground,
                                border = BorderStroke(1.dp, bg),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable { chosenAct = act }
                            ) {
                                Text(
                                    act.label,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSel) Color.White else if (act == ScheduleActivityType.SLEEP_TIME) NavyDeep else bg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    // Başlangıç ve Bitiş Saat:Dakika seçici
                    HourMinutePickerRow(
                        label = "Başlangıç",
                        hour = sH,
                        minute = sM,
                        onHourChange = { sH = it },
                        onMinuteChange = { sM = it }
                    )
                    HourMinutePickerRow(
                        label = "Bitiş",
                        hour = eH,
                        minute = eM,
                        onHourChange = { eH = it },
                        onMinuteChange = { eM = it }
                    )

                    if (chosenAct != ScheduleActivityType.FREE_TIME) {
                        OutlinedButton(
                            onClick = { permissionActivity = chosenAct },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("${chosenAct.label} İzinli Uygulama & Siteler", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (existingRoom?.isFilled == true) {
                        OutlinedButton(
                            onClick = {
                                repo.clearWeeklyRoomEntry(dow, roomIdx)
                                feedbackMsg = "$dayName Oda ${roomIdx + 1} temizlendi"
                                editingRoomTarget = null
                            },
                            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = AlertRed, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Odayı Temizle (Sil)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AlertRed)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    repo.setWeeklyRoomEntry(dow, roomIdx, chosenAct, sH, sM, eH, eM)
                    selectedBrushActivity = chosenAct
                    feedbackMsg = "$dayName (${ "%02d:%02d-%02d:%02d".format(sH, sM, eH, eM) }) ${chosenAct.label} kaydedildi"
                    editingRoomTarget = null
                }) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { editingRoomTarget = null }) { Text("İptal") }
            }
        )
    }

    // Gün Satırını Seçmeli Kopyalama Diyaloğu ("Seçilen Günler", "Hafta İçi", "Hafta Sonu", "Tüm Hafta")
    dayCopyDialogTarget?.let { srcDow ->
        val srcLabel = WEEKDAY_SHORT_LABELS.firstOrNull { it.first == srcDow }?.second ?: "Gün"
        var selectedDays by remember(srcDow) {
            mutableStateOf(
                if (srcDow in 1..5) setOf(1, 2, 3, 4, 5) - srcDow else setOf(6, 7) - srcDow
            )
        }
        AlertDialog(
            onDismissRequest = { dayCopyDialogTarget = null },
            title = { Text("📋 $srcLabel Planını Diğer Günlere Aktar", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Aktarmak istediğiniz günleri seçin ($srcLabel odaları birebir kopyalanır):",
                        fontSize = 11.5.sp,
                        color = MutedText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        WEEKDAY_SHORT_LABELS.filter { it.first != srcDow }.forEach { (dow, lbl) ->
                            val sel = dow in selectedDays
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    selectedDays = if (sel) selectedDays - dow else selectedDays + dow
                                },
                                label = { Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            val (_, msg) = repo.copyDayRoomsToTargets(srcDow, selectedDays)
                            feedbackMsg = "$srcLabel -> Seçili günler: $msg"
                            dayCopyDialogTarget = null
                        },
                        enabled = selectedDays.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Seçili Günlere Aktar (${selectedDays.size} gün)") }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                val (_, msg) = repo.copyDayRoomsToTargets(srcDow, setOf(1, 2, 3, 4, 5))
                                feedbackMsg = "$srcLabel -> Hafta İçi: $msg"
                                dayCopyDialogTarget = null
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Hafta İçi", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = {
                                val (_, msg) = repo.copyDayRoomsToTargets(srcDow, (1..7).toSet())
                                feedbackMsg = "$srcLabel -> Tüm Hafta: $msg"
                                dayCopyDialogTarget = null
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Tüm Hafta", fontSize = 11.sp) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { dayCopyDialogTarget = null }) { Text("Kapat") }
            }
        )
    }

    // Bir Çocuğun Planını Diğer Çocuklara Aktarma Diyaloğu
    if (showCopyToChildrenDialog && otherChildren.isNotEmpty()) {
        var pickedChildIds by remember { mutableStateOf(otherChildren.map { it.childId }.toSet()) }
        val sourceChildName = state.children.find { it.childId == state.childId }?.name ?: state.childName.ifBlank { "Mevcut Çocuk" }
        AlertDialog(
            onDismissRequest = { showCopyToChildrenDialog = false },
            title = { Text("👥 Planı Diğer Çocuklara Aktar", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "$sourceChildName için oluşturulan 7×10 çalışma programı ve beyaz listeler seçilen çocuklara kopyalanır:",
                        fontSize = 11.5.sp,
                        color = MutedText
                    )
                    otherChildren.forEach { ch ->
                        val checked = ch.childId in pickedChildIds
                        Surface(
                            color = if (checked) Color(0xFFDCFCE7) else SoftBackground,
                            border = BorderStroke(1.dp, if (checked) SafeGreen else BorderSubtle),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                pickedChildIds = if (checked) pickedChildIds - ch.childId else pickedChildIds + ch.childId
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${ch.name} · ${ch.gradeLevel}. Sınıf", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { pickedChildIds = if (it) pickedChildIds + ch.childId else pickedChildIds - ch.childId }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val (_, msg) = repo.copyWeeklyPlanToChildren(state.childId, pickedChildIds)
                        feedbackMsg = msg
                        showCopyToChildrenDialog = false
                    },
                    enabled = pickedChildIds.isNotEmpty()
                ) { Text("Seçili Çocuklara Aktar") }
            },
            dismissButton = {
                TextButton(onClick = { showCopyToChildrenDialog = false }) { Text("İptal") }
            }
        )
    }

    // Hafta İçi / Hafta Sonu Örnek Blok Uygula Diyaloğu
    bulkBlockTarget?.let { isWeekend ->
        val daysSet = if (isWeekend) setOf(6, 7) else setOf(1, 2, 3, 4, 5)
        val blockName = if (isWeekend) "Hafta Sonu (Cmt-Paz)" else "Hafta İçi (Pzt-Cum)"
        var selectedPresetIdx by remember(isWeekend) { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { bulkBlockTarget = null },
            title = { Text("$blockName Bloğu Uygula", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Seçili şablon ilgili günlerin odalarına topluca uygulanır:", fontSize = 11.5.sp, color = MutedText)
                    val presetOptions = if (isWeekend) {
                        listOf(
                            "Önerilen Hafta Sonu (Serbest + Kitap + Ödev + Uyku)" to listOf(
                                ScheduleRoomEntry(6, 0, ScheduleActivityType.FREE_TIME, 9, 0, 12, 0),
                                ScheduleRoomEntry(6, 1, ScheduleActivityType.BOOK_READING, 12, 0, 14, 0),
                                ScheduleRoomEntry(6, 2, ScheduleActivityType.FREE_TIME, 14, 0, 17, 0),
                                ScheduleRoomEntry(6, 3, ScheduleActivityType.HOMEWORK_TIME, 17, 0, 19, 0),
                                ScheduleRoomEntry(6, 4, ScheduleActivityType.SLEEP_TIME, 21, 30, 8, 0)
                            ),
                            "Tüm Gün Serbest + Gece Uyku (22:00-08:00)" to listOf(
                                ScheduleRoomEntry(6, 0, ScheduleActivityType.FREE_TIME, 8, 0, 22, 0),
                                ScheduleRoomEntry(6, 1, ScheduleActivityType.SLEEP_TIME, 22, 0, 8, 0)
                            ),
                            "Odaları Temizle (Tam Serbest)" to emptyList()
                        )
                    } else {
                        listOf(
                            "Önerilen Okul Günü (Okul + Serbest + Ödev + Kitap + Uyku)" to listOf(
                                ScheduleRoomEntry(1, 0, ScheduleActivityType.SCHOOL_TIME, 8, 30, 15, 30),
                                ScheduleRoomEntry(1, 1, ScheduleActivityType.FREE_TIME, 15, 30, 17, 0),
                                ScheduleRoomEntry(1, 2, ScheduleActivityType.HOMEWORK_TIME, 17, 0, 18, 30),
                                ScheduleRoomEntry(1, 3, ScheduleActivityType.BOOK_READING, 18, 30, 21, 0),
                                ScheduleRoomEntry(1, 4, ScheduleActivityType.SLEEP_TIME, 21, 0, 7, 30)
                            ),
                            "Online Ders + Ödev + Uyku" to listOf(
                                ScheduleRoomEntry(1, 0, ScheduleActivityType.ONLINE_CLASS, 9, 0, 14, 0),
                                ScheduleRoomEntry(1, 1, ScheduleActivityType.FREE_TIME, 14, 0, 17, 0),
                                ScheduleRoomEntry(1, 2, ScheduleActivityType.HOMEWORK_TIME, 17, 0, 19, 30),
                                ScheduleRoomEntry(1, 3, ScheduleActivityType.SLEEP_TIME, 21, 30, 7, 30)
                            ),
                            "Odaları Temizle (Tam Serbest)" to emptyList()
                        )
                    }
                    presetOptions.forEachIndexed { idx, (label, _) ->
                        val isSel = selectedPresetIdx == idx
                        Surface(
                            color = if (isSel) NavyPrimary else SoftBackground,
                            border = BorderStroke(1.dp, if (isSel) NavyPrimary else BorderSubtle),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable { selectedPresetIdx = idx }
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSel) Color.White else NavyDeep,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val presetRooms = if (isWeekend) {
                        when (selectedPresetIdx) {
                            0 -> listOf(
                                ScheduleRoomEntry(6, 0, ScheduleActivityType.FREE_TIME, 9, 0, 12, 0),
                                ScheduleRoomEntry(6, 1, ScheduleActivityType.BOOK_READING, 12, 0, 14, 0),
                                ScheduleRoomEntry(6, 2, ScheduleActivityType.FREE_TIME, 14, 0, 17, 0),
                                ScheduleRoomEntry(6, 3, ScheduleActivityType.HOMEWORK_TIME, 17, 0, 19, 0),
                                ScheduleRoomEntry(6, 4, ScheduleActivityType.SLEEP_TIME, 21, 30, 8, 0)
                            )
                            1 -> listOf(
                                ScheduleRoomEntry(6, 0, ScheduleActivityType.FREE_TIME, 8, 0, 22, 0),
                                ScheduleRoomEntry(6, 1, ScheduleActivityType.SLEEP_TIME, 22, 0, 8, 0)
                            )
                            else -> emptyList()
                        }
                    } else {
                        when (selectedPresetIdx) {
                            0 -> listOf(
                                ScheduleRoomEntry(1, 0, ScheduleActivityType.SCHOOL_TIME, 8, 30, 15, 30),
                                ScheduleRoomEntry(1, 1, ScheduleActivityType.FREE_TIME, 15, 30, 17, 0),
                                ScheduleRoomEntry(1, 2, ScheduleActivityType.HOMEWORK_TIME, 17, 0, 18, 30),
                                ScheduleRoomEntry(1, 3, ScheduleActivityType.BOOK_READING, 18, 30, 21, 0),
                                ScheduleRoomEntry(1, 4, ScheduleActivityType.SLEEP_TIME, 21, 0, 7, 30)
                            )
                            1 -> listOf(
                                ScheduleRoomEntry(1, 0, ScheduleActivityType.ONLINE_CLASS, 9, 0, 14, 0),
                                ScheduleRoomEntry(1, 1, ScheduleActivityType.FREE_TIME, 14, 0, 17, 0),
                                ScheduleRoomEntry(1, 2, ScheduleActivityType.HOMEWORK_TIME, 17, 0, 19, 30),
                                ScheduleRoomEntry(1, 3, ScheduleActivityType.SLEEP_TIME, 21, 30, 7, 30)
                            )
                            else -> emptyList()
                        }
                    }
                    val (_, msg) = repo.applyPresetRoomsForBlock(daysSet, presetRooms)
                    feedbackMsg = msg
                    bulkBlockTarget = null
                }) { Text("Uygula") }
            },
            dismissButton = { TextButton(onClick = { bulkBlockTarget = null }) { Text("İptal") } }
        )
    }

    // Seçili Etkinlik İçin İzinli (Beyaz Liste) Uygulama & Web Sitesi Seçimi Diyaloğu
    permissionActivity?.let { targetAct ->
        val existingPerm = grid.activityPermissions.firstOrNull { it.activity == targetAct }
            ?: ActivityPermissionConfig(targetAct)
        var pickedPkgs by remember(targetAct) { mutableStateOf(existingPerm.allowedPackages.toSet()) }
        var domainText by remember(targetAct) { mutableStateOf(existingPerm.allowedDomains.joinToString(", ")) }
        AlertDialog(
            onDismissRequest = { permissionActivity = null },
            title = { Text("⚙ ${targetAct.label} İzinleri (Beyaz Liste)", fontWeight = FontWeight.Bold, color = NavyDeep) },
            text = {
                Column(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (targetAct == ScheduleActivityType.SLEEP_TIME) {
                            "Uyku sırasında izinli liste boş bırakılırsa (yalnız acil arama/saat hariç) tüm uygulamalar ve siteler kapatılır."
                        } else {
                            "Bu dilimde çocuk yalnızca işaretlediğiniz uygulama ve web sitelerini açabilir:"
                        },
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
                    if (state.appRules.isEmpty()) {
                        Text(
                            "Çocuk cihazından uygulama listesi bekleniyor (çevrimiçi olunca otomatik yüklenir).",
                            fontSize = 11.sp,
                            color = MutedText
                        )
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f, fill = false).heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
private fun HourMinutePickerRow(
    label: String,
    hour: Int,
    minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit
) {
    Surface(
        color = SoftBackground,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyDeep)
                Text(
                    "%02d:%02d".format(hour, minute),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = NavyPrimary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Saat:", fontSize = 10.5.sp, color = MutedText)
                    OutlinedButton(onClick = { onHourChange((hour + 23) % 24) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(28.dp)) { Text("-") }
                    OutlinedButton(onClick = { onHourChange((hour + 1) % 24) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(28.dp)) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Dk:", fontSize = 10.5.sp, color = MutedText)
                    OutlinedButton(onClick = { onMinuteChange((minute + 45) % 60) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(32.dp)) { Text("-15", fontSize = 9.5.sp) }
                    OutlinedButton(onClick = { onMinuteChange((minute + 59) % 60) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(28.dp)) { Text("-1", fontSize = 9.5.sp) }
                    OutlinedButton(onClick = { onMinuteChange((minute + 1) % 60) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(28.dp)) { Text("+1", fontSize = 9.5.sp) }
                    OutlinedButton(onClick = { onMinuteChange((minute + 15) % 60) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(32.dp)) { Text("+15", fontSize = 9.5.sp) }
                }
            }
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
                            "${selectedChild?.name ?: state.childName.ifBlank { "Çocuk" }} · Tek Ekran Plan & 90 Dk Süre",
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
