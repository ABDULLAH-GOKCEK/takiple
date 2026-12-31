package com.yazili.cocuktakip.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.yazili.cocuktakip.data.ContentInspectionFilter
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.data.RiskAnalyzer
import com.yazili.cocuktakip.model.ActivityType
import com.yazili.cocuktakip.model.AppCategory
import com.yazili.cocuktakip.model.DeviceRole

/**
 * Gerçek zamanlı uygulama engelleme, tarayıcı adres çubuğu okuma ve video başlığı izleme servisi.
 * Çocuk zararlı bir siteye girdiğinde veya sıkıntılı bir video/arama açtığında anında tespit eder.
 */
class GuardianAccessibilityService : AccessibilityService() {

    private var lastAnalyzedHash: Int = 0
    private var lastAnalyzeTimeMs: Long = 0L
    private var lastBlockCheckMs: Long = 0L
    private var lastBlockedPkg: String = ""

    private val browserPackages = setOf(
        "com.android.chrome",
        "org.mozilla.firefox",
        "com.sec.android.app.sbrowser",
        "com.microsoft.emmx",
        "com.opera.browser",
        "com.brave.browser"
    )

    private val videoPackages = setOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.kids",
        "com.zhiliaoapp.musically"
    )

    private val chatAndGamePackages = setOf(
        "com.roblox.client",
        "com.supercell.brawlstars",
        "com.mojang.minecraftpe",
        "com.tencent.ig",
        "com.dts.freefireth",
        "com.discord",
        "com.whatsapp",
        "com.instagram.android",
        "org.telegram.messenger",
        "com.snapchat.android"
    )

    private val settingsAndInstallerPackages = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.android.settings.intelligence",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.vpndialogs",
        "com.miui.securitycenter",
        "com.oplus.securitycenter",
        "com.oplus.appdetail",
        "com.coloros.safecenter",
        "com.coloros.appmanager",
        "com.oplus.safecenter",
        "com.samsung.android.lool",
        "com.huawei.systemmanager",
        "com.vivo.permissionmanager",
        "com.oneplus.security",
        "com.google.android.apps.nbu.files",
        "com.android.vending"
    )

    private val tamperKeywords = listOf(
        "kaldır", "kaldir", "uninstall", "devre dışı", "devre disi", "disable",
        "durdur", "zorla durdur", "durmaya zorla", "force stop", "verileri temizle",
        "depolamayı temizle", "clear data", "clear storage", "cihaz yöneticisi",
        "cihaz yöneticileri", "device admin", "erişilebilirlik", "erisilebilirlik",
        "accessibility", "kullanım erişimi", "kullanim erisimi", "usage access",
        "kullanım verilerine erişim", "bildirim erişimi", "notification access",
        "kaldırılsın mı", "uygulamayı kaldır", "uygulama bilgileri", "app info",
        "kısıtlı ayarlar", "restricted settings", "bağlantıyı kes", "disconnect",
        "her zaman açık vpn", "always-on vpn", "vpn", "üstte göster",
        "display over other apps", "yüklü uygulamalar", "indirilen uygulamalar"
    )

    private val essentialSystemPackages = setOf(
        "android",
        "com.android.systemui",
        "com.samsung.android.globalactions",
        "com.miui.powerkeeper",
        "com.coloros.globalactions",
        "com.oplus.globalactions",
        "com.huawei.android.hwaps",
        "com.android.incallui",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.phone"
    )

    private val powerDialogKeywords = listOf(
        "kapat", "yeniden başlat", "yeniden baslat", "güç", "power off",
        "restart", "reboot", "shut down", "shutdown", "emergency"
    )

    // Madde 13 & v3.8.2: Fiziksel güç düğmesi ve sistem güç menüsü (Power Dialog / systemui / android)
    // hiçbir koşulda engellenmez; güç menüsü açıldığında Overlay geçici olarak gizlenir.
    private fun isSystemPowerOrGlobalActionsEvent(pkg: String, event: AccessibilityEvent): Boolean {
        val isSysPkg = pkg == "android" || pkg == "com.android.systemui" ||
            pkg.contains("globalactions") || pkg.contains("power")
        if (!isSysPkg) return false
        val cls = event.className?.toString().orEmpty().lowercase()
        if (cls.contains("globalactions") || cls.contains("shutdown") || cls.contains("powerdialog")) {
            return true
        }
        val eventText = event.text?.joinToString(" ").orEmpty().lowercase()
        if (powerDialogKeywords.any { eventText.contains(it) }) return true
        val root = rootInActiveWindow
        if (root != null) {
            val sb = StringBuilder()
            collectVisibleTexts(root, sb, maxNodes = 40, maxChars = 400)
            val txt = sb.toString().lowercase()
            if (powerDialogKeywords.any { txt.contains(it) }) return true
        }
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return

        // Önce fiziksel güç menüsünü kontrol et: role/kilit durumu ne olursa olsun Power Dialog asla engellenmez
        if (isSystemPowerOrGlobalActionsEvent(pkg, event)) {
            OverlayLockManager.suppressForPowerMenu(this, 10_000L)
            return
        }

        val repo = GuardianRepository.get(this)
        val cur = repo.state.value
        if (cur.role != DeviceRole.CHILD || !cur.childActivated) return

        // Güç menüsünden geri dönüldüğünde cihaz hala kilitliyse kilidi anında yeniden üste getir (re-assert)
        if (cur.isDeviceLocked && !cur.isManualUnlocked && !repo.isCountdownOverrideActive(cur)) {
            if (OverlayLockManager.isPowerMenuSuppressed() &&
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                OverlayLockManager.canReassertAfterPowerMenu()
            ) {
                OverlayLockManager.reassertLockAfterPowerMenu(this, repo)
                return
            }
        }

        if (!cur.isProtectionActive || cur.isManualUnlocked) return
        if (!repo.isScreenActivelyInUse()) return

        // 0. Kaldırma, Durdurma, İzin Kapatma & VPN Değişikliği Ekranlarında Anında Veli PIN Kilidi
        // OEM farklılıkları (MIUI, OneUI, ColorOS) dahil Ayarlar, Paket Yükleyici ve Launcher kaldırma pencereleri korunur.
        val isSettingsOrInstaller = pkg in settingsAndInstallerPackages ||
            pkg.contains("packageinstaller") ||
            pkg.contains("settings") ||
            pkg.contains("securitycenter") ||
            pkg.contains("permission") ||
            pkg.contains("safecenter") ||
            pkg.contains("systemmanager") ||
            pkg.contains("appmanager")
        val isLauncherPkg = pkg.contains("launcher") || pkg.contains(".home")

        if ((isSettingsOrInstaller || isLauncherPkg) && repo.isTamperProtectedNow()) {
            val sb = StringBuilder()
            event.text?.forEach { t -> if (!t.isNullOrBlank()) sb.append(t).append(" | ") }
            rootInActiveWindow?.let { rootCheck ->
                collectVisibleTexts(rootCheck, sb, maxNodes = 120, maxChars = 1500)
            }
            val screenText = sb.toString().lowercase()
            val isOtaAllowedPkg = pkg.contains("packageinstaller") ||
                pkg == "com.android.vending" ||
                pkg.contains("settings") ||
                pkg.contains("securitycenter") ||
                pkg == "com.samsung.android.lool"
            val hasUninstallWord = screenText.contains("kaldır") ||
                screenText.contains("kaldir") ||
                screenText.contains("uninstall") ||
                screenText.contains("devre dışı") ||
                screenText.contains("devre disi") ||
                screenText.contains("disable") ||
                screenText.contains("durmaya zorla") ||
                screenText.contains("force stop")
            if (isOtaAllowedPkg && repo.isOtaInstallBypassActive() && !hasUninstallWord) {
                return
            }
            val touchesApp = screenText.contains("evlatgüvende") ||
                screenText.contains("evlatguvende") ||
                screenText.contains("evlat güvende") ||
                screenText.contains("kalkanrehber") ||
                screenText.contains("bilgepusula") ||
                screenText.contains("com.yazili.cocuktakip")
            val isVpnDialog = pkg == "com.android.vpndialogs" ||
                (screenText.contains("vpn") && (screenText.contains("bağlantıyı kes") || screenText.contains("disconnect") || screenText.contains("her zaman açık") || screenText.contains("always-on")))
            val isDeviceAdminOrAccessScreen = screenText.contains("cihaz yöneticisi") ||
                screenText.contains("cihaz yöneticileri") ||
                screenText.contains("device admin") ||
                screenText.contains("erişilebilirlik") ||
                screenText.contains("erisilebilirlik") ||
                screenText.contains("accessibility") ||
                screenText.contains("kullanım erişimi") ||
                screenText.contains("usage access") ||
                screenText.contains("kullanım verilerine erişim")
            val hasTamperAction = tamperKeywords.any { screenText.contains(it) }
            val matchedUninstallGuard = if (isLauncherPkg) {
                touchesApp && hasUninstallWord
            } else {
                (touchesApp && (hasTamperAction || isDeviceAdminOrAccessScreen)) || isVpnDialog
            }
            if (matchedUninstallGuard) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                OverlayLockManager.showTamperPinLock(
                    this,
                    "EvlatGüvende kaldırma, durdurma veya koruma izinlerini değiştirmek için Veli PIN kodunu girin."
                ) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
                return
            }
        }

        if (pkg in essentialSystemPackages || repo.isEssentialSystemPackage(pkg)) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            repo.updateForegroundAppHint(pkg)
        }

        // 1. Anlık uygulama engelleme & Okul Modu / Kilit kontrolü
        val nowMs = System.currentTimeMillis()
        val shouldCheckBlock = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                (pkg != lastBlockedPkg || nowMs - lastBlockCheckMs >= 650L))
        if (shouldCheckBlock) {
            lastBlockCheckMs = nowMs
            val recentHome = OverlayLockManager.wasRecentHomeRedirect(pkg)
            val (blocked, reason) = repo.isAppCurrentlyBlocked(pkg)

            if (blocked) {
                lastBlockedPkg = pkg
                if (recentHome) {
                    return
                }
                val curAfter = repo.state.value
                if (curAfter.isDeviceLocked && !OverlayLockManager.isPowerMenuSuppressed()) {
                    OverlayLockManager.noteHomeRedirect(pkg)
                    OverlayLockManager.presentUnifiedLock(
                        this,
                        reason ?: curAfter.lockReason,
                        repo
                    )
                } else if (!curAfter.isDeviceLocked) {
                    OverlayLockManager.noteHomeRedirect(pkg)
                    val studyActive = repo.isStudyOrSchoolModeActive(curAfter) || (reason?.startsWith("Okul") == true)
                    if (!studyActive) {
                        repo.reportBlockedAppAttempt(pkg, reason ?: "Yasaklı uygulama")
                    }
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    OverlayLockManager.showSmartAppWarning(
                        this,
                        if (studyActive) "⏳ ${curAfter.activeScheduleActivity.label} Aktif" else "Uygulama Kısıtlaması",
                        reason ?: "Bu uygulama erişimi veliniz tarafından yasaklanmıştır."
                    )
                }
                return
            }
        }

        // 2. Tarayıcı URL, İzlenen Ana Video Başlığı ve Çocuğun Bizzat Yazdığı Metin (EditText) Analizi
        // YouTube / sosyal medya yorum alanları kesinlikle hariç tutulur.
        val now = System.currentTimeMillis()
        if (now - lastAnalyzeTimeMs < 2500L) return
        if (!repo.isScreenActivelyInUse()) return
        val studyActiveNow = repo.isStudyOrSchoolModeActive(cur)
        val fgHint = repo.currentForegroundPackageHint
        if (fgHint.isNotBlank() && fgHint != pkg && event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }

        val root = rootInActiveWindow ?: return
        val captured = StringBuilder()

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            ContentInspectionFilter.isUserTypedInputEvent(
                event.eventType,
                event.className,
                event.source?.isEditable == true
            )
        ) {
            val typed = event.text?.joinToString(" ")?.trim().orEmpty()
            if (typed.length > 5 && typed.hashCode() != lastAnalyzedHash) {
                lastAnalyzedHash = typed.hashCode()
                lastAnalyzeTimeMs = now
                repo.recordObservedContent(ActivityType.CONVERSATION, "Yazılan / Aranan Metin", typed, pkg, fromForegroundUser = true)
                return
            }
        }

        if (pkg in browserPackages) {
            collectUrlAndTitle(root, captured, maxNodes = 40)
            val text = captured.toString().trim()
            if (text.length > 4 && text.hashCode() != lastAnalyzedHash) {
                lastAnalyzedHash = text.hashCode()
                lastAnalyzeTimeMs = now

                val possibleDomain = extractDomainCandidate(text)
                if (possibleDomain != null) {
                    val activeSlot = repo.resolveCurrentScheduleActivity(cur)
                    val (webBlocked, webReason) = if (activeSlot != com.yazili.cocuktakip.model.ScheduleActivityType.FREE_TIME) {
                        val allowedSite = com.yazili.cocuktakip.data.PolicyEvaluator.isDomainAllowedForActivity(
                            grid = cur.weeklyGrid,
                            activity = activeSlot,
                            domain = possibleDomain,
                            fallbackStudyWhitelistAllowed = false
                        )
                        if (!allowedSite) {
                            true to "${activeSlot.label}: Sadece izinli web siteleri açıktır"
                        } else {
                            false to null
                        }
                    } else {
                        RiskAnalyzer.isDomainBlocked(
                            possibleDomain,
                            repo.state.value.webFilter.copy(studyModeWhitelistOnly = false)
                        )
                    }
                    if (webBlocked) {
                        repo.recordBlockedDomain(possibleDomain, webReason ?: "Web İçerik Filtresi", fromForegroundUser = true)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        OverlayLockManager.showSmartAppWarning(
                            this,
                            "Güvenli İnternet Uyarısı",
                            "$possibleDomain adresi kısıtlıdır ($webReason)."
                        )
                        return
                    }
                }
                if (!studyActiveNow) {
                    repo.recordObservedContent(ActivityType.WEBSITE, "Tarayıcı Ziyareti", text, pkg, fromForegroundUser = true)
                }
            }
        } else if (!studyActiveNow && pkg in videoPackages) {
            // Sadece izlenen ana video başlığı/linki taranır; yorum bölümü ve yanıtlar atlanır.
            collectMainWatchedContentTexts(root, captured, maxNodes = 20, maxChars = 180)
            val text = captured.toString().trim()
            if (text.length > 5 && text.hashCode() != lastAnalyzedHash) {
                lastAnalyzedHash = text.hashCode()
                lastAnalyzeTimeMs = now
                repo.recordObservedContent(ActivityType.VIDEO, "Video İçeriği ($pkg)", text, pkg, fromForegroundUser = true)
            }
        } else if (!studyActiveNow && (pkg in chatAndGamePackages || cur.appRules.any {
                it.packageName == pkg && (it.category == AppCategory.GAME || it.category == AppCategory.SOCIAL || it.category == AppCategory.COMMUNICATION)
            })
        ) {
            // Sosyal/oyun uygulamalarında sadece ana başlıklar & çocuğun yazdığı alanlar alınır; yorum akışı atlanır.
            collectMainWatchedContentTexts(root, captured, maxNodes = 25, maxChars = 240)
            val text = captured.toString().trim()
            if (text.length > 5 && text.hashCode() != lastAnalyzedHash) {
                lastAnalyzedHash = text.hashCode()
                lastAnalyzeTimeMs = now
                repo.recordObservedContent(ActivityType.CONVERSATION, "Oyun / Sosyal Sohbet ($pkg)", text, pkg, fromForegroundUser = true)
            }
        }
    }

    private fun collectUrlAndTitle(node: AccessibilityNodeInfo?, out: StringBuilder, maxNodes: Int) {
        if (node == null || out.length > 260) return
        if (ContentInspectionFilter.isCommentOrReplyContainer(
                node.viewIdResourceName,
                node.contentDescription?.toString()
            )
        ) {
            return
        }
        val id = node.viewIdResourceName.orEmpty().lowercase()
        val text = node.text?.toString().orEmpty()
        if (text.isNotBlank() && (id.contains("url") || id.contains("address") || id.contains("search") || id.contains("title"))) {
            out.append(text).append(' ')
        }
        val limit = minOf(node.childCount, maxNodes)
        for (i in 0 until limit) {
            collectUrlAndTitle(node.getChild(i), out, maxNodes)
        }
    }

    private fun collectMainWatchedContentTexts(node: AccessibilityNodeInfo?, out: StringBuilder, maxNodes: Int, maxChars: Int = 200) {
        if (node == null || out.length > maxChars) return
        val vid = node.viewIdResourceName.orEmpty().lowercase()
        val desc = node.contentDescription?.toString()
        if (ContentInspectionFilter.isCommentOrReplyContainer(vid, desc)) {
            return
        }
        val text = node.text?.toString().orEmpty()
        val isTypedOrTitle = node.isEditable ||
            vid.contains("title") ||
            vid.contains("player") ||
            vid.contains("channel") ||
            vid.contains("search") ||
            vid.contains("input") ||
            vid.contains("watch")
        if (text.length in 3..120 && (isTypedOrTitle || vid.isBlank())) {
            out.append(text).append(" | ")
        }
        val limit = minOf(node.childCount, maxNodes)
        for (i in 0 until limit) {
            collectMainWatchedContentTexts(node.getChild(i), out, maxNodes, maxChars)
        }
    }

    private fun collectVisibleTexts(node: AccessibilityNodeInfo?, out: StringBuilder, maxNodes: Int, maxChars: Int = 240) {
        if (node == null || out.length > maxChars) return
        val text = node.text?.toString().orEmpty()
        if (text.length in 3..120) {
            out.append(text).append(" | ")
        }
        val limit = minOf(node.childCount, maxNodes)
        for (i in 0 until limit) {
            collectVisibleTexts(node.getChild(i), out, maxNodes, maxChars)
        }
    }

    private fun extractDomainCandidate(text: String): String? {
        val regex = Regex("""([a-zA-Z0-9-]+\.)+[a-zA-Z]{2,10}""")
        return regex.find(text)?.value
    }

    override fun onInterrupt() {
        // Servis kesildiğinde özel temizlik gerekmez
    }
}
