package com.yazili.cocuktakip.util

import android.Manifest
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.yazili.cocuktakip.model.PermissionSummary
import com.yazili.cocuktakip.service.GuardianAccessibilityService
import com.yazili.cocuktakip.service.GuardianDeviceAdminReceiver
import com.yazili.cocuktakip.service.GuardianNotificationService

object PermissionHelper {

    fun collectSummary(context: Context): PermissionSummary {
        // v3.2.1: Açılışta (init) koşar; tek bir permission kontrolünün fırlatması
        // (örn. bozuk AppOps / OEM farkı) uygulamayı düşürmemelidir.
        return runCatching { collectSummaryInternal(context) }.getOrElse {
            PermissionSummary(
                usageStatsGranted = false,
                overlayGranted = false,
                accessibilityEnabled = false,
                notificationListenerEnabled = false,
                deviceAdminEnabled = false,
                vpnPrepared = false,
                locationGranted = false,
                recordAudioGranted = false,
                postNotificationsGranted = false
            )
        }
    }

    private fun collectSummaryInternal(context: Context): PermissionSummary {
        return PermissionSummary(
            usageStatsGranted = hasUsageStatsPermission(context),
            overlayGranted = Settings.canDrawOverlays(context),
            accessibilityEnabled = isAccessibilityEnabled(context),
            notificationListenerEnabled = isNotificationListenerEnabled(context),
            deviceAdminEnabled = isDeviceAdminActive(context),
            vpnPrepared = VpnService.prepare(context) == null,
            locationGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED,
            recordAudioGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED,
            postNotificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val target = ComponentName(context, GuardianAccessibilityService::class.java)
        return enabledServices.split(':').any {
            it.equals(target.flattenToString(), ignoreCase = true) ||
                it.equals(target.flattenToShortString(), ignoreCase = true)
        }
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val target = ComponentName(context, GuardianNotificationService::class.java)
        return flat.split(':').any {
            it.equals(target.flattenToString(), ignoreCase = true) ||
                it.equals(target.flattenToShortString(), ignoreCase = true)
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(context, GuardianDeviceAdminReceiver::class.java)
        return dpm.isAdminActive(admin)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        }.getOrDefault(true)
    }

    fun openUsageStatsSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openOverlaySettings(context: Context) {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openAccessibilitySettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openNotificationListenerSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openAppDetailsSettings(context: Context) {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun allCoreChildPermissionsGranted(summary: PermissionSummary): Boolean {
        return summary.locationGranted &&
            summary.recordAudioGranted &&
            summary.postNotificationsGranted &&
            summary.usageStatsGranted &&
            summary.overlayGranted &&
            summary.deviceAdminEnabled &&
            summary.accessibilityEnabled &&
            summary.notificationListenerEnabled &&
            summary.vpnPrepared
    }

    fun createDeviceAdminIntent(context: Context): Intent {
        val admin = ComponentName(context, GuardianDeviceAdminReceiver::class.java)
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Veli cihazından anında ekran kilitleme ve izinsiz silmeyi önleme için gereklidir."
            )
        }
    }
}
