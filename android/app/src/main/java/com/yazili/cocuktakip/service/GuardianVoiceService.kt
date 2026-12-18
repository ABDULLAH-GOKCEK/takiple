package com.yazili.cocuktakip.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.util.NotificationHelper
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

internal fun normalizeTurkishTtsText(text: String): String =
    text.replace(Regex("(?i)(\\d+)\\s*dk\\b"), "\$1 dakika")
        .replace(Regex("(?i)(\\d+)\\s*sn\\b"), "\$1 saniye")
        .replace(Regex("(?i)\\bdk\\b"), "dakika")
        .replace(Regex("(?i)\\bsn\\b"), "saniye")

/**
 * Veli-çocuk ve veliler arası canlı PCM ses akışı + Türkçe TTS duyuru servisi.
 * - Acil çağrılarda ve veli sesli/yazılı uyarılarında cihaz sesi kısık veya sessizde olsa dahi
 *   sistem sesini geçici olarak %100'e çıkarıp çalar, işlem bitince eski seviyeye geri döndürür.
 */
class GuardianVoiceService : Service() {

    @Volatile
    private var streaming = false
    private val executor = Executors.newSingleThreadExecutor()
    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var savedMusicVol: Int? = null
    private var savedAlarmVol: Int? = null
    private var savedVoiceVol: Int? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pendingTtsQueue = CopyOnWriteArrayList<String>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopStreaming()
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_TTS) {
            val text = intent.getStringExtra(EXTRA_TTS_TEXT).orEmpty()
            val notification = NotificationHelper.buildVoiceNotification(this, "Veli Sesli Mesajı: $text")
            startForegroundSafe(notification, needsMic = false)
            playTts(text)
            return START_NOT_STICKY
        }

        if (action == ACTION_LOUD_SIGNAL) {
            val notification = NotificationHelper.buildVoiceNotification(this, "📢 Süper Sinyal Çalınıyor!")
            startForegroundSafe(notification, needsMic = false)
            playLoudSignalSiren()
            return START_NOT_STICKY
        }

        val listenOnly = intent?.getBooleanExtra(EXTRA_LISTEN_ONLY, false) == true
        val notification = NotificationHelper.buildVoiceNotification(
            this,
            if (listenOnly) "🆘 Acil SOS Çevre Sesi Dinleniyor" else "Canlı sesli bağlantı aktif"
        )
        val hasMic = !listenOnly && ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        startForegroundSafe(notification, needsMic = hasMic)

        if (!streaming) {
            startVoicePipeline(hasMic)
        }
        return START_STICKY
    }

    private fun startForegroundSafe(notification: android.app.Notification, needsMic: Boolean) {
        // v3.2.1: FGS tip/izin uyumsuzluğu servisi düşürmemeli.
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val fgsType = if (needsMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            android.util.Log.e("VoiceService", "startForeground basarisiz, servis korumasiz devam ediyor", it)
        }
    }

    private fun routeSpeaker(am: AudioManager, enable: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (enable) {
                val speaker = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speaker != null) {
                    runCatching { am.setCommunicationDevice(speaker) }
                }
            } else {
                runCatching { am.clearCommunicationDevice() }
            }
        } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = enable
        }
    }

    private fun requestFocus(am: AudioManager, isVoiceCall: Boolean) {
        abandonFocus(am)
        val attrs = AudioAttributes.Builder()
            .setUsage(if (isVoiceCall) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(
            if (isVoiceCall) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        )
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener { }
            .build()
        audioFocusRequest = req
        am.requestAudioFocus(req)
    }

    private fun abandonFocus(am: AudioManager) {
        audioFocusRequest?.let { req ->
            runCatching { am.abandonAudioFocusRequest(req) }
        }
        audioFocusRequest = null
    }

    /**
     * Madde 12: Cihaz sesi kısık veya sessizde olsa dahi STREAM_ALARM, STREAM_MUSIC ve
     * STREAM_VOICE_CALL seviyelerini geçici olarak %100'e çıkarır, öncekini saklar.
     */
    @Synchronized
    private fun forceMaxVolumes(am: AudioManager) {
        try {
            if (savedMusicVol == null) savedMusicVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (savedAlarmVol == null) savedAlarmVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
            if (savedVoiceVol == null) savedVoiceVol = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)

            am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL), 0)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    @Synchronized
    private fun restoreSavedVolumes(am: AudioManager) {
        try {
            savedMusicVol?.let { am.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
            savedAlarmVol?.let { am.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) }
            savedVoiceVol?.let { am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, it, 0) }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        } finally {
            savedMusicVol = null
            savedAlarmVol = null
            savedVoiceVol = null
        }
    }

    private fun startVoicePipeline(hasMic: Boolean) {
        val repo = GuardianRepository.get(this)
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        forceMaxVolumes(am)
        requestFocus(am, isVoiceCall = true)
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        routeSpeaker(am, enable = true)

        val sampleRate = 16000
        val outBufSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(outBufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track.setVolume(AudioTrack.getMaxVolume())
        track.play()
        audioTrack = track

        repo.audioFrameSink = { pcm ->
            try {
                audioTrack?.write(pcm, 0, pcm.size)
            } catch (_: Exception) {
            }
        }

        streaming = true
        if (hasMic) {
            executor.execute {
                val inBufSize = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(2048)

                try {
                    val rec = AudioRecord(
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        inBufSize
                    )
                    audioRecord = rec
                    if (rec.state == AudioRecord.STATE_INITIALIZED) {
                        rec.startRecording()
                        val frame = ByteArray(1024)
                        while (streaming) {
                            val read = rec.read(frame, 0, frame.size)
                            if (read > 0) {
                                repo.sendVoiceAudio(frame.copyOf(read))
                            }
                        }
                    }
                } catch (_: SecurityException) {
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun playTts(text: String) {
        if (text.isBlank()) {
            if (!streaming) stopSelf()
            return
        }
        pendingTtsQueue.add(text)
        if (ttsReady && tts != null) {
            flushTtsQueue()
            return
        }

        if (tts == null) {
            tts = TextToSpeech(applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    val trRes = engine.setLanguage(Locale("tr", "TR"))
                    if (trRes == TextToSpeech.LANG_MISSING_DATA || trRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                        android.util.Log.w("VoiceService", "TTS cihazında Türkçe (Türkiye) dil verisi desteklenmiyor")
                    }
                    engine.setSpeechRate(0.95f)
                    engine.setPitch(1.0f)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            NotificationHelper.showParentAlert(
                                this@GuardianVoiceService,
                                2004,
                                "🔊 Sesli Mesaj Çalındı",
                                "Veli sesli mesajı başarılı şekilde dinlendi."
                            )
                            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            if (!streaming && pendingTtsQueue.isEmpty()) {
                                abandonFocus(am)
                                routeSpeaker(am, enable = false)
                                restoreSavedVolumes(am)
                                stopForeground(STOP_FOREGROUND_REMOVE)
                                stopSelf()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            onDone(utteranceId)
                        }
                    })
                    ttsReady = true
                    flushTtsQueue()
                } else {
                    pendingTtsQueue.clear()
                    if (!streaming) stopSelf()
                }
            }
        }
    }

    private fun flushTtsQueue() {
        val engine = tts ?: return
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        forceMaxVolumes(am)
        requestFocus(am, isVoiceCall = false)
        if (!streaming) {
            routeSpeaker(am, enable = true)
        }

        // STREAM_ALARM sessiz/titreşim modunda bile yüksek sesle uyarı okumasını garanti eder
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
        }

        while (pendingTtsQueue.isNotEmpty()) {
            val next = normalizeTurkishTtsText(pendingTtsQueue.removeAt(0))
            val status = engine.speak(
                next,
                TextToSpeech.QUEUE_ADD,
                params,
                "parent_msg_${System.currentTimeMillis()}"
            )
            if (status == TextToSpeech.ERROR && !streaming) {
                abandonFocus(am)
                routeSpeaker(am, enable = false)
                restoreSavedVolumes(am)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }

    }

    private fun playLoudSignalSiren() {
        executor.execute {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            forceMaxVolumes(am)
            requestFocus(am, isVoiceCall = false)
            routeSpeaker(am, enable = true)
            var track: AudioTrack? = null
            try {
                val sampleRate = 16000
                val durationSamples = sampleRate * 4 // 4 saniye yüksek sesli çift tonlu siren
                val pcm = ShortArray(durationSamples)
                for (i in 0 until durationSamples) {
                    val pulse = (i / (sampleRate / 4)) % 2
                    val freq = if (pulse == 0) 980.0 else 1320.0
                    val env = if ((i % (sampleRate / 4)) < 160) (i % (sampleRate / 4)) / 160.0 else 1.0
                    pcm[i] = (kotlin.math.sin(2.0 * Math.PI * freq * i / sampleRate) * Short.MAX_VALUE * 0.92 * env).toInt().toShort()
                }
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track.setVolume(AudioTrack.getMaxVolume())
                track.play()
                track.write(pcm, 0, pcm.size)
                Thread.sleep(200)
            } catch (_: Exception) {
            } finally {
                runCatching { track?.stop(); track?.release() }
                if (!streaming && pendingTtsQueue.isEmpty()) {
                    abandonFocus(am)
                    routeSpeaker(am, enable = false)
                    restoreSavedVolumes(am)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun stopStreaming() {
        streaming = false
        GuardianRepository.get(this).audioFrameSink = null
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null

        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        routeSpeaker(am, enable = false)
        am.mode = AudioManager.MODE_NORMAL
        abandonFocus(am)
        restoreSavedVolumes(am)
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopStreaming()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ttsReady = false
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 2003
        private const val ACTION_STOP = "com.yazili.cocuktakip.VOICE_STOP"
        private const val ACTION_TTS = "com.yazili.cocuktakip.VOICE_TTS"
        private const val ACTION_LOUD_SIGNAL = "com.yazili.cocuktakip.VOICE_LOUD_SIGNAL"
        private const val EXTRA_TTS_TEXT = "tts_text"
        private const val EXTRA_LISTEN_ONLY = "listen_only"

        fun start(context: Context, isParentTalking: Boolean) {
            val intent = Intent(context, GuardianVoiceService::class.java).apply {
                putExtra("parent_talking", isParentTalking)
                putExtra(EXTRA_LISTEN_ONLY, false)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startListenOnly(context: Context) {
            val intent = Intent(context, GuardianVoiceService::class.java).apply {
                putExtra("parent_talking", false)
                putExtra(EXTRA_LISTEN_ONLY, true)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun playLoudSignal(context: Context) {
            val intent = Intent(context, GuardianVoiceService::class.java).apply {
                action = ACTION_LOUD_SIGNAL
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { runCatching { context.startService(intent) } }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GuardianVoiceService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun speakAnnouncement(context: Context, text: String) {
            val intent = Intent(context, GuardianVoiceService::class.java).apply {
                action = ACTION_TTS
                putExtra(EXTRA_TTS_TEXT, text)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { runCatching { context.startService(intent) } }
        }
    }
}
