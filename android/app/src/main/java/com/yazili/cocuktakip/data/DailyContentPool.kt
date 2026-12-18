package com.yazili.cocuktakip.data

import com.yazili.cocuktakip.model.AyahAudioInfo
import java.time.LocalDate
import java.time.ZoneOffset

data class DailyAyahEntry(
    val surahNumber: Int,
    val ayahNumber: Int,
    val ref: String,
    val arabic: String,
    val turkish: String,
    val globalAyahNumber: Int,
    val timings: List<Double>
) {
    val surahAyahCode: String
        get() = "%03d%03d".format(surahNumber, ayahNumber)

    val audioUrl: String
        get() = "https://everyayah.com/data/Alafasy_128kbps/$surahAyahCode.mp3#$surahAyahCode:$globalAyahNumber"

    fun toAyahAudioInfo(): AyahAudioInfo = AyahAudioInfo(
        reciterName = "Mişari Raşid el-Afasi",
        audioUrl = audioUrl,
        surahNumber = surahNumber,
        ayahNumber = ayahNumber,
        globalAyahNumber = globalAyahNumber,
        wordTimingsSec = timings
    )
}

/**
 * Tüm veli ve çocuk cihazlarında UTC+3 (Türkiye) tarihine göre birebir aynı
 * Günün Ayeti ve Günün Özlü Sözünü deterministik olarak üreten ortak havuz.
 */
object DailyContentPool {

    private val turkeyZone: ZoneOffset = ZoneOffset.ofHours(3)

    val aphorisms: List<Pair<String, String>> = listOf(
        "İlim, cehaletten daha hayırlıdır." to "İmam Ali (r.a.)",
        "Sabır, başarının anahtarıdır." to "Yunus Emre",
        "Bilgi, paylaştıkça çoğalır." to "Mevlânâ Celâleddîn-i Rûmî",
        "Emek olmadan yemek olmaz." to "Atasözü",
        "Güzel ahlak, en büyük mirastır." to "Hz. Muhammed (s.a.v.)",
        "Sorumluluk, özgürlüğün bedelidir." to "Türk Atasözü",
        "Kitap okumak, zihnin gıdasıdır." to "Mevlânâ Celâleddîn-i Rûmî",
        "Dürüstlük, en kısa yoldan başarıya götürür." to "Atasözü",
        "Zamanı yöneten, hayatı yönetir." to "Benjamin Franklin",
        "Merhamet, kalbin en güzel süsüdür." to "Ali Şeriati",
        "Çalışkanlık, şansın en iyi arkadaşıdır." to "Atasözü",
        "Her gün bir tuğla koyarsan, duvarın yükselir." to "Türk Atasözü",
        "Bilgiye ulaşmak kolaylaşsa da doğruluk, dikkat ister." to "Eğitim Bilimcisi",
        "Empati, kalpleri birbirine bağlar." to "Atasözü",
        "Azim, insanın içindeki gizli güçtür." to "Napoleon Hill"
    )

    val ayahPool: List<DailyAyahEntry> = listOf(
        DailyAyahEntry(
            surahNumber = 2,
            ayahNumber = 152,
            ref = "Bakara Suresi, 152. Ayet",
            arabic = "فَاذْكُرُونِي أَذْكُرْكُمْ وَاشْكُرُوا لِي وَلَا تَكْفُرُونِ",
            turkish = "Öyleyse siz beni anın ki ben de sizi anayım. Bana şükredin; sakın nankörlük etmeyin.",
            globalAyahNumber = 159,
            timings = listOf(0.0, 1.3, 2.5, 3.8, 4.9, 5.7)
        ),
        DailyAyahEntry(
            surahNumber = 94,
            ayahNumber = 6,
            ref = "İnşirah Suresi, 6. Ayet",
            arabic = "إِنَّ مَعَ الْعُسْرِ يُسْرًا",
            turkish = "Şüphesiz güçlükle beraber bir kolaylık vardır.",
            globalAyahNumber = 6096,
            timings = listOf(0.0, 0.9, 1.8, 2.8)
        ),
        DailyAyahEntry(
            surahNumber = 3,
            ayahNumber = 103,
            ref = "Al-i İmran Suresi, 103. Ayet",
            arabic = "وَاعْتَصِمُوا بِحَبْلِ اللَّهِ جَمِيعًا وَلَا تَفَرَّقُوا",
            turkish = "Hep birlikte Allah'ın ipine (Kur'an'a) sımsıkı sarılın; bölünüp parçalanmayın.",
            globalAyahNumber = 396,
            timings = listOf(0.0, 1.2, 2.3, 3.4, 4.4, 5.3)
        ),
        DailyAyahEntry(
            surahNumber = 13,
            ayahNumber = 28,
            ref = "Ra'd Suresi, 28. Ayet",
            arabic = "أَلَا بِذِكْرِ اللَّهِ تَطْمَئِنُّ الْقُلُوبُ",
            turkish = "Bilin ki kalpler ancak Allah'ı anmakla huzur bulur.",
            globalAyahNumber = 1735,
            timings = listOf(0.0, 1.0, 2.1, 3.2, 4.2)
        ),
        DailyAyahEntry(
            surahNumber = 4,
            ayahNumber = 103,
            ref = "Nisa Suresi, 103. Ayet",
            arabic = "إِنَّ الصَّلَاةَ كَانَتْ عَلَى الْمُؤْمِنِينَ كِتَابًا مَّوْقُوتًا",
            turkish = "Şüphesiz namaz, müminler üzerine vakitleri belirlenmiş bir farzdır.",
            globalAyahNumber = 596,
            timings = listOf(0.0, 1.1, 2.1, 3.0, 4.1, 5.0, 5.9)
        ),
        DailyAyahEntry(
            surahNumber = 49,
            ayahNumber = 10,
            ref = "Hucurat Suresi, 10. Ayet",
            arabic = "إِنَّمَا الْمُؤْمِنُونَ إِخْوَةٌ فَأَصْلِحُوا بَيْنَ أَخَوَيْكُمْ",
            turkish = "Müminler ancak kardeştirler. Öyleyse kardeşlerinizin arasını düzeltin.",
            globalAyahNumber = 4622,
            timings = listOf(0.0, 1.1, 2.2, 3.3, 4.4, 5.4)
        ),
        DailyAyahEntry(
            surahNumber = 68,
            ayahNumber = 4,
            ref = "Kalem Suresi, 4. Ayet",
            arabic = "وَإِنَّكَ لَعَلَىٰ خُلُقٍ عَظِيمٍ",
            turkish = "Şüphesiz sen, pek büyük bir ahlak üzeresin.",
            globalAyahNumber = 5275,
            timings = listOf(0.0, 1.0, 2.0, 3.0, 3.9)
        )
    )

    fun currentDateUtcPlus3(): LocalDate = LocalDate.now(turkeyZone)

    fun dayIndex(date: LocalDate = currentDateUtcPlus3()): Int = date.toEpochDay().toInt()

    fun ayahForDate(date: LocalDate = currentDateUtcPlus3()): DailyAyahEntry {
        val idx = Math.floorMod(dayIndex(date), ayahPool.size)
        return ayahPool[idx]
    }

    fun aphorismForDate(date: LocalDate = currentDateUtcPlus3()): Pair<String, String> {
        val idx = Math.floorMod(dayIndex(date), aphorisms.size)
        return aphorisms[idx]
    }
}
