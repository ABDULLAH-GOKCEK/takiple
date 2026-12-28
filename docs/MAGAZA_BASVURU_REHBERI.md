# EvlatGüvende v1.0.0 — Mağaza Başvuru & Play Protect İtiraz Rehberi

Bu rehber **Samsung Galaxy Store**, **Huawei AppGallery**, **Aptoide (Catappult)**, **Uptodown**, **Obtainium** ve **Google Play Protect İnceleme Formu** başvurularında doğrudan kopyala-yapıştır yapmak için hazırlanmıştır.

---

## 1. Hangi Mağazaya Hangi Dosya Yüklenmeli?

| Platform | Yüklenecek Dosya (`direct` / `store`) | Ücret | Otomatik Güncelleme | Not |
| :--- | :--- | :--- | :--- | :--- |
| **Samsung Galaxy Store** | `EvlatGuvende-Store-Release.apk` (veya `.aab`) | Ücretsiz | ✅ Evet | `REQUEST_INSTALL_PACKAGES` izni çıkarılmıştır (Store uyumlu). |
| **Huawei AppGallery** | `EvlatGuvende-Store-Release.aab` (veya Store `.apk`) | Ücretsiz | ✅ Evet | HMS & Android cihazlarda Play Protect uyarısı vermez. |
| **Aptoide / Catappult** | `EvlatGuvende-Release.apk` (Direct) | Ücretsiz | ✅ Evet | Hem Aptoide hem direkt OTA uyumludur. |
| **Uptodown Developers** | `EvlatGuvende-Release.apk` (Direct) | Ücretsiz | ✅ Evet | Uptodown uygulaması üzerinden otomatik güncellenir. |
| **Obtainium (GitHub Releases)** | `https://github.com/ABDULLAH-GOKCEK/takiple` | Ücretsiz | ✅ Evet | Kullanıcı `obtainium://` linkiyle ekleyip otomatik APK günceller. |

---

## 2. İmza Sertifikası & Teknik Kimlik Bilgileri

- **Paket Adı (`applicationId`):** `com.yazili.cocuktakip`
- **Sürüm Adı / Kodu:** `1.0.0` (`versionCode: 44`)
- **Gizlilik Politikası URL (KVKK + EN):** `https://gokcekag-evlatguvende.hf.space/privacy`
- **Resmi Web & İndirme Sayfası:** `https://gokcekag-evlatguvende.hf.space/`
- **Videolu Kılavuz:** `https://gokcekag-evlatguvende.hf.space/kilavuz`
- **İmza Sertifikası (`kalkanrehber-release.jks`):**
  - **SHA-1:** `C8:64:F4:DE:8A:E6:70:95:A3:1E:EC:F1:AA:2D:16:36:59:A1:C3:B8`
  - **SHA-256:** `85:5C:7F:40:E4:4C:7C:71:92:30:72:3B:57:C6:D3:E1:02:23:32:A1:3B:B8:AB:26:6B:31:B0:A0:CC:4B:DC:71`

---

## 3. Mağaza Görselleri (`docs/store-assets/`)

- **Uygulama İkonu:** `docs/store-assets/icon_512.png` (`512×512 PNG`)
- **Öne Çıkan Kapak (Feature Graphic):** `docs/store-assets/feature_1024x500.png` (`1024×500 PNG`)
- **Ekran Görüntüleri (1080×1920 PNG):** `screenshot_1.png` – `screenshot_6.png`

---

## 4. Kopyala-Yapıştır Mağaza Açıklamaları

### Türkçe Kısa Açıklama (80 karakter sınırı)
> Anne & baba tek kumanda: Ekran süresi, MEBİ/EBA ders kilidi ve canlı konum.

### Türkçe Uzun Açıklama
> **EvlatGüvende**, ailelerin çocuklarının dijital güvenliğini ve ders-ekran dengesini tek yerden yönetmesini sağlayan yerli ebeveyn kontrolü ve eğitim asistanıdır.
>
> **Öne Çıkan Özellikler:**
> - **Anne & Baba Tek Kumanda:** İki ebeveyn aynı anda çocuk cihazlarını senkron yönetebilir.
> - **Dinamik Veli Paneli:** Tek çocuktan çok çocuklu ailelere kadar telefon ekranına sığan net kontroller (+15 dk süre, Tek Tık Kilitle/Aç, Sayaç, Canlı Seslen).
> - **MEBİ / EBA 30 Dk Eğitim Kilidi:** Eğlence süresi dolduğunda cihazı boş kilitlemek yerine 30 dakikalık ders veya kitap okuma görevine yönlendirir.
> - **Uyku ve Okul Rutini:** Haftalık Pzt–Paz otomatik kilit ve okul saati programı.
> - **Canlı Konum & Güvenli Alan:** Harita takibi, Ev/Okul bölge giriş-çıkış uyarısı ve sessizde çalan Süper Sinyal.
> - **Şeffaf KVKK Koruması:** Reklamsızdır; çocuk veya veli verileri üçüncü kişilere satılmaz.

### English Description (For Galaxy Store / AppGallery / Aptoide Reviewers)
> **EvlatGüvende** is a dedicated family parental control and digital wellbeing companion designed for parents (Mom & Dad synchronized control) and children.
>
> **Key Capabilities:**
> - Synchronized multi-parent control for screen-time limits, sleep/school routines, and educational focus locks.
> - Per-app blocking, newly installed app protection, and daily/weekly category usage analytics.
> - Live family location sharing with Safe Zone (Home/School) alerts and an emergency SOS button.
> - Zero ads, zero third-party data selling. Full privacy policy: https://gokcekag-evlatguvende.hf.space/privacy

---

## 5. Mağaza İnceleme Ekibi İçin İzin & Test Beyanı (Review Notes)

> **Important Note for App Reviewers (AccessibilityService, Background Location & Device Admin):**
> 1. **Dual-Role App (Same Package):** Upon launch, choose **Veli (Parent)** to obtain a Family Code / QR, or choose **Çocuk (Child)** and enter/scan the Family Code. Demo PIN can be set to `1234` during setup.
> 2. **AccessibilityService (`GuardianAccessibilityService`):** Strictly used on the paired Child device (after explicit Prominent Disclosure & user checkbox consent) to block parent-restricted apps/websites during Study Mode/Bedtime and protect parental control settings with the Parent PIN. It is NEVER used for keylogging, password harvesting, or background audio recording.
> 3. **Background Location (`ACCESS_BACKGROUND_LOCATION`):** Strictly used on the paired Child device to show live location on the paired Parent's map and trigger Home/School Safe Zone alerts.
> 4. **Device Admin (`DevicePolicyManager`):** Optional parent-approved protection on the Child device to allow instant remote lock and prevent unauthorized uninstall without the Parent PIN.

---

## 6. Google Play Protect İtiraz / İnceleme Formu (Tanınmayan Uygulama Uyarısını Azaltma)

Tarayıcı/Uptodown/Aptoide APK kullanıcılarında Play Protect uyarısını azaltmak için imzalı `EvlatGuvende-Release.apk` dosyasını şu adresten Google Play Protect ekibine bildirin:
- **Başvuru URL:** `https://support.google.com/googleplay/android-developer/contact/protectappeals`
- **Gerekli Alanlar:**
  - Package Name: `com.yazili.cocuktakip`
  - Signing Certificate SHA-256: `85:5C:7F:40:E4:4C:7C:71:92:30:72:3B:57:C6:D3:E1:02:23:32:A1:3B:B8:AB:26:6B:31:B0:A0:CC:4B:DC:71`
  - APK Download URL: `https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-Release.apk`
  - Privacy Policy URL: `https://gokcekag-evlatguvende.hf.space/privacy`
