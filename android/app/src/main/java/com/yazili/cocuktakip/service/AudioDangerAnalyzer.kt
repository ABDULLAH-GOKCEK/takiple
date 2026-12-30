package com.yazili.cocuktakip.service

import com.yazili.cocuktakip.model.AudioDangerSensitivity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

data class AudioFrameAnalysis(
    val dbSpl: Double,
    val effectiveThresholdDb: Double,
    val zcr: Double,
    val screamBandRatio: Double,
    val spectralCentroidHz: Double,
    val qualified: Boolean
)

enum class AudioDetectionResult {
    SILENT_OR_SAFE,
    CANDIDATE_ACCUMULATING,
    COOLDOWN_ACTIVE,
    DANGER_CONFIRMED
}

private data class SlidingFrameSample(
    val timestampMs: Long,
    val durationMs: Long,
    val qualified: Boolean
)

/**
 * 4 Katmanlı Cihaz İçi Akustik Tehlike (Çığlık / Kavga / Yardım Çağrısı) Analiz Motoru:
 * 1. İki Aşamalı Tetikleme: 4 saniyelik kayan pencere içinde >= 2.5 sn süreklilik + < 1.2 sn tekil pik eleme.
 * 2. Frekans & Ton Analizi: 16 kHz FFT + Zero-Crossing Rate (1000–3500 Hz enerji yoğunluğu).
 * 3. Bağlam Farkındalığı: Medya oynatılırken (isMusicActive) otomatik +12 dB eşik yükseltmesi.
 * 4. Spam Koruması: Onay sonrası bağımsız 5 dakika (300 sn) soğuma süresi.
 */
class AudioDangerAnalyzer {

    private val window = ArrayDeque<SlidingFrameSample>()
    private val fftRe = DoubleArray(FFT_SIZE)
    private val fftIm = DoubleArray(FFT_SIZE)

    @Volatile
    var cooldownUntilMs: Long = 0L
        private set

    fun restoreCooldown(untilMs: Long) {
        if (untilMs > cooldownUntilMs) {
            cooldownUntilMs = untilMs
        }
    }

    fun resetWindow() {
        window.clear()
    }

    fun analyzeFrame(
        samples: ShortArray,
        sensitivity: AudioDangerSensitivity,
        isMusicActive: Boolean
    ): AudioFrameAnalysis {
        val thresholdDb = effectiveThresholdDb(sensitivity, isMusicActive)
        if (samples.isEmpty() || sensitivity == AudioDangerSensitivity.OFF) {
            return AudioFrameAnalysis(0.0, thresholdDb, 0.0, 0.0, 0.0, false)
        }

        val dbSpl = computeEstimatedDbSpl(samples)
        if (dbSpl < thresholdDb) {
            // Pil tasarrufu: Desibel eşiği aşılmadığında FFT ve ZCR hesaplanmaz
            return AudioFrameAnalysis(dbSpl, thresholdDb, 0.0, 0.0, 0.0, false)
        }

        val zcr = computeZeroCrossingRate(samples)
        val (bandRatio, centroidHz) = computeScreamBandMetrics(samples, fftRe, fftIm)
        val qualified = bandRatio >= MIN_SCREAM_BAND_RATIO &&
            zcr in MIN_SCREAM_ZCR..MAX_SCREAM_ZCR &&
            centroidHz >= MIN_SPECTRAL_CENTROID_HZ

        return AudioFrameAnalysis(
            dbSpl = dbSpl,
            effectiveThresholdDb = thresholdDb,
            zcr = zcr,
            screamBandRatio = bandRatio,
            spectralCentroidHz = centroidHz,
            qualified = qualified
        )
    }

    fun processFrame(
        samples: ShortArray,
        nowMs: Long,
        sensitivity: AudioDangerSensitivity,
        isMusicActive: Boolean,
        isSpeechOrRecorderBusy: Boolean = false,
        frameDurationMs: Long = DEFAULT_FRAME_DURATION_MS
    ): AudioDetectionResult {
        if (sensitivity == AudioDangerSensitivity.OFF || isSpeechOrRecorderBusy) {
            window.clear()
            return AudioDetectionResult.SILENT_OR_SAFE
        }
        if (nowMs < cooldownUntilMs) {
            window.clear()
            return AudioDetectionResult.COOLDOWN_ACTIVE
        }

        val metrics = analyzeFrame(samples, sensitivity, isMusicActive)
        val cutoff = nowMs - SLIDING_WINDOW_MS
        while (window.isNotEmpty() && window.first().timestampMs < cutoff) {
            window.removeFirst()
        }
        window.addLast(
            SlidingFrameSample(
                timestampMs = nowMs,
                durationMs = frameDurationMs.coerceAtLeast(10L),
                qualified = metrics.qualified
            )
        )

        var qualifiedMs = 0L
        var firstQualifiedMs = Long.MAX_VALUE
        var lastQualifiedMs = Long.MIN_VALUE
        for (item in window) {
            if (item.qualified) {
                qualifiedMs += item.durationMs
                if (item.timestampMs < firstQualifiedMs) firstQualifiedMs = item.timestampMs
                val endMs = item.timestampMs + item.durationMs
                if (endMs > lastQualifiedMs) lastQualifiedMs = endMs
            }
        }

        if (qualifiedMs <= 0L) {
            return AudioDetectionResult.SILENT_OR_SAFE
        }

        val spanMs = (lastQualifiedMs - firstQualifiedMs).coerceAtLeast(0L)
        if (qualifiedMs >= REQUIRED_ACTIVE_IN_WINDOW_MS && spanMs >= MIN_BURST_SPAN_MS) {
            cooldownUntilMs = nowMs + DANGER_COOLDOWN_MS
            window.clear()
            return AudioDetectionResult.DANGER_CONFIRMED
        }

        return AudioDetectionResult.CANDIDATE_ACCUMULATING
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val DEFAULT_FRAME_DURATION_MS = 100L
        const val FRAME_SAMPLES = 1600
        const val FFT_SIZE = 512

        // Katman 1: 4 sn kayan pencere içinde >= 2.5 sn yoğun tehlike; < 1.2 sn tekil pikler reddedilir
        const val SLIDING_WINDOW_MS = 4_000L
        const val REQUIRED_ACTIVE_IN_WINDOW_MS = 2_500L
        const val MIN_BURST_SPAN_MS = 1_200L

        // Katman 2: 1000 Hz – 3500 Hz bant enerji yoğunluğu + ZCR + spektral ağırlık merkezi
        const val MIN_SCREAM_BAND_RATIO = 0.36
        const val MIN_SCREAM_ZCR = 0.06
        const val MAX_SCREAM_ZCR = 0.58
        const val MIN_SPECTRAL_CENTROID_HZ = 850.0

        // Katman 3 & 4: Medya çalarken +12 dB baskılama, alarm sonrası 5 dk (300 sn) bekleme
        const val MUSIC_ACTIVE_PENALTY_DB = 12.0
        const val DANGER_COOLDOWN_MS = 300_000L
        const val SPL_CALIBRATION_OFFSET_DB = 100.0

        private val HANN_WINDOW = DoubleArray(FFT_SIZE) { i ->
            0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))
        }

        fun effectiveThresholdDb(sensitivity: AudioDangerSensitivity, isMusicActive: Boolean): Double {
            if (sensitivity == AudioDangerSensitivity.OFF) return 999.0
            return sensitivity.thresholdDb + if (isMusicActive) MUSIC_ACTIVE_PENALTY_DB else 0.0
        }

        fun computeEstimatedDbSpl(samples: ShortArray): Double {
            if (samples.isEmpty()) return 0.0
            var sumSq = 0.0
            for (s in samples) {
                val d = s.toDouble()
                sumSq += d * d
            }
            val rms = sqrt(sumSq / samples.size)
            if (rms < 1e-6) return 0.0
            val dbfs = 20.0 * log10(rms / 32768.0)
            return (dbfs + SPL_CALIBRATION_OFFSET_DB).coerceIn(0.0, 120.0)
        }

        fun computeZeroCrossingRate(samples: ShortArray): Double {
            if (samples.size < 2) return 0.0
            var crossings = 0
            var prev = samples[0].toInt()
            for (i in 1 until samples.size) {
                val cur = samples[i].toInt()
                if ((prev >= 0 && cur < 0) || (prev < 0 && cur >= 0)) {
                    crossings++
                }
                prev = cur
            }
            return crossings.toDouble() / (samples.size - 1)
        }

        /**
         * 16 kHz / 512 nokta Radix-2 FFT (~31.25 Hz çözünürlük) ile
         * 1000–3500 Hz (bin 32..112) enerji oranını ve spektral merkezi hesaplar.
         */
        fun computeScreamBandMetrics(
            samples: ShortArray,
            reBuf: DoubleArray = DoubleArray(FFT_SIZE),
            imBuf: DoubleArray = DoubleArray(FFT_SIZE)
        ): Pair<Double, Double> {
            reBuf.fill(0.0)
            imBuf.fill(0.0)
            val startOffset = if (samples.size > FFT_SIZE) (samples.size - FFT_SIZE) / 2 else 0
            val copyCount = minOf(samples.size, FFT_SIZE)
            for (i in 0 until copyCount) {
                reBuf[i] = (samples[startOffset + i] / 32768.0) * HANN_WINDOW[i]
            }

            // Bit-reversal permutation
            var j = 0
            for (i in 1 until FFT_SIZE) {
                var bit = FFT_SIZE shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tmpR = reBuf[i]; reBuf[i] = reBuf[j]; reBuf[j] = tmpR
                    val tmpI = imBuf[i]; imBuf[i] = imBuf[j]; imBuf[j] = tmpI
                }
            }

            // Cooley-Tukey iterative FFT
            var len = 2
            while (len <= FFT_SIZE) {
                val halfLen = len shr 1
                val angleStep = -2.0 * PI / len
                val wStepRe = cos(angleStep)
                val wStepIm = sin(angleStep)
                var base = 0
                while (base < FFT_SIZE) {
                    var wRe = 1.0
                    var wIm = 0.0
                    for (k in 0 until halfLen) {
                        val evenIdx = base + k
                        val oddIdx = evenIdx + halfLen
                        val tRe = wRe * reBuf[oddIdx] - wIm * imBuf[oddIdx]
                        val tIm = wRe * imBuf[oddIdx] + wIm * reBuf[oddIdx]
                        reBuf[oddIdx] = reBuf[evenIdx] - tRe
                        imBuf[oddIdx] = imBuf[evenIdx] - tIm
                        reBuf[evenIdx] += tRe
                        imBuf[evenIdx] += tIm
                        val nextWRe = wRe * wStepRe - wIm * wStepIm
                        wIm = wRe * wStepIm + wIm * wStepRe
                        wRe = nextWRe
                    }
                    base += len
                }
                len = len shl 1
            }

            // Bin resolution: 16000 / 512 = 31.25 Hz
            // Total meaningful audio band: bin 2..160 (62.5 Hz .. 5000 Hz)
            // Scream / panic band: bin 32..112 (1000 Hz .. 3500 Hz)
            val hzPerBin = SAMPLE_RATE_HZ.toDouble() / FFT_SIZE
            var totalEnergy = 0.0
            var screamBandEnergy = 0.0
            var weightedFreqSum = 0.0

            for (bin in 2..160) {
                val power = reBuf[bin] * reBuf[bin] + imBuf[bin] * imBuf[bin]
                totalEnergy += power
                val freq = bin * hzPerBin
                weightedFreqSum += freq * power
                if (bin in 32..112) {
                    screamBandEnergy += power
                }
            }
            if (totalEnergy < 1e-12) return 0.0 to 0.0
            return (screamBandEnergy / totalEnergy) to (weightedFreqSum / totalEnergy)
        }
    }
}
