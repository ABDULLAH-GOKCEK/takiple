package com.yazili.cocuktakip.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yazili.cocuktakip.R
import com.yazili.cocuktakip.data.DailyContentPool
import com.yazili.cocuktakip.model.DeviceRole
import com.yazili.cocuktakip.model.GuardianUiState
import com.yazili.cocuktakip.ui.theme.AmberGold
import com.yazili.cocuktakip.ui.theme.MutedText
import com.yazili.cocuktakip.ui.theme.NavyPrimary
import com.yazili.cocuktakip.ui.theme.SafeGreen
import com.yazili.cocuktakip.ui.theme.TealSecondary
import kotlinx.coroutines.delay

/** Amiri Quran font: res/font/amiri_quran.ttf + amiri_quran_bold.ttf (v3.4.0) */
private val QurAnFontFamily = FontFamily(
    Font(R.font.amiri_quran, FontWeight.Normal),
    Font(R.font.amiri_quran_bold, FontWeight.Bold),
    Font(R.font.amiri_regular, FontWeight.Normal)
)

private data class AyahReciter(
    val label: String,
    val shortLabel: String,
    val islamicNetworkEdition: String,
    val everyAyahFolder: String
)

private val AYAH_RECITERS = listOf(
    AyahReciter("Mişari Raşid el-Afasi", "Mişari", "ar.alafasy", "Alafasy_128kbps"),
    AyahReciter("Mahmud Halil el-Husari", "Husari", "ar.husary", "Husary_128kbps"),
    AyahReciter("Mahir el-Muaykili", "Mahir", "ar.mahermuaiqly", "MaherAlMuaiqly128kbps"),
    AyahReciter("Abdülbasit Abdüssamed", "Abdülbasit", "ar.abdulbasitmurattal", "Abdul_Basit_Murattal_192kbps")
)

private val REF_TO_SURAH_AYAH = mapOf(
    "Bakara Suresi, 152. Ayet" to ("002152" to "159"),
    "İnşirah Suresi, 6. Ayet" to ("094006" to "6096"),
    "Al-i İmran Suresi, 103. Ayet" to ("003103" to "396"),
    "Ra'd Suresi, 28. Ayet" to ("013028" to "1735"),
    "Nisa Suresi, 103. Ayet" to ("004103" to "596"),
    "Hucurat Suresi, 10. Ayet" to ("049010" to "4622"),
    "Kalem Suresi, 4. Ayet" to ("068004" to "5275")
)

private fun buildReciterUrls(state: GuardianUiState, refText: String, reciter: AyahReciter): List<String> {
    val poolMatch = DailyContentPool.ayahPool.firstOrNull { it.ref == refText }
    val mapped = REF_TO_SURAH_AYAH[refText]
    val surahNum = poolMatch?.surahNumber ?: state.dailyAyahAudio.surahNumber.takeIf { it > 0 } ?: 2
    val ayahNum = poolMatch?.ayahNumber ?: state.dailyAyahAudio.ayahNumber.takeIf { it > 0 } ?: 152
    val surahAyahCode = poolMatch?.surahAyahCode
        ?: mapped?.first
        ?: "%03d%03d".format(surahNum, ayahNum)
    val globalNum = poolMatch?.globalAyahNumber?.toString()
        ?: mapped?.second
        ?: state.dailyAyahAudio.globalAyahNumber.takeIf { it > 0 }?.toString()
        ?: "159"

    // Yalnızca ekranda o an görüntülenen sure:ayet (surahNumber:ayahNumber) ses dosyasını yükle
    val primary = "https://everyayah.com/data/${reciter.everyAyahFolder}/$surahAyahCode.mp3"
    val fallback = "https://cdn.islamic.network/quran/audio/128/${reciter.islamicNetworkEdition}/$globalNum.mp3"
    return listOf(primary, fallback)
}

/** Günün Özlü Sözü kartı — her zaman ilk bakışta görünür (fallback garantili). */
@Composable
fun DailyAphorismCard(state: GuardianUiState) {
    val text = state.dailyAphorismText.ifBlank { "Sabır ve gayret ile aşılmayacak engel yoktur." }
    val author = state.dailyAphorismAuthor.ifBlank { "EvlatGüvende Hikmet Köşesi" }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFBEB)),
        border = BorderStroke(1.dp, Color(0xFFFDE68A)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Star, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                Text("Günün Özlü Sözü", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NavyPrimary)
            }
            Text("“$text”", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NavyPrimary, lineHeight = 18.sp)
            Text("— $author", fontSize = 11.sp, color = MutedText)
        }
    }
}

/** Günün Ayeti — Amiri Arapça hattı (RTL), Türkçe meal, çift CDN hafız sesi ve canlı ok/vurgu takibi. */
@Composable
fun DailyAyahCard(
    state: GuardianUiState,
    onAyahCompleted: (() -> Unit)? = null
) {
    val fallbackAyah = remember { DailyContentPool.ayahForDate() }
    val arabicText = state.dailyAyahArabic.ifBlank { fallbackAyah.arabic }
    val turkishText = state.dailyAyahTurkish.ifBlank { fallbackAyah.turkish }
    val refText = state.dailyAyahRef.ifBlank { fallbackAyah.ref }
    val currentOnAyahCompleted by rememberUpdatedState(onAyahCompleted)

    var isPlaying by remember { mutableStateOf(false) }
    var isPreparing by remember { mutableStateOf(false) }
    var audioStatus by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var preparedUrlsKey by remember { mutableStateOf("") }
    var highlightedIndex by remember { mutableIntStateOf(-1) }
    var selectedReciter by remember(state.dailyAyahAudio.audioUrl, state.dailyAyahAudio.reciterName) {
        mutableStateOf(
            AYAH_RECITERS.firstOrNull { it.label == state.dailyAyahAudio.reciterName }?.label
                ?: AYAH_RECITERS.first().label
        )
    }

    val arabicWords = remember(arabicText) {
        arabicText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    }

    fun releasePlayer() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        preparedUrlsKey = ""
        isPlaying = false
        isPreparing = false
        highlightedIndex = -1
    }

    fun startFromUrls(urls: List<String>, index: Int, key: String) {
        if (index >= urls.size) {
            isPlaying = false
            isPreparing = false
            highlightedIndex = -1
            audioStatus = "Ses akışına şu an ulaşılamadı. İnternet bağlantınızı kontrol edin."
            return
        }
        val url = urls[index]
        try {
            releasePlayer()
            isPreparing = true
            audioStatus = if (index == 0) "Yükleniyor..." else "Yedek sunucudan yükleniyor..."
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { readyPlayer ->
                    if (preparedUrlsKey.isNotEmpty() && preparedUrlsKey != key) {
                        runCatching { readyPlayer.stop(); readyPlayer.release() }
                        return@setOnPreparedListener
                    }
                    runCatching { readyPlayer.seekTo(0) }
                    readyPlayer.start()
                    preparedUrlsKey = key
                    isPreparing = false
                    isPlaying = true
                    highlightedIndex = -1
                    audioStatus = ""
                }
                setOnCompletionListener { completedPlayer ->
                    runCatching { completedPlayer.seekTo(0) }
                    isPlaying = false
                    isPreparing = false
                    highlightedIndex = -1
                    audioStatus = "Tamamlandı"
                    currentOnAyahCompleted?.invoke()
                }
                setOnErrorListener { _, _, _ ->
                    if (index + 1 < urls.size) {
                        startFromUrls(urls, index + 1, key)
                    } else {
                        isPlaying = false
                        isPreparing = false
                        highlightedIndex = -1
                        audioStatus = "Ses oynatılamadı. Tekrar deneyin."
                    }
                    true
                }
            }
            player = mp
            mp.prepareAsync()
        } catch (_: Exception) {
            if (index + 1 < urls.size) startFromUrls(urls, index + 1, key)
            else {
                isPlaying = false
                isPreparing = false
                highlightedIndex = -1
                audioStatus = "Ses başlatılamadı."
            }
        }
    }

    val reciterObj = AYAH_RECITERS.firstOrNull { it.label == selectedReciter } ?: AYAH_RECITERS.first()
    val candidateUrls = remember(state.dailyAyahAudio.audioUrl, state.dailyAyahAudio.surahNumber, state.dailyAyahAudio.ayahNumber, refText, reciterObj) {
        buildReciterUrls(state, refText, reciterObj)
    }
    val streamKey = "$refText|${state.dailyAyahAudio.surahNumber}:${state.dailyAyahAudio.ayahNumber}|${reciterObj.everyAyahFolder}"

    DisposableEffect(streamKey, arabicText) {
        onDispose { releasePlayer() }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF0FDFA)),
        border = BorderStroke(1.dp, Color(0xFF99F6E4)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = TealSecondary, modifier = Modifier.size(16.dp))
                    Text("Günün Ayeti", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NavyPrimary)
                    if (state.role == DeviceRole.CHILD) {
                        val todayKey = DailyContentPool.currentDateUtcPlus3().toString()
                        val rewardedToday = state.ayahRewardDateKey == todayKey
                        StatusPill(
                            text = if (rewardedToday) "✓ +5 dk Alındı" else "Dinle +5 dk",
                            bgColor = if (rewardedToday) SafeGreen else AmberGold,
                            textColor = if (rewardedToday) Color.White else Color.Black
                        )
                    }
                }
                Text(refText, fontSize = 10.sp, color = TealSecondary, fontWeight = FontWeight.SemiBold)
            }

            // Sağdan sola Kur'an hattı + okunan kelimede canlı ok (◀) ve vurgu takibi
            val annotated = buildAnnotatedString {
                arabicWords.forEachIndexed { idx, word ->
                    if (idx == highlightedIndex) {
                        withStyle(
                            SpanStyle(
                                background = AmberGold.copy(alpha = 0.55f),
                                color = NavyPrimary,
                                fontWeight = FontWeight.Bold,
                                fontFamily = QurAnFontFamily
                            )
                        ) {
                            append("◀ $word")
                        }
                    } else {
                        withStyle(SpanStyle(color = NavyPrimary, fontFamily = QurAnFontFamily)) {
                            append(word)
                        }
                    }
                    if (idx < arabicWords.lastIndex) append(" ")
                }
            }

            Text(
                text = annotated,
                textAlign = TextAlign.Center,
                fontSize = 18.sp,
                lineHeight = 28.sp,
                style = TextStyle(textDirection = TextDirection.Rtl),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
            )

            Text(turkishText, fontSize = 12.sp, color = MutedText, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), lineHeight = 16.sp)

            AyahPlayControls(
                currentReciter = reciterObj,
                isPlaying = isPlaying,
                audioStatus = audioStatus,
                onReciterSelected = { newLabel ->
                    selectedReciter = newLabel
                    releasePlayer()
                    audioStatus = ""
                },
                onToggle = {
                    val cur = player
                    if (isPlaying && cur != null) {
                        runCatching {
                            cur.pause()
                            cur.seekTo(0)
                        }
                        isPlaying = false
                        isPreparing = false
                        highlightedIndex = -1
                        audioStatus = "Durduruldu"
                    } else if (!isPreparing && cur != null && preparedUrlsKey == streamKey) {
                        val started = runCatching {
                            cur.seekTo(0)
                            cur.start()
                            true
                        }.getOrDefault(false)
                        if (started) {
                            isPlaying = true
                            highlightedIndex = -1
                            audioStatus = ""
                        } else {
                            startFromUrls(candidateUrls, 0, streamKey)
                        }
                    } else if (!isPreparing) {
                        releasePlayer()
                        startFromUrls(candidateUrls, 0, streamKey)
                    }
                }
            )
        }
    }

    LaunchedEffect(isPlaying, arabicWords.size, streamKey) {
        if (!isPlaying) {
            highlightedIndex = -1
            return@LaunchedEffect
        }
        while (isPlaying) {
            delay(80L)
            val mp = player ?: continue
            val activeNow = runCatching { mp.isPlaying }.getOrDefault(false)
            val durMs = runCatching { mp.duration }.getOrDefault(0)
            if (!activeNow || durMs <= 0) continue
            val posMs = runCatching { mp.currentPosition }.getOrDefault(0).coerceIn(0, durMs)
            if (arabicWords.isNotEmpty()) {
                val ratio = (posMs.toDouble() / durMs.toDouble()).coerceIn(0.0, 0.9999)
                highlightedIndex = (ratio * arabicWords.size).toInt().coerceIn(0, arabicWords.lastIndex)
            }
        }
    }
}

@Composable
private fun AyahPlayControls(
    currentReciter: AyahReciter,
    isPlaying: Boolean,
    audioStatus: String,
    onReciterSelected: (String) -> Unit,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AYAH_RECITERS.forEach { reciter ->
                FilterChip(
                    selected = currentReciter.label == reciter.label,
                    onClick = { if (currentReciter.label != reciter.label) onReciterSelected(reciter.label) },
                    label = { Text(reciter.shortLabel, fontSize = 10.sp) }
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        FilledIconButton(
            onClick = onToggle,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TealSecondary)
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Duraklat" else "Dinle"
            )
        }
    }
    Text(
        text = buildString {
            append("Hafız: ${currentReciter.label} • ")
            append(
                when {
                    audioStatus.isNotBlank() -> audioStatus
                    isPlaying -> "Okunuyor — ◀ okunu takip et"
                    else -> "Dinlemek için ▶ oynata dokun"
                }
            )
        },
        fontSize = 10.sp,
        color = MutedText
    )
}
