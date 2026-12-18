package com.yazili.cocuktakip.data

import com.yazili.cocuktakip.model.*
import java.time.LocalDate

data class ChartSeriesResult(
    val period: ChartPeriod,
    val bars: List<CategoryUsageRecord>,
    val educationTotal: Int,
    val gameTotal: Int,
    val socialTotal: Int,
    val videoTotal: Int,
    val otherTotal: Int
) {
    val grandTotal: Int
        get() = (educationTotal + gameTotal + socialTotal + videoTotal + otherTotal).coerceAtLeast(1)
}

data class WellbeingReport(
    val score: Int,
    val badge: String,
    val coachingTip: String
)

/**
 * Günlük / Aylık / Yıllık kategori zaman grafiklerini ve Dijital Sağlık & Gelişim Skorunu hesaplar.
 */
object WellbeingCalculator {

    fun buildChartSeries(
        period: ChartPeriod,
        todayKey: String,
        dailyMap: Map<String, CategoryUsageRecord>,
        appRules: List<AppRule>,
        eduStudySecondsToday: Int
    ): ChartSeriesResult {
        val todayFromApps = CategoryUsageRecord(
            label = "Bugün",
            educationMinutes = appRules.filter { it.category == AppCategory.EDUCATION }.sumOf { it.usedMinutesToday } +
                (eduStudySecondsToday / 60),
            gameMinutes = appRules.filter { it.category == AppCategory.GAME }.sumOf { it.usedMinutesToday },
            socialMinutes = appRules.filter { it.category == AppCategory.SOCIAL }.sumOf { it.usedMinutesToday },
            videoMinutes = appRules.filter { it.category == AppCategory.VIDEO }.sumOf { it.usedMinutesToday },
            otherMinutes = appRules.filter {
                it.category == AppCategory.COMMUNICATION || it.category == AppCategory.OTHER
            }.sumOf { it.usedMinutesToday }
        )
        val mergedToday = dailyMap[todayKey]?.let { rec ->
            CategoryUsageRecord(
                label = "Bugün",
                educationMinutes = maxOf(rec.educationMinutes, todayFromApps.educationMinutes),
                gameMinutes = maxOf(rec.gameMinutes, todayFromApps.gameMinutes),
                socialMinutes = maxOf(rec.socialMinutes, todayFromApps.socialMinutes),
                videoMinutes = maxOf(rec.videoMinutes, todayFromApps.videoMinutes),
                otherMinutes = maxOf(rec.otherMinutes, todayFromApps.otherMinutes)
            )
        } ?: todayFromApps

        val bars = when (period) {
            ChartPeriod.DAILY -> {
                listOf(mergedToday)
            }
            ChartPeriod.MONTHLY -> {
                val today = LocalDate.parse(todayKey)
                val recordsByDate = dailyMap + (todayKey to mergedToday)
                (3 downTo 0).map { weeksAgo ->
                    val end = today.minusDays(weeksAgo * 7L)
                    val start = end.minusDays(6)
                    val records = recordsByDate.filter { (dateKey, _) ->
                        val date = runCatching { LocalDate.parse(dateKey) }.getOrNull()
                        date != null && !date.isBefore(start) && !date.isAfter(end)
                    }.values.toList()
                    sumRecords(if (weeksAgo == 0) "Bu hafta" else "$weeksAgo hf önce", records)
                }
            }
            ChartPeriod.YEARLY -> {
                val monthNames = listOf("Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara")
                val recordsByDate = dailyMap + (todayKey to mergedToday)
                val currentYear = todayKey.take(4)
                val byMonth = recordsByDate.entries
                    .filter { it.key.startsWith("$currentYear-") }
                    .groupBy { it.key.take(7) }
                val currentMonthIdx = todayKey.substring(5, 7).toIntOrNull()?.minus(1)?.coerceIn(0, 11) ?: 11
                monthNames.mapIndexed { idx, name ->
                    val matchingKey = "$currentYear-${String.format("%02d", idx + 1)}"
                    if (idx <= currentMonthIdx && matchingKey in byMonth) {
                        val recs = byMonth[matchingKey].orEmpty().map { it.value }
                        sumRecords(name, recs)
                    } else {
                        CategoryUsageRecord(name)
                    }
                }
            }
        }

        val totals = if (period == ChartPeriod.DAILY) {
            mergedToday
        } else {
            sumRecords("Toplam", bars)
        }

        return ChartSeriesResult(
            period = period,
            bars = bars,
            educationTotal = totals.educationMinutes,
            gameTotal = totals.gameMinutes,
            socialTotal = totals.socialMinutes,
            videoTotal = totals.videoMinutes,
            otherTotal = totals.otherMinutes
        )
    }

    /** Son 7 gün için gün adı etiketli (Pzt..Paz) günlük kullanım çubukları üretir. */
    fun buildLast7DaysSeries(
        todayKey: String,
        dailyMap: Map<String, CategoryUsageRecord>,
        appRules: List<AppRule>,
        eduStudySecondsToday: Int
    ): List<CategoryUsageRecord> {
        val today = runCatching { LocalDate.parse(todayKey) }.getOrElse { LocalDate.now() }
        val todayFromApps = CategoryUsageRecord(
            label = shortDayLabel(today),
            educationMinutes = appRules.filter { it.category == AppCategory.EDUCATION }.sumOf { it.usedMinutesToday } +
                (eduStudySecondsToday / 60),
            gameMinutes = appRules.filter { it.category == AppCategory.GAME }.sumOf { it.usedMinutesToday },
            socialMinutes = appRules.filter { it.category == AppCategory.SOCIAL }.sumOf { it.usedMinutesToday },
            videoMinutes = appRules.filter { it.category == AppCategory.VIDEO }.sumOf { it.usedMinutesToday },
            otherMinutes = appRules.filter {
                it.category == AppCategory.COMMUNICATION || it.category == AppCategory.OTHER
            }.sumOf { it.usedMinutesToday }
        )
        val mergedToday = dailyMap[todayKey]?.let { rec ->
            CategoryUsageRecord(
                label = shortDayLabel(today),
                educationMinutes = maxOf(rec.educationMinutes, todayFromApps.educationMinutes),
                gameMinutes = maxOf(rec.gameMinutes, todayFromApps.gameMinutes),
                socialMinutes = maxOf(rec.socialMinutes, todayFromApps.socialMinutes),
                videoMinutes = maxOf(rec.videoMinutes, todayFromApps.videoMinutes),
                otherMinutes = maxOf(rec.otherMinutes, todayFromApps.otherMinutes)
            )
        } ?: todayFromApps

        return (6L downTo 0L).map { daysAgo ->
            val date = today.minusDays(daysAgo)
            val key = date.toString()
            if (daysAgo == 0L) {
                mergedToday
            } else {
                val rec = dailyMap[key]
                if (rec != null) rec.copy(label = shortDayLabel(date)) else CategoryUsageRecord(label = shortDayLabel(date))
            }
        }
    }

    private fun shortDayLabel(date: LocalDate): String = when (date.dayOfWeek) {
        java.time.DayOfWeek.MONDAY -> "Pzt"
        java.time.DayOfWeek.TUESDAY -> "Sal"
        java.time.DayOfWeek.WEDNESDAY -> "Çar"
        java.time.DayOfWeek.THURSDAY -> "Per"
        java.time.DayOfWeek.FRIDAY -> "Cum"
        java.time.DayOfWeek.SATURDAY -> "Cmt"
        java.time.DayOfWeek.SUNDAY -> "Paz"
    }

    private fun sumRecords(label: String, list: List<CategoryUsageRecord>): CategoryUsageRecord {
        return CategoryUsageRecord(
            label = label,
            educationMinutes = list.sumOf { it.educationMinutes },
            gameMinutes = list.sumOf { it.gameMinutes },
            socialMinutes = list.sumOf { it.socialMinutes },
            videoMinutes = list.sumOf { it.videoMinutes },
            otherMinutes = list.sumOf { it.otherMinutes }
        )
    }

    fun calculateWellbeing(
        educationMinutes: Int,
        socialAndGameMinutes: Int,
        totalUsedMinutes: Int,
        dailyLimitMinutes: Int,
        unreadRiskAlerts: Int
    ): WellbeingReport {
        val total = (educationMinutes + socialAndGameMinutes).coerceAtLeast(1)
        val eduRatio = educationMinutes.toFloat() / total.toFloat()

        var score = 60 + (eduRatio * 35).toInt()
        if (totalUsedMinutes <= dailyLimitMinutes) score += 10 else score -= 15
        score -= (unreadRiskAlerts * 8).coerceAtMost(30)
        val finalScore = score.coerceIn(15, 100)

        val badge = when {
            finalScore >= 85 -> "Mükemmel Denge"
            finalScore >= 70 -> "Sağlıklı Kullanım"
            finalScore >= 50 -> "Geliştirilebilir"
            else -> "Dikkat Gerektiriyor"
        }

        val tip = when {
            unreadRiskAlerts > 0 -> "Okunmamış risk uyarısı var; Uyarılar sekmesinden inceleyin."
            eduRatio < 0.25f -> "Oyun ve sosyal medya oranı yüksek. Ders Modu veya ödüllü eğitim sitelerini önerin."
            totalUsedMinutes > dailyLimitMinutes -> "Günlük ekran süresi aşıldı; uyku/mola kilidi önerilir."
            else -> "Eğitim ve eğlence dengesi çok iyi ilerliyor!"
        }
        return WellbeingReport(finalScore, badge, tip)
    }
}
