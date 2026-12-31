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

/**
 * Eğitim ve görev yapılandırmasını normalize eder ve veliye net hata/onay geri bildirimi üretir.
 */
object EducationTaskValidation {

    data class ValidationResult(
        val ok: Boolean,
        val message: String,
        val normalized: EducationTaskConfig
    )

    fun normalizeAndValidate(config: EducationTaskConfig): ValidationResult {
        val trimmedUrl = config.customEduUrl.trim()
        val normalizedUrl = when {
            trimmedUrl.isBlank() -> ""
            trimmedUrl.startsWith("http://", ignoreCase = true) ||
                trimmedUrl.startsWith("https://", ignoreCase = true) -> trimmedUrl
            else -> "https://$trimmedUrl"
        }
        val clean = config.copy(
            entertainmentThresholdMinutes = config.entertainmentThresholdMinutes.coerceIn(10, 360),
            requiredEduMinutes = config.requiredEduMinutes.coerceIn(5, 120),
            selectedPlatformIds = config.selectedPlatformIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct(),
            allowedEduPackages = config.allowedEduPackages.map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            customEduUrl = normalizedUrl,
            physicalTaskTitle = config.physicalTaskTitle.trim()
        )

        if (normalizedUrl.isNotBlank()) {
            val hostPart = normalizedUrl
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
            if (normalizedUrl.any { it.isWhitespace() } || !hostPart.contains(".") || hostPart.length < 4) {
                return ValidationResult(
                    ok = false,
                    message = "Geçersiz eğitim web bağlantısı. Örnek: https://mebi.eba.gov.tr",
                    normalized = clean
                )
            }
        }

        if (clean.enabled && clean.physicalTaskEnabled && clean.physicalTaskTitle.isBlank()) {
            return ValidationResult(
                ok = false,
                message = "Fiziksel / aile içi görev seçiliyken görev başlığı boş bırakılamaz.",
                normalized = clean
            )
        }

        if (clean.enabled &&
            clean.selectedPlatformIds.isEmpty() &&
            clean.allowedEduPackages.isEmpty() &&
            clean.customEduUrl.isBlank() &&
            !clean.physicalTaskEnabled
        ) {
            return ValidationResult(
                ok = false,
                message = "En az bir dijital eğitim platformu, uygulama, link veya fiziksel görev seçin.",
                normalized = clean
            )
        }

        return ValidationResult(
            ok = true,
            message = "Görev kaydedildi ve çocuk cihazına tanımlandı",
            normalized = clean
        )
    }
}

/**
 * Ders Odaklanma Modunda veya ekran kapalı/kilitliyken arka plan sistem süreçlerinden
 * veliye sahte uyarı düşmesini engelleyen saf filtre kuralları.
 */
object StudyModeAlertFilter {

    private val backgroundSystemTokens = listOf(
        "com.android.systemui",
        "globalactions",
        "powerkeeper",
        "aodservice",
        "keyguard",
        "inputmethod",
        "gboard",
        "honeyboard",
        "swiftkey",
        "com.google.android.inputmethod",
        "launcher",
        "trebuchet",
        "com.miui.home",
        "com.huawei.android.launcher",
        "com.sec.android.app.launcher",
        "com.oppo.launcher",
        "com.oneplus.launcher",
        "dialer",
        "incallui",
        "com.android.phone",
        "com.samsung.android.telecom",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.bluetooth",
        "com.android.nfc",
        "com.android.wellbeing",
        "com.google.android.apps.wellbeing",
        "com.android.dreams",
        "com.android.wallpaper",
        "com.samsung.android.wallpaper"
    )

    fun isSystemOrBackgroundPackage(packageName: String, ownPackageName: String = ""): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isBlank()) return false
        if (ownPackageName.isNotBlank() && pkg == ownPackageName.lowercase()) return true
        if (pkg == "android" || pkg == "com.android.systemui") return true
        if (pkg.endsWith(".home") || pkg.endsWith(".launcher") || pkg.contains("systemui")) return true
        return backgroundSystemTokens.any { token ->
            pkg == token || pkg.contains(token)
        }
    }

    /**
     * Yalnızca ekran açık ve kilit açıkken (aktif kullanım) kullanıcı ön planda yasaklı bir eylem
     * yaptığında veliye uyarı üretilmesine izin verir.
     * Ders Odaklanma Modundayken arka plan sinyalleri, sistem paketleri ve pasif DNS/bildirimler engellenir.
     */
    fun shouldAllowParentAlert(
        screenInteractive: Boolean,
        keyguardLocked: Boolean,
        packageName: String,
        isEssentialSystem: Boolean,
        studyModeActive: Boolean,
        passiveBackgroundSignal: Boolean
    ): Boolean {
        if (!screenInteractive || keyguardLocked) return false
        if (isEssentialSystem || isSystemOrBackgroundPackage(packageName)) return false
        if (studyModeActive && (passiveBackgroundSignal || packageName.equals("vpn.dns", ignoreCase = true) || packageName.isBlank())) {
            return false
        }
        return true
    }
}

/**
 * Tek merkezli kural değerlendirme motoru (Policy Evaluator).
 * Öncelik #1: Aktif geri sayım sayacı (timerEndMs > nowMs) çalışırken Uyku Rutini,
 * Okul Rutini, günlük ekran limiti ve zaman bazlı kilitlerin tamamı geçici olarak
 * devre dışı (BYPASSED) sayılır; yalnızca velinin kalıcı yasakladığı uygulamalar kapalı kalır.
 */
object PolicyEvaluator {

    data class AppPolicyEvaluation(
        val timerOverrideActive: Boolean,
        val sleepRoutineBypassed: Boolean,
        val schoolRoutineBypassed: Boolean,
        val dailyLimitBypassed: Boolean,
        val blocked: Boolean,
        val reason: String? = null
    )

    fun isTimerActive(countdownEndMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        countdownEndMs > nowMs

    fun isHalfOpenTimeWithinRange(
        nowHour: Int,
        nowMinute: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): Boolean {
        val now = nowHour * 60 + nowMinute
        val start = startHour * 60 + startMinute
        val end = endHour * 60 + endMinute
        if (start == end) return true
        return if (start < end) now >= start && now < end else now >= start || now < end
    }

    /**
     * Gün ve saat:dakika bilgisine göre haftalık 10 odalı tablodan aktif etkinlik türünü çözer.
     * Gece yarısını aşan (ör. 22:00 - 07:30) aralıklar ertesi güne doğru sarkar.
     * dayOfWeek: 1 = Pazartesi .. 7 = Pazar
     */
    fun resolveScheduleActivity(
        grid: WeeklyScheduleGridConfig,
        dayOfWeek: Int,
        hourOfDay: Int,
        minute: Int
    ): ScheduleActivityType {
        val rooms = grid.rooms.filter { it.isFilled }
        if (rooms.isNotEmpty()) {
            val nowMin = hourOfDay * 60 + minute
            val prevDay = if (dayOfWeek <= 1) 7 else dayOfWeek - 1

            // 1. Bugün içinde gün içi normal aralıklar (start < end, örn. 08:30 - 15:30)
            val sameDayMatch = rooms
                .filter { it.dayOfWeek == dayOfWeek }
                .firstOrNull { r ->
                    val s = r.startHour * 60 + r.startMinute
                    val e = r.endHour * 60 + r.endMinute
                    s < e && nowMin in s until e
                }
            if (sameDayMatch?.activity != null) return sameDayMatch.activity

            // 2. Bugün başlayıp gece yarısını aşan aralıkların gece bölümü (start > end, now >= start)
            val tonightOvernightMatch = rooms
                .filter { it.dayOfWeek == dayOfWeek }
                .firstOrNull { r ->
                    val s = r.startHour * 60 + r.startMinute
                    val e = r.endHour * 60 + r.endMinute
                    s > e && nowMin >= s
                }
            if (tonightOvernightMatch?.activity != null) return tonightOvernightMatch.activity

            // 3. Dün gece başlayıp bugüne sarkan gece yarısı aşan aralıklar (start > end, now < end)
            val spilloverMatch = rooms
                .filter { it.dayOfWeek == prevDay }
                .firstOrNull { r ->
                    val s = r.startHour * 60 + r.startMinute
                    val e = r.endHour * 60 + r.endMinute
                    s > e && nowMin < e
                }
            if (spilloverMatch?.activity != null) return spilloverMatch.activity

            // Tanımlı başka özel dilim yoksa KURAL A (Serbest Zaman) geçerlidir
            return ScheduleActivityType.FREE_TIME
        }

        // Eski şema geriye dönük uyumluluk
        if (grid.cells.isEmpty()) return ScheduleActivityType.FREE_TIME
        val matchedSlot = grid.timeSlots.firstOrNull { slot ->
            isHalfOpenTimeWithinRange(hourOfDay, minute, slot.startHour, slot.startMinute, slot.endHour, slot.endMinute)
        } ?: return ScheduleActivityType.FREE_TIME
        return grid.cells.firstOrNull { it.dayOfWeek == dayOfWeek && it.slotId == matchedSlot.slotId }?.activity
            ?: ScheduleActivityType.FREE_TIME
    }

    fun isPackageAllowedForActivity(
        grid: WeeklyScheduleGridConfig,
        activity: ScheduleActivityType,
        packageName: String,
        isBrowser: Boolean,
        isEducationWhitelisted: Boolean
    ): Boolean {
        if (activity == ScheduleActivityType.FREE_TIME) return true
        val effectiveAct = if (activity == ScheduleActivityType.STUDY_TIME) ScheduleActivityType.HOMEWORK_TIME else activity
        val perm = grid.activityPermissions.firstOrNull { it.activity == effectiveAct || it.activity == activity }
        // KURAL B (Uyku ve tüm özel dilimler): İzinli listede yoksa kapalı tutulur
        if (perm == null) return false
        if (packageName in perm.allowedPackages) return true
        if (isBrowser && perm.allowedDomains.isNotEmpty()) return true
        return false
    }

    fun isDomainAllowedForActivity(
        grid: WeeklyScheduleGridConfig,
        activity: ScheduleActivityType,
        domain: String,
        fallbackStudyWhitelistAllowed: Boolean
    ): Boolean {
        if (activity == ScheduleActivityType.FREE_TIME) return true
        val clean = RiskAnalyzer.normalizeDomain(domain)
        val effectiveAct = if (activity == ScheduleActivityType.STUDY_TIME) ScheduleActivityType.HOMEWORK_TIME else activity
        val perm = grid.activityPermissions.firstOrNull { it.activity == effectiveAct || it.activity == activity }
            ?: return false
        return perm.allowedDomains.any { allowed ->
            val a = RiskAnalyzer.normalizeDomain(allowed)
            a.isNotBlank() && (clean == a || clean.endsWith(".$a"))
        }
    }

    fun isFreeTimeQuotaExhausted(state: GuardianUiState): Boolean {
        if (state.dailyLimitMinutes <= 0) return false
        val totalAllowedSec = ((state.dailyLimitMinutes + state.bonusMinutesToday).coerceAtLeast(0)) * 60
        val poolUsedSec = (state.localUsedSecondsToday + state.otherDevicesUsedSecondsToday)
            .coerceAtLeast(state.usedMinutesToday * 60)
        return poolUsedSec >= totalAllowedSec
    }

    fun evaluateAppAccess(
        state: GuardianUiState,
        rule: AppRule?,
        packageName: String,
        isEssentialSystem: Boolean,
        isOtaAllowed: Boolean,
        isSchoolWhitelisted: Boolean,
        isBrowser: Boolean,
        isNewThirdPartyInstalledAfterSetup: Boolean,
        scheduleBlockingBedtime: Boolean,
        scheduleBlockingSchool: Boolean,
        studyScheduleOverrideActive: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        currentSlotActivity: ScheduleActivityType? = null
    ): AppPolicyEvaluation {
        if (state.role != DeviceRole.CHILD || !state.childActivated) {
            return AppPolicyEvaluation(
                timerOverrideActive = false,
                sleepRoutineBypassed = false,
                schoolRoutineBypassed = false,
                dailyLimitBypassed = false,
                blocked = false
            )
        }
        if (isEssentialSystem || isOtaAllowed) {
            return AppPolicyEvaluation(false, false, false, false, false, null)
        }
        if (!state.isProtectionActive || state.isManualUnlocked) {
            return AppPolicyEvaluation(false, false, false, false, false, null)
        }

        val timerActive = isTimerActive(state.countdownEndMs, nowMs)
        if (timerActive) {
            if (rule?.isBlocked == true) {
                return AppPolicyEvaluation(
                    timerOverrideActive = true,
                    sleepRoutineBypassed = true,
                    schoolRoutineBypassed = true,
                    dailyLimitBypassed = true,
                    blocked = true,
                    reason = "Bu uygulama erişimi veliniz tarafından yasaklanmıştır (${rule.appName})"
                )
            }
            return AppPolicyEvaluation(
                timerOverrideActive = true,
                sleepRoutineBypassed = true,
                schoolRoutineBypassed = true,
                dailyLimitBypassed = true,
                blocked = false,
                reason = null
            )
        }

        if (state.isDeviceLocked) {
            return AppPolicyEvaluation(
                false, false, false, false, true,
                state.lockReason.ifBlank { "Cihaz veli tarafından kilitlendi" }
            )
        }

        val effectiveActivity = currentSlotActivity ?: state.activeScheduleActivity

        // KURAL A: Serbest Zaman diliminde (veya özel dilim yoksa) sadece kara liste ve günlük 90 dk kota işler
        if (effectiveActivity == ScheduleActivityType.FREE_TIME) {
            if (rule?.isBlocked == true) {
                return AppPolicyEvaluation(
                    false, false, false, false, true,
                    "Bu uygulama erişimi veliniz tarafından yasaklanmıştır (${rule.appName})"
                )
            }
            if (rule == null && state.autoBlockNewApps && !isSchoolWhitelisted && !isBrowser && isNewThirdPartyInstalledAfterSetup) {
                return AppPolicyEvaluation(
                    false, false, false, false, true,
                    "Yeni kurulan uygulama veli onayı bekliyor ($packageName)"
                )
            }
            if (rule != null && rule.dailyLimitMinutes > 0 && rule.usedMinutesToday >= rule.dailyLimitMinutes) {
                return AppPolicyEvaluation(
                    false, false, false, false, true,
                    "Bu uygulama için günlük süreniz dolmuştur (${rule.appName} - ${rule.dailyLimitMinutes} dk)"
                )
            }
            if (isFreeTimeQuotaExhausted(state) && rule?.category != AppCategory.EDUCATION && !isSchoolWhitelisted) {
                val quotaMin = (state.dailyLimitMinutes + state.bonusMinutesToday).coerceAtLeast(0)
                return AppPolicyEvaluation(
                    false, false, false, false, true,
                    "Günlük Serbest Süre Doldu ($quotaMin dk). Kota saat 00:00'da otomatik yenilenir."
                )
            }
            return AppPolicyEvaluation(false, false, false, false, false, null)
        }

        // KURAL B: Diğer tüm seçeneklerde (Ödev, Online Ders, Okul, Kitap Okuma, Uyku)
        // kiosk kilidi olmadan yalnızca velinin İZİNLİ (Beyaz Liste) seçtiği uygulama ve siteler açılır
        val allowedNow = isPackageAllowedForActivity(
            grid = state.weeklyGrid,
            activity = effectiveActivity,
            packageName = packageName,
            isBrowser = isBrowser,
            isEducationWhitelisted = isSchoolWhitelisted
        )
        if (!allowedNow) {
            return AppPolicyEvaluation(
                false, false, false, false, true,
                "${effectiveActivity.label} Aktif: Yalnızca velinin izin verdiği uygulamalar kullanılabilir."
            )
        }
        return AppPolicyEvaluation(false, false, false, false, false, null)
    }
}

/**
 * İçerik denetimi için erişilebilirlik düğümü ve metin filtresi:
 * YouTube/sosyal medya yorum alanlarını hariç tutar; yalnızca çocuğun bizzat yazdığı
 * EditText metinlerini ve izlediği ana video/sayfa başlığını analize alır.
 */
object ContentInspectionFilter {
    private val ignoredContainerTokens = listOf(
        "comment",
        "comments",
        "yorum",
        "yorumlar",
        "reply",
        "replies",
        "yanıt",
        "yanit",
        "live_chat",
        "chat_message",
        "comment_thread",
        "comments_entry",
        "engagement_panel"
    )

    fun isCommentOrReplyContainer(viewId: String?, contentDescription: String?): Boolean {
        val vid = viewId.orEmpty().lowercase()
        val desc = contentDescription.orEmpty().lowercase()
        return ignoredContainerTokens.any { token ->
            vid.contains(token) || desc.contains(token)
        }
    }

    fun isUserTypedInputEvent(
        eventType: Int,
        className: CharSequence?,
        isEditable: Boolean
    ): Boolean {
        val cls = className?.toString().orEmpty()
        return isEditable ||
            cls.contains("EditText", ignoreCase = true) ||
            eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
    }
}
