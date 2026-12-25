package com.yazili.cocuktakip.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.ActivityType
import com.yazili.cocuktakip.model.DeviceRole

/**
 * Mesajlaşma uygulamalarından (WhatsApp, Instagram, Telegram, SMS vb.) gelen bildirim içeriklerini
 * cihaz içinde analiz ederek zorbalık, tehdit, yabancı buluşma veya uygunsuz konuşmaları
 * veliye anlık bildiren servis.
 */
class GuardianNotificationService : NotificationListenerService() {

    private var lastKey: String = ""

    private val watchedMessagingApps = setOf(
        "com.whatsapp",
        "org.telegram.messenger",
        "com.instagram.android",
        "com.discord",
        "com.snapchat.android",
        "com.google.android.apps.messaging",
        "com.android.mms"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val repo = GuardianRepository.get(this)
        val st = repo.state.value
        if (st.role != DeviceRole.CHILD) return
        // Ekran kapalı/kilitliyken veya Ders Odaklanma Modundayken arka plan bildirimlerinden sahte veli uyarısı üretme
        if (!repo.isScreenActivelyInUse() || repo.isStudyOrSchoolModeActive(st) || repo.isEssentialSystemPackage(pkg)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        val fullBody = listOf(title, bigText.ifBlank { text }).filter { it.isNotBlank() }.joinToString(": ")
        if (fullBody.isBlank()) return

        val dedupKey = "$pkg|$fullBody"
        if (dedupKey == lastKey) return
        lastKey = dedupKey

        if (pkg in watchedMessagingApps || fullBody.length > 8) {
            repo.recordObservedContent(
                type = ActivityType.CONVERSATION,
                title = title.ifBlank { "Mesaj Bildirimi" },
                contentText = fullBody,
                sourcePackage = pkg
            )
        }
    }
}
