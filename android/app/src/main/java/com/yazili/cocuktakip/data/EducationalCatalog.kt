package com.yazili.cocuktakip.data

import com.yazili.cocuktakip.model.AgeGroup
import com.yazili.cocuktakip.model.EduCategory
import com.yazili.cocuktakip.model.EduPortalSite

/**
 * Benzer gelişmiş ebeveyn uygulamalarından (Google Family Link, Qustodio, Kaspersky Safe Kids)
 * esinlenerek hazırlanmış yaş grubuna özel, çocuğun akademik ve bilişsel gelişimine katkı sağlayan
 * güvenli eğitim portalları kataloğu.
 */
object EducationalCatalog {

    val allSites: List<EduPortalSite> = listOf(
        EduPortalSite(
            id = "mebi",
            title = "MEBİ (MEB Bireysel Öğrenme)",
            url = "https://mebi.eba.gov.tr",
            domain = "mebi.eba.gov.tr",
            category = EduCategory.SCHOOL,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Türkiye Yüzyılı Maarif Modeli ile bireyselleştirilmiş dijital öğrenme ve deneme platformu.",
            badge = "MEBİ Resmi",
            bonusStars = 10
        ),
        EduPortalSite(
            id = "eba",
            title = "MEB EBA (Eğitim Bilişim Ağı)",
            url = "https://www.eba.gov.tr",
            domain = "eba.gov.tr",
            category = EduCategory.SCHOOL,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Millî Eğitim Bakanlığı müfredatına uygun ders videoları, konu özetleri ve testler.",
            badge = "MEB Resmi",
            bonusStars = 8
        ),
        EduPortalSite(
            id = "derslig",
            title = "Derslig Akıllı Öğrenme",
            url = "https://www.derslig.com",
            domain = "derslig.com",
            category = EduCategory.SCHOOL,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "İnteraktif konu anlatımları, interaktif testler ve yapay zeka destekli eksiklik analizi.",
            badge = "Dijital Okul",
            bonusStars = 8
        ),
        EduPortalSite(
            id = "okulakademi",
            title = "Okul Akademi",
            url = "https://www.okulakademi.com",
            domain = "okulakademi.com",
            category = EduCategory.SCHOOL,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14),
            description = "İlkokul ve ortaokul düzeyinde ders tekrar etkinlikleri ve kazanım testleri.",
            badge = "Akademi",
            bonusStars = 7
        ),
        EduPortalSite(
            id = "ogm_materyal",
            title = "OGM Materyal & Etkileşimli Kitaplar",
            url = "https://ogmmateryal.eba.gov.tr",
            domain = "ogmmateryal.eba.gov.tr",
            category = EduCategory.SCHOOL,
            ageGroups = listOf(AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Etkileşimli soru bankaları, LGS/YKS hazırlık testleri ve sanal deney simülasyonları.",
            badge = "Sınav Destek",
            bonusStars = 8
        ),
        EduPortalSite(
            id = "khan_tr",
            title = "Khan Academy Türkçe",
            url = "https://tr.khanacademy.org",
            domain = "tr.khanacademy.org",
            category = EduCategory.SCHOOL,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Matematik, Fen Bilimleri, Tarih ve Kodlama alanında ücretsiz, reklamsız adım adım dersler.",
            badge = "Reklamsız",
            bonusStars = 10
        ),
        EduPortalSite(
            id = "bilim_genc",
            title = "TÜBİTAK Bilim Genç",
            url = "https://bilimgenc.tubitak.gov.tr",
            domain = "bilimgenc.tubitak.gov.tr",
            category = EduCategory.SCIENCE,
            ageGroups = listOf(AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Gençler için güncel bilim makaleleri, uzay, doğa deneyleri ve bilim söyleşileri.",
            badge = "TÜBİTAK",
            bonusStars = 7
        ),
        EduPortalSite(
            id = "bilim_cocuk",
            title = "TÜBİTAK Bilim Çocuk",
            url = "https://bilimcocuk.tubitak.gov.tr",
            domain = "bilimcocuk.tubitak.gov.tr",
            category = EduCategory.SCIENCE,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10),
            description = "İlkokul düzeyinde eğlenceli bilim etkinlikleri, keşif kartları ve doğa oyunları.",
            badge = "İlkokul Bilim",
            bonusStars = 7
        ),
        EduPortalSite(
            id = "scratch",
            title = "Scratch (MIT Kodlama Atölyesi)",
            url = "https://scratch.mit.edu",
            domain = "scratch.mit.edu",
            category = EduCategory.CODING,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14),
            description = "Blok tabanlı kodlama ile kendi oyunlarını ve animasyonlarını tasarlayarak algoritmik düşünme geliştirir.",
            badge = "MIT Kodlama",
            bonusStars = 10
        ),
        EduPortalSite(
            id = "code_org",
            title = "Code.org Kodlama Saatleri",
            url = "https://studio.code.org/courses",
            domain = "code.org",
            category = EduCategory.CODING,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Oyunlaştırılmış bilgisayar bilimi görevleri ile problem çözme ve yazılım temelleri.",
            badge = "Algoritma",
            bonusStars = 9
        ),
        EduPortalSite(
            id = "geogebra",
            title = "GeoGebra Etkileşimli Matematik",
            url = "https://www.geogebra.org",
            domain = "geogebra.org",
            category = EduCategory.CREATIVITY,
            ageGroups = listOf(AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Geometri, cebir ve fonksiyonları görselleştirerek matematiği somutlaştıran etkileşimli laboratuvar.",
            badge = "Görsel Mat",
            bonusStars = 7
        ),
        EduPortalSite(
            id = "trt_cocuk",
            title = "TRT Çocuk Güvenli Dünya",
            url = "https://www.trtcocuk.net.tr",
            domain = "trtcocuk.net.tr",
            category = EduCategory.LANGUAGE,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10),
            description = "Pedagojik onaylı zeka oyunları, okuma kitaplığı ve Türkçe gelişim içerikleri.",
            badge = "Pedagojik Onay",
            bonusStars = 5
        ),
        EduPortalSite(
            id = "chesskid",
            title = "ChessKid (Güvenli Satranç)",
            url = "https://www.chesskid.com",
            domain = "chesskid.com",
            category = EduCategory.CREATIVITY,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14),
            description = "Reklamsız ve sohbet korumalı satranç bulmacaları ile strateji ve odaklanma gelişimi.",
            badge = "Strateji",
            bonusStars = 8
        ),
        EduPortalSite(
            id = "duolingo",
            title = "Duolingo Yabancı Dil",
            url = "https://tr.duolingo.com",
            domain = "duolingo.com",
            category = EduCategory.LANGUAGE,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14, AgeGroup.TEEN_15_17),
            description = "Günlük 10 dakikalık oyunlaştırılmış pratiklerle İngilizce kelime ve dinleme becerisi.",
            badge = "İngilizce",
            bonusStars = 6
        ),
        EduPortalSite(
            id = "nasa_kids",
            title = "NASA Space Place & Uzay Keşfi",
            url = "https://spaceplace.nasa.gov",
            domain = "spaceplace.nasa.gov",
            category = EduCategory.SCIENCE,
            ageGroups = listOf(AgeGroup.PRIMARY_7_10, AgeGroup.MIDDLE_11_14),
            description = "Gezegenler, uydular ve uzay bilimleri hakkında etkileşimli görsel içerikler.",
            badge = "Uzay Bilimi",
            bonusStars = 6
        )
    )

    fun forAgeGroup(ageGroup: AgeGroup): List<EduPortalSite> {
        return allSites.filter { ageGroup in it.ageGroups }
    }
}
