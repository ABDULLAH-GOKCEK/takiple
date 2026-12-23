---
title: Evlatguvende
emoji: 🛡️
colorFrom: blue
colorTo: green
sdk: gradio
app_file: app.py
app_port: 7860
pinned: false
---

# EvlatGüvende (v1.0.0 — Final Production Release) — Akıllı Ebeveyn Koruma ve Eğitim Rehberi

**EvlatGüvende** (`versionCode: 19`, `versionName: "1.0.0"`), Android cihazlar için geliştirilmiş çift modlu (tek APK içerisinde **Veli Modu** ve **Çocuk Modu**) bir aile güvenliği, ekran dengesi, akıllı eğitim yönlendirmesi ve iletişim uygulamasıdır. *(Paket adı `com.yazili.cocuktakip` ve OTA yolu `/download/kalkanrehber.apk` korunmuştur.)*

## v1.0.0 (Final Release) Öne Çıkan Yenilikler
1. **Akıllı Eğitim Yönlendirmesi & 30 Dk Otomatik / Veli Onaylı Görev Sistemi:** Oyun, Sosyal Medya, YouTube veya tarayıcı kullanımı velinin belirlediği denge eşiğini aştığında cihaz körü körüne kilitlenmek yerine **Eğitim / Görev Yönlendirme Ekranı** açılır. Velinin seçtiği dijital platformlarda (**MEBİ, EBA, Derslig, Okul Akademi**, yüklü eğitim uygulamaları veya özel `https://...` web linki) **30 dakika** çalışma doğrulanınca kilit otomatik kalkar; *Kitap okuma, Ders çalışma, Sınava hazırlanma, Ev işlerine yardım, Zeka oyunu* gibi fiziksel görevlerde ise **"Görevi Onayla / Ekranı Aç"** butonuyla ekran açılır.
2. **Üst Kartta Tıklanabilir Canlı Konum:** Veli panelindeki çocuk kartı üst konum rozetine dokunulduğunda doğrudan `geo:` intent ile Google Haritalar/Haritam açılır (harici uygulama yoksa uygulama içi rota haritasına kaydırır).
3. **Ödev Tarayıcı API Kayıt Onarımı & Google AI (Lens) Modu:** API anahtarı (`Gemini` / `OpenRouter`) yapıştırıldığında sağlayıcı otomatik tanınıp kalıcı kaydedilir; ayrıca anahtarsız **Google AI (Lens) ile Çek & Çöz** seçeneği ile soru fotoğrafı doğrudan Google Lens'e gönderilebilir.
4. **Kids360 & Findmykids İlhamlı Kart Odaklı Veli Arayüzü + Tam Kilit Güvenliği:** İlk açılışta `+5 Dk`, Kilitle/Aç, Canlı Sayaç, Seslen/Süper Sinyal ve Konum erişimli çocuk kartları; fiziksel güç menüsü (`Power Dialog`) asla engellenmez, internet yokken yerel PIN + 6 haneli Çevrimdışı Kurtarma Kodu kilidi 1 saniyede açar.
5. **Çift Yönlü Ebeveyn Senkronu (`updatedAt` LWW) & Ortak Base64 Profil Görselleri:** Anne, Baba ve Çocuk avatarları tüm cihazlarda eşzamanlı güncellenir; diğer veli eylemleri anlık bildirim olarak düşer.

## v3.3.0 Yenilikleri (özet)
1. **Tam veri izolasyonu:** `childId` + `deviceId` bileşik eşleşmesi; **ALL yayını yok**. Her çocuk+cihaz için bağımsız kalan saniye, kilit, yıldız ve süre ayarları (istemci + sunucu `resolveTargetChildren`); 2 çocuk × 2 cihaz testi `test_server.js` içinde.
2. **Günün Ayeti:** Amiri Kur'an fontu (`res/font/amiri_quran.ttf` + bold + regular), Türkçe meal, hafız seçimi (4 edition slug'ı gerçek audio URL'sini değiştirir) ve `MediaPlayer` konumuna bağlı kelime vurgu takibi.
3. **Günün Özlü Sözü:** Günlük dönen özlü söz kartı.
4. **Sınıf bazlı Maarif soruları:** 1-12. sınıf kademeleri; Türkçe, Matematik, Fen Bilimleri, Sosyal Bilgiler, Din Kültürü, İngilizce — MEB/Maarif yazılıya hazırlık havuzu.
5. **Sürüm:** `versionCode 11 / versionName 3.3.0`; paket adı ve OTA yolları korundu.

## v3.2.0 Yenilikleri (özet)
1. **Canlı geri sayım:** Snapshot'ta saniyelik kalan süre; veli kartında `sa/dk/sn` akışı.
2. **Veli rolü:** Kurulumda zorunlu Anne/Baba/Vasi seçimi; profilden sonradan değiştirilebilir.
3. **İlk açılış kilidi + döngü koruması:** Sabah ilk açılışta tam ekran Maarif+Okuma kilidi; "Ana Ekrana Dön" redirect döngüsü flag/cooldown ile kırıldı.
4. **Soru havuzu:** MEB/MEBİ tarzı, ders başına 8 açık uçlu + kademe başına 8 okuma parçası.
5. **Watchdog:** AlarmManager 60 sn + FGS + UsageStats güvencesi.
6. **Ödev tarayıcı:** ML Kit OCR + opsiyonel bulut LLM (Gemini Flash/OpenRouter, kullanıcı anahtarı).
7. **Profil/cihaz:** Girişte görsel çocuk seçim ekranı, avatar (emoji/galeri/kamera), cihaza özel panel (Telefon/Tablet ikonları).
8. **Tek kumanda:** Anne+Baba komutları `seq` ile anında senkron.
9. **Günün Sözü/Ayeti:** Her gün değişen kartlar; ayette hafız sesi (CDN) + kelime vurgu takibi.
10. **Gerçek çevrimiçi:** Heartbeat damgası + sunucu zombi soket temizliği (90 sn).

## Öne Çıkan Özellikler

1. **Saat, Ekran Süresi ve Anında Cihaz Kilitleme / Kapatma**
   - Günlük toplam ekran süresi limiti ve kalan süre takibi
   - Otomatik **Uyku Saati** (tam kilit) ve **Ders Modu** (yalnızca eğitim uygulamaları ve onaylı eğitim siteleri açık)
   - Velinin tek dokunuşla cihazı kilitlemesi (`OverlayLockManager`) veya `DevicePolicyManager.lockNow()` ile ekranı anında kapatması
2. **Konum Takibi & Güvenli Bölgeler (Geofencing)**
   - GPS/Ağ tabanlı konum güncellemesi ve haritada görüntüleme
   - Ev, Okul vb. Güvenli Alan yarıçapı dışına çıkıldığında veliye anlık bildirim
   - **Acil çağrı konum tıklanabilirliği:** Veli konumunu çocuk cihazıyla paylaştığında (`PARENT_LOCATION`), çocuk ekranında "🆘 Acil Çağrı Geldi" kartı belirir; **"Konumu Haritada Aç"** butonu `geo:lat,lon?q=...` intent'i ile aksiyonu Google Haritalar/Haritam'da açar. Veli tarafındaki mevcut risk uyarısı kartları da tıklanabilir harita önizlemesi sunar.
   - **TTS tamamlandı bildirimi:** Veli sesli mesajı (TTS) çocuk cihazında çalınıp bittiğinde (`UtteranceProgressListener.onDone`) çocuk "🔊 Sesli Mesaj Çalındı" local bildirimi alır.
3. **Uygulama Engelleme ve Açma**
   - Çocuk cihazındaki yüklü uygulamaları otomatik listeleme, tek tıkla engelleme/açma ve uygulama başına günlük dakika limiti koyma
   - `UsageStatsManager` + `AccessibilityService` ile anlık uygulama engelleme
4. **Web İçerik Engelleme (Yerel VPN DNS Filtresi + Güvenli Tarayıcı)**
   - `GuardianVpnService` (10.0.0.1 yerel DNS tüneli) ile yetişkin (+18), bahis/kumar, şiddet ve veli kara listesindeki alan adlarını cihaz genelinde engelleme, temiz sorguları Cloudflare Family Safe (`1.1.1.3`) üzerinden çözme
5. **Aktivite Detayları ve Sıkıntılı İçerik / Konuşma Anlık Bildirimi**
   - Tarayıcı ziyaretleri, video başlıkları (`GuardianAccessibilityService`) ve mesajlaşma bildirimleri (`GuardianNotificationService`) cihaz içinde Türkçe/İngilizce risk sözlüğü (`RiskAnalyzer`) ile taranır
   - Siber zorbalık, tehdit, kendine zarar, +18 içerik veya yabancı ile buluşma gibi sıkıntılı ifadelerde veliye anlık yüksek öncelikli uyarı bildirimi gönderilir
6. **Veliye Anlık Sesli Ulaşım (Canlı İnterkom & Sesli Duyuru)**
   - Veli istediği an çocuk cihazının hoparlöründen canlı sesli bağlantı (`GuardianVoiceService` + PCM ses akışı) kurabilir veya yazdığı mesajı çocuğun cihazında Türkçe sesle okutabilir (TTS)
7. **Ödül Sistemi**
   - Günlük görev tamamlama ve eğitim portallarında çalışma ile yıldız (`⭐`) kazanma
   - Velinin anlık yıldız/ekstra süre göndermesi veya çocuğun ödül mağazasından talep edip velinin onaylaması
8. **Benzer Uygulamalardan İlham Alan Çocuk Gelişim & Eğitim Portalları**
   - Google Family Link, Qustodio ve Bark yaklaşımları birleştirilerek yaş grubuna özel güvenli eğitim siteleri (MEB EBA, OGM Materyal, Khan Academy Türkçe, TÜBİTAK Bilim Genç/Çocuk, Scratch, Code.org, GeoGebra, TRT Çocuk, Duolingo, ChessKid, NASA Space Place) doğrudan uygulama içi **Güvenli Tarayıcı**da sunulur.

## Kurulum ve Çalıştırma

### 1. İki Cihaz Arası Haberleşme Sunucusu (`server/`)
Harici kurulum gerektirmeden saf Node.js ile çalışır:
```bash
cd server
npm start
# Testleri çalıştırmak için:
npm test
```
Sunucu varsayılan olarak `8765` portunda çalışır. Aynı Wi-Fi ağındaki cihazlarda Veli ve Çocuk uygulamalarına bilgisayarınızın yerel IP adresini (`ws://192.168.x.x:8765`) girin veya tek cihazda denemek için **Demo / Çevrimdışı Test Modu**nu açık bırakın.

### 2. Android APK Derleme (`android/`)
```bash
cd android
./gradlew.bat testDebugUnitTest assembleDebug
```
Üretilen APK dosyası: `android/app/build/outputs/apk/debug/app-debug.apk`
