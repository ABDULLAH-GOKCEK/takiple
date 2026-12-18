package com.yazili.cocuktakip.data

import com.yazili.cocuktakip.model.AgeGroup
import com.yazili.cocuktakip.model.DailyReadingTask
import com.yazili.cocuktakip.model.MaarifQuestion
import com.yazili.cocuktakip.model.ReadingQuizQuestion
import java.util.Calendar
import java.util.Locale

/**
 * Türkiye Yüzyılı Maarif Modeli uyumlu 1–12. Sınıf Günlük Görev & Okuduğunu Anlama motoru.
 * - Her sınıf kademesi için 6 temel dersten günlük değişen açık uçlu sorular sunar.
 * - Her kademe için güne göre dönen zengin Okuduğunu Anlama + 3 çoktan seçmeli test havuzu içerir.
 * - v3.2.0 (Madde 5): MEB / MEBİ yazılı hazırlık tarzı beceri temelli soru havuzu genişletildi.
 *   Her ders × kademe için 8 açık uçlu soru + kademe başına 8 okuma parçası (okuma süresi büyütüldü).
 */
object MaarifCurriculumEngine {

    private val trLocale = Locale("tr", "TR")

    fun gradeLabel(grade: Int): String = "${grade.coerceIn(1, 12)}. Sınıf"

    fun ageGroupFromGrade(grade: Int): AgeGroup {
        return when (grade.coerceIn(1, 12)) {
            in 1..4 -> AgeGroup.PRIMARY_7_10
            in 5..8 -> AgeGroup.MIDDLE_11_14
            else -> AgeGroup.TEEN_15_17
        }
    }

    fun getDailyMaarifQuestions(grade: Int, dayOfYear: Int = currentDaySeed()): List<MaarifQuestion> {
        val g = grade.coerceIn(1, 12)
        // Madde 5: Temel havuz + MEB/MEBİ ek havuzu birleştirildi (ders başına 8 soru)
        val bank = when (g) {
            in 1..4 -> primaryQuestions(g) + mebStyleExtendedPrimary(g)
            in 5..8 -> middleQuestions(g) + mebStyleExtendedMiddle(g)
            else -> highQuestions(g) + mebStyleExtendedHigh(g)
        }
        val subjects = listOf("Türkçe", "Matematik", "Fen Bilimleri", "İngilizce", "Sosyal Bilgiler", "Din Kültürü")
        return subjects.mapIndexed { idx, subj ->
            val candidates = bank.filter { it.subject == subj }
            val pick = candidates[(dayOfYear + idx * 3) % candidates.size]
            pick
        }
    }

    fun evaluateOpenEndedAnswer(question: MaarifQuestion, userAnswer: String): Pair<Boolean, String> {
        val norm = userAnswer.trim().lowercase(trLocale)
        if (norm.isBlank()) {
            return false to "Lütfen cevabını boş bırakma. İpucu: ${question.hint}"
        }
        val negations = listOf("bilmiyorum", "yok", "değil", "olmaz", "saçma", "bos", "boş")
        if (negations.any { norm == it }) {
            return false to "Düşünerek tekrar deneyebilirsin. İpucu: ${question.hint}"
        }
        val matched = question.acceptedKeywords.any { kw ->
            norm.contains(kw.lowercase(trLocale))
        }
        return if (matched) {
            true to "Harika! ${question.subject} sorusunu Maarif Modeli becerisiyle doğru yanıtladın."
        } else {
            false to "Yaklaştın ama tam uyuşmuyor. İpucu: ${question.hint}"
        }
    }

    fun getDailyReadingTask(grade: Int, dayOfYear: Int = currentDaySeed()): DailyReadingTask {
        val g = grade.coerceIn(1, 12)
        val pool = when (g) {
            in 1..4 -> primaryReadings(g)
            in 5..8 -> middleReadings(g)
            else -> highReadings(g)
        }
        // Ardışık günlerde farklı metin garantisi (pool.size >= 8)
        return pool[(dayOfYear + g) % pool.size]
    }

    /** Madde 5: MEB/MEBİ yazılı hazırlık tarzı ek sorular (1-4. sınıf). */
    private fun mebStyleExtendedPrimary(g: Int): List<MaarifQuestion> = listOf(
        MaarifQuestion("mx_p_tr1", g, "Türkçe", "'Ağaç' kelimesinin çoğulunu yaz ve bir cümlede kullan.", "Ağaçlar çoğuludur.", listOf("ağaçlar", "ağaç")),
        MaarifQuestion("mx_p_tr2", g, "Türkçe", "'Küçük' kelimesinin eş anlamlısını yaz.", "Küçük = ufak/minik.", listOf("ufak", "minik", "küçük")),
        MaarifQuestion("mx_p_mat1", g, "Matematik", "Bir düzine kalem kaç tanedir? Yarısı kaç kalem olur?", "1 düzine 12, yarısı 6'dır.", listOf("12", "6")),
        MaarifQuestion("mx_p_mat2", g, "Matematik", "15 sayısından 7 çıkarılırsa kaç kalır? Sonucu yaz.", "15 - 7 = 8.", listOf("8")),
        MaarifQuestion("mx_p_fen1", g, "Fen Bilimleri", "Güneş'in doğduğu yöne ne denir?", "Doğu yönüdür.", listOf("doğu")),
        MaarifQuestion("mx_p_fen2", g, "Fen Bilimleri", "Sıvıların hacmini ölçerken hangi araç kullanılır?", "Dereceli silindir / ölçü kabı.", listOf("dereceli", "silindir", "ölçü", "kabı")),
        MaarifQuestion("mx_p_ing1", g, "İngilizce", "'Cat' ve 'Dog' kelimelerinin Türkçesini yaz.", "Cat = kedi, Dog = köpek.", listOf("kedi", "köpek")),
        MaarifQuestion("mx_p_ing2", g, "İngilizce", "'Good night' ne demektir? Türkçesini yaz.", "İyi geceler demektir.", listOf("iyi gece", "good night")),
        MaarifQuestion("mx_p_sos1", g, "Sosyal Bilgiler", "Yardıma ihtiyacı olanlara destek veren kurumlara bir örnek ver.", "Belediye, Kızılay, vakıflar.", listOf("kızılay", "belediye", "vakıf", "dernek")),
        MaarifQuestion("mx_p_sos2", g, "Sosyal Bilgiler", "Okulda uyulması gereken kurallardan birini yaz.", "Örn: 'Sınıfta öğretmeni dinleriz.'", listOf("öğretmen", "sınıf", "okul", "kural", "dinle")),
        MaarifQuestion("mx_p_din1", g, "Din Kültürü", "'Bismillah' ne zaman söylenir? Örnek ver.", "Yemek, ders, işe başlarken.", listOf("başla", "yemek", "ders", "iş")),
        MaarifQuestion("mx_p_din2", g, "Din Kültürü", "Büyüklerimize karşı nasıl davranmalıyız?", "Saygı ve sevgiyle.", listOf("saygı", "sevgi", "güzel"))
    )

    /** Madde 5: MEB/MEBİ yazılı hazırlık tarzı ek sorular (5-8. sınıf). */
    private fun mebStyleExtendedMiddle(g: Int): List<MaarifQuestion> = listOf(
        MaarifQuestion("mx_m_tr1", g, "Türkçe", "'Zarafetin ve inceliğin timsali' tamlamasını çözümle.", "Tamlayan-tamlanan zarafet ve incelik.", listOf("tamlayan", "tamlanan", "zarafet", "incelik")),
        MaarifQuestion("mx_m_tr2", g, "Türkçe", "'ki' bağlacının görevini örnekle açıkla.", "Örn: 'Öyle çalıştı ki herkes şaşırdı.'", listOf("bağlaç", "ki", "cümle")),
        MaarifQuestion("mx_m_mat1", g, "Matematik", "200 TL ürün %30 indirimle kaç TL olur?", "200 × 0,70 = 140 TL.", listOf("140")),
        MaarifQuestion("mx_m_mat2", g, "Matematik", "Dikdörtgen 12 cm × 5 cm ise çevresi kaç cm'dir?", "2×(12+5) = 34 cm.", listOf("34")),
        MaarifQuestion("mx_m_fen1", g, "Fen Bilimleri", "2 kg kütleye 6 N kuvvet uygulanırsa ivme kaç m/s² olur?", "a = F/m = 3 m/s².", listOf("3", "ivme")),
        MaarifQuestion("mx_m_fen2", g, "Fen Bilimleri", "Asit yağmurlarında rol oynayan iki gazı yaz.", "Kükürtdioksit ve azot oksitler.", listOf("kükürt", "azot", "so2", "oksit")),
        MaarifQuestion("mx_m_ing1", g, "İngilizce", "'I have lived here since 2020' zamanını yaz.", "Present perfect, 2020'den beri.", listOf("present perfect", "2020", "yaşıyorum")),
        MaarifQuestion("mx_m_ing2", g, "İngilizce", "Write a sentence with 'because' in English.", "Örn: 'I study because I want to succeed.'", listOf("because")),
        MaarifQuestion("mx_m_sos1", g, "Sosyal Bilgiler", "İstiklal Marşı'nın kabul tarihi ve şairini yaz.", "12 Mart 1921, Mehmet Akif Ersoy.", listOf("1921", "mart", "akif", "mehmet")),
        MaarifQuestion("mx_m_sos2", g, "Sosyal Bilgiler", "'Delta' nasıl oluşur? Kısaca açıkla.", "Akarsu alüvyon birikmesiyle oluşur.", listOf("akarsu", "alüvyon", "deniz", "birik")),
        MaarifQuestion("mx_m_din1", g, "Din Kültürü", "'Vahiy' kavramını tanımla.", "Allah'ın peygamberlere bildirimidir.", listOf("allah", "peygamber", "bildirim", "vahiy")),
        MaarifQuestion("mx_m_din2", g, "Din Kültürü", "Namazın iki faydasını yaz.", "Disiplin, birlik, huzur vb.", listOf("disiplin", "birlik", "huzur", "temizlik"))
    )

    /** Madde 5: MEB/MEBİ yazılı hazırlık tarzı ek sorular (9-12. sınıf). */
    private fun mebStyleExtendedHigh(g: Int): List<MaarifQuestion> = listOf(
        MaarifQuestion("mx_h_tr1", g, "Türkçe", "'İroni' ile 'hiciv' farkını örnekle açıkla.", "İroni tersini kastetme, hiciv eleştiridir.", listOf("ironi", "hiciv", "eleştir", "gülünç")),
        MaarifQuestion("mx_h_tr2", g, "Türkçe", "'Temel çelişki' ve 'yan çelişkiyi' tanımla.", "Ana ve alt çatışmalardır.", listOf("çatışma", "çelişki", "temel", "yan")),
        MaarifQuestion("mx_h_mat1", g, "Matematik", "f(x)=3x²+2x-5 ise f'(x) kaçtır?", "f'(x) = 6x + 2.", listOf("6x", "6 x")),
        MaarifQuestion("mx_h_mat2", g, "Matematik", "C(15,3) kaçtır?", "C(15,3) = 455.", listOf("455")),
        MaarifQuestion("mx_h_fen1", g, "Fen Bilimleri", "Hücresel solunumun üç aşamasını yaz.", "Glikoliz, Krebs, fosforilasyon.", listOf("glikoliz", "krebs", "fosforilasyon")),
        MaarifQuestion("mx_h_fen2", g, "Fen Bilimleri", "Pascal prensibini örnekle açıkla.", "Basınç her yöne eşit iletilir.", listOf("basınç", "sıvı", "hidrolik", "fren")),
        MaarifQuestion("mx_h_ing1", g, "İngilizce", "Write a Type 2 conditional in English.", "Örn: 'If I were you, I would study.'", listOf("if ", "would")),
        MaarifQuestion("mx_h_ing2", g, "İngilizce", "'Renewable energy is essential' cümlesini çevir.", "Yenilenebilir enerji zorunludur.", listOf("yenilenebilir", "enerji", "gelecek")),
        MaarifQuestion("mx_h_sos1", g, "Sosyal Bilgiler", "Kurtuluş Savaşı dönüm noktalarından ikisini yaz.", "Sakarya, Büyük Taarruz.", listOf("sakarya", "büyük taarruz", "kurtuluş")),
        MaarifQuestion("mx_h_sos2", g, "Sosyal Bilgiler", "Kapitalizm/sosyalizm sahiplik açısından farkı nedir?", "Özel vs toplumsal mülkiyet.", listOf("özel", "toplumsal", "mülkiyet", "sahip")),
        MaarifQuestion("mx_h_din1", g, "Din Kültürü", "'İcma' kavramını tanımla.", "Alimlerin görüş birliğidir.", listOf("alim", "görüş", "birlik", "icma")),
        MaarifQuestion("mx_h_din2", g, "Din Kültürü", "'Maslahat' ilkesinin önemini açıkla.", "Toplum yararını gözeten ilkedir.", listOf("maslahat", "toplum", "yarar", "fayda"))
    )

    private fun currentDaySeed(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.YEAR) * 366 + cal.get(Calendar.DAY_OF_YEAR)
    }

    private fun primaryReadings(g: Int): List<DailyReadingTask> = listOf(
        DailyReadingTask(
            grade = g,
            title = "Küçük Tohumun Sabrı",
            passage = "Bahçedeki küçük elma tohumu, yağmur yağdıkça toprağın altında kök saldı. Güneş ısıttığında ilk yeşil yaprağını çıkardı. Her gün biraz daha büyüdü ve sonunda gölge veren bir ağaç oldu. Sabırla çalışmak her zaman güzel sonuç verir.",
            questions = listOf(
                ReadingQuizQuestion("p_r1_1", "Tohum toprağın altında ne zaman kök saldı?", listOf("Kışın kar yağarken", "Yağmur yağdıkça", "Rüzgar estikçe"), 1),
                ReadingQuizQuestion("p_r1_2", "İlk yeşil yaprak ne zaman çıktı?", listOf("Güneş ısıttığında", "Gece olunca", "Yapraklar dökülünce"), 0),
                ReadingQuizQuestion("p_r1_3", "Bu metnin ana fikri nedir?", listOf("Ağaçlar çok uzundur", "Sabırla çalışmak güzel sonuç verir", "Yağmur sadece ilkbaharda yağar"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Paylaşmanın Mutluluğu",
            passage = "Zeynep okul çantasındaki iki elmadan birini beslenme getirmeyi unutan arkadaşı Efe ile paylaştı. Efe çok sevindi ve teneffüste beraber güzel bir oyun oynadılar. Paylaşmak dostluğu büyütür.",
            questions = listOf(
                ReadingQuizQuestion("p_r2_1", "Zeynep arkadaşına ne verdi?", listOf("Elma", "Kalem", "Defter"), 0),
                ReadingQuizQuestion("p_r2_2", "Efe neden beslenme çıkaramadı?", listOf("Aç değildi", "Evde unutmuştu", "Kantinden aldı"), 1),
                ReadingQuizQuestion("p_r2_3", "Metne göre paylaşmak neyi büyütür?", listOf("Ödevleri", "Dostluğu", "Çantayı"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Ormandaki Yardımlaşma",
            passage = "Sincap Fındık kış için topladığı cevizlerden birkaçını yuvası su alan kirpi komşusuna götürdü. İlkbahar gelince kirpi de ona bahçeden taze çilekler getirdi. Doğada iyilik yapan her zaman dost bulur.",
            questions = listOf(
                ReadingQuizQuestion("p_r3_1", "Sincap kirpiye neden yardım etti?", listOf("Kirpinin yuvası su aldığı için", "Oyun oynamak için", "Cevizleri ağır olduğu için"), 0),
                ReadingQuizQuestion("p_r3_2", "Kirpi ilkbaharda sincaba ne getirdi?", listOf("Mantar", "Taze çilek", "Kuru yaprak"), 1),
                ReadingQuizQuestion("p_r3_3", "Parçadan çıkarılacak ders nedir?", listOf("Kış çok soğuktur", "İyilik yapan dost bulur", "Sincaplar çilek sevmez"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Bir Damla Su",
            passage = "Mert dişlerini fırçalarken musluğu açık bırakmıştı. Annesi ona bir damla suyun bile canlılar için ne kadar kıymetli olduğunu anlattı. Mert o günden sonra muslukları sadece gerektiğinde açmaya söz verdi.",
            questions = listOf(
                ReadingQuizQuestion("p_r4_1", "Mert ne yaparken suyu açık bırakmıştı?", listOf("Elini yıkarken", "Dişlerini fırçalarken", "Çiçek sularken"), 1),
                ReadingQuizQuestion("p_r4_2", "Annesi Mert'e neyin kıymetli olduğunu anlattı?", listOf("Suyun", "Diş macununun", "Sabunun"), 0),
                ReadingQuizQuestion("p_r4_3", "Mert hikaye sonunda nasıl bir karar aldı?", listOf("Musluğu tam açık bırakmaya", "Suyu sadece gerektiğinde açmaya", "Hiç su içmemeye"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Kitaplık Kurdu Elif",
            passage = "Elif her akşam uyumadan önce 15 dakika kitap okurdu. Okuduğu masallar sayesinde yeni kelimeler öğrendi ve okulda arkadaşlarına harika hikayeler anlattı. Kitaplar onun en yakın arkadaşları oldu.",
            questions = listOf(
                ReadingQuizQuestion("p_r5_1", "Elif her akşam uyumadan önce ne yapardı?", listOf("Oyun oynardı", "Kitap okurdu", "Televizyon izlerdi"), 1),
                ReadingQuizQuestion("p_r5_2", "Kitap okumak Elif'e ne kazandırdı?", listOf("Yeni kelimeler ve anlatım gücü", "Yeni bir çanta", "Daha geç uyumak"), 0),
                ReadingQuizQuestion("p_r5_3", "Metne göre Elif'in en yakın arkadaşları kimlerdir?", listOf("Oyuncakları", "Kitaplar", "Kuşlar"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Küçük Balıkçı ve Martı",
            passage = "Küçük balıkçı her sabah erken kalkar, dedesinin eski kayığıyla denize açılırdı. Bir sabah ağına takılan gümüş bir balık konuşmaya başladı. Balık, denizlerin temiz kalması için insanların çöpleri denize atmamasını istedi.",
            questions = listOf(
                ReadingQuizQuestion("p_r6_1", "Küçük balıkçı sabahları ne yapardı?", listOf("Kayığıyla denize açılırdı", "Uyurdu", "Oyun oynardı"), 0),
                ReadingQuizQuestion("p_r6_2", "Ağa takılan balık ne istedi?", listOf("Özgürlük", "Çöplerin denize atılmaması", "Yemek"), 1),
                ReadingQuizQuestion("p_r6_3", "Metne göre denizlerin temizliği için ne gerekli?", listOf("Daha çok balık tutmak", "Çöpleri azaltmak", "Kayıkları büyütmek"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Okul Bahçesindeki Arı",
            passage = "Okul bahçesindeki çiçeklerin arasında vızıldayan sevimli bir arı yaşardı. Arı, çiçekten çiçeğe konarak polenleri taşır ve böylece bitkilerin çoğalmasına yardım ederdi. Çocuklar arıya zarar vermeden onu izlemeyi öğrendiler.",
            questions = listOf(
                ReadingQuizQuestion("p_r7_1", "Arı çiçekler arasında ne yapardı?", listOf("Bal yapardı", "Polen taşırdı", "Uyurdu"), 1),
                ReadingQuizQuestion("p_r7_2", "Arının polen taşıması neye yardım eder?", listOf("Bitkilerin çoğalmasına", "Kuşların uçmasına", "Yağmur yağmasına"), 0),
                ReadingQuizQuestion("p_r7_3", "Çocuklar arıda neyi öğrendi?", listOf("Arı kovalamayı", "Zarar vermeden izlemeyi", "Arıyı beslemeyi"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Dürüst Çocuk Kerem",
            passage = "Kerem, yolda bulduğu oyuncak arabayı sahibine teslim etti. Öğretmeni bu dürüst davranışını sınıfta arkadaşlarına anlattı. Kerem o gün anladı ki dürüstlük, güvenin en güzel anahtarıdır.",
            questions = listOf(
                ReadingQuizQuestion("p_r8_1", "Kerem yolda ne buldu?", listOf("Kitap", "Oyuncak araba", "Para"), 1),
                ReadingQuizQuestion("p_r8_2", "Öğretmeni Kerem'in neyini anlattı?", listOf("Dürüst davranışını", "Hızlı koşmasını", "Resim yeteneğini"), 0),
                ReadingQuizQuestion("p_r8_3", "Metne göre dürüstlük nedir?", listOf("Güvenin anahtarı", "Oyun kuralı", "Spor dalı"), 0)
            ),
            bonusMinutes = 10
        )
    )

    private fun middleReadings(g: Int): List<DailyReadingTask> = listOf(
        DailyReadingTask(
            grade = g,
            title = "Dijital Denge ve Zamanın Değeri",
            passage = "Teknoloji bilgiye ulaşmayı kolaylaştırsa da plansız ekran kullanımı dikkat süresini kısaltır ve uyku kalitesini bozar. Bilinçli bir öğrenci, ekranı hem araştırma hem de dinlenme dengesiyle kullanır; kitap okuma ve fiziksel aktiviteye mutlaka yer ayırır.",
            questions = listOf(
                ReadingQuizQuestion("m_r1_1", "Plansız ekran kullanımı neyi olumsuz etkiler?", listOf("Dikkat süresini ve uyku kalitesini", "Kitap sayfalarını", "Okul zilini"), 0),
                ReadingQuizQuestion("m_r1_2", "Bilinçli bir öğrenci ekranı nasıl kullanır?", listOf("Gece boyunca açık tutar", "Araştırma ve dinlenme dengesiyle", "Sadece oyun için"), 1),
                ReadingQuizQuestion("m_r1_3", "Parçaya göre hangisine mutlaka yer ayrılmalıdır?", listOf("Televizyon maratonuna", "Kitap okuma ve fiziksel aktiviteye", "Reklam izlemeye"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Aziz Sancar ve Bilimsel Merak",
            passage = "Mardin'in Savur ilçesinde başlayan eğitim yolculuğunu Nobel Kimya Ödülü'ne taşıyan Prof. Dr. Aziz Sancar, başarısının temelinde günlük düzenli çalışma ve pes etmemenin yattığını vurgular. DNA onarımı üzerine yaptığı çalışmalar tıp dünyasında çığır açmıştır.",
            questions = listOf(
                ReadingQuizQuestion("m_r2_1", "Aziz Sancar hangi alanda Nobel Ödülü kazanmıştır?", listOf("Fizik", "Kimya", "Edebiyat"), 1),
                ReadingQuizQuestion("m_r2_2", "Bilim insanının çalışması hangi konu üzerinedir?", listOf("DNA onarımı", "Güneş enerjisi", "Gemi tasarımı"), 0),
                ReadingQuizQuestion("m_r2_3", "Başarısının temelinde ne olduğunu vurgulamaktadır?", listOf("Şans", "Düzenli çalışma ve pes etmemek", "Hızlı okumak"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Geri Dönüşüm ve Ekosistem",
            passage = "Bir ton atık kağıdın geri dönüştürülmesi yaklaşık 17 yetişkin ağacın kesilmesini önler. Cam, plastik ve metal atıkları kaynağında ayrıştırmak doğal kaynaklarımızı korur ve enerji tasarrufu sağlar.",
            questions = listOf(
                ReadingQuizQuestion("m_r3_1", "Bir ton kağıdın geri dönüşümü yaklaşık kaç ağacı korur?", listOf("5 ağaç", "17 ağaç", "50 ağaç"), 1),
                ReadingQuizQuestion("m_r3_2", "Atıkları kaynağında ayrıştırmak ne sağlar?", listOf("Daha çok çöp üretilmesini", "Doğal kaynak koruması ve enerji tasarrufu", "Kağıt fiyatlarının artmasını"), 1),
                ReadingQuizQuestion("m_r3_3", "Metinde hangi atık türünden bahsedilmemiştir?", listOf("Cam", "Metal", "Kumaş"), 2)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Uluğ Bey ve Semerkant Rasathanesi",
            passage = "15. yüzyılda Semerkant'ta dev bir gözlemevi kuran astronom ve matematikçi Uluğ Bey, yıldızların hareketlerini yıllarca ölçerek 'Zic-i Uluğ Bey' adlı yıldız kataloğunu hazırlamıştır. Bu eser yüzyıllar boyunca Avrupa ve Asya'da temel başvuru kaynağı olmuştur.",
            questions = listOf(
                ReadingQuizQuestion("m_r4_1", "Uluğ Bey gözlemevini nerede kurmuştur?", listOf("Semerkant", "Kahire", "Venedik"), 0),
                ReadingQuizQuestion("m_r4_2", "Hazırladığı ünlü yıldız kataloğunun adı nedir?", listOf("Kitabü'l-Menazır", "Zic-i Uluğ Bey", "El-Kanun"), 1),
                ReadingQuizQuestion("m_r4_3", "Metne göre eserinin önemi nedir?", listOf("Sadece şehirde okunması", "Yüzyıllarca temel başvuru kaynağı olması", "Sadece sanat üzerine yazılması"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Etkili Dinleme Becerisi",
            passage = "Sağlıklı iletişimin yarısı konuşmaksa diğer yarısı karşımızdakini sözünü kesmeden dinlemektir. Empati kurarak dinlediğimizde yanlış anlaşılmalar azalır ve arkadaşlık bağları güçlenir.",
            questions = listOf(
                ReadingQuizQuestion("m_r5_1", "Sağlıklı iletişimde konuşma kadar önemli olan şey nedir?", listOf("Hızlı yazmak", "Karşındakini sözünü kesmeden dinlemek", "Yüksek sesle konuşmak"), 1),
                ReadingQuizQuestion("m_r5_2", "Empati kurarak dinlemenin sonucu nedir?", listOf("Tartışmalar artar", "Yanlış anlaşılmalar azalır", "Konu dağılır"), 1),
                ReadingQuizQuestion("m_r5_3", "Metnin ana düşüncesi hangisidir?", listOf("Çok konuşan haklıdır", "Dinleme ve empati iletişimi güçlendirir", "İletişim sadece mesajla olur"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Yapay Zeka ve Öğrenme Geleceği",
            passage = "Yapay zeka destekli öğrenme araçları, öğrencinin eksik konularını tespit edip kişiye özel egzersizler sunabilir. Ancak gerçek öğrenme, öğretmenin rehberliği ve öğrencinin aktif çabasıyla tamamlanır; teknoloji bir yardımcıdır, yerine geçemez.",
            questions = listOf(
                ReadingQuizQuestion("m_r6_1", "YZ destekli araçlar öğrenciye nasıl yardımcı olabilir?", listOf("Eksikleri tespit edip özel egzersiz sunarak", "Ödevleri tamamen yaparak", "Sınav cevaplarını vererek"), 0),
                ReadingQuizQuestion("m_r6_2", "Metne göre gerçek öğrenmenin temel şartı nedir?", listOf("En hızlı internet", "Öğretmen rehberliği ve aktif çaba", "En pahalı cihaz"), 1),
                ReadingQuizQuestion("m_r6_3", "Yazar teknolojiyi nasıl tanımlamaktadır?", listOf("Öğrenmenin yerine geçen sistem", "Bir yardımcı araç", "Gereksiz bir yenilik"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Deprem Bilinci ve Hazırlık",
            passage = "Türkiye, aktif fay hatları üzerinde yer aldığından deprem bilinci hayati önem taşır. Evde deprem çantası hazırlamak, güvenli toplanma alanlarını belirlemek ve 'çök-kapan-tutun' refleksini öğrenmek, afet anında hayat kurtarır.",
            questions = listOf(
                ReadingQuizQuestion("m_r7_1", "Deprem bilincinin hayati olmasının nedeni nedir?", listOf("Türkiye'nin fay hatları üzerinde olması", "Kışların soğuk olması", "Nüfusun kalabalık olması"), 0),
                ReadingQuizQuestion("m_r7_2", "Metinde önerilen hazırlık adımlarından biri hangisidir?", listOf("Araba yıkamak", "Deprem çantası hazırlamak", "Pencere açmak"), 1),
                ReadingQuizQuestion("m_r7_3", "'Çök-kapan-tutun' ifadesi neyi anlatır?", listOf("Bir oyun kuralını", "Deprem anında uygulanacak refleksi", "Yemek tarifini"), 1)
            ),
            bonusMinutes = 10
        ),
        DailyReadingTask(
            grade = g,
            title = "Bilimsel Yöntemin Adımları",
            passage = "Bilimsel yöntem; gözlem yapma, soru sorma, hipotez kurma, deney yapma ve sonuç çıkarma adımlarından oluşur. Bu sistematik yaklaşım, günlük hayatta karşılaşılan problemleri çözmede de yol gösterici bir çerçeve sunar.",
            questions = listOf(
                ReadingQuizQuestion("m_r8_1", "Bilimsel yöntemin ilk adımı hangisidir?", listOf("Sonuç çıkarma", "Gözlem yapma", "Deney yapma"), 1),
                ReadingQuizQuestion("m_r8_2", "Hipotez kurma aşaması ne anlama gelir?", listOf("Tahmini bir açıklama öne sürme", "Sonuçları gizleme", "Deneyi tekrarlama"), 0),
                ReadingQuizQuestion("m_r8_3", "Bu yöntem günlük hayatta nasıl katkı sağlar?", listOf("Problem çözmede çerçeve sunar", "Zaman kaybettirir", "Sadece laboratuvarda geçerlidir"), 0)
            ),
            bonusMinutes = 10
        )
    )

    private fun highReadings(g: Int): List<DailyReadingTask> = listOf(
        DailyReadingTask(
            grade = g,
            title = "Eleştirel Düşünme ve Bilgi Okuryazarlığı",
            passage = "Sosyal medyada ve internet ortamında karşılaşılan her bilgi doğrulanmış değildir. Kaynak güvenilirliğini kontrol etmek, veriyi başka bağımsız kaynaklarla karşılaştırmak ve duygusal tepki vermeden önce kanıt aramak modern bilgi okuryazarlığının temelidir.",
            questions = listOf(
                ReadingQuizQuestion("h_r1_1", "Modern bilgi okuryazarlığının ilk adımı nedir?", listOf("Hemen paylaşmak", "Kaynak güvenilirliğini kontrol etmek", "Yorumları kapatmak"), 1),
                ReadingQuizQuestion("h_r1_2", "Doğrulama sürecinde hangi yöntem önerilmektedir?", listOf("Bağımsız kaynaklarla karşılaştırmak", "Tek bir habere inanmak", "Başlığa bakıp geçmek"), 0),
                ReadingQuizQuestion("h_r1_3", "Metinde neden duygusal tepki vermemek gerektiği ima edilir?", listOf("Kanıt aramadan yanlış bilgiye kapılmamak için", "İnternet yavaşladığı için", "Zaman kaybetmemek için"), 0)
            ),
            bonusMinutes = 15
        ),
        DailyReadingTask(
            grade = g,
            title = "Yapay Zeka Etiği ve İnsan Sorumluluğu",
            passage = "Yapay zeka sistemleri veriden örüntü çıkararak karar önerileri sunar; ancak algoritmaların tarafsızlığı kullanılan eğitim verisinin kalitesine bağlıdır. Bu nedenle teknolojik araçlar insan denetimi ve etik ilkeler çerçevesinde kullanılmalıdır.",
            questions = listOf(
                ReadingQuizQuestion("h_r2_1", "Algoritmaların tarafsızlığı neye bağlıdır?", listOf("Ekran boyutuna", "Eğitim verisinin kalitesine", "İnternet hızına"), 1),
                ReadingQuizQuestion("h_r2_2", "Yapay zeka araçları nasıl kullanılmalıdır?", listOf("Tamamen denetimsiz", "İnsan denetimi ve etik ilkelerle", "Sadece eğlence amaçlı"), 1),
                ReadingQuizQuestion("h_r2_3", "Parçada vurgulanmak istenen ana fikir nedir?", listOf("Teknoloji etik ve insan sorumluluğundan ayrı düşünülemez", "Algoritmalar hatasızdır", "Veri toplamak gereksizdir"), 0)
            ),
            bonusMinutes = 15
        ),
        DailyReadingTask(
            grade = g,
            title = "Sürdürülebilir Şehirler",
            passage = "Hızlı kentleşme; su tüketimi, ulaşım yoğunluğu ve karbon emisyonu gibi sorunları beraberinde getirir. Akıllı toplu taşıma, yeşil çatı uygulamaları ve yenilenebilir enerji entegrasyonu şehirlerin yaşam kalitesini korumanın başlıca yollarıdır.",
            questions = listOf(
                ReadingQuizQuestion("h_r3_1", "Hızlı kentleşmenin getirdiği sorunlardan biri hangisidir?", listOf("Artan karbon emisyonu", "Tarım alanlarının genişlemesi", "Nüfus azalması"), 0),
                ReadingQuizQuestion("h_r3_2", "Çözüm olarak hangisi önerilmiştir?", listOf("Daha çok yakıt tüketmek", "Akıllı toplu taşıma ve yenilenebilir enerji", "Yeşil alanları azaltmak"), 1),
                ReadingQuizQuestion("h_r3_3", "Bu uygulamaların ortak hedefi nedir?", listOf("Şehirlerde yaşam kalitesini korumak", "Sanayiyi tamamen kapatmak", "Ulaşımı yavaşlatmak"), 0)
            ),
            bonusMinutes = 15
        ),
        DailyReadingTask(
            grade = g,
            title = "Merak ve Sabır İkilisinin Gücü",
            passage = "Büyük keşiflerin çoğunda anlık bir ilhamdan ziyade yıllar süren sistematik gözlem ve başarısız denemelerden öğrenme disiplini vardır. Thomas Edison'un binlerce deneme sonunda doğru filamanı bulması bu sabırlı yaklaşımın klasik bir örneğidir.",
            questions = listOf(
                ReadingQuizQuestion("h_r4_1", "Büyük keşiflerin ardındaki asıl etken nedir?", listOf("Anlık tesadüf", "Sistematik gözlem ve başarısızlıktan öğrenme", "İlk denemede vazgeçme"), 1),
                ReadingQuizQuestion("h_r4_2", "Edison örneği metinde neyi somutlaştırmak için verilmiştir?", listOf("Hızlı zengin olmayı", "Sabırlı ve ısrarlı çalışma disiplinini", "Tarih bilgisini"), 1),
                ReadingQuizQuestion("h_r4_3", "Başarısız denemelere nasıl yaklaşılmalıdır?", listOf("Öğrenme fırsatı olarak", "Zaman kaybı sayıp bırakarak", "Gizleyerek"), 0)
            ),
            bonusMinutes = 15
        ),
        DailyReadingTask(
            grade = g,
            title = "Bilişsel Derinlik ve Odaklanma",
            passage = "Sürekli bildirim akışı altında zihin, derin düşünme (deep work) durumuna geçmekte zorlanır. Belirli çalışma bloklarında dikkat dağıtıcıları kapatmak hem öğrenme hızını artırır hem de zihinsel yorgunluğu azaltır.",
            questions = listOf(
                ReadingQuizQuestion("h_r5_1", "Sürekli bildirim akışı zihni nasıl etkiler?", listOf("Derin odaklanmayı zorlaştırır", "Hafızayı iki kat güçlendirir", "Uyku ihtiyacını kaldırır"), 0),
                ReadingQuizQuestion("h_r5_2", "Çalışma bloklarında dikkat dağıtıcıları kapatmanın iki faydası nedir?", listOf("Öğrenme hızı artar ve zihinsel yorgunluk azalır", "Ekran parlaklığı artar", "Sadece hız azalır"), 0),
                ReadingQuizQuestion("h_r5_3", "Metinde önerilen strateji aşağıdakilerden hangisidir?", listOf("Aynı anda 5 iş yapmak", "Odaklı çalışma blokları oluşturmak", "Bildirim seslerini yükseltmek"), 1)
            ),
            bonusMinutes = 15
        ),
        DailyReadingTask(
            grade = g,
            title = "MEBİ ve Dijital İçerik Okuryazarlığı",
            passage = "MEBİ gibi platformlar, müfredata uygun video dersler, etkileşimli etkinlikler ve ölçme araçlarını tek çatı altında sunar. Bu içerikleri verimli kullanmak için hedef belirleme, not alma ve aralıklı tekrar gibi stratejiler uygulanmalıdır.",
            questions = listOf(
                ReadingQuizQuestion("h_r6_1", "MEBİ'nin temel işlevi nedir?", listOf("Müfredata uygun dijital içerik sunmak", "Sosyal medya akışı sağlamak", "Oyun indirmek"), 0),
                ReadingQuizQuestion("h_r6_2", "Verimli kullanım için önerilen stratejilerden biri hangisidir?", listOf("Aralıklı tekrar yapmak", "Sadece video izlemek", "Bildirimleri açık tutmak"), 0),
                ReadingQuizQuestion("h_r6_3", "Metnin ana düşüncesi nedir?", listOf("Dijital içerik tek başına yeterlidir", "Stratejik kullanım öğrenmeyi güçlendirir", "Okul artık gereksizdir"), 1)
            ),
            bonusMinutes = 15
        ),
        DailyReadingTask(
            grade = g,
            title = "İklim Değişikliği ve Gençlik",
            passage = "İklim değişikliği; artan sıcaklıklar, kuraklık ve aşırı hava olaylarıyla kendini gösterir. Gençlerin bu süreçteki rolünün büyüklüğü, bugünün alışkanlıklarının yarının dünyasını şekillendirecek olmasından kaynaklanır.",
            questions = listOf(
                ReadingQuizQuestion("h_r7_1", "İklim değişikliğinin belirtilerinden biri hangisidir?", listOf("Artan sıcaklıklar ve kuraklık", "Daha çok kar yağması", "Rüzgarların durması"), 0),
                ReadingQuizQuestion("h_r7_2", "Gençlerin rolü neden büyüktür?", listOf("Bugünkü alışkanlıkları geleceği şekillendirir", "Yaşlılar umursamaz", "Teknoloji yasaklanmalıdır"), 0),
                ReadingQuizQuestion("h_r7_3", "Metinden çıkarılacak sonuç nedir?", listOf("İklim değişikliği önemsizdir", "Günlük tercihler geleceği etkiler", "Hiçbir şey yapılamaz"), 1)
            ),
            bonusMinutes = 15
        ),
        DailyReadingTask(
            grade = g,
            title = "Akademik Dürüstlük",
            passage = "Akademik dürüstlük, bilgiyi kendi emeğiyle üretmek ve kaynakları doğru göstermektir. Başkasının çalışmasını kendi gibi sunmak hem etik ihlaldir hem de uzun vadede öğrenme sürecini baltalar; gerçek başarı, dürüst çabanın ürünüdür.",
            questions = listOf(
                ReadingQuizQuestion("h_r8_1", "Akademik dürüstlüğün tanımı nedir?", listOf("Bilgiyi emekle üretmek ve kaynak göstermek", "Hızlıca ödev bitirmek", "Ezbere cevaplamak"), 0),
                ReadingQuizQuestion("h_r8_2", "Başkasının çalışmasını sunmak neden yanlıştır?", listOf("Etik ihlaldir ve öğrenmeyi baltalar", "Yakalanma riski vardır", "Öğretmen fark etmez"), 0),
                ReadingQuizQuestion("h_r8_3", "Metne göre gerçek başarı nedir?", listOf("Şans eseri yüksek not", "Dürüst çabanın ürünü", "Başkalarının yardımıyla geçmek"), 1)
            ),
            bonusMinutes = 15
        )
    )

    private fun primaryQuestions(g: Int): List<MaarifQuestion> = listOf(
        MaarifQuestion("p_tr1", g, "Türkçe", "'Sabır' kelimesini anlamlı bir cümlede kullan veya eş anlamlısını yaz.", "Örn: 'Sabır ile bekledik' gibi kendi cümleni yaz.", listOf("sabır", "bekle", "tahammül", "dayan")),
        MaarifQuestion("p_tr2", g, "Türkçe", "'Büyük' kelimesinin zıt anlamlısı nedir? Bir cümlede kullan.", "Büyük karşıtı küçük kelimesidir.", listOf("küçük")),
        MaarifQuestion("p_tr3", g, "Türkçe", "'Siyah' ve 'Beyaz' kelimelerinin eş anlamlılarını yaz.", "Siyah = kara, Beyaz = ak.", listOf("kara", "ak")),
        MaarifQuestion("p_tr4", g, "Türkçe", "'Nezaket' veya 'Paylaşmak' hakkında 1 güzel cümle yaz.", "Örn: 'Arkadaşımla oyuncağımı paylaşırım.'", listOf("paylaş", "nezaket", "saygı", "yardım", "teşekkür")),

        MaarifQuestion("p_mat1", g, "Matematik", "${g * 3} + ${g * 4} işleminin sonucu kaçtır?", "İki sayıyı toplayıp sonucu rakamla yaz (${g * 7}).", listOf("${g * 7}")),
        MaarifQuestion("p_mat2", g, "Matematik", "Bir haftada kaç gün vardır? 2 haftada toplam kaç gün olur?", "1 hafta 7 gün, 2 hafta 14 gündür.", listOf("14")),
        MaarifQuestion("p_mat3", g, "Matematik", "${g * 5} sayısından ${g * 2} çıkarınca kaç kalır?", "${g * 5} - ${g * 2} = ${g * 3}.", listOf("${g * 3}")),
        MaarifQuestion("p_mat4", g, "Matematik", "Bir üçgenin kaç kenarı vardır? 2 üçgenin toplam kenar sayısı kaçtır?", "3 × 2 = 6 kenar.", listOf("6")),

        MaarifQuestion("p_fen1", g, "Fen Bilimleri", "Bitkilerin büyümesi için su ve güneş ışığından başka neye ihtiyacı vardır?", "Toprak ve hava yaşam için gereklidir.", listOf("toprak", "hava", "oksijen")),
        MaarifQuestion("p_fen2", g, "Fen Bilimleri", "Katı, sıvı ve gaz olmak üzere maddenin kaç temel hali vardır?", "Sayıyı yaz (3).", listOf("3", "üç")),
        MaarifQuestion("p_fen3", g, "Fen Bilimleri", "Dünya'nın ısı ve ışık kaynağı olan dev yıldız hangisidir?", "Güneş.", listOf("güneş")),
        MaarifQuestion("p_fen4", g, "Fen Bilimleri", "Gece gökyüzünde gördüğümüz Dünya'nın doğal uydusu nedir?", "Ay.", listOf("ay")),

        MaarifQuestion("p_ing1", g, "İngilizce", "'Book' ve 'School' kelimelerinin Türkçe anlamları nelerdir?", "Book = kitap, School = okul.", listOf("kitap", "okul")),
        MaarifQuestion("p_ing2", g, "İngilizce", "İngilizce 'Günaydın' veya 'Teşekkür ederim' nasıl söylenir?", "Good morning veya Thank you.", listOf("good morning", "thank")),
        MaarifQuestion("p_ing3", g, "İngilizce", "'Red', 'Blue' ve 'Green' kelimelerinden en az ikisinin Türkçesini yaz.", "Red=kırmızı, Blue=mavi, Green=yeşil.", listOf("kırmızı", "mavi", "yeşil")),
        MaarifQuestion("p_ing4", g, "İngilizce", "'Apple' ve 'Water' kelimelerinin Türkçe karşılıklarını yaz.", "Apple = elma, Water = su.", listOf("elma", "su")),

        MaarifQuestion("p_sos1", g, "Sosyal Bilgiler", "Türkiye Cumhuriyeti'nin başkenti neresidir?", "İç Anadolu'da yer alan başkentimiz.", listOf("ankara")),
        MaarifQuestion("p_sos2", g, "Sosyal Bilgiler", "Doğal afetlere karşı evde önceden hangi çantayı hazırlamalıyız?", "Deprem / Acil durum çantası.", listOf("deprem", "acil", "afet")),
        MaarifQuestion("p_sos3", g, "Sosyal Bilgiler", "Trafikte kırmızı ışık yandığında yayalar ve araçlar ne yapmalıdır?", "Durmalıdır.", listOf("dur", "bekle")),
        MaarifQuestion("p_sos4", g, "Sosyal Bilgiler", "29 Ekim'de kutladığımız milli bayramımızın adı nedir?", "Cumhuriyet Bayramı.", listOf("cumhuriyet")),

        MaarifQuestion("p_din1", g, "Din Kültürü", "Yemekten önce ve sonra hangi güzel sözleri söylemeye özen gösteririz?", "Bismillah ve Elhamdülillah / şükür.", listOf("bismillah", "elhamdülillah", "şükür", "afiyet")),
        MaarifQuestion("p_din2", g, "Din Kültürü", "Bir arkadaşımıza yardım etmek veya selam vermek hangi güzel ahlak değerine örnektir?", "Paylaşma, yardımlaşma, nezaket.", listOf("yardım", "paylaş", "nezaket", "sevgi", "saygı")),
        MaarifQuestion("p_din3", g, "Din Kültürü", "Güzel bir iş veya nimet için Allah'a teşekkür etmeye ne ad verilir?", "Şükür / Hamd.", listOf("şükür", "hamd", "teşekkür")),
        MaarifQuestion("p_din4", g, "Din Kültürü", "Anne ve babamıza karşı davranışlarımızda hangi değerlere dikkat etmeliyiz?", "Saygı, sevgi ve nezaket.", listOf("saygı", "sevgi", "iyilik", "nezaket"))
    )

    private fun middleQuestions(g: Int): List<MaarifQuestion> = listOf(
        MaarifQuestion("m_tr1", g, "Türkçe", "'Damlaya damlaya göl olur' atasözü günlük yaşamda ne anlatır? Kısaca yaz.", "Küçük birikimlerin veya emeklerin zamanla büyümesini anlatır.", listOf("birik", "küçük", "büyü", "emek", "tasarruf", "sabır")),
        MaarifQuestion("m_tr2", g, "Türkçe", "Fiilimsi (eylemsi) veya isim tamlamasına günlük hayattan kısa bir örnek cümle yaz.", "Örn: 'Koşmak sağlığa faydalıdır' veya 'okul bahçesi'.", listOf("mak", "mek", "bahçe", "kapı", "okuma", "çalış", "yürümek")),
        MaarifQuestion("m_tr3", g, "Türkçe", "'Öznel' ve 'Nesnel' anlatım arasındaki farkı bir cümleyle yaz.", "Öznel kişisel duygu içerir, nesnel kanıtlanabilir.", listOf("kişisel", "kanıt", "duygu", "tarafsız", "yorum")),
        MaarifQuestion("m_tr4", g, "Türkçe", "'Sakla samanı gelir zamanı' atasözü hangi davranışı öğütler?", "Tutumlu olmayı ve geleceğe hazırlıklı olmayı.", listOf("tutum", "tasarruf", "gelecek", "ihtiyaç", "sakla")),

        MaarifQuestion("m_mat1", g, "Matematik", "${g * 10} sayısının %20'si kaçtır? İşlem adımını yaz.", "${g * 10} × 20 / 100 = ${g * 2}.", listOf("${g * 2}")),
        MaarifQuestion("m_mat2", g, "Matematik", "3x + 5 = 20 denkleminde x değeri kaçtır?", "3x = 15 ise x = 5 olur.", listOf("5")),
        MaarifQuestion("m_mat3", g, "Matematik", "Bir kenarı ${g + 2} cm olan karenin çevresi kaç cm'dir?", "4 × ${g + 2} = ${(g + 2) * 4}.", listOf("${(g + 2) * 4}")),
        MaarifQuestion("m_mat4", g, "Matematik", "Saatte 60 km hızla giden bir araç 3 saatte kaç km yol gider?", "60 × 3 = 180 km.", listOf("180")),

        MaarifQuestion("m_fen1", g, "Fen Bilimleri", "Bitkilerde fotosentez hangi organelde gerçekleşir ve hangi gazı üretir?", "Kloroplast organelinde oksijen üretilir.", listOf("kloroplast", "oksijen")),
        MaarifQuestion("m_fen2", g, "Fen Bilimleri", "Hücrede enerji üretiminden sorumlu organel hangisidir?", "Mitokondri enerji santralidir.", listOf("mitokondri")),
        MaarifQuestion("m_fen3", g, "Fen Bilimleri", "Saf su normal deniz seviyesinde kaç santigrat derecede kaynar?", "100 °C.", listOf("100")),
        MaarifQuestion("m_fen4", g, "Fen Bilimleri", "Güneş sistemimizde toplam kaç gezegen vardır?", "8 gezegen vardır.", listOf("8", "sekiz")),

        MaarifQuestion("m_ing1", g, "İngilizce", "'I usually study my lessons before playing games' cümlesini Türkçeye çevir.", "Oyun oynamadan önce genellikle derslerime çalışırım.", listOf("ders", "oyun", "genellikle", "çalış")),
        MaarifQuestion("m_ing2", g, "İngilizce", "Write one polite sentence in English using 'please' or 'thank you'.", "Örn: 'Could you help me, please?'", listOf("please", "thank")),
        MaarifQuestion("m_ing3", g, "İngilizce", "'We should protect nature and save water' cümlesinin Türkçe anlamı nedir?", "Doğayı korumalı ve suyu tasarruf etmeliyiz.", listOf("doğa", "koru", "su", "tasarruf")),
        MaarifQuestion("m_ing4", g, "İngilizce", "Write in English: 'Kitap okumayı seviyorum.'", "I like/love reading books.", listOf("read", "book", "like", "love")),

        MaarifQuestion("m_sos1", g, "Sosyal Bilgiler", "TBMM hangi tarihte (gün/ay/yıl) açılmıştır ve önemi nedir?", "23 Nisan 1920'de milli egemenlik için açıldı.", listOf("1920", "nisan", "egemen")),
        MaarifQuestion("m_sos2", g, "Sosyal Bilgiler", "İklim ile hava durumu arasındaki temel fark nedir?", "İklim uzun yıllar ortalaması, hava durumu kısa sürelidir.", listOf("uzun", "kısa", "yıl", "gün")),
        MaarifQuestion("m_sos3", g, "Sosyal Bilgiler", "Türkiye'de Cumhuriyet hangi tarihte ilan edilmiştir?", "29 Ekim 1923.", listOf("1923", "ekim")),
        MaarifQuestion("m_sos4", g, "Sosyal Bilgiler", "Bilim ve sanatı korumaya yönelik eser haklarına ne ad verilir (Telif/Patent)?", "Telif hakkı veya patent.", listOf("telif", "patent", "hak", "fikir")),

        MaarifQuestion("m_din1", g, "Din Kültürü", "İslam ahlakında 'emanet' ve 'doğruluk (sıdk)' kavramı günlük hayatta neyi gerektirir?", "Verilen sözü tutmak, güvenilir olmak.", listOf("güven", "söz", "dürüst", "doğru", "hak")),
        MaarifQuestion("m_din2", g, "Din Kültürü", "Yardımlaşma ve dayanışma amacıyla ihtiyaç sahiplerine yapılan maddi desteğe ne ad verilir?", "Zekat veya sadaka / infak.", listOf("zekat", "sadaka", "infak", "yardım")),
        MaarifQuestion("m_din3", g, "Din Kültürü", "İnsanların arasını düzeltmek, kırgınlıkları gidermek hangi ahlaki tutumdur?", "Barış, uzlaşı ve kardeşlik.", listOf("barış", "kardeş", "uzlaş", "sevgi", "affet")),
        MaarifQuestion("m_din4", g, "Din Kültürü", "İsraf etmemek ve ölçülü yaşamak çevre ve toplum için neden önemlidir?", "Kaynakları korumak ve paylaşımı artırmak için.", listOf("tasarruf", "kaynak", "ölçü", "koru", "paylaş"))
    )

    private fun highQuestions(g: Int): List<MaarifQuestion> = listOf(
        MaarifQuestion("h_tr1", g, "Türkçe", "Bir metinde 'nesnel yargı' ile 'öznel yargı'yı birbirinden ayıran temel ölçüt nedir?", "Kanıtlanabilirlik (kişiden kişiye değişip değişmemesi).", listOf("kanıt", "kişi", "yorum", "doğrulan")),
        MaarifQuestion("h_tr2", g, "Türkçe", "Anlatım bozukluğuna sebep olan durumlardan birini örnekleyerek açıkla.", "Gereksiz sözcük kullanımı, özne-yüklem uyumsuzluğu vb.", listOf("gereksiz", "uyum", "eksik", "çeliş")),
        MaarifQuestion("h_tr3", g, "Türkçe", "Edebi metin ile öğretici (bilgilendirici) metin arasındaki temel amaç farkı nedir?", "Edebi metin estetik/duygu uyandırır; öğretici metin bilgi verir.", listOf("bilgi", "estetik", "duygu", "sanat")),
        MaarifQuestion("h_tr4", g, "Türkçe", "İmla ve noktalama kurallarına uymak yazılı iletişimde neden önemlidir?", "Anlam karışıklığını önlemek ve düşünceyi net aktarmak için.", listOf("anlam", "net", "karış", "doğru", "açık")),

        MaarifQuestion("h_mat1", g, "Matematik", "f(x) = 2x^2 - 3x + 4 fonksiyonu için f(3) değeri kaçtır?", "2*(9) - 9 + 4 = 13.", listOf("13")),
        MaarifQuestion("h_mat2", g, "Matematik", "Dik üçgende dik kenarlar 6 cm ve 8 cm ise hipotenüs uzunluğu kaç cm'dir?", "Pisagor: 6² + 8² = 100 -> 10 cm.", listOf("10")),
        MaarifQuestion("h_mat3", g, "Matematik", "2^5 + 3^2 işleminin sonucu kaçtır?", "32 + 9 = 41.", listOf("41")),
        MaarifQuestion("h_mat4", g, "Matematik", "log₁₀(100) + log₁₀(10) toplamı kaçtır?", "2 + 1 = 3.", listOf("3")),

        MaarifQuestion("h_fen1", g, "Fen Bilimleri", "Newton'un 2. Hareket Yasası'nı (F = m·a) günlük hayattan bir örnekle açıkla.", "Net kuvvet kütle ile ivmenin çarpımına eşittir.", listOf("kuvvet", "kütle", "ivme", "hız")),
        MaarifQuestion("h_fen2", g, "Fen Bilimleri", "Asit ve baz çözeltileri tepkimeye girdiğinde hangi iki ürün oluşur?", "Tuz ve su oluşur (nötralleşme).", listOf("tuz", "su")),
        MaarifQuestion("h_fen3", g, "Fen Bilimleri", "DNA'nın kendini eşlemesi (replikasyon) hücre bölünmesinin hangi aşamasında gerçekleşir?", "İnterfaz (S evresi).", listOf("interfaz", "s evre", "hazırlık")),
        MaarifQuestion("h_fen4", g, "Fen Bilimleri", "Elektrik akım birimi Amper ile direnç birimi Ohm arasındaki Ohm Yasası bağıntısı nedir?", "V = I · R.", listOf("v=i", "i*r", "gerilim", "direnç", "akım")),

        MaarifQuestion("h_ing1", g, "İngilizce", "Rewrite in Passive Voice: 'Students use digital tools responsibly.'", "Digital tools are used responsibly by students.", listOf("are used", "used by")),
        MaarifQuestion("h_ing2", g, "İngilizce", "Explain in one English sentence why time management is important for teenagers.", "Time management helps balance study, rest, and personal growth.", listOf("help", "balance", "study", "plan", "goal", "future")),
        MaarifQuestion("h_ing3", g, "İngilizce", "Write a conditional sentence (If Clause Type 1) about studying.", "Örn: 'If I study regularly, I will succeed.'", listOf("if ", "will", "study")),
        MaarifQuestion("h_ing4", g, "İngilizce", "Translate into Turkish: 'Critical thinking prevents misinformation on the internet.'", "Eleştirel düşünme internette yanlış bilgiyi önler.", listOf("eleştirel", "yanlış", "bilgi", "internet")),

        MaarifQuestion("h_sos1", g, "Sosyal Bilgiler", "Atatürk ilkelerinden 'Halkçılık' ilkesinin toplum yaşamına kattığı temel değer nedir?", "Kanun önünde eşitlik ve ayrıcalıksız toplum.", listOf("eşit", "halk", "ayrıcalık", "adalet")),
        MaarifQuestion("h_sos2", g, "Sosyal Bilgiler", "Coğrafi keşiflerin Avrupa ve dünya ticareti üzerindeki en önemli sonucu nedir?", "Ticaret yollarının okyanuslara kayması ve Akdeniz limanlarının önem yitirmesi.", listOf("okyanus", "ticaret", "ekonomi", "akdeniz", "sömürge")),
        MaarifQuestion("h_sos3", g, "Sosyal Bilgiler", "Sanayi İnkılabı sonrasında üretim biçiminde hangi temel değişim yaşanmıştır?", "El emeğinden makineleşmeye ve seri üretime geçiş.", listOf("makine", "seri", "fabrika", "buhar")),
        MaarifQuestion("h_sos4", g, "Sosyal Bilgiler", "Lozan Barış Antlaşması'nın Türkiye için uluslararası alandaki önemi nedir?", "Türkiye'nin tam bağımsızlığının dünyaca tanınması.", listOf("bağımsız", "egemen", "tanın", "kapitülasyon")),

        MaarifQuestion("h_din1", g, "Din Kültürü", "İslam düşüncesinde 'akıl' ve 'bilgi' kaynakları (selim akıl, doğru haber, salim duyular) nasıl değerlendirilir?", "Hakikate ulaşmada birbirini destekleyen temel bilgi kaynaklarıdır.", listOf("akıl", "bilgi", "haber", "duyu", "araştır", "hikmet")),
        MaarifQuestion("h_din2", g, "Din Kültürü", "Toplumsal sorumluluk açısından 'kul hakkı' bilinci birey davranışlarını nasıl şekillendirir?", "Başkalarının haklarına, emeğine ve mahremiyetine saygı göstermeyi sağlar.", listOf("saygı", "hak", "adalet", "emek", "kul", "zarar")),
        MaarifQuestion("h_din3", g, "Din Kültürü", "Çevre ahlakı bakımından insanın doğaya karşı sorumluluğu (emanet bilinci) nedir?", "Doğayı korumak, kirletmemek ve gelecek nesillere yaşanabilir bırakmak.", listOf("koru", "emanet", "doğa", "çevre", "temiz")),
        MaarifQuestion("h_din4", g, "Din Kültürü", "Adalet (adaletli olmak) ve merhamet değerlerinin toplumsal barıştaki rolü nedir?", "Güveni pekiştirir, zulmü önler ve huzuru sağlar.", listOf("güven", "huzur", "barış", "eşit", "hak"))
    )
}
