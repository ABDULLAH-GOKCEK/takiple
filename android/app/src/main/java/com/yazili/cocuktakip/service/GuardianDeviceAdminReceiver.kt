package com.yazili.cocuktakip.service

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.yazili.cocuktakip.data.GuardianRepository

class GuardianDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        Toast.makeText(context, "EvlatGüvende Cihaz Koruması etkinleştirildi", Toast.LENGTH_SHORT).show()
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val repo = GuardianRepository.get(context)
        if (repo.isTamperProtectedNow()) {
            repo.reportTamperAttempt("Çocuk cihazında Cihaz Yöneticisi (kaldırma koruması) devre dışı bırakılmaya çalışıldı!")
            OverlayLockManager.showTamperPinLock(
                context,
                "Cihaz Yöneticisini kapatmak veya EvlatGüvende uygulamasını kaldırmak için Veli PIN doğrulaması gereklidir."
            ) {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                runCatching { context.startActivity(homeIntent) }
            }
        }
        return "EvlatGüvende veli koruması altındadır. Veli onayı olmadan devre dışı bırakılamaz veya kaldırılamaz!"
    }

    override fun onDisabled(context: Context, intent: Intent) {
        val repo = GuardianRepository.get(context)
        if (repo.isTamperProtectedNow()) {
            repo.reportTamperAttempt("UYARI: Cihaz Yöneticisi izni kapatıldı!")
        }
        Toast.makeText(context, "EvlatGüvende Cihaz Koruması devre dışı bırakıldı", Toast.LENGTH_SHORT).show()
    }
}
