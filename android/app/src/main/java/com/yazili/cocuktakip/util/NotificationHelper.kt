package com.yazili.cocuktakip.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yazili.cocuktakip.MainActivity
import com.yazili.cocuktakip.R

object NotificationHelper {
    const val CHANNEL_MONITOR = "kalkan_monitor"
    const val CHANNEL_ALERTS = "kalkan_risk_alerts"
    const val CHANNEL_URGENT = "kalkan_urgent_risk_v2"
    const val CHANNEL_VOICE = "kalkan_voice_intercom"

    fun ensureChannels(context: Context) {
        // v3.2.1: Kanal oluşturma hatası (örn. OEM farkı) açılışı düşürmemelidir.
        runCatching { ensureChannelsInternal(context) }
    }

    private fun ensureChannelsInternal(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val monitorChannel = NotificationChannel(
            CHANNEL_MONITOR,
            "EvlatGüvende Koruma Servisi",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Çocuk cihazı süre, konum ve güvenli internet korumasını aktif tutar."
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "Anlık Veli Risk Uyarıları",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sıkıntılı video, web sitesi, konuşma veya güvenli bölge ihlallerini anında bildirir."
            enableVibration(true)
        }

        val voiceChannel = NotificationChannel(
            CHANNEL_VOICE,
            "Veli Canlı Sesli İletişim",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Veli ve çocuk arasındaki canlı sesli bağlantıyı gösterir."
        }

        val urgentChannel = NotificationChannel(
            CHANNEL_URGENT,
            "Acil Yüksek Öncelikli Risk Uyarıları",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Riskli konum, VPN, yasaklı uygulama ve sohbet tehlikelerinde acil sesli uyarı verir."
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 200, 500, 200, 500)
            val alarmUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
                ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            setSound(
                alarmUri,
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            setBypassDnd(true)
        }

        nm.createNotificationChannel(monitorChannel)
        nm.createNotificationChannel(alertChannel)
        nm.createNotificationChannel(urgentChannel)
        nm.createNotificationChannel(voiceChannel)
    }

    fun buildMonitorNotification(context: Context, subtitle: String): Notification {
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle("EvlatGüvende Aktif")
            .setContentText(subtitle)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    fun buildVoiceNotification(context: Context, subtitle: String): Notification {
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            101,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(context, CHANNEL_VOICE)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle("Veli Sesli Bağlantısı Aktif")
            .setContentText(subtitle)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openIntent)
            .build()
    }

    fun showParentAlert(context: Context, id: Int, title: String, body: String) {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openIntent = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(id, notification)
    }

    fun showUrgentRiskAlert(context: Context, id: Int, title: String, body: String) {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openIntent = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val alarmUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)

        val notification = NotificationCompat.Builder(context, CHANNEL_URGENT)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(alarmUri)
            .setVibrate(longArrayOf(0, 500, 200, 500, 200, 500))
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(openIntent, true)
            .setContentIntent(openIntent)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(id, notification)
    }

    fun cancelUpdateNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(9001)
    }

    fun showLicenseRenewalNotification(
        context: Context,
        familyCode: String,
        serverUrl: String,
        warning: LicenseRenewalWarning
    ) {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val httpBase = OtaUpdateManager.wsToHttpBase(
            serverUrl.ifBlank { QrHelper.DEFAULT_WS_URL }
        )
        val checkoutUrl = "$httpBase/checkout?familyCode=${Uri.encode(familyCode)}"
        val checkoutIntent = Intent(Intent.ACTION_VIEW, Uri.parse(checkoutUrl)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pending = PendingIntent.getActivity(
            context,
            9002,
            checkoutIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = if (warning.isUrgent24h) {
            "⚠️ Paketiniz bugün sona eriyor!"
        } else {
            "⏳ Paketinizin bitmesine ${warning.remainingDays} gün kaldı"
        }
        val body = if (warning.isUrgent24h) {
            "Kesintisiz koruma için şimdi uzatın. Kalan günleriniz yanmadan yenilemek için dokunun."
        } else {
            "Paketinizin bitmesine ${warning.remainingDays} gün kaldı. Kalan günleriniz yanmadan şimdi yenileyin."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(9002, notification)
    }

    fun showUpdateNotification(
        context: Context,
        versionName: String,
        apkUrl: String,
        releaseNotes: String,
        versionCode: Long = 0L
    ) {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val installIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("ota_apk_url", apkUrl)
            putExtra("ota_version_name", versionName)
            putExtra("ota_version_code", versionCode)
            putExtra("ota_release_notes", releaseNotes)
        }
        val pending = PendingIntent.getActivity(
            context,
            9001,
            installIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val body = "EvlatGüvende v$versionName yayınlandı. Verileriniz silinmeden güncellemek için dokunun.\nİndirme: $apkUrl"
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle("🚀 Yeni Sürüm Hazır: v$versionName")
            .setContentText("İndirmek ve üzerine güncellemek için dokunun")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(9001, notification)
    }
}
