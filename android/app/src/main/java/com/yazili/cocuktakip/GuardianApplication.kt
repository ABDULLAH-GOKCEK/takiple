package com.yazili.cocuktakip

import android.app.Application
import android.content.Intent
import android.os.Process
import android.util.Log
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.util.NotificationHelper
import java.io.File

class GuardianApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installGlobalCrashHandler()
        // Açılış hiçbir adımda fırlatmamalı: her biri bağımsız try-catch ile korunur.
        runCatching { NotificationHelper.ensureChannels(this) }
            .onFailure { Log.e(TAG, "Bildirim kanalları oluşturulamadı", it) }
        runCatching { GuardianRepository.get(this) }
            .onFailure { Log.e(TAG, "Repository başlatılamadı", it) }
    }

    /**
     * v3.2.1: Beklenmedik hatada sessiz kapanma yerine:
     *  - Hata kaydını kalıcı dosyaya yaz (bir sonraki açılışta toast/banner ile gösterilebilir),
     *  - 1.5 sn sonra MainActivity'yi FLAG_ACTIVITY_CLEAR_TASK ile yeniden başlat,
     *  - Sonsuz döngüyü önlemek için açılış sayacına bak: 60 sn içinde 3+ çökme olduysa
     *    varsayılan (UNSET) güvenli başlangıç ekranına düş ve bozuk durumu temizle.
     */
    private fun installGlobalCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                runCatching {
                    val dir = File(filesDir, "crash_logs").apply { mkdirs() }
                    val stamp = System.currentTimeMillis()
                    File(dir, "crash_$stamp.txt").writeText(
                        "time=$stamp pid=${Process.myPid()} thread=${thread.name}\n" +
                            Log.getStackTraceString(error)
                    )
                    // Son 60 sn içindeki çökme sayısı
                    val recent = dir.listFiles()?.count {
                        stamp - it.lastModified() < 60_000L
                    } ?: 0
                    if (recent >= 3) {
                        // Bozuk kalıcı durumu korumalı fallback ile değiş: UNSET ekranı
                        runCatching {
                            getSharedPreferences("kalkan_rehber_prefs", MODE_PRIVATE)
                                .edit().clear().apply()
                        }
                    }
                }
                val restartIntent = Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
                startActivity(restartIntent)
                Thread.sleep(1_500L)
            } catch (_: Exception) {
                // Handler'ın kendisi de sessizce ölmemeli; son çare: önceki handler
            }
            previous?.uncaughtException(thread, error) ?: run {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    companion object {
        private const val TAG = "GuardianApplication"
    }
}
