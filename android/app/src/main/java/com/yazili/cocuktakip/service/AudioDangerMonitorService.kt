package com.yazili.cocuktakip.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.content.ContextCompat
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.AudioDangerSensitivity
import com.yazili.cocuktakip.model.DeviceRole
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.util.NotificationHelper

/**
 * Çocuk cihazında pil dostu (16 kHz PCM Mono) 4 katmanlı tehlikeli ortam sesi dinleme servisi.
 * - Tehlike kesinleşmeden cihaz dışına asla ses veya ağ paketi gönderilmez.
 * - Hassasiyet "Kapalı" olduğunda veya Veli cihazında kendini anında kapatır.
 */
class AudioDangerMonitorService : Service() {

    @Volatile
    private var monitoring = false
    private var workerThread: Thread? = null
    private val analyzer = AudioDangerAnalyzer()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitoring()
            stopSelf()
            return START_NOT_STICKY
        }

        val repo = GuardianRepository.get(this)
        val st = repo.state.value
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (st.role != DeviceRole.CHILD || !st.childActivated || st.audioDangerSensitivity == AudioDangerSensitivity.OFF || !hasMic) {
            stopMonitoring()
            stopSelf()
            return START_NOT_STICKY
        }

        analyzer.restoreCooldown(st.audioDangerCooldownUntilMs)
        startForegroundSafe(st.audioDangerSensitivity)

        if (!monitoring) {
            startMonitoringLoop(repo)
        }
        return START_STICKY
    }

    private fun startForegroundSafe(sensitivity: AudioDangerSensitivity) {
        val notification = NotificationHelper.buildMonitorNotification(
            this,
            "🎙️ Akıllı Ses Koruması Aktif (${sensitivity.shortLabel})"
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    } else {
                        0
                    }
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun startMonitoringLoop(repo: GuardianRepository) {
        monitoring = true
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val sampleRate = AudioDangerAnalyzer.SAMPLE_RATE_HZ
            val frameSamples = AudioDangerAnalyzer.FRAME_SAMPLES
            val minBufBytes = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(frameSamples * 2 * 2)

            var recorder: AudioRecord? = null
            val frame = ShortArray(frameSamples)

            try {
                while (monitoring) {
                    val st = repo.state.value
                    val hasMic = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED

                    if (st.role != DeviceRole.CHILD ||
                        !st.childActivated ||
                        st.audioDangerSensitivity == AudioDangerSensitivity.OFF ||
                        !hasMic
                    ) {
                        break
                    }

                    val now = System.currentTimeMillis()
                    analyzer.restoreCooldown(st.audioDangerCooldownUntilMs)

                    // SOS ses kaydı, canlı interkom veya 5 dk soğuma aktifken mikrofonu serbest bırak
                    val busyWithMic = st.sosRecordingActive || st.voiceState.active || st.sosAudioActive
                    if (busyWithMic || now < analyzer.cooldownUntilMs) {
                        releaseRecorder(recorder)
                        recorder = null
                        analyzer.resetWindow()
                        Thread.sleep(1000L)
                        continue
                    }

                    if (recorder == null) {
                        val created = runCatching {
                            AudioRecord(
                                MediaRecorder.AudioSource.MIC,
                                sampleRate,
                                AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT,
                                minBufBytes
                            )
                        }.getOrNull()

                        if (created == null || created.state != AudioRecord.STATE_INITIALIZED) {
                            runCatching { created?.release() }
                            Thread.sleep(2500L)
                            continue
                        }
                        val startOk = runCatching { created.startRecording() }.isSuccess
                        if (!startOk) {
                            runCatching { created.release() }
                            Thread.sleep(2500L)
                            continue
                        }
                        recorder = created
                    }

                    val readCount = runCatching {
                        recorder.read(frame, 0, frame.size)
                    }.getOrDefault(-1)

                    if (readCount <= 0) {
                        releaseRecorder(recorder)
                        recorder = null
                        Thread.sleep(1500L)
                        continue
                    }

                    val actualSlice = if (readCount == frame.size) frame else frame.copyOf(readCount)
                    val actualDurationMs = ((readCount * 1000L) / sampleRate).coerceAtLeast(20L)
                    val musicPlaying = runCatching {
                        am.isMusicActive ||
                            am.mode == AudioManager.MODE_IN_CALL ||
                            am.mode == AudioManager.MODE_IN_COMMUNICATION
                    }.getOrDefault(false)
                    if (musicPlaying) {
                        analyzer.resetWindow()
                        Thread.sleep(400L)
                        continue
                    }

                    val result = analyzer.processFrame(
                        samples = actualSlice,
                        nowMs = System.currentTimeMillis(),
                        sensitivity = st.audioDangerSensitivity,
                        isMusicActive = false,
                        isSpeechOrRecorderBusy = false,
                        frameDurationMs = actualDurationMs
                    )

                    if (result == AudioDetectionResult.DANGER_CONFIRMED) {
                        // MediaRecorder çakışmasını önlemek için önce AudioRecord'u kapat
                        releaseRecorder(recorder)
                        recorder = null
                        repo.onAmbientAudioDangerConfirmed()
                        // 10 sn kayıt + güvenli bekleme için kısa uyku
                        Thread.sleep(12_000L)
                    }
                }
            } catch (_: InterruptedException) {
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            } finally {
                releaseRecorder(recorder)
                monitoring = false
                if (!repo.state.value.let {
                        it.role == DeviceRole.CHILD &&
                            it.childActivated &&
                            it.audioDangerSensitivity != AudioDangerSensitivity.OFF
                    }
                ) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }, "AudioDangerMonitor")
        workerThread = thread
        thread.start()
    }

    private fun releaseRecorder(rec: AudioRecord?) {
        if (rec == null) return
        runCatching { rec.stop() }
        runCatching { rec.release() }
    }

    private fun stopMonitoring() {
        monitoring = false
        workerThread?.interrupt()
        workerThread = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopMonitoring()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 2005
        private const val ACTION_STOP = "com.yazili.cocuktakip.AUDIO_DANGER_STOP"

        fun syncState(context: Context, state: GuardianUiState) {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val shouldRun = state.role == DeviceRole.CHILD &&
                state.childActivated &&
                state.audioDangerSensitivity != AudioDangerSensitivity.OFF &&
                hasMic

            if (shouldRun) {
                val intent = Intent(context, AudioDangerMonitorService::class.java)
                runCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                stop(context)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AudioDangerMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
                .onFailure { runCatching { context.stopService(Intent(context, AudioDangerMonitorService::class.java)) } }
        }
    }
}
