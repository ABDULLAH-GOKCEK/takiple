package com.yazili.cocuktakip.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.DeviceRole

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            // v3.2.1: Boot sırasında tek adımın fırlatması tüm açılışı düşürmemeli;
            // her adım bağımsız korunur, kalan adımlar yine de çalışır.
            runCatching { GuardianRepository.get(context) }
                .onFailure { android.util.Log.e("BootReceiver", "Repository acilamadi", it) }
                .onSuccess { repo ->
                    runCatching { repo.performDailyResetIfNeeded(forceMidnight = false) }
                        .onFailure { android.util.Log.e("BootReceiver", "performDailyResetIfNeeded basarisiz", it) }
                    runCatching { MidnightResetScheduler.schedule(context) }
                        .onFailure { android.util.Log.e("BootReceiver", "MidnightResetScheduler.schedule basarisiz", it) }
                    runCatching {
                        if (repo.state.value.role == DeviceRole.CHILD) {
                            repo.armDailyMaarifGateIfNeeded()
                            GuardianMonitorService.start(context)
                        }
                        repo.syncVpnLifecycle()
                    }.onFailure { android.util.Log.e("BootReceiver", "MonitorService/VPN baslatma basarisiz", it) }
                }
        }
    }
}
