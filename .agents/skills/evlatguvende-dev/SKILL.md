---
name: evlatguvende-dev
description: EvlatGüvende geliştirme, minimum token/kota koruma, 8 GB RAM derleme ve 4'lü otonom rol denetim döngüsü (Loop) becerisi.
---

# EvlatGüvende Geliştirme ve Denetim Becerisi (Skill)

Bu beceri, proje içi geliştirme süreçlerinde `MEMORY.md`, `AGENTS.md`, `GEMINI.md` ve `PROGRESS.md` ile uyumlu olarak **en az token tüketimi** ve **yüksek kalite** sağlar.

## 1. Minimum Token & Donanım Kuralları
- **Geniş tarama yok:** Tüm projeyi baştan sona okuma; önce `MEMORY.md` kontrol et, ardından yalnızca ilgili çekirdek dosyalara ve hedeflenmiş satır aralıklarına odaklan:
  - `android/app/src/main/java/com/yazili/cocuktakip/data/GuardianRepository.kt`
  - `android/app/src/main/java/com/yazili/cocuktakip/ui/setup/SetupAndPairingScreen.kt`
  - `android/app/src/main/java/com/yazili/cocuktakip/ui/parent/ParentDashboardScreen.kt` & `ParentLocationAndAppsPanels.kt`
  - `android/app/src/main/java/com/yazili/cocuktakip/ui/child/ChildDashboardScreen.kt`
  - `android/app/src/main/java/com/yazili/cocuktakip/ui/license/LicenseGateScreen.kt` & `util/LicenseGenerator.kt`
  - `server/server.js` & `server/test_server.js`
- **Paralel işlem:** Bağımsız dosya okuma ve düzenleme adımlarını tek turda toplu yap.
- **8 GB RAM Gradle Kuralı:** Android derleme/test komutlarında daima `--no-daemon "-Dorg.gradle.jvmargs=-Xmx2048m -XX:MaxMetaspaceSize=512m"` kullan.

## 2. Çekirdek Mimari Kurallar
- **QR & Aile Kodu Bütünlüğü:** Karekoddan okunan `familyCode` (`rememberSaveable` + QR kilidi ile) kesinlikle cihazın rastgele koduyla ezilmez; sunucuya ve diğer cihazlara birebir işlenir.
- **Derleme Doğrulama Kapısı (Pre-Announce Gate):** GitHub Releases'ta yeni yapıya ait APK (`EvlatGuvende-b<versionCode>.apk`) gerçekten 200 OK olarak yayınlanmadan sunucu yeni sürümü cihazlara duyurmaz; böylece "derleme hazırlanıyor / cihazdaki sürümle aynı" hatası oluşmaz.
- **Cihaz İzolasyonu & Bağlam Kalıcılığı:** Tüm veli komutları (`SAYAÇ`, `KİLİTLE`, `AÇ`, `+15 dk`, `DERS MODU`, `UYGULAMA`) yalnızca aktif `selectedDeviceId` hedefine uygulanır; sekme geçişinde seçili çocuk/cihaz sıfırlanmaz.
- **Çift Yönlü Senkron & LWW:** Veli ve çocuk işlemleri `updatedAt` UTC zaman damgasıyla Last-Write-Wins kuralına göre senkronlanır; sunucu odası (`room.childProfiles`, `licenseStore.familyLicenses`) yeni bağlanan veli/çocuğa tam state gönderir.
- **Lisans & Dağıtım:** `applicationId = "com.yazili.cocuktakip"` ve `/download/kalkanrehber.apk` yolu korunur; R8 küçültmesi (`isMinifyEnabled = true`, `isShrinkResources = true`) açık kalır.
- **Otomatik GitHub & HF Spaces Dağıtımı & Tanıtım Sayfası:**
  1. Hugging Face Spaces güncellemeleri her zaman `.\deploy-hf.ps1` komutuyla gönderilir (asla `git push hf HEAD:main` ile `android/` ikili dosyaları gönderilmez).
  2. Köklü özellik veya arayüz değişikliklerinde kullanıcı onayı kalıcı olarak mevcuttur: `server/server.js` içindeki Hugging Face tanıtım sayfası (`renderLandingPage`, `/install`, `/privacy`) her zaman yeni yapıya göre güncellenir.
  3. Android tarafında yeni sürüm hazırlandığında önce `git push origin HEAD:main` ile GitHub Actions derlemesi (`EvlatGuvende-b<versionCode>.apk`) başlatılır; `deploy-hf.ps1` sonrası sunucu doğrulama kapısı Release hazır olmadan erken bildirim atmaz.

## 3. Otonom 5'li Rol Denetim Döngüsü (Loop)
Her kod değişikliği sonrası derleme ve yayından önce sırayla doğrulanır:
1. **DÖNGÜ 1 — Kıdemli Sistem Mimarı:** Sunucu `node server/test_server.js` + Android `GuardianCoreTest` + `compileStoreReleaseKotlin` + `assembleDirectRelease` ayrı, bellek korumalı adımlarla hatasız geçer.
2. **DÖNGÜ 2 — Türkçe Dil Bilimci & UI/UX Tasarımcısı:** Metinler net, kesilmesiz ve sade Türkçedir; küçük ekranlarda taşma olmaz; Veli vitrini yalnızca aktif özellikleri yansıtır.
3. **DÖNGÜ 3 — Veli (Anne & Baba) Denetçisi:** Eklenen 2. veli ve çocuklar panelde görünür, sekme değişiminde seçili çocuk/cihaz korunur, aktif işlem + "Ne Yapılmalı?" açıklaması tüm velilerde görünür.
4. **DÖNGÜ 4 — Çocuk / Öğrenci Denetçisi:** Güç tuşu engellenmez, yalnızca seçili cihazın sayacı işler ve süre bitince sadece o cihaz kilitlenir, SOS sesli mesaj + 180 sn spam kilidi çalışır.
5. **DÖNGÜ 5 — Kullanım Kolaylığı & OTA Kapısı Denetçisi:** Saniyelik canlı geri sayım akıcıdır; APK Release hazır olmadan cihazlara sahte güncelleme açılmaz.
