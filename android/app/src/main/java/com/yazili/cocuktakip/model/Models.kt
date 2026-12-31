package com.yazili.cocuktakip.model

enum class DeviceRole {
    UNSET,
    PARENT,
    CHILD
}

enum class AgeGroup(val label: String) {
    PRIMARY_7_10("7-10 Yaş (İlkokul)"),
    MIDDLE_11_14("11-14 Yaş (Ortaokul)"),
    TEEN_15_17("15-17 Yaş (Lise)")
}

const val DEFAULT_DAILY_LIMIT_MINUTES = 90
const val MAX_WEEKLY_ROOMS_PER_DAY = 10

enum class ScheduleActivityType(
    val label: String,
    val shortLabel: String,
    val colorHex: Long,
    val textOnColorHex: Long
) {
    FREE_TIME("Serbest Zaman", "Serbest", 0xFF10B981, 0xFFFFFFFF),
    STUDY_TIME("Ders Çalışma", "Ders", 0xFF7C3AED, 0xFFFFFFFF),
    HOMEWORK_TIME("Ödev", "Ödev", 0xFFF59E0B, 0xFFFFFFFF),
    ONLINE_CLASS("Online Ders", "Online Ders", 0xFF2563EB, 0xFFFFFFFF),
    SCHOOL_TIME("Okul", "Okul", 0xFF4F46E5, 0xFFFFFFFF),
    BOOK_READING("Kitap Okuma", "Kitap Okuma", 0xFF0D9488, 0xFFFFFFFF),
    SLEEP_TIME("Uyku", "Uyku", 0xFF1E293B, 0xFFFFFFFF)
}

/** Üst etkinlik barında sadece özel program seçenekleri yer alır; girilmeyen saatler otomatik Serbest Zaman sayılır. */
val PRIMARY_SCHEDULE_ACTIVITIES: List<ScheduleActivityType> = listOf(
    ScheduleActivityType.STUDY_TIME,
    ScheduleActivityType.HOMEWORK_TIME,
    ScheduleActivityType.ONLINE_CLASS,
    ScheduleActivityType.SCHOOL_TIME,
    ScheduleActivityType.BOOK_READING,
    ScheduleActivityType.SLEEP_TIME
)

data class ScheduleTimeSlot(
    val slotId: String,
    val label: String,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int
)

data class WeeklyTimeSlotCell(
    val dayOfWeek: Int, // 1=Pazartesi .. 7=Pazar
    val slotId: String,
    val activity: ScheduleActivityType = ScheduleActivityType.FREE_TIME
)

/** 7 Gün x 10 Oda (Sütun) haftalık program hücresi. activity == null -> Boş Oda */
data class ScheduleRoomEntry(
    val dayOfWeek: Int, // 1=Pzt .. 7=Paz
    val roomIndex: Int, // 0..9
    val activity: ScheduleActivityType? = null,
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val endHour: Int = 10,
    val endMinute: Int = 0
) {
    val isFilled: Boolean get() = activity != null
    val timeRangeLabel: String get() = "%02d:%02d-%02d:%02d".format(startHour, startMinute, endHour, endMinute)
}

data class ActivityPermissionConfig(
    val activity: ScheduleActivityType,
    val allowedPackages: List<String> = emptyList(),
    val allowedDomains: List<String> = emptyList()
)

val DEFAULT_WEEKLY_TIME_SLOTS: List<ScheduleTimeSlot> = listOf(
    ScheduleTimeSlot("s1", "07-09", 7, 0, 9, 0),
    ScheduleTimeSlot("s2", "09-12", 9, 0, 12, 0),
    ScheduleTimeSlot("s3", "12-15", 12, 0, 15, 0),
    ScheduleTimeSlot("s4", "15-18", 15, 0, 18, 0),
    ScheduleTimeSlot("s5", "18-21", 18, 0, 21, 0),
    ScheduleTimeSlot("s6", "21-07", 21, 0, 7, 0)
)

val DEFAULT_WEEKLY_GRID_CELLS: List<WeeklyTimeSlotCell> = emptyList()

val DEFAULT_ACTIVITY_PERMISSIONS: List<ActivityPermissionConfig> = listOf(
    ActivityPermissionConfig(
        activity = ScheduleActivityType.STUDY_TIME,
        allowedPackages = listOf("tr.gov.meb.mebi", "tr.gov.eba.hesap", "com.derslig"),
        allowedDomains = listOf("eba.gov.tr", "mebi.eba.gov.tr", "tr.khanacademy.org", "ogmmateryal.eba.gov.tr")
    ),
    ActivityPermissionConfig(
        activity = ScheduleActivityType.HOMEWORK_TIME,
        allowedPackages = listOf("tr.gov.meb.mebi", "tr.gov.eba.hesap", "com.derslig"),
        allowedDomains = listOf("eba.gov.tr", "mebi.eba.gov.tr", "tdk.gov.tr", "bilimgenc.tubitak.gov.tr")
    ),
    ActivityPermissionConfig(
        activity = ScheduleActivityType.ONLINE_CLASS,
        allowedPackages = listOf("us.zoom.videomeetings", "com.google.android.apps.meetings", "tr.gov.meb.mebi", "tr.gov.eba.hesap", "com.derslig"),
        allowedDomains = listOf("eba.gov.tr", "mebi.eba.gov.tr", "derslig.com", "zoom.us", "meet.google.com")
    ),
    ActivityPermissionConfig(
        activity = ScheduleActivityType.SCHOOL_TIME,
        allowedPackages = listOf("tr.gov.meb.mebi", "tr.gov.eba.hesap"),
        allowedDomains = listOf("eba.gov.tr", "mebi.eba.gov.tr", "tdk.gov.tr")
    ),
    ActivityPermissionConfig(
        activity = ScheduleActivityType.BOOK_READING,
        allowedPackages = emptyList(),
        allowedDomains = listOf("bilimgenc.tubitak.gov.tr", "tdk.gov.tr")
    ),
    ActivityPermissionConfig(
        activity = ScheduleActivityType.SLEEP_TIME,
        allowedPackages = emptyList(),
        allowedDomains = emptyList()
    )
)

data class WeeklyScheduleGridConfig(
    val rooms: List<ScheduleRoomEntry> = emptyList(),
    val timeSlots: List<ScheduleTimeSlot> = DEFAULT_WEEKLY_TIME_SLOTS,
    val cells: List<WeeklyTimeSlotCell> = DEFAULT_WEEKLY_GRID_CELLS,
    val activityPermissions: List<ActivityPermissionConfig> = DEFAULT_ACTIVITY_PERMISSIONS,
    val updatedAt: Long = 0L
)

enum class SecurityLevel(
    val label: String,
    val description: String,
    val defaultDailyLimit: Int,
    val blockAdult: Boolean,
    val blockGambling: Boolean,
    val blockViolence: Boolean,
    val blockSocial: Boolean
) {
    STRICT("Sıkı", "90 dk limit • Sosyal medya & yetişkin engelli", 90, true, true, true, true),
    BALANCED("Dengeli", "90 dk limit • Zararlı siteler engelli", 90, true, true, true, false),
    LIGHT("Esnek", "120 dk limit • Temel güvenli internet", 120, true, true, false, false)
}

enum class AudioDangerSensitivity(
    val label: String,
    val shortLabel: String,
    val thresholdDb: Double,
    val description: String
) {
    OFF("Kapalı", "Kapalı", 999.0, "Ortam sesi analizi kapalı"),
    BALANCED("Dengeli (Önerilen)", "Dengeli", 86.0, "~86 dB · Dış ortam çığlık/arbede"),
    HIGH("Yüksek Hassasiyet", "Yüksek", 85.0, "~85 dB · Hassas dış ortam")
}

enum class AppCategory(val label: String) {
    EDUCATION("Eğitim"),
    GAME("Oyun"),
    SOCIAL("Sosyal Medya"),
    VIDEO("Video / Yayın"),
    COMMUNICATION("İletişim"),
    OTHER("Diğer")
}

enum class OtaCheckStatus {
    IDLE,
    CHECKING,
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    ERROR
}

data class AppRule(
    val packageName: String,
    val appName: String,
    val category: AppCategory = AppCategory.OTHER,
    val isBlocked: Boolean = false,
    val dailyLimitMinutes: Int = 0, // 0 = sınırsız (genel limite tabi)
    val usedMinutesToday: Int = 0,
    val firstInstallTime: Long = 0L,
    val iconBase64: String = ""
)

enum class ScheduleMode(val label: String) {
    BEDTIME_LOCK("Tam Cihaz Kilidi (Uyku / Mola)"),
    STUDY_MODE("Ders Modu (Sadece Eğitim Açık)")
}

data class ScheduleRule(
    val id: String,
    val title: String,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val mode: ScheduleMode,
    val enabled: Boolean = true
)

data class WebFilterConfig(
    val vpnFilterEnabled: Boolean = true,
    val blockAdult: Boolean = true,
    val blockGambling: Boolean = true,
    val blockViolence: Boolean = true,
    val blockSocialDistractions: Boolean = false,
    val studyModeWhitelistOnly: Boolean = false,
    val customBlockedDomains: List<String> = listOf("omegle.com", "chatroulette.com", "bet365.com"),
    val customAllowedDomains: List<String> = listOf(
        "eba.gov.tr",
        "tr.khanacademy.org",
        "bilimgenc.tubitak.gov.tr",
        "scratch.mit.edu",
        "code.org",
        "ogmmateryal.eba.gov.tr"
    )
)

enum class SoundProfileMode(val label: String) {
    NORMAL("Sesli"),
    VIBRATE("Titreşim"),
    SILENT("Sessiz")
}

data class LocationPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float = 15f,
    val addressLabel: String = "Konum bekleniyor...",
    val timestamp: Long = System.currentTimeMillis(),
    val zoneName: String = ""
)

data class SafeZone(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float = 250f,
    val enabled: Boolean = true,
    val isRiskyZone: Boolean = false
)

enum class ActivityType(val label: String) {
    APP("Uygulama"),
    WEBSITE("Web Sitesi"),
    VIDEO("Video İçeriği"),
    CONVERSATION("Konuşma / Mesaj"),
    LOCATION("Konum"),
    SYSTEM("Sistem")
}

enum class RiskLevel(val label: String) {
    SAFE("Güvenli"),
    CAUTION("Dikkat"),
    HIGH("Sıkıntılı / Riskli")
}

data class ActivityLog(
    val id: String,
    val timestamp: Long,
    val type: ActivityType,
    val title: String,
    val detail: String,
    val riskLevel: RiskLevel = RiskLevel.SAFE,
    val sourcePackage: String = ""
)

enum class AlertSeverity(val label: String) {
    MEDIUM("Orta Uyarı"),
    HIGH("Yüksek Risk"),
    CRITICAL("Acil Veli Bildirimi")
}

data class RiskAlert(
    val id: String,
    val timestamp: Long,
    val severity: AlertSeverity,
    val category: String,
    val sourceApp: String,
    val title: String,
    val detail: String,
    val matchedKeywords: List<String> = emptyList(),
    val isAcknowledged: Boolean = false,
    val acknowledgedByTitle: String = "",
    val acknowledgedAt: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val voiceAudioBase64: String = "",
    val voiceDurationSec: Int = 0,
    val deviceId: String = "",
    val deviceName: String = ""
)

data class DailyTask(
    val id: String,
    val title: String,
    val stars: Int,
    val completedToday: Boolean = false
)

data class RewardItem(
    val id: String,
    val title: String,
    val description: String,
    val costStars: Int,
    val bonusMinutes: Int = 0
)

enum class RewardStatus(val label: String) {
    PENDING("Veli Onayı Bekliyor"),
    APPROVED("Onaylandı"),
    REJECTED("Reddedildi")
}

data class RewardRequest(
    val id: String,
    val rewardId: String,
    val rewardTitle: String,
    val costStars: Int,
    val bonusMinutes: Int,
    val status: RewardStatus,
    val requestedAt: Long
)

enum class EduCategory(val label: String) {
    SCHOOL("Okul & Dersler"),
    SCIENCE("Bilim & Teknoloji"),
    CODING("Kodlama & Mantık"),
    LANGUAGE("Dil & Okuma"),
    CREATIVITY("Zeka & Yaratıcılık")
}

data class EduPlatformPreset(
    val id: String,
    val title: String,
    val url: String,
    val domain: String,
    val knownPackages: List<String> = emptyList()
)

val STANDARD_EDU_PLATFORMS: List<EduPlatformPreset> = listOf(
    EduPlatformPreset("mebi", "MEBİ (MEB Bireysel Öğrenme)", "https://mebi.eba.gov.tr", "mebi.eba.gov.tr", listOf("tr.gov.meb.mebi")),
    EduPlatformPreset("eba", "EBA (Eğitim Bilişim Ağı)", "https://www.eba.gov.tr", "eba.gov.tr", listOf("tr.gov.eba.hesap")),
    EduPlatformPreset("derslig", "Derslig", "https://www.derslig.com", "derslig.com", listOf("com.derslig")),
    EduPlatformPreset("okulakademi", "Okul Akademi", "https://www.okulakademi.com", "okulakademi.com", listOf("com.okulakademi"))
)

val PHYSICAL_TASK_PRESETS: List<String> = listOf(
    "Kitap okuma (en az 20 sayfa)",
    "Ders çalışma ve tekrar",
    "Sınava / yazılıya hazırlanma",
    "Ev işlerine aile içi yardım",
    "Zeka / kutu oyunu oynama"
)

data class EducationTaskConfig(
    val enabled: Boolean = true,
    val entertainmentThresholdMinutes: Int = 30,
    val requiredEduMinutes: Int = 30,
    val selectedPlatformIds: List<String> = listOf("mebi", "eba"),
    val allowedEduPackages: List<String> = emptyList(),
    val customEduUrl: String = "",
    val physicalTaskEnabled: Boolean = false,
    val physicalTaskTitle: String = "Kitap okuma (en az 20 sayfa)",
    val studyRewardEntertainmentMinutes: Int = 20,
    val studyRewardSocialMinutes: Int = 10,
    val studyRewardGameMinutes: Int = 15,
    val voiceEndMessageEnabled: Boolean = true
)

data class ExtraTimeRequest(
    val id: String,
    val childId: String,
    val childName: String,
    val deviceId: String = "",
    val requestedMinutes: Int = 15,
    val reason: String = "Ek süre talebi",
    val status: RewardStatus = RewardStatus.PENDING,
    val requestedAt: Long = System.currentTimeMillis()
)

data class EduPortalSite(
    val id: String,
    val title: String,
    val url: String,
    val domain: String,
    val category: EduCategory,
    val ageGroups: List<AgeGroup>,
    val description: String,
    val badge: String,
    val bonusStars: Int = 5
)

data class VoiceSessionState(
    val active: Boolean = false,
    val parentTalking: Boolean = false,
    val childTalking: Boolean = false,
    val lastAnnouncement: String = ""
)

data class PermissionSummary(
    val usageStatsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val deviceAdminEnabled: Boolean = false,
    val vpnPrepared: Boolean = false,
    val locationGranted: Boolean = false,
    val recordAudioGranted: Boolean = false,
    val postNotificationsGranted: Boolean = false
)

enum class ChartPeriod(val label: String) {
    DAILY("Günlük"),
    MONTHLY("Haftalık"),
    YEARLY("Yıllık")
}

data class CategoryUsageRecord(
    val label: String,
    val educationMinutes: Int = 0,
    val gameMinutes: Int = 0,
    val socialMinutes: Int = 0,
    val videoMinutes: Int = 0,
    val otherMinutes: Int = 0
) {
    val totalMinutes: Int
        get() = educationMinutes + gameMinutes + socialMinutes + videoMinutes + otherMinutes
}

data class AutoRewardLog(
    val id: String,
    val timestamp: Long,
    val sourceTitle: String,
    val studyMinutesCompleted: Int,
    val bonusMinutesGranted: Int,
    val starsGranted: Int
)

data class HomeworkQuestionResult(
    val id: String,
    val questionText: String,
    val studentAnswer: String,
    val correctAnswer: String,
    val isCorrect: Boolean,
    val explanation: String,
    val wasFixed: Boolean = false,
    val isUnanswered: Boolean = false,
    val minutesDelta: Int = 0
)

data class HomeworkScanRecord(
    val id: String,
    val timestamp: Long,
    val subject: String,
    val rawText: String,
    val items: List<HomeworkQuestionResult>,
    val netMinutesDelta: Int,
    val coachMessage: String
)

data class SpeechBehaviorEvent(
    val id: String,
    val timestamp: Long,
    val spokenText: String,
    val isPositive: Boolean,
    val matchedPhrases: List<String>,
    val minutesDelta: Int,
    val feedbackMessage: String
)

data class HabitBadge(
    val id: String,
    val title: String,
    val description: String,
    val iconEmoji: String,
    val unlocked: Boolean = false,
    val progressText: String = ""
)

data class HabitEvent(
    val id: String,
    val timestamp: Long,
    val category: String,
    val title: String,
    val coachFeedback: String,
    val minutesDelta: Int,
    val isPositive: Boolean
)

data class OtaUpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val downloadUrl: String,
    val releaseNotes: String
)

data class ConnectedParentInfo(
    val deviceId: String,
    val deviceName: String,
    val parentTitle: String = "Veli",
    val contactIdentity: String = "",
    val online: Boolean = true,
    val avatarEmoji: String = "👤",
    val avatarImageUri: String = ""
)

data class ParentChatMessage(
    val id: String,
    val senderId: String,
    val senderTitle: String,
    val text: String,
    val timestamp: Long,
    val isVoice: Boolean = false
)

data class ParentLocationInfo(
    val deviceId: String,
    val parentTitle: String,
    val latitude: Double,
    val longitude: Double,
    val addressLabel: String,
    val timestamp: Long
)

data class WeeklyDaySchedule(
    val dayOfWeek: Int, // 1=Pazartesi .. 7=Pazar
    val enabled: Boolean = false,
    val startHour: Int = 21,
    val startMinute: Int = 30,
    val endHour: Int = 7,
    val endMinute: Int = 30,
    val mode: ScheduleMode = ScheduleMode.BEDTIME_LOCK,
    val updatedAt: Long = 0L
)

data class DailyRoutineConfig(
    val bedtimeEnabled: Boolean = false,
    val weekdayBedStartHour: Int = 22,
    val weekdayBedStartMinute: Int = 0,
    val weekdayBedEndHour: Int = 7,
    val weekdayBedEndMinute: Int = 0,
    val weekendBedStartHour: Int = 23,
    val weekendBedStartMinute: Int = 30,
    val weekendBedEndHour: Int = 8,
    val weekendBedEndMinute: Int = 30,
    val schoolEnabled: Boolean = false,
    val weekdaySchoolStartHour: Int = 8,
    val weekdaySchoolStartMinute: Int = 30,
    val weekdaySchoolEndHour: Int = 15,
    val weekdaySchoolEndMinute: Int = 30,
    val updatedAt: Long = 0L
)

object RoutineTimeCalculator {
    fun isWithinRange(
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
        return if (start <= end) now in start..end else now >= start || now <= end
    }
}

data class SchoolClassEntry(
    val id: String,
    val dayOfWeek: Int, // 1=Pzt..7=Paz
    val timeRange: String, // "09:00 - 09:40"
    val subject: String,
    val notes: String = "",
    val updatedAt: Long = 0L
)

data class RewardAppRule(
    val packageName: String,
    val appName: String,
    val requiredMinutes: Int = 30,
    val bonusMinutes: Int = 10,
    val accumulatedSecondsToday: Int = 0
)

data class ChildGoal(
    val id: String,
    val category: String, // "Kitap Okuma", "Ders Çalışma", "Ev İşi"
    val title: String,
    val targetMinutes: Int = 30,
    val requestedRewardMinutes: Int = 10,
    val status: RewardStatus = RewardStatus.PENDING,
    val completedAt: Long = 0L
)

data class MaarifQuestion(
    val id: String,
    val grade: Int,
    val subject: String,
    val prompt: String,
    val hint: String,
    val acceptedKeywords: List<String>,
    val bonusMinutes: Int = 10
)

data class ReadingQuizQuestion(
    val id: String,
    val question: String,
    val options: List<String>,
    val correctIndex: Int
)

data class DailyReadingTask(
    val grade: Int,
    val title: String,
    val passage: String,
    val questions: List<ReadingQuizQuestion>,
    val bonusMinutes: Int = 10
)

enum class DeviceFormFactor(val label: String) {
    PHONE("Telefon"),
    TABLET("Tablet"),
    DESKTOP("Bilgisayar")
}

val COUNTDOWN_END_TEMPLATES: List<String> = listOf(
    "Ödev zamanı",
    "Ders çalışma zamanı",
    "Uyku zamanı",
    "Kitap okuma zamanı",
    "Dinlenme zamanı",
    "Aile vakti",
    "Ekran molası zamanı"
)

/** Madde 12: Kur'an hattı okuma için hafız seslendirme ve vurgu takibi verisi. */
data class AyahAudioInfo(
    val reciterName: String = "Mişari Raşid el-Afasi",
    val audioUrl: String = "",
    val surahNumber: Int = 2,
    val ayahNumber: Int = 152,
    val globalAyahNumber: Int = 159,
    /** Kelime başlangıç zamanları (saniye, ayet sesinin başına göre). */
    val wordTimingsSec: List<Double> = emptyList()
)

data class ChildDeviceInfo(
    val deviceId: String,
    val childId: String,
    val deviceName: String,
    val online: Boolean = false,
    val isLocked: Boolean = false,
    val isProtectionActive: Boolean = true,
    val isManualUnlocked: Boolean = false,
    val usedMinutesToday: Int = 0,
    val batteryPercent: Int = 85,
    val lowBatteryAlerted: Boolean = false,
    val soundMode: SoundProfileMode = SoundProfileMode.NORMAL,
    val countdownEndMs: Long = 0L,
    val countdownElapsedDeadlineMs: Long = 0L,
    val countdownEndMessage: String = "Ekran molası zamanı",
    val lastSeen: Long = System.currentTimeMillis(),
    // v3.2.0 (Madde 9): Cihaza özel panelde ikon/yönetim seçimi
    val formFactor: DeviceFormFactor = DeviceFormFactor.PHONE,
    // v3.2.0 (Madde 1+15): Canlı geri sayım ve çevrimiçi durumu
    val remainingSecondsToday: Int = -1,
    val lastSeenOnlineMs: Long = 0L,
    // v1.0.0: Canlı cihaz izin sağlığı (Veli sağlık şeridi)
    val accessibilityOk: Boolean = true,
    val locationOk: Boolean = true,
    val batteryOptOk: Boolean = true,
    // v4.0.0: Cihaz bazlı tam uygulama & logo listesi ve kurulum zaman damgası
    val appRules: List<AppRule> = emptyList(),
    val appSetupTimestamp: Long = 0L,
    val lastActionTitle: String = "",
    val lastActionBy: String = "",
    val lastActionNote: String = ""
) {
    /** Madde 1: Veli kartında gerçek zamanlı akan kalan ekran süresi (saniye). */
    val liveRemainingSeconds: Int
        get() = if (countdownEndMs > 0L) {
            ((countdownEndMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
        } else {
            remainingSecondsToday.coerceAtLeast(0)
        }
}

data class ChildProfile(
    val childId: String,
    val name: String,
    // v3.2.0 (Madde 8): Hazır emoji avatar veya galeri/kamera fotoğrafı (data URI ya da dosya yolu)
    val avatarImageUri: String = "",
    val avatarEmoji: String = "🧒",
    val ageGroup: AgeGroup = AgeGroup.MIDDLE_11_14,
    val gradeLevel: Int = 5,
    val securityLevel: SecurityLevel = SecurityLevel.BALANCED,
    val isDeviceLocked: Boolean = false,
    val lockReason: String = "",
    val autoLockSuppressed: Boolean = false,
    val isProtectionActive: Boolean = true,
    val isManualUnlocked: Boolean = false,
    val dailyLimitMinutes: Int = DEFAULT_DAILY_LIMIT_MINUTES,
    val dailyLimitUpdatedAt: Long = 0L,
    val usedMinutesToday: Int = 0,
    val bonusMinutesToday: Int = 0,
    val countdownEndMessage: String = "Ekran molası zamanı",
    // v3.2.0 (Madde 1): Snapshot'tan gelen saniyelik canlı geri sayım durumu
    val remainingSecondsToday: Int = -1,
    val eduStudySecondsToday: Int = 0,
    val autoRewardsEarnedToday: Int = 0,
    val totalStars: Int = 0,
    val studyModeActive: Boolean = false,
    val studyModeOverrideDateKey: String = "",
    val studyModeUpdatedAt: Long = 0L,
    val dailyRoutine: DailyRoutineConfig = DailyRoutineConfig(),
    val activeBedtimeRoutine: Boolean = false,
    val activeSchoolRoutine: Boolean = false,
    val routineOverrideDateKey: String = "",
    val devices: List<ChildDeviceInfo> = emptyList(),
    val appRules: List<AppRule> = emptyList(),
    val webFilter: WebFilterConfig = WebFilterConfig(),
    val schedules: List<ScheduleRule> = emptyList(),
    val weeklySchedules: List<WeeklyDaySchedule> = emptyList(),
    val schoolTimetable: List<SchoolClassEntry> = emptyList(),
    val weeklyGrid: WeeklyScheduleGridConfig = WeeklyScheduleGridConfig(),
    val activeScheduleActivity: ScheduleActivityType = ScheduleActivityType.FREE_TIME,
    val rewardApps: List<RewardAppRule> = emptyList(),
    val childGoals: List<ChildGoal> = emptyList(),
    val maarifRewardMinutes: Int = 15,
    val maarifCompletedDateKey: String = "",
    val readingCompletedDateKey: String = "",
    val currentLocation: LocationPoint = LocationPoint(41.0082, 28.9784, 12f, "Ev Yakını"),
    val locationHistory: List<LocationPoint> = emptyList(),
    val updatedAt: Long = 0L,
    val currentPlaceLabel: String = "",
    val placeEnteredAtMs: Long = 0L,
    val insideSafeZoneIds: List<String> = emptyList(),
    val soundMode: SoundProfileMode = SoundProfileMode.NORMAL,
    val safeZones: List<SafeZone> = emptyList(),
    val activityLogs: List<ActivityLog> = emptyList(),
    val riskAlerts: List<RiskAlert> = emptyList(),
    val autoRewardLogs: List<AutoRewardLog> = emptyList(),
    val dailyCategoryUsage: Map<String, CategoryUsageRecord> = emptyMap(),
    val rewardedDomains: List<String> = emptyList(),
    val homeworkScans: List<HomeworkScanRecord> = emptyList(),
    val speechEvents: List<SpeechBehaviorEvent> = emptyList(),
    val habitEvents: List<HabitEvent> = emptyList(),
    val habitBadges: List<HabitBadge> = emptyList(),
    val waterGlassesToday: Int = 0,
    val readingMinutesToday: Int = 0,
    val homeworkStreakDays: Int = 1,
    val educationTask: EducationTaskConfig = EducationTaskConfig(),
    val eduRedirectGateActive: Boolean = false,
    val eduRedirectProgressSeconds: Int = 0,
    val eduRedirectCompletedDateKey: String = "",
    val physicalTaskCompletedRequested: Boolean = false,
    val entertainmentMinutesToday: Int = 0,
    val autoBlockNewApps: Boolean = true,
    val audioDangerSensitivity: AudioDangerSensitivity = AudioDangerSensitivity.BALANCED,
    val audioDangerUpdatedAt: Long = 0L,
    val latestCoachMessage: String = "Bugün harika şeyler öğrenebilirsin! Ödevini tarat veya günlük hedeflerini tamamla."
)

data class GuardianUiState(
    val role: DeviceRole = DeviceRole.UNSET,
    val childId: String = "",
    val childName: String = "",
    val avatarEmoji: String = "🧒",
    val avatarImageUri: String = "",
    val childAgeGroup: AgeGroup = AgeGroup.MIDDLE_11_14,
    val gradeLevel: Int = 5,
    val securityLevel: SecurityLevel = SecurityLevel.BALANCED,
    val thisDeviceId: String = "dev-local",
    val thisDeviceName: String = "Cihaz",
    val parentTitle: String = "Veli", // Madde 2: varsayılan "Anne" kaldırıldı
    val parentContact: String = "",
    val parentAvatarEmoji: String = "👤",
    val parentAvatarImageUri: String = "",
    val childActivated: Boolean = false,
    val isProtectionActive: Boolean = true,
    val isManualUnlocked: Boolean = false,
    val pendingPermissionWizard: Boolean = false,
    val tamperProtectionEnabled: Boolean = true,
    val tamperBypassUntilMs: Long = 0L,
    val familyCode: String = "",
    val parentPin: String = "1234",
    val serverUrl: String = "wss://gokcekag-evlatguvende.hf.space",
    val serverConnected: Boolean = false,
    val peerOnline: Boolean = false,
    val lastResetDateKey: String = "",

    // Çoklu çocuk profilleri ve aynı çocuk için birden fazla cihaz listesi
    val children: List<ChildProfile> = emptyList(),
    val childDevices: List<ChildDeviceInfo> = emptyList(),
    val selectedDeviceId: String = "ALL",

    // Ekran süresi, Kilit & Uzaktan Geri Sayım Sayacı
    val isDeviceLocked: Boolean = false,
    val lockReason: String = "",
    val autoLockSuppressed: Boolean = false,
    val countdownEndMs: Long = 0L,
    val countdownElapsedDeadlineMs: Long = 0L,
    val countdownRemainingSeconds: Int = 0,
    val countdownEndMessage: String = "Ekran molası zamanı",
    val dailyLimitMinutes: Int = DEFAULT_DAILY_LIMIT_MINUTES,
    val dailyLimitUpdatedAt: Long = 0L,
    val usedMinutesToday: Int = 0,
    val bonusMinutesToday: Int = 0,
    // v3.6.0: Çocuk bazlı ortak ekran süresi havuzu & günlük ödül takibi
    val localUsedSecondsToday: Int = 0,
    val otherDevicesUsedSecondsToday: Int = 0,
    val localEarnedBonusMinutesToday: Int = 0,
    val parentBonusMinutesToday: Int = 0,
    val otherDevicesBonusMinutesToday: Int = 0,
    val ayahRewardDateKey: String = "",
    val rewardedQuestionIdsToday: List<String> = emptyList(),
    // v3.2.0 (Madde 1+15): çocuk->veli canlı kalan saniye/çevrimiçi damgası
    val remainingSecondsToday: Int = -1,
    val lastSeenOnlineMs: Long = 0L,
    val eduStudySecondsToday: Int = 0,
    val autoRewardsEarnedToday: Int = 0,
    val studyModeActive: Boolean = false,
    val studyModeOverrideDateKey: String = "",
    val studyModeUpdatedAt: Long = 0L,
    val dailyRoutine: DailyRoutineConfig = DailyRoutineConfig(),
    val activeBedtimeRoutine: Boolean = false,
    val activeSchoolRoutine: Boolean = false,
    val routineOverrideDateKey: String = "",
    val schedules: List<ScheduleRule> = emptyList(),
    val weeklySchedules: List<WeeklyDaySchedule> = emptyList(),
    val schoolTimetable: List<SchoolClassEntry> = emptyList(),
    val weeklyGrid: WeeklyScheduleGridConfig = WeeklyScheduleGridConfig(),
    val activeScheduleActivity: ScheduleActivityType = ScheduleActivityType.FREE_TIME,
    val eyeRestReminderVisible: Boolean = false,

    // Uygulamalar, Ödül Uygulamaları & Web
    val appRules: List<AppRule> = emptyList(),
    val rewardApps: List<RewardAppRule> = emptyList(),
    val webFilter: WebFilterConfig = WebFilterConfig(),
    val rewardedDomains: List<String> = emptyList(),

    // Konum & Güvenli Bölgeler
    val currentLocation: LocationPoint = LocationPoint(41.0082, 28.9784, 12f, "Ev Yakını"),
    val locationHistory: List<LocationPoint> = emptyList(),
    val updatedAt: Long = 0L,
    val currentPlaceLabel: String = "",
    val placeEnteredAtMs: Long = 0L,
    val insideSafeZoneIds: List<String> = emptyList(),
    val soundMode: SoundProfileMode = SoundProfileMode.NORMAL,
    val sosAudioActive: Boolean = false,
    val sosCooldownUntilMs: Long = 0L,
    val sosRecordingActive: Boolean = false,
    val audioDangerSensitivity: AudioDangerSensitivity = AudioDangerSensitivity.BALANCED,
    val audioDangerUpdatedAt: Long = 0L,
    val audioDangerCooldownUntilMs: Long = 0L,
    val appSetupTimestamp: Long = 0L,
    val safeZones: List<SafeZone> = emptyList(),

    // Aktiviteler, Zaman Grafikleri & Risk Uyarıları
    val activityLogs: List<ActivityLog> = emptyList(),
    val riskAlerts: List<RiskAlert> = emptyList(),
    val clearedAlertTimestampMs: Long = 0L,
    val deletedAlertIds: List<String> = emptyList(),
    val dailyCategoryUsage: Map<String, CategoryUsageRecord> = emptyMap(),

    // Ödül, Ceza, Hedefler & Maarif Günlük Görev Kilidi
    val totalStars: Int = 0,
    val dailyTasks: List<DailyTask> = emptyList(),
    val rewardItems: List<RewardItem> = emptyList(),
    val rewardRequests: List<RewardRequest> = emptyList(),
    val autoRewardLogs: List<AutoRewardLog> = emptyList(),
    val childGoals: List<ChildGoal> = emptyList(),
    val maarifRewardMinutes: Int = 15,
    val maarifCompletedDateKey: String = "",
    val readingCompletedDateKey: String = "",
    val maarifGateRequired: Boolean = false,
    val educationTask: EducationTaskConfig = EducationTaskConfig(),
    val eduRedirectGateActive: Boolean = false,
    val eduRedirectProgressSeconds: Int = 0,
    val eduRedirectCompletedDateKey: String = "",
    val physicalTaskCompletedRequested: Boolean = false,
    val entertainmentMinutesToday: Int = 0,
    val autoBlockNewApps: Boolean = true,
    val extraTimeRequests: List<ExtraTimeRequest> = emptyList(),

    // Sesli İletişim, Ebeveynler Arası Sohbet & Davranış Koçu
    val voiceState: VoiceSessionState = VoiceSessionState(),
    val parentChatMessages: List<ParentChatMessage> = emptyList(),
    val parentLocations: List<ParentLocationInfo> = emptyList(),
    val speechCoachListening: Boolean = false,
    val homeworkScans: List<HomeworkScanRecord> = emptyList(),
    val speechEvents: List<SpeechBehaviorEvent> = emptyList(),
    val habitEvents: List<HabitEvent> = emptyList(),
    val habitBadges: List<HabitBadge> = emptyList(),
    val waterGlassesToday: Int = 0,
    val readingMinutesToday: Int = 0,
    val homeworkStreakDays: Int = 1,
    val latestCoachMessage: String = "Bugün harika şeyler öğrenebilirsin! Ödevini tarat veya günlük hedeflerini tamamla.",

    // İzinler, Çoklu Veli, Güncelleme & Kurulum
    val permissions: PermissionSummary = PermissionSummary(),
    val initialSetupPermissionsCompleted: Boolean = false,
    val connectedParents: List<ConnectedParentInfo> = emptyList(),
    val availableUpdate: OtaUpdateInfo? = null,
    val showOtaDialog: Boolean = false,
    val otaCheckStatus: OtaCheckStatus = OtaCheckStatus.IDLE,
    val otaCheckMessage: String = "",
    val returnHomeNonce: Long = 0L,
    // v3.2.0 (Madde 8+9): Seçim ekranı ve cihaza özel panel durumu
    val selectedChildId: String = "",
    val selectedDevicePanelId: String = "",
    val activeActionTitle: String = "",
    val activeActionBy: String = "",
    val activeActionNote: String = "",
    // v3.2.0 (Madde 11+12): Günün Özlü Sözü ve Günün Ayeti (gün bazlı türetilen içerik)
    val dailyAphorismText: String = "",
    val dailyAphorismAuthor: String = "",
    val dailyAyahRef: String = "",
    val dailyAyahArabic: String = "",
    val dailyAyahTurkish: String = "",
    val dailyAyahAudio: AyahAudioInfo = AyahAudioInfo(),
    // v3.2.0 (Madde 7): Akıllı Ödev Analizi bulut ayarları (kullanıcı API anahtarı; yoksa yerel motor)
    val homeworkCloudProvider: String = "none",
    val homeworkCloudApiKey: String = "",
    val statusBanner: String = ""
) {
    val remainingMinutes: Int
        get() = ((dailyLimitMinutes + bonusMinutesToday) - usedMinutesToday).coerceAtLeast(0)

    /** Madde 1: Veli panelinde saniye bazlı akan kalan ekran süresi. */
    val liveRemainingSeconds: Int
        get() = if (remainingSecondsToday >= 0) remainingSecondsToday else remainingMinutes * 60

    /** Madde 15: Çevrimiçi bilgisi snapshot/heartbeat damgasıyla doğrulanır. */
    val isLiveOnline: Boolean
        get() = System.currentTimeMillis() - lastSeenOnlineMs < 90_000L || peerOnline

    /** Findmykids tarzı durum özeti: ör. "Okul · 12 dk" veya "Ev Yakını · Çevrimiçi". */
    fun placeStatusSummary(nowMs: Long = System.currentTimeMillis()): String {
        val onlineText = if (isLiveOnline) "Çevrimiçi" else "Çevrimdışı"
        return if (currentPlaceLabel.isNotBlank() && placeEnteredAtMs > 0L) {
            val mins = ((nowMs - placeEnteredAtMs) / 60_000L).coerceAtLeast(0)
            if (mins > 0) "$currentPlaceLabel · $mins dk" else "$currentPlaceLabel · Şimdi girdi"
        } else {
            val lbl = currentLocation.addressLabel.ifBlank { "Konum bekleniyor" }
            "$lbl · $onlineText"
        }
    }

    val unreadAlertCount: Int
        get() = riskAlerts.count { !it.isAcknowledged }
}

/**
 * Last-Write-Wins (Son İşlem Geçerlidir) zaman damgası çözümleyici.
 */
object LwwConflictResolver {
    fun shouldAccept(currentTs: Long, incomingTs: Long): Boolean {
        if (incomingTs <= 0L) return currentTs <= 0L
        return incomingTs >= currentTs
    }
}

/**
 * İnternet kesilse ve duvar saati değişse dahi doğru çalışan monoton saat yardımcısı.
 */
object MonotonicClock {
    fun elapsedRealtimeMs(): Long {
        return try {
            android.os.SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            System.currentTimeMillis()
        }
    }

    fun remainingSecondsFromElapsed(deadlineElapsedMs: Long, nowElapsedMs: Long = elapsedRealtimeMs()): Int {
        if (deadlineElapsedMs <= 0L) return 0
        return ((deadlineElapsedMs - nowElapsedMs) / 1000L).toInt().coerceAtLeast(0)
    }
}

/**
 * Çevrimdışı Deadlock Koruması: İnternet yokken veya prefs kısmen bozulduğunda veli tarafından
 * kullanılabilen, Aile Kodundan deterministik türetilen 6 haneli yerel kurtarma kodu.
 */
fun computeEmergencyRecoveryCode(familyCode: String): String {
    val clean = familyCode.trim().uppercase()
    if (clean.isBlank()) return "842916"
    var hash = 2166136261L
    for (ch in clean) {
        hash = (hash xor ch.code.toLong()) * 16777619L
        hash = hash and 0x7FFFFFFFL
    }
    val sixDigits = (hash % 900000L) + 100000L
    return sixDigits.toString()
}
