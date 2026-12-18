package com.yazili.cocuktakip.ui.child

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.data.MaarifCurriculumEngine
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.ui.theme.AlertRed
import com.yazili.cocuktakip.ui.theme.AmberGold
import com.yazili.cocuktakip.ui.theme.BorderSubtle
import com.yazili.cocuktakip.ui.theme.MutedText
import com.yazili.cocuktakip.ui.theme.NavyPrimary
import com.yazili.cocuktakip.ui.theme.SafeGreen
import com.yazili.cocuktakip.ui.theme.TealSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Birleşik Günlük Eğitim Görevi Kilidi (Türkiye Yüzyılı Maarif Modeli 6 Ders + Okuduğunu Anlama 3 Test).
 * - Öğrenci her iki bölümü de o gün (YYYY-MM-DD) içinde tamamlamadan cihaz kilidi açılmaz.
 * - Her iki bölüm tamamlandığında tarih kaydedilir ve o gün boyunca bir daha sorulmaz; ertesi gün (00:00) yeni sorular gelir.
 * - Veli sınıfı güncellediğinde sorular ve okuma parçası anında yeni sınıfa göre yenilenir.
 * - Acil SOS ve Veli PIN butonları kilit ekranında her zaman çalışır.
 */
@Composable
fun MaarifAndReadingGateScreen(
    state: GuardianUiState,
    repo: GuardianRepository,
    isModalOverlay: Boolean = true,
    onCloseIfOptional: (() -> Unit)? = null
) {
    val grade = state.gradeLevel.coerceIn(1, 12)
    val todayKey = remember(state.lastResetDateKey) {
        state.lastResetDateKey.ifBlank { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    }
    val questions = remember(grade, todayKey) { MaarifCurriculumEngine.getDailyMaarifQuestions(grade) }
    val readingTask = remember(grade, todayKey) { MaarifCurriculumEngine.getDailyReadingTask(grade) }

    val maarifCompletedToday = state.maarifCompletedDateKey == todayKey
    val readingCompletedToday = state.readingCompletedDateKey == todayKey

    var activeTab by remember { mutableIntStateOf(if (maarifCompletedToday && !readingCompletedToday) 1 else 0) }
    val answers = remember(grade, todayKey) { mutableStateMapOf<String, String>() }
    val feedbackMap = remember(grade, todayKey) { mutableStateMapOf<String, Pair<Boolean, String>>() }

    val selectedMcq = remember(grade, todayKey, readingTask.title) { mutableStateMapOf<String, Int>() }
    var readingEvaluation by remember(grade, todayKey) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var readingMessage by remember(grade, todayKey) { mutableStateOf("") }

    var showPinDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    val allMaarifSolved = maarifCompletedToday || (questions.isNotEmpty() && questions.all { feedbackMap[it.id]?.first == true })
    val allReadingSolved = readingCompletedToday || (readingTask.questions.isNotEmpty() &&
        readingEvaluation.size == readingTask.questions.size &&
        readingEvaluation.values.all { it })

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Belirgin Uyarı Banner'ı + SOS & Veli PIN
            Card(
                colors = CardDefaults.cardColors(containerColor = NavyPrimary),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.School, contentDescription = null, tint = AmberGold, modifier = Modifier.size(28.dp))
                            Column {
                                Text("İsteğe Bağlı Bilgi Görevleri", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                Text(
                                    "${grade}. Sınıf • Her doğru cevap +5 dk ekran süresi kazandırır!",
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 11.sp
                                )
                            }
                        }
                        if (!isModalOverlay && onCloseIfOptional != null) {
                            TextButton(onClick = onCloseIfOptional) {
                                Text("Kapat", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (isModalOverlay) {
                        Surface(
                            color = AmberGold.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AmberGold)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = AmberGold, modifier = Modifier.size(18.dp))
                                Text(
                                    "Cihazı kullanabilmek için bugünün ders sorularını ve okuduğunu anlama etkinliğini tamamlamalısın.",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { repo.sendChildSos() },
                            colors = ButtonDefaults.buttonColors(containerColor = AlertRed),
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ACİL SOS", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                pinInput = ""
                                pinError = false
                                showPinDialog = true
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Veli PIN (Aç)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Canlı İki Adımlı Büyük Seçim Butonları (Kaydırmasız)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { activeTab = 0 },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = when {
                            maarifCompletedToday -> SafeGreen
                            activeTab == 0 -> NavyPrimary
                            else -> Color(0xFFE2E8F0)
                        },
                        contentColor = if (maarifCompletedToday || activeTab == 0) Color.White else NavyPrimary
                    )
                ) {
                    Text(
                        if (maarifCompletedToday) "1. Dersler ✓" else "1. Dersler (${feedbackMap.values.count { it.first }}/${questions.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                Button(
                    onClick = { activeTab = 1 },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = when {
                            readingCompletedToday -> SafeGreen
                            activeTab == 1 -> TealSecondary
                            else -> Color(0xFFE2E8F0)
                        },
                        contentColor = if (readingCompletedToday || activeTab == 1) Color.White else NavyPrimary
                    )
                ) {
                    Text(
                        if (readingCompletedToday) "2. Okuma ✓" else "2. Okuma (3 Test)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeTab == 0) {
                    if (maarifCompletedToday) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = SafeGreen.copy(alpha = 0.12f)),
                            border = BorderStroke(1.dp, SafeGreen),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("1. Bölüm (6 Ders Maarif) Bugün Tamamlandı! ✓", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = SafeGreen)
                                Text(
                                    if (readingCompletedToday) "Harika! Bugünün tüm görevlerini bitirdin."
                                    else "Şimdi cihaz kilidini açmak için 2. Bölüm (Okuduğunu Anlama) testini tamamla!",
                                    fontSize = 12.sp,
                                    color = NavyPrimary
                                )
                                if (!readingCompletedToday) {
                                    Button(
                                        onClick = { activeTab = 1 },
                                        colors = ButtonDefaults.buttonColors(containerColor = TealSecondary),
                                        modifier = Modifier.fillMaxWidth().height(46.dp)
                                    ) {
                                        Text("Okuduğunu Anlama Testine Geç →", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        questions.forEach { q ->
                            val eval = feedbackMap[q.id]
                            val solved = eval?.first == true
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (solved) SafeGreen.copy(alpha = 0.08f) else Color.White
                                ),
                                border = BorderStroke(1.dp, if (solved) SafeGreen else BorderSubtle),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(q.subject, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = TealSecondary)
                                        if (solved) {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SafeGreen, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    Text(q.prompt, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NavyPrimary)
                                    OutlinedTextField(
                                        value = answers[q.id] ?: "",
                                        onValueChange = { answers[q.id] = it },
                                        label = { Text("Açık uçlu cevabın") },
                                        enabled = !solved,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (eval != null) {
                                        Text(
                                            eval.second,
                                            fontSize = 11.sp,
                                            color = if (eval.first) SafeGreen else AlertRed,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    if (!solved) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    val res = MaarifCurriculumEngine.evaluateOpenEndedAnswer(
                                                        q,
                                                        answers[q.id].orEmpty()
                                                    )
                                                    feedbackMap[q.id] = res
                                                    if (res.first) {
                                                        val rewarded = repo.rewardCorrectQuestionAnswer(q.id, q.subject)
                                                        if (rewarded) {
                                                            feedbackMap[q.id] = true to "${res.second} (+5 dk eklendi!)"
                                                        }
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Kontrol Et")
                                            }
                                            TextButton(onClick = {
                                                feedbackMap[q.id] = false to "İpucu: ${q.hint}"
                                            }) {
                                                Text("İpucu Al", color = AmberGold)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = {
                                repo.completeDailyMaarifTasks(0)
                                if (!readingCompletedToday) {
                                    activeTab = 1
                                } else {
                                    onCloseIfOptional?.invoke()
                                }
                            },
                            enabled = allMaarifSolved,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)
                        ) {
                            Text(
                                if (allMaarifSolved) {
                                    if (readingCompletedToday) "Tamamla & Kapat (+15 ⭐)"
                                    else "1. Bölümü Kaydet & Okumaya Geç (+15 ⭐)"
                                } else {
                                    "Her Doğru Cevap +5 dk Kazandırır"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    if (readingCompletedToday) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = SafeGreen.copy(alpha = 0.12f)),
                            border = BorderStroke(1.dp, SafeGreen),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("2. Bölüm (Okuduğunu Anlama) Bugün Tamamlandı! ✓", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = SafeGreen)
                                Text(
                                    if (maarifCompletedToday) "Tebrikler, tüm görevler tamamlandı!"
                                    else "Şimdi kilidi açmak için 1. Bölüm (6 Ders Maarif) sorularını tamamla!",
                                    fontSize = 12.sp,
                                    color = NavyPrimary
                                )
                                if (!maarifCompletedToday) {
                                    Button(
                                        onClick = { activeTab = 0 },
                                        colors = ButtonDefaults.buttonColors(containerColor = NavyPrimary),
                                        modifier = Modifier.fillMaxWidth().height(46.dp)
                                    ) {
                                        Text("← 6 Ders Maarif Sorularına Geç", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, BorderSubtle),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = TealSecondary)
                                    Text(readingTask.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = NavyPrimary)
                                }
                                Text(readingTask.passage, fontSize = 13.sp, lineHeight = 19.sp, color = NavyPrimary)
                            }
                        }

                        readingTask.questions.forEachIndexed { idx, rq ->
                            val picked = selectedMcq[rq.id]
                            val evaluatedOk = readingEvaluation[rq.id]
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = when (evaluatedOk) {
                                        true -> SafeGreen.copy(alpha = 0.08f)
                                        false -> AlertRed.copy(alpha = 0.08f)
                                        else -> Color.White
                                    }
                                ),
                                border = BorderStroke(1.dp, BorderSubtle),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${idx + 1}. ${rq.question}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NavyPrimary)
                                    rq.options.forEachIndexed { optIdx, optText ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(
                                                selected = picked == optIdx,
                                                onClick = {
                                                    if (evaluatedOk != true) {
                                                        selectedMcq[rq.id] = optIdx
                                                    }
                                                }
                                            )
                                            Text(optText, fontSize = 12.sp, color = NavyPrimary)
                                        }
                                    }
                                    if (evaluatedOk == false) {
                                        Text(
                                            "Yanlış seçenek! Metni tekrar inceleyip bu soruyu düzelt.",
                                            fontSize = 11.sp,
                                            color = AlertRed,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else if (evaluatedOk == true) {
                                        Text("Doğru yanıt!", fontSize = 11.sp, color = SafeGreen, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        if (readingMessage.isNotBlank()) {
                            Text(
                                readingMessage,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (allReadingSolved) SafeGreen else AmberGold
                            )
                        }

                        Button(
                            onClick = {
                                val resultMap = readingTask.questions.associate { rq ->
                                    rq.id to (selectedMcq[rq.id] == rq.correctIndex)
                                }
                                readingEvaluation = resultMap
                                var addedMin = 0
                                resultMap.forEach { (qId, isOk) ->
                                    if (isOk && repo.rewardCorrectQuestionAnswer(qId, "Okuduğunu Anlama")) {
                                        addedMin += 5
                                    }
                                }
                                val okCount = resultMap.values.count { it }
                                if (okCount == readingTask.questions.size) {
                                    readingMessage = "Tebrikler 3/3 doğru! ${if (addedMin > 0) "+$addedMin dk eklendi." else ""}"
                                    repo.completeDailyReadingTask(0)
                                    if (!maarifCompletedToday) {
                                        activeTab = 0
                                    } else {
                                        onCloseIfOptional?.invoke()
                                    }
                                } else {
                                    readingMessage = "${okCount}/3 doğru${if (addedMin > 0) " (+$addedMin dk eklendi)" else ""}. Diğer soruları düzeltip tekrar kontrol edebilirsin."
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TealSecondary)
                        ) {
                            Text(
                                "Testi Kontrol Et (+5 dk / Doğru)",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Veli PIN ile Korumayı Duraklat", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Doğru Veli PIN girildiğinde veli tekrar kapatana kadar tüm kısıtlamalar devre dışı kalır.", fontSize = 12.sp, color = MutedText)
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(6); pinError = false },
                        label = { Text("Veli PIN") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinError,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pinError) {
                        Text("Hatalı PIN!", fontSize = 11.sp, color = AlertRed)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (repo.unlockByParentPin(pinInput)) {
                        showPinDialog = false
                    } else {
                        pinError = true
                    }
                }) {
                    Text("Serbest Bırak")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("İptal") }
            }
        )
    }
}
