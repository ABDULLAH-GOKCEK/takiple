package com.yazili.cocuktakip.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.data.WellbeingCalculator
import com.yazili.cocuktakip.model.AppCategory
import com.yazili.cocuktakip.model.CategoryUsageRecord
import com.yazili.cocuktakip.model.ChartPeriod
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val EduColor = Color(0xFF0D9488)
private val GameColor = Color(0xFF8B5CF6)
private val SocialColor = Color(0xFFEF4444)
private val VideoColor = Color(0xFFF59E0B)
private val OtherColor = Color(0xFF3B82F6)

@Composable
fun UsageStatisticsCard(state: GuardianUiState) {
    var selectedPeriod by remember { mutableStateOf(ChartPeriod.DAILY) }
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    val series = remember(
        selectedPeriod,
        state.dailyCategoryUsage,
        state.appRules,
        state.eduStudySecondsToday
    ) {
        WellbeingCalculator.buildChartSeries(
            period = selectedPeriod,
            todayKey = todayKey,
            dailyMap = state.dailyCategoryUsage,
            appRules = state.appRules,
            eduStudySecondsToday = state.eduStudySecondsToday
        )
    }

    val last7Days = remember(
        state.dailyCategoryUsage,
        state.appRules,
        state.eduStudySecondsToday,
        todayKey
    ) {
        WellbeingCalculator.buildLast7DaysSeries(
            todayKey = todayKey,
            dailyMap = state.dailyCategoryUsage,
            appRules = state.appRules,
            eduStudySecondsToday = state.eduStudySecondsToday
        )
    }

    val wellbeing = remember(series, state.usedMinutesToday, state.dailyLimitMinutes, state.unreadAlertCount) {
        WellbeingCalculator.calculateWellbeing(
            educationMinutes = series.educationTotal,
            socialAndGameMinutes = series.socialTotal + series.gameTotal,
            totalUsedMinutes = state.usedMinutesToday,
            dailyLimitMinutes = state.dailyLimitMinutes,
            unreadRiskAlerts = state.unreadAlertCount
        )
    }
    val appUsage = state.appRules
        .filter { it.usedMinutesToday > 0 }
        .sortedByDescending { it.usedMinutesToday }
    val trackedAppMinutes = appUsage.sumOf { it.usedMinutesToday }.coerceAtLeast(1)
    val periodEduTotal = if (selectedPeriod == ChartPeriod.MONTHLY) last7Days.sumOf { it.educationMinutes } else series.educationTotal
    val periodVideoTotal = if (selectedPeriod == ChartPeriod.MONTHLY) last7Days.sumOf { it.videoMinutes } else series.videoTotal
    val periodGameTotal = if (selectedPeriod == ChartPeriod.MONTHLY) last7Days.sumOf { it.gameMinutes } else series.gameTotal
    val periodSocialTotal = if (selectedPeriod == ChartPeriod.MONTHLY) last7Days.sumOf { it.socialMinutes } else series.socialTotal
    val periodOtherTotal = if (selectedPeriod == ChartPeriod.MONTHLY) last7Days.sumOf { it.otherMinutes } else series.otherTotal
    val periodGrandTotal = (periodEduTotal + periodVideoTotal + periodGameTotal + periodSocialTotal + periodOtherTotal).coerceAtLeast(1)
    val recordedPeriodMinutes = periodEduTotal + periodVideoTotal + periodGameTotal + periodSocialTotal + periodOtherTotal

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Dijital Sağlık & Gelişim Skoru
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF8FAFC), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dijital Sağlık & Gelişim Skoru", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
                    Text(wellbeing.coachingTip, fontSize = 11.sp, color = MutedText)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "${wellbeing.score}/100",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                        color = if (wellbeing.score >= 70) SafeGreen else AmberGold
                    )
                    Text(wellbeing.badge, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = MutedText)
                }
            }

            // Temiz, taşmasız başlık + eşit aralıklı dönem seçici (Günlük / Haftalık / Yıllık)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Kategori Zaman Grafiği",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    color = NavyPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChartPeriod.entries.forEach { period ->
                        val isSelected = selectedPeriod == period
                        Surface(
                            onClick = { selectedPeriod = period },
                            color = if (isSelected) NavyPrimary else Color(0xFFF1F5F9),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (isSelected) NavyPrimary else BorderSubtle),
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = period.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isSelected) Color.White else NavyPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Text(
                when (selectedPeriod) {
                    ChartPeriod.DAILY -> "Bugün kaydedilen toplam: $recordedPeriodMinutes dk"
                    ChartPeriod.MONTHLY -> "Son 7 günde kaydedilen toplam: $recordedPeriodMinutes dk"
                    ChartPeriod.YEARLY -> "Bu yıl kaydedilen toplam: $recordedPeriodMinutes dk"
                },
                fontSize = 11.sp,
                color = MutedText
            )

            // Yığılmış Sütun Grafiği + Alt Eksen Etiketleri (Gün isimleri / Kategoriler / Aylar)
            val displayedBars: List<CategoryUsageRecord> = remember(selectedPeriod, series, last7Days) {
                when (selectedPeriod) {
                    ChartPeriod.DAILY -> listOf(
                        CategoryUsageRecord(label = "Eğitim", educationMinutes = series.educationTotal),
                        CategoryUsageRecord(label = "Video", videoMinutes = series.videoTotal),
                        CategoryUsageRecord(label = "Oyun", gameMinutes = series.gameTotal),
                        CategoryUsageRecord(label = "Sosyal", socialMinutes = series.socialTotal),
                        CategoryUsageRecord(label = "Diğer", otherMinutes = series.otherTotal)
                    )
                    ChartPeriod.MONTHLY -> last7Days
                    ChartPeriod.YEARLY -> series.bars
                }
            }
            val maxTotal = (displayedBars.maxOfOrNull { it.totalMinutes } ?: 1).coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Bar değerleri (dakika)
                Row(modifier = Modifier.fillMaxWidth()) {
                    displayedBars.forEach { rec ->
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (rec.totalMinutes > 0) "${rec.totalMinutes}d" else "",
                                fontSize = if (selectedPeriod == ChartPeriod.YEARLY) 8.sp else 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = NavyPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .padding(horizontal = 2.dp)
                ) {
                    val count = displayedBars.size.coerceAtLeast(1)
                    val slotWidth = size.width / count
                    val barWidth = (slotWidth * 0.56f).coerceAtMost(36.dp.toPx())

                    // Taban çizgisi
                    drawLine(
                        color = Color(0xFFE2E8F0),
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = 1.5.dp.toPx()
                    )

                    displayedBars.forEachIndexed { idx, rec ->
                        val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                        var currentTop = size.height

                        val segments = listOf(
                            rec.educationMinutes to EduColor,
                            rec.videoMinutes to VideoColor,
                            rec.gameMinutes to GameColor,
                            rec.socialMinutes to SocialColor,
                            rec.otherMinutes to OtherColor
                        )
                        if (rec.totalMinutes == 0) {
                            drawRect(
                                color = Color(0xFFE2E8F0),
                                topLeft = Offset(x, size.height - 4.dp.toPx()),
                                size = Size(barWidth, 4.dp.toPx())
                            )
                        } else {
                            segments.forEach { (mins, color) ->
                                if (mins > 0) {
                                    val segHeight = ((mins.toFloat() / maxTotal.toFloat()) * (size.height - 6f)).coerceAtLeast(4f)
                                    currentTop -= segHeight
                                    drawRect(
                                        color = color,
                                        topLeft = Offset(x, currentTop),
                                        size = Size(barWidth, segHeight)
                                    )
                                }
                            }
                        }
                    }
                }

                // Net hizalanmış X Ekseni Etiketleri
                Row(modifier = Modifier.fillMaxWidth()) {
                    displayedBars.forEach { rec ->
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = rec.label,
                                fontSize = if (selectedPeriod == ChartPeriod.YEARLY) 9.sp else 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = NavyPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Text("Bugünkü uygulama kullanımı", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyPrimary)
            if (appUsage.isEmpty()) {
                Text(
                    "Bugün için uygulama kullanım verisi henüz yok.",
                    fontSize = 12.sp,
                    color = MutedText
                )
            } else {
                appUsage.forEach { app ->
                    val percentage = (app.usedMinutesToday * 100f / trackedAppMinutes).toInt().coerceIn(0, 100)
                    val color = when (app.category) {
                        AppCategory.EDUCATION -> EduColor
                        AppCategory.GAME -> GameColor
                        AppCategory.SOCIAL -> SocialColor
                        AppCategory.VIDEO -> VideoColor
                        AppCategory.COMMUNICATION, AppCategory.OTHER -> OtherColor
                    }
                    val icon = when (app.category) {
                        AppCategory.EDUCATION -> "📚"
                        AppCategory.GAME -> "🎮"
                        AppCategory.SOCIAL -> "💬"
                        AppCategory.VIDEO -> "▶️"
                        AppCategory.COMMUNICATION -> "📞"
                        AppCategory.OTHER -> "📱"
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "$icon ${app.appName}",
                                modifier = Modifier.weight(1f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            Text(
                                "${app.usedMinutesToday} dk (%$percentage)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = NavyPrimary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { app.usedMinutesToday.toFloat() / trackedAppMinutes },
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                            color = color,
                            trackColor = Color(0xFFE2E8F0)
                        )
                    }
                }
            }
            if (selectedPeriod != ChartPeriod.DAILY) {
                Text(
                    "Haftalık grafikler kaydedilen kategori geçmişini; uygulama listesi bugünkü cihaz verisini gösterir.",
                    fontSize = 10.sp,
                    color = MutedText
                )
            }

            HorizontalDivider()

            // Kategori Dağılım Özeti (Dakika ve Yüzde)
            CategoryShareRow("Öğretim & Eğitim", periodEduTotal, periodGrandTotal, EduColor)
            CategoryShareRow("Video & Yayın", periodVideoTotal, periodGrandTotal, VideoColor)
            CategoryShareRow("Oyun", periodGameTotal, periodGrandTotal, GameColor)
            CategoryShareRow("Sosyal Medya", periodSocialTotal, periodGrandTotal, SocialColor)
            CategoryShareRow("İletişim & Diğer", periodOtherTotal, periodGrandTotal, OtherColor)
        }
    }
}

@Composable
private fun CategoryShareRow(label: String, minutes: Int, grandTotal: Int, color: Color) {
    val pct = ((minutes * 100f) / grandTotal.toFloat()).toInt().coerceIn(0, 100)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.size(10.dp).background(color, RoundedCornerShape(3.dp)))
                Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Text("$minutes dk (%$pct)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NavyPrimary)
        }
        LinearProgressIndicator(
            progress = { (minutes.toFloat() / grandTotal.toFloat()).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = color,
            trackColor = Color(0xFFE2E8F0)
        )
    }
}
