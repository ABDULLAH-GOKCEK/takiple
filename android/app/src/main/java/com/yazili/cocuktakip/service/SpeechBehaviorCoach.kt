package com.yazili.cocuktakip.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

/**
 * Türkçe (tr-TR) ses tanıma kullanarak çocuğun konuşmasındaki güzel sözleri (+5 dk)
 * ve kötü/kaba sözleri (-5 dk) algılayan şeffaf Sesli Davranış Koçu.
 */
class SpeechBehaviorCoach(
    private val context: Context,
    private val onPhraseRecognized: (String) -> Unit,
    private val onStateChanged: (listening: Boolean, errorHint: String?) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false

    fun start() {
        // v3.2.1: Ses tanıma başlatma hatası (servis yok/OEM farkı) açılışı düşürmemeli.
        runCatching {
            val hasMic = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                onStateChanged(false, "Mikrofon izni verilmedi.")
                return
            }
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onStateChanged(false, "Bu cihazda ses tanıma servisi bulunamadı.")
                return
            }

            active = true
            onStateChanged(true, null)
            mainHandler.post { beginListeningCycle() }
        }.onFailure {
            active = false
            runCatching { onStateChanged(false, "Ses tanıma başlatılamadı.") }
        }
    }

    fun stop() {
        active = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            try {
                recognizer?.stopListening()
                recognizer?.destroy()
            } catch (_: Exception) {
            }
            recognizer = null
            onStateChanged(false, null)
        }
    }

    private fun beginListeningCycle() {
        if (!active) return
        try {
            recognizer?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val top = matches?.firstOrNull()?.trim().orEmpty()
                    if (top.isNotBlank()) {
                        onPhraseRecognized(top)
                    }
                    scheduleNextCycle(450L)
                }

                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        active = false
                        onStateChanged(false, "Mikrofon izni eksik.")
                        return
                    }
                    scheduleNextCycle(800L)
                }
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            sr.startListening(intent)
        } catch (e: Exception) {
            onStateChanged(false, "Ses tanıma başlatılamadı.")
            active = false
        }
    }

    private fun scheduleNextCycle(delayMs: Long) {
        if (!active) return
        mainHandler.postDelayed({ beginListeningCycle() }, delayMs)
    }
}
