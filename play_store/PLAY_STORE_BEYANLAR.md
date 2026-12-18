# KalkanRehber — Google Play Console Yayın ve İzin Beyan Kılavuzu

Bu dosya, [KalkanRehber-Release.aab](file:///d:/YAZILI-HAZIRLIK/CocukTakipApp/KalkanRehber-Release.aab) dosyasını Google Play Console’a yüklerken dolduracağınız **Mağaza Sayfası**, **Veri Güvenliği (Data Safety)** ve **Hassas İzin Beyanları** için hazır metinleri içerir.

---

## 1. Mağaza Sayfası Metinleri (Store Listing)

- **Uygulama Adı (30 karakter):** `KalkanRehber: Çocuk Güvenlik`
- **Kısa Açıklama (80 karakter):** `Ebeveyn denetimi, güvenli internet, anlık risk uyarısı, sesli iletişim ve eğitim`
- **Tam Açıklama:**
  > KalkanRehber, çocuğunuzun dijital dünyadaki güvenliğini sağlarken onu gelişimine katkı sunan eğitici kaynaklara yönlendiren kapsamlı bir ebeveyn kontrol ve rehberlik uygulamasıdır.
  >
  > **Öne Çıkan Özellikler:**
  > - **Ekran Süresi & Otomatik Kilit:** Günlük süre sınırları, Uyku Saati ve yalnızca eğitim sitelerini/uygulamalarını açık tutan Ders Modu.
  > - **Anında Cihaz Kilitleme & Ekran Kapatma:** Tek dokunuşla cihazı kilitleme ve koruma.
  > - **Konum & Güvenli Bölgeler (Geofencing):** Canlı konum görüntüleme ve Ev/Okul dışı uyarıları.
  > - **Uygulama & Web İçerik Filtresi:** Uygulama engelleme, dakika sınırı ve yerel VPN DNS filtresi ile +18/kumar/şiddet sitelerini engelleme.
  > - **Sıkıntılı İçerik & Konuşma Anlık Uyarısı:** Zararlı site, video başlığı veya mesaj bildirimlerindeki riskli içeriklerde veliye anlık bildirim.
  > - **Veli Canlı Sesli İnterkom:** İstediğiniz an çocuğun cihazından sesli ulaşın veya sesli duyuru gönderin.
  > - **Ödüllü Eğitim Sistemi:** MEB EBA, Khan Academy Türkçe, TÜBİTAK Bilim Genç, Scratch ve Code.org gibi güvenli eğitim portallarında geçirilen her 30 dakika için otomatik +10 dk ekstra süre ödülü.
  > - **Günlük / Aylık / Yıllık Grafikler ve Çoklu Çocuk/Cihaz:** Birden fazla çocuk ve cihaz için kategori bazlı kullanım grafikleri.
  >
  > **Şeffaf İzin Bilgilendirmesi:** Bu uygulama ebeveyn kontrolü amacıyla Erişilebilirlik, VPN, Konum, Kullanım İstatistikleri, Bildirim Erişimi ve Cihaz Yöneticisi izinlerini yalnızca veli onayıyla kullanır.

---

## 2. Zorunlu Hassas İzin Beyanları (App Content → Sensitive Permissions)

### A) AccessibilityService Beyanı (`BIND_ACCESSIBILITY_SERVICE`)
- **Kategori:** Ebeveyn Kontrolü (Parental Control) — *(Not: `isAccessibilityTool` bayrağı işaretli DEĞİLDİR.)*
- **Play Console Açıklama Metni (İngilizce / Türkçe İnceleme Ekibi İçin):**
  > KalkanRehber is a dedicated parental control application. The AccessibilityService API is used exclusively after explicit parent activation and in-app prominent disclosure for three core parental supervision features:
  > 1. Detecting the active foreground app to enforce parent-configured app blocks and daily screen time limits.
  > 2. Detecting browser URLs and video titles on the child's device to block harmful websites and notify the parent of age-inappropriate content.
  > 3. Enforcing tamper protection (preventing the child from disabling Device Admin, Accessibility, or uninstalling KalkanRehber via Android Settings without Parent PIN approval).
  > The app does NOT log keystrokes, capture passwords, or modify user settings without parental authorization.
- **Gerekli Video Kanıtı:** 30–45 sn’lik ekran kaydında sırasıyla:
  1. Çocuk modunda bilgilendirme ve izin sihirbazı ekranını,
  2. Erişilebilirlik izninin verilmesini,
  3. Engellenen bir uygulamanın/kaldırma ekranının KalkanRehber kilit perdesiyle durdurulmasını gösterin ve liste dışı (Unlisted) YouTube linki olarak ekleyin.

### B) Yerel VPN Beyanı (`VpnService`)
- **Beyan Metni:**
  > KalkanRehber uses Android `VpnService` solely to create a local on-device DNS tunnel (`10.0.0.1`) for parental control web filtering. It intercepts DNS queries locally to block adult, gambling, violence, and parent-blacklisted domains, and forwards clean queries to Cloudflare Family Safe DNS (`1.1.1.3`). No user traffic is routed through a third-party commercial VPN server, and a persistent foreground notification is always displayed while active.

### C) Arka Plan Konum (`ACCESS_BACKGROUND_LOCATION`)
- **Beyan Metni:**
  > Background location is required on the child device so parents can monitor the child's current location and receive immediate geofence alerts if the child leaves parent-defined Safe Zones (e.g., Home or School), even when the app UI is not in the foreground.

### D) Tüm Paketleri Sorgulama (`QUERY_ALL_PACKAGES`)
- **Beyan Metni:**
  > `QUERY_ALL_PACKAGES` is required on the child device to list all installed applications so the parent can selectively block, allow, or assign daily minute limits to specific apps and categorize usage (Education, Games, Social Media) in reports.

---

## 3. Veri Güvenliği Formu (Data Safety) Önerilen Yanıtlar

- **Veri topluyor veya paylaşıyor mu?**
  - **Evet, veri topluyor** (yalnızca ebeveyn-çocuk cihaz eşleşmesi ve uygulama işlevselliği için).
  - **Üçüncü taraflarla veri paylaşımı:** **Hayır** (reklam veya analiz SDK’sı yok).
- **Veri türleri:**
  - *Konum (Approximate & Precise):* Uygulama işlevselliği (Güvenli Bölge & Veli Konum Takibi).
  - *Uygulama Etkinliği (Installed apps & in-app interactions):* Uygulama işlevselliği (Uygulama engelleme & zaman grafikleri).
  - *Ses (Voice/Audio):* Uygulama işlevselliği (Canlı veli-çocuk sesli interkom; sunucuda kalıcı depolanmaz).
- **Güvenlik uygulamaları:**
  - Bulut sunucunuzu `wss://` (TLS/SSL) arkasında yayınladıktan sonra **"Veriler aktarım sırasında şifreleniyor"** seçeneğini **Evet** işaretleyin.
  - Gizlilik politikası URL’si olarak `privacy-policy.html` dosyasını yayınladığınız HTTPS adresini girin.

---

## 4. Yayın Öncesi Son Kontrol Listesi

1. [ ] [server.js](file:///d:/YAZILI-HAZIRLIK/CocukTakipApp/server/server.js) bir bulut sunucuya kuruldu ve **SSL (`wss://` / `https://`)** aktif edildi.
2. [ ] [network_security_config.xml](file:///d:/YAZILI-HAZIRLIK/CocukTakipApp/android/app/src/main/res/xml/network_security_config.xml) mağaza yayını için `cleartextTrafficPermitted="false"` olarak güncellendi.
3. [ ] [privacy-policy.html](file:///d:/YAZILI-HAZIRLIK/CocukTakipApp/play_store/privacy-policy.html) içindeki e-posta/geliştirici alanları doldurulup HTTPS bir adreste yayınlandı.
4. [ ] [kalkanrehber-release.jks](file:///d:/YAZILI-HAZIRLIK/CocukTakipApp/android/kalkanrehber-release.jks) yedeklendi.
5. [ ] Play Console’da `KalkanRehber-Release.aab` yüklendi, izin videoları eklendi ve Kapalı Test (bireysel hesapsa 12 testçi / 14 gün) başlatıldı.
