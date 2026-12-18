package com.yazili.cocuktakip.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.yazili.cocuktakip.data.GuardianRepository
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Her gece saat 00:00'da günlük ekran süresi, uygulama sayaçları ve günlük Maarif görevlerini
 * pil optimizasyonuna rağmen güvenilir şekilde sıfırlar (AlarmManager RTC_WAKEUP + WorkManager).
 */
object MidnightResetScheduler {

    private const val WORK_NAME = "kalkan_midnight_reset_work"

    fun schedule(context: Context) {
        scheduleAlarm(context)
        scheduleBackupWorker(context)
    }

    fun scheduleAlarm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, MidnightResetReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            4040,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 5)
            set(Calendar.MILLISECOND, 0)
        }
        val triggerAt = cal.timeInMillis

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    private fun scheduleBackupWorker(context: Context) {
        val req = PeriodicWorkRequestBuilder<MidnightResetWorker>(6, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            req
        )
    }
}

class MidnightResetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val repo = GuardianRepository.get(context)
        repo.performDailyResetIfNeeded(forceMidnight = true)
        MidnightResetScheduler.scheduleAlarm(context)
    }
}

class MidnightResetWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val repo = GuardianRepository.get(applicationContext)
        repo.performDailyResetIfNeeded(forceMidnight = false)
        return Result.success()
    }
}
