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
- **Çift Yönlü Senkron & LWW:** Veli ve çocuk işlemleri `updatedAt` UTC zaman damgasıyla Last-Write-Wins kuralına göre senkronlanır; sunucu odası (`room.childProfiles`, `licenseStore.familyLicenses`) yeni bağlanan veli/çocuğa tam state gönderir.
- **Lisans & Dağıtım:** `applicationId = "com.yazili.cocuktakip"` ve `/download/kalkanrehber.apk` yolu korunur; R8 küçültmesi (`isMinifyEnabled = true`, `isShrinkResources = true`) açık kalır.
- **Otomatik GitHub & HF Spaces Dağıtımı:**
  1. Sunucu veya vitrin dosyalarında (`server/server.js`, `server/version.json`, `app.py`, `requirements.txt`) değişiklik yapıldığında `.\scripts\push_hf.ps1` (`git push hf ... --force`) ile Hugging Face Spaces sunucusunu da otomatik güncelle (kök `HEAD` içinde `.ttf`/`.png` olduğu için HF doğrudan tam repo push'unu Xet binary hatasıyla reddeder).
  2. Android tarafında yeni sürüm hazırlandığında `versionCode` + `versionName` güncelleyip `git push origin HEAD:main` ile GitHub Actions APK derlemesini tetikle.

## 3. Otonom 4'lü Rol Denetim Döngüsü (Loop)
Her kod değişikliği sonrası derleme ve yayından önce sırayla doğrulanır:
1. **DÖNGÜ 1 — Kıdemli Sistem Mimarı:** Sunucu `node server/test_server.js` + Android `GuardianCoreTest` + `compileReleaseKotlin` hatasız geçer; R8 ve bellek sınırları korunur.
2. **DÖNGÜ 2 — Türkçe Dil Bilimci & UI/UX Tasarımcısı:** Metinler net, kesilmesiz ve sade Türkçedir; küçük ekranlarda taşma olmaz.
3. **DÖNGÜ 3 — Veli (Anne & Baba) Denetçisi:** Eklenen 2. veli ve çocuklar panelde görünür, QR aile kodu bozulmaz, ilk açılışta günlük/haftalık plan okunur, IBAN/kart/hediye ödeme adımları çalışır.
4. **DÖNGÜ 4 — Çocuk / Öğrenci Denetçisi:** Güç tuşu engellenmez, günlük/haftalık plan görünür, aile lisansı onaylandığında çocuk cihazı kod girmeye gerek kalmadan otomatik açılır.
