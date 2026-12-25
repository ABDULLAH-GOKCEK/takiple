package com.yazili.cocuktakip.ui.parent

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.*
import com.yazili.cocuktakip.ui.components.StatusPill
import com.yazili.cocuktakip.ui.components.formatTime
import com.yazili.cocuktakip.ui.theme.*
import java.util.Locale

private val DAY_NAMES = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")

fun LazyListScope.parentGradeAndBehaviorItems(
    state: GuardianUiState,
    repo: GuardianRepository,
    customBehaviorNote: String,
    onCustomBehaviorNoteChange: (String) -> Unit
) {
    // 1. Sınıf & Maarif Ödül Süresi
    item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("🎓 Sınıf Düzeyi (1-12) & Maarif Ödülü", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items((1..12).toList()) { g ->
                FilterChip(
                    selected = state.gradeLevel == g,
                    onClick = { repo.setChildGradeLevel(g) },
                    label = { Text("$g. Sınıf", fontSize = 11.sp) }
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Maarif Ödülü:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            listOf(5, 10, 15, 30).forEach { mins ->
                FilterChip(
                    selected = state.maarifRewardMinutes == mins,
                    onClick = { repo.setMaarifRewardMinutes(mins) },
                    label = { Text("+${mins}dk", fontSize = 11.sp) }
                )
            }
        }
    }

    // 2. Davranış Puanlama (+/-)
    item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("🌟 Davranış Puanlama (+/- Süre & Bildirim)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                AssistChip(
                    onClick = { repo.logBehaviorScore("Ders Çalışma", 10, 5, "Çalışma") },
                    label = { Text("✓ Ders (+10dk/+5⭐)", fontSize = 11.sp, color = SafeGreen) }
                )
            }
            item {
                AssistChip(
                    onClick = { repo.logBehaviorScore("Ödev Tamamlama", 10, 5, "Ödev") },
                    label = { Text("✓ Ödev (+10dk/+5⭐)", fontSize = 11.sp, color = SafeGreen) }
                )
            }
            item {
                AssistChip(
                    onClick = { repo.logBehaviorScore("Ev İşlerine Yardım", 10, 5, "Sorumluluk") },
                    label = { Text("✓ Ev İşi (+10dk/+5⭐)", fontSize = 11.sp, color = SafeGreen) }
                )
            }
            item {
                AssistChip(
                    onClick = { repo.logBehaviorScore("Küfür / Kötü Davranış", -10, -5, "Uyarı") },
                    label = { Text("✕ Kötü Söz (-10dk/-5⭐)", fontSize = 11.sp, color = AlertRed) }
                )
            }
            item {
                AssistChip(
                    onClick = { repo.logBehaviorScore("Süre Kuralı İhlali", -15, -5, "Uyarı") },
                    label = { Text("✕ Kural İhlali (-15dk)", fontSize = 11.sp, color = AlertRed) }
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = customBehaviorNote,
                onValueChange = onCustomBehaviorNoteChange,
                label = { Text("Özel davranış notu") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = {
                    if (customBehaviorNote.isNotBlank()) {
                        repo.logBehaviorScore(customBehaviorNote, 10, 5)
                        onCustomBehaviorNoteChange("")
                    }
                }
            ) { Text("+10dk", fontSize = 11.sp, color = SafeGreen) }
            FilledTonalButton(
                onClick = {
                    if (customBehaviorNote.isNotBlank()) {
                        repo.logBehaviorScore(customBehaviorNote, -10, -5)
                        onCustomBehaviorNoteChange("")
                    }
                }
            ) { Text("-10dk", fontSize = 11.sp, color = AlertRed) }
        }
    }

    // 3. Çocuk Kişisel Hedef Onayları
    if (state.childGoals.isNotEmpty()) {
        item {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Text("🎯 Çocuk Hedefleri (${state.childGoals.size})", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
        }
        items(state.childGoals, key = { "goal_${it.id}" }) { goal ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${goal.category}: ${goal.title}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    val stText = when {
                        goal.status == RewardStatus.APPROVED -> "Onaylandı (+${goal.requestedRewardMinutes} dk)"
                        goal.status == RewardStatus.REJECTED -> "Reddedildi"
                        goal.completedAt > 0L -> "Çocuk tamamladı -> +${goal.requestedRewardMinutes} dk onay bekliyor"
                        else -> "Hedef devam ediyor"
                    }
                    Text(stText, fontSize = 11.sp, color = MutedText)
                }
                if (goal.status == RewardStatus.PENDING && goal.completedAt > 0L) {
                    TextButton(onClick = { repo.resolveChildGoal(goal.id, true) }) { Text("Onayla", color = SafeGreen, fontSize = 11.sp) }
                    TextButton(onClick = { repo.resolveChildGoal(goal.id, false) }) { Text("Red", color = AlertRed, fontSize = 11.sp) }
                } else {
                    StatusPill(goal.status.label, if (goal.status == RewardStatus.APPROVED) SafeGreen else MutedText)
                }
            }
        }
    }

    // 4. Haftalık Zaman Planlayıcı (Pzt-Paz)
}

fun LazyListScope.parentSchedulePlanningItems(
    state: GuardianUiState,
    repo: GuardianRepository,
    selectedClassDay: Int,
    onSelectClassDay: (Int) -> Unit,
    classTimeText: String,
    onClassTimeChange: (String) -> Unit,
    classSubjectText: String,
    onClassSubjectChange: (String) -> Unit
) {
    item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("📅 Haftalık Zaman Planlayıcı (Uyku / Ders)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
    }
    val weeklyList = state.weeklySchedules.ifEmpty { (1..7).map { WeeklyDaySchedule(dayOfWeek = it, enabled = false) } }
    items(weeklyList, key = { "w_${it.dayOfWeek}" }) { w ->
        val dayName = DAY_NAMES.getOrElse(w.dayOfWeek - 1) { "Gün" }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("$dayName (${w.mode.label})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("%02d:%02d - %02d:%02d".format(w.startHour, w.startMinute, w.endHour, w.endMinute), fontSize = 11.sp, color = MutedText)
            }
            TextButton(onClick = {
                val nextMode = if (w.mode == ScheduleMode.BEDTIME_LOCK) ScheduleMode.STUDY_MODE else ScheduleMode.BEDTIME_LOCK
                repo.updateWeeklySchedule(w.dayOfWeek, w.copy(mode = nextMode))
            }) {
                Text(if (w.mode == ScheduleMode.BEDTIME_LOCK) "Uyku" else "Ders", fontSize = 11.sp)
            }
            Switch(checked = w.enabled, onCheckedChange = { repo.updateWeeklySchedule(w.dayOfWeek, w.copy(enabled = it)) })
        }
    }

    // 5. Haftalık Ders Programı
    item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("📚 Haftalık Okul Ders Programı", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items((1..5).toList()) { d ->
                FilterChip(
                    selected = selectedClassDay == d,
                    onClick = { onSelectClassDay(d) },
                    label = { Text(DAY_NAMES[d - 1], fontSize = 11.sp) }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = classTimeText,
                onValueChange = onClassTimeChange,
                label = { Text("Saat (09:00)") },
                singleLine = true,
                modifier = Modifier.weight(0.9f)
            )
            OutlinedTextField(
                value = classSubjectText,
                onValueChange = onClassSubjectChange,
                label = { Text("Ders") },
                singleLine = true,
                modifier = Modifier.weight(1.2f)
            )
            Button(onClick = {
                if (classSubjectText.isNotBlank()) {
                    repo.addSchoolClass(selectedClassDay, classTimeText, classSubjectText)
                    onClassSubjectChange("")
                }
            }) { Text("Ekle", fontSize = 11.sp) }
        }
    }
    items(state.schoolTimetable, key = { "cls_${it.id}" }) { entry ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${DAY_NAMES.getOrElse(entry.dayOfWeek - 1) { "Gün" }} • ${entry.timeRange} • ${entry.subject}", fontSize = 12.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { repo.removeSchoolClass(entry.id) }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Sil", tint = AlertRed, modifier = Modifier.size(16.dp))
            }
        }
    }

    // 6. Ödül Kapsamındaki Uygulamalar
    if (state.appRules.isNotEmpty()) {
        item {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Text("🏆 Ödül Kapsamındaki Uygulamalar (30 dk = +10 dk)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
        }
        items(state.appRules.take(15), key = { "rewapp_${it.packageName}" }) { app ->
            val inReward = state.rewardApps.any { it.packageName == app.packageName }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${app.appName} (${app.category.label})", fontSize = 12.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = inReward,
                    onCheckedChange = { repo.toggleRewardApp(app.packageName, app.appName, 30, 10) }
                )
            }
        }
    }
}

@Composable
fun ParentCoParentPanel(state: GuardianUiState, repo: GuardianRepository) {
    val context = LocalContext.current
    var chatInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Bağlı Veliler & Canlı Sesli İletişim + Konum Paylaşımı
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("👨‍👩‍👧 Aile Velileri (${state.connectedParents.size.coerceAtLeast(1)})", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                if (state.connectedParents.isEmpty()) {
                    Text("Siz: ${state.parentTitle} (${state.parentContact.ifBlank { state.thisDeviceName }})", fontSize = 12.sp, color = MutedText)
                } else {
                    state.connectedParents.forEach { p ->
                        Text(
                            "${if (p.online) "🟢" else "⚪"} ${p.parentTitle} • ${p.deviceName} ${if (p.contactIdentity.isNotBlank()) "(${p.contactIdentity})" else ""}",
                            fontSize = 12.sp,
                            color = NavyPrimary
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (state.voiceState.active) repo.stopParentToParentVoiceCall()
                            else repo.startParentToParentVoiceCall()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = if (state.voiceState.active) AlertRed else NavyPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(if (state.voiceState.active) Icons.Default.CallEnd else Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (state.voiceState.active) "Sesi Bitir" else "Eşimle Konuş", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { repo.shareMyParentLocation() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp), tint = TealSecondary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Konumumu Paylaş", fontSize = 11.sp)
                    }
                }
                state.parentLocations.forEach { pl ->
                    Surface(
                        color = Color(0xFFECFEFF),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            val uri = Uri.parse("geo:${pl.latitude},${pl.longitude}?q=${pl.latitude},${pl.longitude}(${Uri.encode(pl.parentTitle)})")
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "📍 ${pl.parentTitle}: ${String.format(Locale.US, "%.4f, %.4f", pl.latitude, pl.longitude)} (${formatTime(pl.timestamp)})",
                                fontSize = 11.sp,
                                color = NavyPrimary
                            )
                            Text("Haritada Gör", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TealSecondary)
                        }
                    }
                }
            }
        }

        // Ebeveynler Arası Sohbet Geçmişi
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("💬 Ebeveyn Mesajlaşması", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.parentChatMessages.isEmpty()) {
                        item {
                            Text("Eşiniz/diğer veli ile buradan anlık yazışabilirsiniz.", fontSize = 12.sp, color = MutedText)
                        }
                    }
                    items(state.parentChatMessages, key = { it.id }) { m ->
                        val isMe = m.senderId == state.thisDeviceId
                        Surface(
                            color = if (isMe) Color(0xFFE0F2FE) else Color(0xFFF1F5F9),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text("${m.senderTitle} • ${formatTime(m.timestamp)}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TealSecondary)
                                Text(m.text, fontSize = 12.sp, color = NavyPrimary)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        label = { Text("Diğer veliye mesaj...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledIconButton(
                        onClick = {
                            if (chatInput.isNotBlank()) {
                                repo.sendParentChat(chatInput)
                                chatInput = ""
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = NavyPrimary)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Gönder")
                    }
                }
            }
        }
    }
}
