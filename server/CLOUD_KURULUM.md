# EvlatGüvende (v1.0.0 — Final Production Release) Bulut Sunucu (`wss://`) Rehberi

## Sürüm 1.1.0 (Otomatik Uyku & Okul Rutini — versionCode 24) Yenilikleri
- **Otomatik rutin:** `dailyRoutine` politikası hafta içi/hafta sonu uyku saatlerini, hafta içi okul saatini, `updatedAt` damgasını ve diğer veliye senkronu taşır.
- **Çocuk cihazı:** Yerel saat ve `Calendar.DAY_OF_WEEK` kontrolü internet olmadan uyku/okul modunu uygular. Uyku vaktinde kilit/TTS açılır; okul vaktinde eğitim ve iletişim dışındaki uygulamalar kısıtlanır.
- **Veli esnekliği:** Manuel kilit açma rutin esnetmesini o gün için geçici olarak devreye sokar.
- **Paket/OTA:** `applicationId = "com.yazili.cocuktakip"`, `versionCode: 24`, `versionName: "1.1.0"`, OTA yolu `/download/kalkanrehber.apk`.

Bu rehber, Veli ve Çocuk cihazlarının dünyanın her yerinden (Wi-Fi + 4.5G/5G mobil internet) haberleşebilmesi için [server.js](file:///d:/YAZILI-HAZIRLIK/CocukTakipApp/server/server.js) sunucusunu bulut adresinde çalıştırmayı ve yönetmeyi anlatır.

## Sürüm 1.0.0 (Final Release — versionCode 20) Yenilikleri
- **vC20 Bakım Güncellemesi:** Kilit ekranı odak/SOS tekrarları düzeltildi; cihaz başına geri sayım ve LWW kilit senkronizasyonu eklendi; uygulama kullanım grafikleri gerçek günlük ve haftalık kayıtlara bağlandı; Türkçe TTS ayarlandı.
- **Akıllı Eğitim Yönlendirmesi & Veli Onaylı Görevler:** `PHYSICAL_TASK_REQUEST` çocuktan velilere anlık onay bildirimi taşır; `APPROVE_EDU_TASK` komutuyla çocuğun eğitim/görev kilidini açar ve diğer veliye `actionSummary` bildirimi gönderir; `CHILD_SNAPSHOT` 30 dakikalık (1800 sn) ilerlemeyi canlı eşitler.
- **v3.8.0–v3.8.2 Paketleri Dahil:** `updatedAt` tabanlı Last-Write-Wins, ortak Base64 profil avatar senkronu (`PROFILE_AVATAR_UPDATE` / `PROFILE_AVATAR_SYNC`), geriye dönük `UNLOCK`/`PIN_UNLOCK`/`LOCK` uyumu, fiziksel güç menüsü (`Power Dialog`) serbestliği ve çevrimdışı PIN/Kurtarma Kodu.
- **Paket/OTA Korundu:** `applicationId = "com.yazili.cocuktakip"`, `versionCode: 20`, `versionName: "1.0.0"`, OTA yolu `/download/kalkanrehber.apk`.

## Sürüm 3.3.0 Yenilikleri
- **Tam veri izolasyonu (`childId` + `deviceId`):** `resolveTargetChildren` bileşik eşleşme zorunlu tutar; cihaz başka çocuğa aitse komut **hiçbir** çocuğa iletilmez. 2 çocuk × 2 cihaz izolasyonu `test_server.js` ile kanıtlanır.
- **Bağımsız sayaç/kilit:** Her çocuk+cihaz için `remainingSecondsToday`, `isLocked`, yıldız ve süre ayarları ayrı; top-level alanlar yalnızca aktif çocuğun odak cihazını yansıtır.
- **Günün Ayeti:** Amiri Kur'an fontu + gerçek kelime zamanlamalı hafız sesi (4 hafız seçimi gerçek edition URL'sini değiştirir) + Türkçe meal.
- **Sınıf bazlı Maarif soruları:** 1-12. sınıf; Türkçe, Matematik, Fen, Sosyal, Din, İngilizce (MEB/Maarif yazılı hazırlık havuzu).
- **Paket/OTA korundu:** `versionCode 11 / versionName 3.3.0`; `/download/kalkanrehber.apk` aynı.

## Sürüm 3.2.0 Yenilikleri
- **Canlı geri sayım & gerçek çevrimiçi:** Snapshot'ta `remainingSecondsToday` + `lastSeenOnlineMs`; sunucuda 90 sn heartbeat sweep ile zombi soket temizliği.
- **Tek kumanda:** `POLICY_UPDATE`/`COMMAND` diğer veliye `seq` + `senderParentId` ile yansır; çakışma istemcide elenir.
- **Veliler arası ses onarımı:** `PARENT_VOICE` binary yönlendirmesi test ile doğrulandı; mikrofon izni kontrolü eklendi.
- **Paket/OTA korundu:** `com.yazili.cocuktakip`, `/download/kalkanrehber.apk` aynı; yalnızca `versionCode 8 / versionName 3.2.0`.

## Sürüm 3.1.1 Yenilikleri
- **Marka Adı Güncellemesi:** Uygulamanın görünen adı `BilgePusula` oldu (`versionCode: 7`, `versionName: "3.1.1"`). Paket adı (`com.yazili.cocuktakip`), OTA dosya adları (`KalkanRehber-Release.apk`, `/download/kalkanrehber.apk`) ve sunucu uç noktaları OTA uyumluluğu için aynen korundu.

## Sürüm 3.1.0 Yenilikleri
- **Acil Çağrı Harita Tıklanabilirliği:** `PARENT_LOCATION` mesajındaki `lat/lon` verisi ile `geo:` intent açma; çocuk ekranında "Acil Çağrı Geldi" kartında "Konumu Haritada Aç" butonu eklendi.
- **TTS Tamamlandı Bildirimi:** `GuardianVoiceService.playTts` → `onDone` seslendirme bitince "🔊 Sesli Mesaj Çalındı" local notification.
- **PARENT_LOCATION Çoklu Rol Desteği:** Mesaj artık çocuk rolünde de işlenir; çocuk cihazı veli konumunu alıp saklar ve harita butonu ile görüntüler.
- Sunucu tarafında `PARENT_LOCATION` broadcast mantığı değişmedi (her odada son konum saklanır, yeni bağlananlara iletilir).

---

## Adım 1: GitHub Hesabına `server/` Klasörünü Yükleyin
1. [github.com](https://github.com) üzerinde ücretsiz bir hesap açın (varsa giriş yapın).
2. Sağ üstten **New Repository** → İsim verin (ör. `kalkanrehber-server`) → **Create repository**.
3. Bilgisayarınızda `d:\YAZILI-HAZIRLIK\CocukTakipApp\server` klasöründeki şu dosyaları depoya yükleyin (**Add file → Upload files** ile sürükleyip bırakabilirsiniz):
   - `server.js`
   - `package.json`
   - `render.yaml`
   - `Dockerfile`
   - `KalkanRehber-Release.apk` *(Karekodla indirmenin bulut üzerinden de çalışması için)*

---

## Adım 2: Render.com'da Ücretsiz Sunucu ve `wss://` Adresi Alın
1. [render.com](https://render.com) adresine girip **Get Started** → **Continue with GitHub** ile giriş yapın.
2. Sağ üstten **New +** → **Web Service** seçeneğine tıklayın.
3. Az önce oluşturduğunuz `kalkanrehber-server` GitHub deposunu seçip **Connect** deyin.
4. Ayarları şu şekilde kontrol edin (`render.yaml` zaten otomatik doldurur):
   - **Runtime:** `Node`
   - **Build Command:** `echo ok` (harici paket yoktur)
   - **Start Command:** `node server.js`
   - **Instance Type:** `Free` ($0 / ay)
5. **Deploy Web Service** butonuna basın. 1–2 dakika içinde durum **Live** olur.

---

## Adım 3: Aldığınız Adresi Kontrol Edin ve APK'ya Gömelim
1. Render ekranının üstünde size özel bir adres göreceksiniz:
   - Örnek: `https://hf.space`
2. Tarayıcıdan `https://hf.space/health` adresini açtığınızda `{"status":"ok", ...}` görüyorsanız sunucunuz tüm dünyaya açılmış demektir!
3. Bu adresin başındaki `https://` kısmını **`wss://`** yaparak:
   - Örnek WebSocket adresi: **`wss://gokcekag-evlatguvende.hf.space`**
4. Aldığınız bu `wss://...` adresini bana iletin; hemen uygulamanın varsayılan sunucu adresi olarak kodun içine gömüp güncel **APK**'yı derleyeyim (böylece her kurulumda elle IP yazmanıza gerek kalmaz).

> [!TIP]
> Render ücretsiz planı 15 dakika hiç trafik olmazsa sunucuyu uyku moduna alır; bir cihaz bağlandığında ~20–30 saniyede tekrar uyanır. Kesintisiz 7/24 uyanık kalması için isterseniz Railway/VPS veya ücretsiz bir ping servisiyle `/health` adresini 10 dakikada bir kontrol ettirebilirsiniz.
