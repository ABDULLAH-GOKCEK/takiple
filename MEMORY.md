# EvlatGüvende v1.2.5 (Yapı 55) — Ana Ekran Kartı Düzeltmesi, Ders Çalışma & Plan Aktarımı

## Proje Özeti ve Teknoloji Yığını:
- **Otomatik Dağıtım & Tanıtım Sayfası Onayı:** Kullanıcı, doğrulanan güncellemelerde `git add -A`, `git commit`, `git push origin HEAD:main` ve `.\deploy-hf.ps1` adımlarını ve her köklü değişiklikte `server/server.js` Hugging Face tanıtım sayfasının (`renderLandingPage`, `/install`, `/privacy`) güncellenmesini kalıcı olarak onaylamıştır (31 Aralık 2026).
- **Nihai Sürüm:** `1.2.5` (`versionCode = 55`) — **EvlatGüvende** (`applicationId = "com.yazili.cocuktakip"`, `/download/kalkanrehber.apk`, `EvlatGuvende-b55.apk`, `EvlatGuvende-Release.apk`, `EvlatGuvende-Store-Release.apk` + `.aab`; R8 `isMinifyEnabled = true` + `isShrinkResources = true`).
- **v1.2.5 (Yapı 55 — 31 Aralık 2026):** Material3 `minWidth = 64.dp` nedeniyle 4'lü `-15/-5/+5/+15` düğme satırının başlık metnini (`PINAR · 5. Sınıf`) dikey sıkıştırma hatası `ParentDashboardScreen.kt` ve `WeeklyScheduleGridComponents.kt` içinde düğmeleri tam genişlikli alt satıra alıp `defaultMinSize(minWidth = 1.dp, minHeight = 1.dp)` uygulanarak giderildi.
- **v1.2.4 (Yapı 54 — 31 Aralık 2026) Program Aktarımı, -5/+5 Süre & Vitrin Güncellemesi:**
  1. **`Ders Çalışma` Seçeneği & Odalardan Tasarruf (`Models.kt`, `WellbeingCalculator.kt`, `WeeklyScheduleGridComponents.kt`):**
     - Üst etkinlik çubuğuna **`Ders Çalışma`** (`STUDY_TIME`, bağımsız beyaz liste ile) eklendi; `Serbest Zaman` üst seçimlerden çıkarıldı (`PRIMARY_SCHEDULE_ACTIVITIES`). Plana girilmeyen tüm boş saatler otomatik `FREE_TIME` sayılır ve kesinlikle Kural A (Kara Liste + 90 dk ortak kota) uygulanır.
  2. **Seçmeli Gün Aktarımı & Çocuklar Arası Plan Aktarımı (`GuardianRepository.kt`, `WeeklyScheduleGridComponents.kt`):**
     - Gün satırına (`Pzt..Paz`) basıldığında veli istediği günleri onay çipleriyle seçerek (`copyDayRoomsToTargets`) aktarabilir; ek olarak **"Çocuklara Aktar"** (`copyWeeklyPlanToChildren`) ile bir çocuğun 7×10 programı ve beyaz listeleri diğer seçilen çocuklara `POLICY_UPDATE` ile kopyalanır.
  3. **`-5 / +5` Dk Süre Adımları & Çift Program Butonu Kaldırılması (`WeeklyScheduleGridComponents.kt`, `ParentDashboardScreen.kt`):**
     - Hem kota çubuğuna hem çocuk kartı ve `⏱ SAYAÇ` diyaloğuna `-5 / +5 dk` düğmeleri eklendi; çocuk kartı altındaki tekrar eden `📅 Program` butonu kaldırılarak yerine tam genişlikli `Canlı Seslen` ve `Sesli Mesaj` bırakıldı.
  4. **Hugging Face Vitrin Yenilemesi (`server/server.js`):** `renderLandingPage`, `renderInstallPage` ve `renderPrivacyPage` güncel 7×10 program, Tek APK Çift Yönetim, kiosksuz özgür kullanım ve akustik/yorum filtrelerine göre güncellendi.
- **v1.2.3 (Yapı 53 — 31 Aralık 2026) 7 Gün × 10 Odalı Haftalık Program & Kural A/B Revizyonu:**
  1. **7 Gün × 10 Odalı (Saat:Dakika) Tablo (`WeeklyScheduleGridComponents.kt`, `Models.kt`):**
     - Sabit `07-09`..`21-07` matrisi kaldırıldı; solda dikey `Pzt–Paz` günleri ve sağda yatay kaydırılabilir `10 Oda` (`ScheduleRoomEntry`, `MAX_WEEKLY_ROOMS_PER_DAY = 10`) eklendi.
     - Üstte yatay etkinlik çubuğu (`Serbest Zaman`, `Ödev`, `Online Ders`, `Okul`, `Kitap Okuma`, `Uyku`), odalarda `SS:DD-SS:DD` giriş/düzenleme/silme ve gün satırında **"Hafta İçine / Hafta Sonuna / Tüm Haftaya Kopyala"** + hazır blok şablonları yer alır.
  2. **Gece Yarısı Aşan Aralıklar + Kural A / Kural B (`WellbeingCalculator.kt`, `GuardianRepository.kt`, `GuardianVpnService.kt`, `GuardianAccessibilityService.kt`):**
     - `PolicyEvaluator.resolveScheduleActivity`: Aynı gün aralıkları + ertesi güne sarkan gece yarısı aralıklarını (`22:00 - 07:30` -> ertesi gün `00:00–07:29`) doğru çözer.
     - **Kural A (`Serbest Zaman` / boş oda):** Yalnız kara liste engellenir, ortak 90 dk serbest kota sadece bu dilimde işler, kota dolunca kiosk kilidine girmeden serbest kullanım ana ekrana yönlendirilerek engellenir ve `00:00`'da yenilenir.
     - **Kural B (`Ödev`, `Online Ders`, `Okul`, `Kitap Okuma`, `Uyku`):** Kiosksuz olarak Launcher serbest kalır, yalnızca velinin seçtiği **İzinli Uygulama & Web Siteleri** açılır; Uyku'da liste boşsa acil arama/saat hariç tüm uygulamalar kapatılır.
- **v1.2.2 (Yapı 52 — 31 Aralık 2026) Tek APK Çift Yönetim & Birleşik Program Revizyonu:**
  1. **Tek APK Çift Yönetim Modu (`ChildDashboardScreen.kt`, `WeeklyScheduleGridComponents.kt`, `GuardianRepository.kt`):**
     - Uzaktan Veli Paneli'ne ek olarak çocuk cihazı ana ekranının sağ üstünde **"Veli Girişi (PIN)"** butonu eklendi; doğru PIN ile sunucuya gerek kalmadan doğrudan cihazda **Yerel Veli Yönetimi** (*Program & 90 Dk*, *Uygulamalar*, *İzinler & Güncelleme* + *Bildirimler*) açılır ve değişiklikler LWW (`updatedAt`) ile yerel hafızaya ve sunucuya işlenir.
  2. **Özgür Telefon Kullanımı (Kiosk Kilidi Yok) & 2 Net Uygulama Kuralı (`Models.kt`, `WellbeingCalculator.kt`, `GuardianRepository.kt`, `GuardianMonitorService.kt`, `MainActivity.kt`):**
     - Çocuk normal Android ana ekranını özgürce kullanır; normal saat dilimleri veya uyku/ders saati cihazı kiosk kilidine hapsetmez (yalnız yasaklı uygulama açılırsa Ana Ekrana dön + uyarı gösterilir).
     - **Kural 1 (`FREE_TIME` / Serbest Zaman):** Kalıcı olarak yasaklanmış (`isBlocked`) uygulamalar dışındaki tüm uygulamalar açıktır ve günlük kullanım süresi işler.
     - **Kural 2 (Diğer Tüm Dilimler — `ONLINE_CLASS`, `SCHOOL_TIME`, `SLEEP_TIME`, `STUDY_TIME`, `HOMEWORK_TIME`, `BOOK_READING`):** Tüm uygulamalar otomatik kısıtlanır; yalnızca velinin o etkinlik (`ActivityPermissionConfig`) için izin verdiği uygulama ve web siteleri açılır.
  3. **Tek Ekran Renk Kodlu Haftalık Çalışma Programı Tablosu (`WeeklyScheduleGridComponents.kt`, `ParentDashboardScreen.kt`, `ParentRedesignScreens.kt`):**
     - Eski ayrı *Ders Modu*, *Uyku Rutini*, *Okul Rutini*, *Kilit Rutinleri* ve *Ders & Ödev* ekranları kaldırıldı; yerine dikey kaydırmasız `Pzt–Paz` × 6 saat dilimli (`07-09`, `09-12`, `12-15`, `15-18`, `18-21`, `21-07`) renk kodlu matris, saat/hücre/izin düzenleme diyalogları ve **"Hafta İçi Bloğu Uygula" / "Hafta Sonu Bloğu Uygula"** toplu butonları getirildi.
  4. **Ortak 90 Dakika Günlük Süre & `00:00` Otomatik Yenileme (`Models.kt`, `GuardianRepository.kt`, `server/server.js`):**
     - Varsayılan günlük kullanım süresi `DEFAULT_DAILY_LIMIT_MINUTES = 90` (`STRICT = 90`, `BALANCED = 90`) olarak belirlendi; hem uzaktan hem yerel veli paneline `-15 dk / +15 dk` anlık ayar düğmeleri eklendi; `00:00` (`performDailyResetIfNeeded`) sıfırlamasında kullanılan süre sıfırlanıp bakiye tekrar `90 dk` yapılır.
  5. **Dış Ortam Ses Filtresi, Yorum Hariç İçerik Denetimi & Kalıcı Bildirim Temizleme (`AudioDangerAnalyzer.kt`, `AudioDangerMonitorService.kt`, `WellbeingCalculator.kt`, `GuardianAccessibilityService.kt`, `GuardianRepository.kt`):**
     - `AudioManager.isMusicActive` (veya arama/medya) aktifken ses analizi tamamen duraklatılır (`SILENT_OR_SAFE`); yalnızca dış ortamdan gelen `~85–86 dB` ve `>= 3.0 sn` (`REQUIRED_ACTIVE_IN_WINDOW_MS = 3_000L`) çığlık/arbede uyarısı iletilir.
     - `ContentInspectionFilter` YouTube/sosyal medya yorum ve yanıt konteynerlerini atlar; yalnızca çocuğun bizzat yazdığı `EditText` metinleri ve izlediği ana video/sayfa başlığı taranır.
     - `deleteRiskAlert`, `clearAllRiskAlerts` (`clearedAlertTimestampMs`, `deletedAlertIds` + `NotificationManager.cancelAll()`) sayesinde temizlenen bildirimler bir daha geri gelmez.
- **v1.2.1 (Yapı 51 — 30 Aralık 2026) Kullanıcı Dostu Tek-Ekran Revizyonu (Özellik Kaybı Sıfır):**
  1. **Veli Ana Ekranı Kesilme Çözümü (`ParentDashboardScreen.kt`):** Çok çocukta tek satır kompakt avatar hapları + tam kontrol kartında uyarlanabilir kaydırma güvenliği ile `Canlı Seslen`, `Sesli Mesaj`, `Uyku/Okul` ve `Tehlikeli Ses Algılama` asla alttan kesilmez.
  2. **2 Sekmeli Sade Uyku ve Okul Rutini (`ParentRedesignScreens.kt`):** `🌙 Uyku` (Hafta İçi + Hafta Sonu ayrı saatler) ve `🏫 Okul` üst kartları altında **🛡️ Kilit Rutinleri** (*Hafta İçi*, *Hafta Sonu*, *Tüm Hafta*, *Özel Gün Pzt..Paz* + 7 gün durum noktaları) ve **📚 Ders & Ödev** (tüm kayıtlar `LazyColumn`, `Düzenle`/`Sil`, grup+gün seçici `+ Yeni Ekle`) sekmeleri.
  3. **3 Sekmeli Sade Ders Modu (`ParentRedesignScreens.kt`):** **📚 İzinler**, **🎁 Ödüller**, **🎙️ Sesli Mesaj** sekmeleriyle tüm ayarlar tek ekranda ve üst `Ders Modu` anahtarı kapatıldığı an kısıtlamalar kalkar.
  4. **Ultra-Minimalist Çocuk İzin & Güncelleme Konsolu (`ChildDashboardScreen.kt`, `AndroidManifest.xml`):** Çocuk tarafı açılışta yalnızca `Koruma Aktif` + `Ana Ekrana Geç` + `Veli Ayarları & İzinler (PIN)`; PIN ile açılan `ChildParentAdminConsole` içinde gereksiz test/oyun sekmeleri olmadan sadece **İzinler (`ChildProtectionTab`)**, **Güncelleme Kontrol** ve **Cihaz Bildirimleri (Tekil Sil / Tümünü Temizle)** yer alır (`android:manageSpaceActivity=".MainActivity"`).
- **v1.2.0 (Yapı 50 — 30 Aralık 2026) 8 Zorunlu Tam Revizyon Düzeltmesi:**
  1. **Tek Ekran (No-Scroll) Sade Rutin Planlayıcı & Ana Ekranlar (`ParentRedesignScreens.kt`, `ParentDashboardScreen.kt`, `ChildDashboardScreen.kt`):** Günlük seçim matrisi ve dikey kaydırma kaldırılarak yalnızca 3 pratik grup (*Hafta İçi (Pzt-Cum)*, *Hafta Sonu (Cmt-Paz)*, *Tüm Hafta (Her Gün)*) ve her satırda *"Düzenle"* düğmesi sunuldu; Veli ve Çocuk ana ekranları da kaydırmasız tek ekran boyutuna sıkılaştırıldı.
  2. **OTA Sonsuz İndirme Kilidi & Güncelleme Sonrası Otomatik Açılış (`OtaUpdateManager.kt`, `MainActivity.kt`, `AndroidManifest.xml`):** `isDownloadingFlag` atomik tek indirme kilidi, `"İptal Et"` ve deterministik kapanış eklendi; `PackageReplacedReceiver` (`ACTION_MY_PACKAGE_REPLACED`) + `Intent.EXTRA_RETURN_RESULT` + `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP` ile kurulum bitince otomatik Veli/Çocuk ekranına dönülür.
  3. **Obtainium Kaldırıldı (`OtaUpdateManager.kt`, `AndroidManifest.xml`, `ParentRedesignScreens.kt`, `ParentDashboardScreen.kt`):** Tüm Obtainium butonları ve manifest/URI yönlendirmeleri silinip yalnızca dahili **"Uygulamayı Güncelle"** bırakıldı.
  4. **Ders Modu Kapatıldığında Anında Pasifleşme (`Models.kt`, `WellbeingCalculator.kt`, `GuardianRepository.kt`, `ParentRedesignScreens.kt`):** `studyModeOverrideDateKey` ve `studyModeUpdatedAt` (LWW) ile *"Ders Modu"* kapatıldığı an `activeSchoolRoutine` / `eduRedirectGateActive` ve okul programı kısıtlaması sıfırlanır.
  5. **Güç Tuşu Menüsü Sonrası Ekran Kilidinin Yeniden Devreye Alınması (`MainActivity.kt`, `OverlayLockManager.kt`, `GuardianMonitorService.kt`, `GuardianAccessibilityService.kt`):** `onWindowFocusChanged(true)` ve sistem yayınları menü kapanır kapanmaz kilit aktifse ekranı yeniden kilitler.
  6. **Aktif Sayacın Öncelik #1 Olarak Rutinleri Ezmesi (`WellbeingCalculator.kt` `PolicyEvaluator`, `GuardianRepository.kt`):** `countdownEndMs > now` aktifken uyku/okul/zaman kilitleri geçici devre dışı (`BYPASSED`) kalır.
  7. **Veli/Çocuk Rol İzolasyonu & PIN'siz Kaldırma Engeli (`GuardianRepository.kt`, `GuardianAccessibilityService.kt`, `GuardianDeviceAdminReceiver.kt`):** `persistent_device_role` mühürlü rol ayrımı ile Veli cihazında "Uyku Saati" engellenir; Çocuk cihazında Ayarlar/Kaldır/Cihaz Yöneticisi anında Veli PIN kilidi açar.
  8. **Veli & Çocuk Bildirimlerini Tekil/Toplu Temizleme (`GuardianRepository.kt`, `ParentDashboardScreen.kt`, `ChildDashboardScreen.kt`):** `deleteRiskAlert` (tekil silme + sistem bildirimi iptali) ve `clearAllRiskAlerts` (`NotificationManager.cancelAll()` dahil toplu temizleme) eklendi.
- **v1.0.0 (Yapı 49 — 30 Aralık 2026) Akıllı Tehlikeli Ses Algılama (Çığlık / Kavga) Mimarisi:**
  1. **4 Katmanlı Cihaz İçi Akustik Filtre (`AudioDangerAnalyzer.kt`, `AudioDangerMonitorService.kt`, `AndroidManifest.xml`):**
     - `16 kHz PCM Mono` pil dostu arka plan mikrofonda (`FOREGROUND_SERVICE_MICROPHONE`) çalışır; desibel eşiği aşılmadıkça FFT/ZCR hesaplanmaz ve tehlike kesinleşmedikçe sunucuya veri gönderilmez.
     - **Katman 1:** `< 1.2 sn` anlık pikler (kapı çarpması/hapşırık) reddedilir; **4 sn kayan pencere içinde en az 2.5 sn** süreklilik aranır.
     - **Katman 2:** 512 nokta Radix-2 FFT + Zero-Crossing Rate ile **1000–3500 Hz** çığlık/panik bandı yoğunluğu doğrulanır; alçak frekanslı TV/müzik elenir.
     - **Katman 3:** `AudioManager.isMusicActive` açıkken eşik otomatik **+12 dB** yükselir (`Kapalı` / `Dengeli ~82 dB` / `Yüksek ~75 dB`).
     - **Katman 4:** Onay sonrası 10 sn `.m4a` ses kaydı (`recordTenSecondAudioAsync`) `"Acil Ortam Sesi Algılandı"` etiketiyle veliye iletilir ve manuel SOS (3 dk) ile bağımsız **5 dakika (300 sn)** bekleme moduna girer.
  2. **Veli Paneli Hassasiyet Seçici & Sesli Uyarı Yönetimi (`ParentDashboardScreen.kt`, `GuardianRepository.kt`, `server/server.js`):**
     - Ana Veli Paneli çocuk kartında kaydırmasız 3 seviyeli seçici (`Kapalı` / `Dengeli` / `Yüksek`), LWW (`audioDangerUpdatedAt`) çoklu veli/çocuk senkronizasyonu ve uyarı geçmişinde 1 dokunuş dinleme/temizleme (`deleteRiskAlert`, `clearAcknowledgedAlerts`) eklendi.
- **v1.0.0 (Yapı 48 — 30 Aralık 2026) 6 Kritik Güvenlik, Kilit, Rutin ve Rol İzolasyonu Güncellemesi:**
  1. **Veli PIN'i Olmadan Kesin Kaldırma Koruması (Anti-Uninstall — `GuardianAccessibilityService.kt`, `GuardianRepository.kt`, `OverlayLockManager.kt`):**
     - `isTamperProtectedNow()` kilide bakmaksızın `deviceAdminEnabled || accessibilityEnabled` dinamik kontrolü yapar (Veli rolünde `sealed == PARENT -> false`).
     - Genişletilmiş OEM Ayarlar (`Samsung`, `MIUI`, `ColorOS/Oplus`, `Vivo`, `OnePlus`, Huawei, başlatıcı kaldırma diyalogları) + `event.text` & `rootInActiveWindow` metin taramasıyla **"Cihaz Yöneticileri"**, **"Erişilebilirlik > EvlatGüvende"**, **"Uygulama Bilgileri"** veya **"Kaldır / Devre Dışı Bırak"** penceresi açıldığı anda ana ekrana atıp tam ekran **Veli PIN Doğrulama Ekranı (`showTamperPinLock`)** çıkarır.
  2. **Güç Tuşu Menüsü Sonrası Ekran Kilidinin Yeniden Devreye Alınması (`OverlayLockManager.kt`, `GuardianAccessibilityService.kt`, `GuardianMonitorService.kt`, `MainActivity.kt`):**
     - Fiziksel güç tuşu sistem menüsü (`GlobalActions`) **engellenmeden** geçici bastırılır (`suppressForPowerMenu` 10 sn), ardından `ACTION_CLOSE_SYSTEM_DIALOGS`, `ACTION_SCREEN_ON`, `ACTION_USER_PRESENT`, `MainActivity.onWindowFocusChanged`, erişilebilirlik pencere dönüşü ve 1 sn izleme döngüsü üzerinden kilit aktifse (`isDeviceLocked && !isManualUnlocked`) anında yeniden zorlanır (`reassertLockAfterPowerMenu` / `presentUnifiedLock`).
  3. **Aktif Sayaç Öncelik #1 Kural Esnetme (`WellbeingCalculator.kt` `PolicyEvaluator`, `GuardianRepository.kt`):**
     - `PolicyEvaluator.isTimerActive(countdownEndMs)` ve `evaluateAppAccess(...)` ile manuel sayaç aktifken Uyku Rutini, Okul Rutini, günlük ekran süresi limiti, uygulama limitleri, Eğitim Yönlendirme Kapısı ve zamanlama kilitleri **`BYPASSED`** sayılır (yalnızca kalıcı kapatılmış bireysel uygulamalar `rule?.isBlocked == true` hariç). Süre dolunca normal kurallar otomatik devralır.
  4. **Haftalık Rutinlerde "Hafta İçi" Toplu Seçimi & Kalem İkonuyla Düzenleme (`Models.kt`, `GuardianRepository.kt`, `ParentRedesignScreens.kt`, `ParentExtendedSections.kt`):**
     - `WeeklyDaySchedule` ve `SchoolClassEntry` modellerine `updatedAt` LWW zaman damgası eklendi; **`Hafta İçi (Pzt-Cum)`**, **`Hafta Sonu (Cmt-Paz)`** ve **`Her Gün`** hızlı seçim çipleri + tüm mevcut öğelere **Kalem (`Icons.Default.Edit`)** düzenleme diyaloğu (`saveSchoolClassesForDays`, `updateWeeklyScheduleForDays`, `updateSchoolClass`) eklendi.
  5. **Veli Cihazının Çocuk Gibi "Uyku Saati" Kilidi Alma Hatasının Çözümü (`GuardianRepository.kt`, `MainActivity.kt`):**
     - `identityPrefs` içinde kalıcı **`persistent_device_role`** (`sealDeviceRole` / `readSealedDeviceRole`) mühürlendi; `isStrictChildExecutionTarget()` çift kilidi (`sealed != PARENT && role == CHILD && childActivated && targetDeviceId == localDeviceId`) eklendi ve `evaluateDailyRoutines()` yalnızca `CHILD` hedefinde çalışacak şekilde izole edildi (`PARENT` cihazında rutin kaydı uyku kilidi tetiklemez).
  6. **Çalışan Obtainium Otomatik Güncelleme Butonu (`AndroidManifest.xml`, `OtaUpdateManager.kt`, `ParentRedesignScreens.kt`, `ParentDashboardScreen.kt`):**
     - `<queries>` içine `dev.imranr.obtainium`, `dev.imranr.obtainium.fdroid` ve `obtainium://` eklendi; `"Obtainium ile Otomatik Güncelle"` butonu Obtainium kuruluysa `obtainium://add/https://github.com/ABDULLAH-GOKCEK/takiple` açar, kurulu değilse **"Obtainium İndir"** & **"GitHub'dan APK İndir"** diyalogunu gösterir (`resolveObtainiumPackage`, `openObtainiumAutoUpdate`).
- **v1.0.0 (Yapı 47 — 29 Aralık 2026) Yenilikleri:**
  1. **Derleme Doğrulama Kapısı (Pre-Announce Gate — `.github/workflows/release-apk.yml`, `server/server.js`, `OtaUpdateManager.kt`):**
     - GitHub Actions her derlemede sürüm koduna özel `EvlatGuvende-b<versionCode>.apk` dosyasını da Release asset olarak yükler.
     - `server/server.js` (`getVerifiedVersionInfoAsync`, `headHttpsUrlExists`, `getCachedVerifiedVersionInfo`) GitHub Releases üzerinde `EvlatGuvende-b<versionCode>.apk` dosyasının `HEAD 200 OK` döndürdüğünü doğrulamadan yeni `versionCode`'u duyurmaz (`buildPending: true` döndürerek önceki hazır sürümü korur); böylece APK derlemesi bitmeden cihazlarda `"sunucudaki #X, cihazdaki #X"` hatası çıkmaz.
     - `OtaUpdateManager.kt` çoklu endpoint zinciri (`buildVersionCheckEndpoints`: kaydedilmiş sunucu + HF Spaces + raw GitHub `version.json`), `buildPending` engeli, `isRemoteAssetReady` kontrolü, `MainActivity.onResume` ön plan kontrolü ve `GuardianMonitorService` / `ParentDashboardScreen` 30 dk periyodik otomatik kontrolü içerir.
  2. **Seçili Çocuk & Cihaz Kalıcılığı, 1 sn Canlı Sayaç & Ortak Veli Rehberi (`GuardianRepository.kt`, `ParentDashboardScreen.kt`, `ChildDashboardScreen.kt`, `Models.kt`):**
     - Sekme değişiminde (`Ana Sayfa -> Raporlar/Harita/Ayarlar -> Ana Sayfa`) `HorizontalPager` başlangıç indeksi ve `selectedDeviceId` kalıcılığı (`persistConfig`) sayesinde seçili çocuk ve seçili cihaz ilk sıraya dönmez.
     - Hem Veli hem Çocuk ekranında `produceState` 1 saniyelik ticker ile aktif geri sayım (`MM:SS`) anlık akar; süre bitiminde (`onCountdownExpired`) yalnızca o `deviceId` kilitlenir.
     - `GuardianRepository.describeDeviceAction` ve Veli Ana Ekranındaki Ortak Hedef/İşlem kartı (`🎯 Seçili: [Çocuk] · [Cihaz]`, aktif mod, işlemi başlatan veli `lastActionBy`/`activeActionBy` ve *"Ne Yapılmalı?"* Türkçe açıklaması) tüm velilerde görünür.
  3. **Hugging Face Vitrin Yenilemesi (`server/server.js` `renderLandingPage`):** Kaldırılan *"Günün Ayeti & Özlü Sözü"* tanıtımı çıkarıldı; güncel v1.0.0 özellikleri (*Anne·Baba Ortak Kontrol, Cihaz İzolasyonu, Sesli SOS, MEBİ/EBA Ders Odaklanma, Logolu Uygulama Aç/Kapa, Güvenli Alan & Güç Tuşu Koruması*) eklendi.
  4. **Güçlendirilmiş 5'li Rol Denetim Döngüsü (`.agents/skills/evlatguvende-dev/SKILL.md`):** 5. Rol (*Kullanım Kolaylığı & OTA Kapısı Denetçisi*) ve Pre-Announce Gate / Tek Hedef İzolasyonu kuralları kalıcılaştırıldı.
- **v1.0.0 (Yapı 45–46 — 29 Aralık 2026) 8 Kritik Mimari & İşlev Güncellemesi:**
  1. **Cihaz Bazlı Tam İzolasyon (`childId::deviceId`):** `server/server.js` (`deviceCompositeKey`, `room.childPolicies`, `room.childProfiles`, `room.pendingForChild`, `room.lastWriteByKey`) ve `GuardianRepository.kt` tüm komutları yalnızca hedef `deviceId` soketine iletir; aynı çocuğun diğer cihazlarına broadcast yapılmaz.
  2. **SOS Sesli Mesaj & 180 sn Koruma (Canlı Arama Kaldırıldı):** `ChildDashboardScreen` + `GuardianRepository.sendChildSos()` canlı çağrı (`GuardianVoiceService` / `sosAudioActive`) yerine 10 sn `MediaRecorder` ses kaydı alıp `SOS_VOICE_MESSAGE` olarak iletir ve butonu `sosCooldownUntilMs` ile **180 saniye** kilitler; Veli panelinde `MediaPlayer` ile dinlenebilir/durdurulabilir.
  3. **Anti-Uninstall & Güç Tuşu Koruması:** `GuardianDeviceAdminReceiver.onDisableRequested` + `GuardianAccessibilityService` Ayarlar / Paket Yükleyici / Cihaz Yöneticisi ekranlarında doğrudan `OverlayLockManager.showTamperPinLock()` açar; fiziksel güç menüsü kesinlikle engellenmez.
  4. **Yeni Uygulama Kilidi Düzeltmesi & Logolu Tam Liste:** Veli rolünde `scanInstalledApps()` tamamen kapalıdır; çocuk cihazında kurulum anındaki (`appSetupTimestamp`) mevcut tüm `CATEGORY_LAUNCHER` uygulamaları 40×40 WebP Base64 logoları ve `firstInstallTime` bilgisiyle `AÇIK` senkronlanır. Yalnızca `firstInstallTime > appSetupTimestamp` yeni uygulamalar otomatik kilitlenir; `Tümünü Aç / Tümünü Kapat` (`setAllAppsBlocked`) çalışır.
  5. **Sayaç Rutin Override (`timerEndTime > now`):** Seçili cihazda manuel sayaç aktifken `evaluateDailyRoutines()`, `isStudyOrSchoolModeActive()` ve uyku/okul kilidi geçici olarak pasiftir; süre bitiminde rutinler otomatik devralır.
  6. **Çoklu Veli LWW & 10 sn Çakışma Bildirimi:** Farklı bir veli aynı `deviceId` için **10 saniye** içinde yeni komut gönderirse sunucu tüm velilere `PARENT_COMMAND_CONFLICT` (`"Bilgi: [Veli Adı], [Cihaz Adı] için yeni komut gönderdi ve aktif edildi."`) uyarısı yollar.
- **v1.2.7 Yenilikleri:**
  1. **Veli Panelinden Doğrudan Cihaz Kullanıma Açma (`Models.kt`, `GuardianRepository.kt`, `MainActivity.kt`, `ChildDashboardScreen.kt`):**
     - `GuardianUiState.returnHomeNonce` ve `MainActivity` `LaunchedEffect` dinleyicisi ile Veli `Kilidi Aç`, `Serbest Mod Aç` veya `Görevi Onayla / Aç` bastığında (ya da çocuk ekranında Veli PIN girildiğinde) çocuk uygulaması bekleyen kilit/ekran kalıntısını bırakmadan cihazı doğrudan Launcher ana ekranına (`ACTION_MAIN / CATEGORY_HOME` + `moveTaskToBack`) geçirir.
     - `UnifiedChildProtectionScreen(lockedMode = false)` kilitli değilken yanıltıcı kilit rozetini (`✅ Cihaz Kullanıma Açık` / `🛡️ Koruma Aktif (Kullanıma Açık)`) ve büyük yeşil **`📱 Ana Ekrana Geç (Cihazı Kullan)`** düğmesini sunar; `Veli Ayarları & İzinler (PIN)` temiz ikincil düğmeye taşındı.
  2. **Tüm Veli Sayfalarında Taşmasız 2'şerli Büyük Buton & Kart Izgarası (`ParentDashboardScreen.kt`, `ParentLocationAndAppsPanels.kt`):**
     - `StickyParentControlBar`: 5 sıkışık chip yerine (`Sesl` kesilmesi dahil) 2 satırlık geniş butonlar (`Ekranı Kilitle / Aç`, `Korumalı Mod / Serbest Açık`, `Sayaç Kur`, `Canlı Seslen`, `Tune`).
     - `Ana Sayfa`: Yatay kaydırmalı dar şerit yerine **2x3 büyük yönetim kutusu** (`Sınıf & Ders`, `Eğitim Kilidi`, `Uygulamalar`, `Harita & Alan`, `Cihazlar`, `Yenile & Senkron`).
     - `Gelişim`: **2x2 seçim kartı** (`Kullanım Grafikleri`, `Plan & Alanlar`, `Sınıf & Davranış`, `Uyku & Okul Rutini`) + 2 sütunlu özet kartları (`Eğitim`, `Eğlence`, `Yıldız`, `Limit`).
     - `Uygulama`: **2x3 büyük kategori butonları** (`Tümü`, `Engelli`, `Eğitim`, `Oyun`, `Sosyal`, `Video`) + boş durumda büyük `Uygulamaları Şimdi Yenile & Tara` kartı.
     - `Web`: **2 büyük seçim kartı** (`Web İçerik Filtresi`, `Eğitim & Görev`).
     - `Bildirim`: Tek satır kesilen `Ayarlar` yerine **2x2 büyük kartlar** (`Risk Uyarıları`, `Ebeveyn İletişim`, `Aktivite Günlüğü`, `Ayarlar & Güncelleme`) ve boş ekranlarda dolu hızlı erişim kartları + 2'şerli büyük ayar düğmeleri (`GuardianCoreTest`: `40/40 PASS`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`).
- **v1.2.6 Yenilikleri:**
  1. **Tek Görünümlü Birleşik Çocuk Ekranı & Tek Tuş Kilit/Aç (`ChildDashboardScreen.kt`, `MainActivity.kt`, `OverlayLockManager.kt`, `GuardianRepository.kt`):**
     - `UnifiedChildProtectionScreen` ile çocuk cihazı açıkken ve kilitliyken birebir aynı logolu/kartlı minimalist tasarım kullanılır (`OverlayLockManager` pencere üstü kilidi de aynı beyaz kart + yuvarlak logo + koyu lacivert yüksek kontrastlı `"🔓 Veli PIN ile Kilidi Aç"` butonuna dönüştürüldü).
     - `toggleDeviceLockForDevice`, `unlockByParentPin` ve `UNLOCK_DEVICE` artık kilidi açarken cihazı karışık bir 3. moda (`Serbest Mod`) düşürmez; tek tuşla **`🔒 Kilitle`** / **`🔓 Kilidi Aç`** arasında geçiş yapar ve koruma aktif devam eder.
  2. **Veli Ana Ekranından Doğrudan Açılır Menü Yönetimi & Ödev/Koç Kaldırma (`ParentLocationAndAppsPanels.kt`, `ParentDashboardScreen.kt`):**
     - Veli `Bildirim & Ayarlar` bölümündeki gereksiz **`📝 Ödev/Koç`** sekmesi tamamen kaldırıldı.
     - Ayrı **"Detaylar"** sayfası yerine tüm çocuk yönetimi (`🎓 Sınıf & Güvenlik & Ders`, `📚 Eğitim Kilidi`, `📊 Uygulama Özeti`, `📍 Canlı Harita & Güvenli Alan`, `📱 Cihaz Yönetimi`, `🗑️ Çocuk Sil`) **`⚙️ Yönet ▾`** açılır menüsü ve alt hızlı çipler üzerinden doğrudan Veli ana ekranında açılıp kapanacak şekilde sadeleştirildi (`GuardianCoreTest`: `40/40 PASS`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`).
- **v1.2.5 Yenilikleri:**
  1. **Çift Ekran Koruması & İki Kez Veli PIN Hatasının Kökten Çözümü (`OverlayLockManager.kt`, `GuardianRepository.kt`, `GuardianAccessibilityService.kt`, `GuardianMonitorService.kt`, `MainActivity.kt`, `ChildDashboardScreen.kt`):**
     - `GuardianRepository.isAppInForeground` ve `OverlayLockManager.presentUnifiedLock()` ile uygulama ön plandayken yalnızca Compose `DeviceLockedScreen` gösterilir (`hideIfNotTamper`), başka uygulama ön plandayken ise tek bir birleşik `OverlayLockManager` penceresi açılır (arka planda ikinci bir kilit `MainActivity` penceresi başlatılmaz).
     - `OverlayLockManager` içinde `renderedTamperPinMode` kontrolü düzeltilerek tamper vs normal kilit geçişinde eski pencerenin kalıp yanlış handler çalıştırması önlendi; `isTamperProtectedNow()` cihaz zaten normal kilitliyken veya OTA kurulum penceresi açıkken ek tamper PIN penceresi açmaz.
     - `unlockTamperWithPin` esnek PIN eşlemesiyle birleştirildi; `ChildDashboardScreen` üzerinden *"Veli Girişi"* geçildiğinde `2 dakikalık` bakım penceresi otomatik açılır ve `unlockByParentPin` `persistConfig(immediate = true)` ile diske anlık yazar.
  2. **Gerçek Android `PackageInstaller.Session` OTA Kurulumu & Sürüm Bazlı APK (`OtaUpdateManager.kt`, `AndroidManifest.xml`, `MainActivity.kt`, `.github/workflows/release-apk.yml`, `server/version.json`, `server/server.js`, `docs/index.html`):**
     - `OtaUpdateManager.downloadAndInstall()` sürüm bazlı dosya (`EvlatGuvende-v39.apk`) indirip eski `.apk` kalıntılarını siler; kurulumu `PackageInstaller.Session` + `OtaInstallReceiver` üzerinden başlatır ve `STATUS_SUCCESS` gelmeden `availableUpdate`/bildirimi silmez.
     - `allowTemporaryOtaBypass()` süresi 180 sn'ye çıkarıldı ve aktif OTA kurulumunda `PackageInstaller` paketleri bloklanmaz/tamper'a takılmaz.
     - GitHub Releases hem `EvlatGuvende-v1.2.5.apk` hem geriye dönük `EvlatGuvende-Release.apk` varlıklarını yükler; `version.json` ve `/download/kalkanrehber.apk` sürüm bazlı benzersiz APK linkine (`EvlatGuvende-v1.2.5.apk`) yönlenir.
  3. **Ekranda Doğrudan Sürüm Doğrulaması (`ParentDashboardScreen.kt`, `ChildDashboardScreen.kt`):**
     - Veli `TopAppBar` alt satırında (`... • v1.2.5`) ve Çocuk `ChildMinimalGhostScreen` başlığında (`EvlatGüvende • v1.2.5`) cihazda aktif çalışan sürüm doğrudan gösterilir (`GuardianCoreTest`: `40/40 PASS`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`).
- **v1.2.4 Yenilikleri:**
  1. **Çocuk Bekleme Ekranında Gerçek Uygulama Logosu (`ChildDashboardScreen.kt`):**
     - `ChildMinimalGhostScreen` içinde Material `Icons.Default.VerifiedUser` yerine `R.mipmap.ic_launcher_round` / `ic_launcher` gerçek başlatıcı logosu `86.dp` dairesel çerçevede (`CircleShape` + durum halkası) render edildi.
  2. **OTA Sonsuz Yükleme Çözümü, Geçici Erteleme & Güncelleme Kontrol Merkezi (`OtaUpdateManager.kt`, `MainActivity.kt`, `GuardianRepository.kt`, `ParentDashboardScreen.kt`):**
     - `OtaUpdateManager.downloadAndInstall()` artık `callTimeout = 180s`, `readTimeout = 35s`, `OtaDownloadHandle` (anında iptal) ve `OtaDownloadProgress` (yüzde + MB, `Content-Length <= 0` durumunda belirsiz bar + indirilen MB) döndürür; `%0` sonsuz takılma önlendi ve **"Tarayıcıdan İndir"** yedek butonu eklendi.
     - Kullanıcı indirmeyi iptal edip çıktığında `availableUpdate` silinmez (`showOtaDialog = false`), otomatik erteleme `12 saat` (`AUTO_DISMISS_COOLDOWN_MS`) ile sınırlandı ve Veli Paneli üst çubuğu + Ayarlar sekmesine **"Güncelleme Kontrol"** (`OtaUpdateCenterDialog`) eklendi.
  3. **Veli Panelinden Ayet & Özlü Söz Kartlarının Kaldırılması (`ParentDashboardScreen.kt`):**
     - `DailyAphorismCard` ve `DailyAyahCard` Veli panelinden tamamen kaldırıldı.
  4. **Tüm Veli Sayfalarının Minimalist & Modern UX Optimizasyonu (`ParentDashboardScreen.kt`, `ParentExtendedSections.kt`):**
     - `StickyParentControlBar` ikincil sekmelerde tek satırlık temiz çubuğa (`Tune` ile isteğe bağlı açılan ek kontroller) indirildi; `ParentStatsAndSchedulePage` **3 temiz alt sekmeye** (`İstatistik`, `Plan & Alan`, `Sınıf & Ödül`), `ParentAppsTab` hızlı **kategori filtre çiplerine** (`Tümü`, `Engelli`, `Eğitim`, `Oyun`, `Sosyal`, `Video`), `ParentAlertsAndSettingsPage` yatay kaydırılabilir çip çubuğu ve **Güncelleme Kontrol + Aile Bilgileri** kartlarına ayrıldı (`GuardianCoreTest`: `39/39 PASS`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`).
- **v1.2.3 Yenilikleri:**
  1. **Eğitim Görevi Kayıt & Çoklu Cihaz/Sunucu Senkronizasyon Onarımı (`WellbeingCalculator.kt` `EducationTaskValidation`, `GuardianRepository.kt`, `ParentLocationAndAppsPanels.kt` `EducationTaskConfigCard`, `server/server.js`):**
     - `EducationTaskValidation.normalizeAndValidate()` URL biçimlendirme (`https://` öneği ve host doğrulama), boş başlık/seçimsiz kayıt kontrolü ve net durum mesajı (`"Görev kaydedildi ve çocuk cihazına tanımlandı"` veya açık hata) üretir.
     - `updateEducationTaskConfig()` sonucu `Pair<Boolean, String>` olarak döndürerek `EducationTaskConfigCard` içinde anlık yeşil/kırmızı onay şeridi gösterir, `persistConfig(immediate = true)` ile `SharedPreferences.commit()` kalıcılığı sağlar ve `pushPolicyToChild()` ile çocuğa ait tüm bağlı cihazlara (yoksa dahi `targetDeviceId=""` ile sunucu odasına) `POLICY_UPDATE` gönderir.
     - `server/server.js` oda belleğinde `room.childPolicies` (`Map<childId, policyJson>`) saklar; sonradan bağlanan/yeniden bağlanan çocuk cihazına `REGISTER` ve veliye `REQUEST_SYNC` anında güncel `POLICY_UPDATE` otomatik iletilir.
  2. **Ders Odaklanma Modunda Sahte Veli Bildirimlerinin Engellenmesi (`WellbeingCalculator.kt` `StudyModeAlertFilter`, `GuardianRepository.kt`, `GuardianAccessibilityService.kt`, `GuardianMonitorService.kt`, `GuardianNotificationService.kt`, `GuardianVpnService.kt`):**
     - Ekran kapalıyken (`!PowerManager.isInteractive`) veya kilit ekranındayken (`KeyguardManager.isKeyguardLocked`) izleme döngüsü, erişilebilirlik ihlal kontrolü, bildirim okuyucu ve VPN uyarıları bastırılır.
     - `StudyModeAlertFilter.isSystemOrBackgroundPackage()` sistem arayüzü (`com.android.systemui`), başlatıcılar (`launcher`, `.home`), klavyeler (`gboard`, `honeyboard`, `inputmethod`), `keyguard`, `aodservice`, `gms` ve dinamik varsayılan başlatıcıyı ihlal kapsamı dışında tutar.
     - Ders/okul modu aktifken (`isStudyOrSchoolModeActive`) yalnızca ekran açık + kilit açıkken ve kullanıcının ön planda açtığı tarayıcı/yasaklı uygulama girişimleri işlenir; arka plan süreçleri veliye sahte uyarı düşürmez.
  3. **Çocuk Cihazında Minimalist "Hayalet Koruma" Deneyimi (`ChildDashboardScreen.kt`):**
     - Başlatıcı simgesi ve `EvlatGüvende` adı korunarak çocuk paneli karmaşası kaldırıldı: uygulama açıldığında yalnızca durum rozeti (`"🛡️ Koruma Aktif"` / `"⏸️ Beklemede"`), **`"Veli Girişi (Ayarlar & İzinler)"`** PIN düğmesi ve yalnızca `state.availableUpdate != null` ise beliren güncelleme düğmesi görünür (`ChildMinimalGhostScreen`).
     - İzin listesi, kurulum sıfırlama ve eğitim test konsolu yalnızca `PinVerificationDialog` doğrulaması sonrası (`ChildParentAdminConsole`) açılır ve uygulama arka plana geçtiğinde (`ON_STOP`) otomatik kilitlenir; aktif `EducationRedirectGateScreen` ve `DeviceLockedScreen` tetiklenmeye devam eder (`testDebugUnitTest`: `38/38 PASS`, `assembleRelease`: `23,699,195 B`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`).
- **v1.2.2 Yenilikleri:**
  - **Süre Bitimine 3 Gün Kala Yenileme Uyarısı & Günlük Bildirim (`LicenseManager.kt`, `ParentDashboardScreen.kt`, `NotificationHelper.kt`, `GuardianRepository.kt`):**
    1. `LicenseManager` yerel hafızadaki (`PREF_EXPIRES_AT_MS` / `PREF_TRIAL_START`) bitiş tarihini okuyarak `0 < kalanMs <= 3 gün` aralığında `LicenseRenewalWarning` üretir (`2–3 gün` kala turuncu uyarı kartı, son `24 saat`te kırmızı acil uyarı kartı); Veli Paneli en üstündeki **"Şimdi Yenile"** butonu `https://gokcekag-evlatguvende.hf.space/checkout?familyCode=<AILE_KODU>` adresini açar.
    2. `PREF_RENEWAL_NOTIF_DATE` ile günde en fazla 1 kez veli bildirim kanalı tetiklenir ve bildirime dokunulduğunda doğrudan ödeme sayfası açılır.
  - **Kümülatif Lisans Süre Uzatma (`server/server.js`, `LicenseGenerator.kt`, `LicenseManager.kt`):**
    - Hediye/çekiliş kodu kullanımı, Shopier OSB webhook aktivasyonu ve IBAN onayında aktif lisans bitmemişse (`existingExpiresAt > Date.now()`), yeni süre `existingExpiresAt` üzerine eklenir (`existingExpiresAt + addedDurationMs`), kalan günler yanmaz ve `FAMILY_LICENSE_SYNC` + `REGISTER` üzerinden tüm aile cihazlarına yayınlanır.
    - `/version.json` ucu da `/version` ve `/api/version` ile aynı JSON yanıtını (`versionCode: 36`, `versionName: "1.2.2"`) sunar.
  - **Kalıcı OTA Güncelleme Döngüsü Koruması (`OtaUpdateManager.kt`, `GuardianCoreTest.kt`):** Kesin `remoteCode > currentCode` ve indirilen APK `getPackageArchiveInfo` (`isDownloadedApkNewer`) doğrulamaları testlerle güvence altına alındı (`testDebugUnitTest`: `36/36 PASS`, `assembleRelease`: `23,731,963 B`, `test_server.js`: `PASS`).
- **v1.2.1 Yenilikleri (Sonsuz OTA Güncelleme Döngüsü Çözümü + Shopier OSB Webhook):**
  - **Shopier OSB (`res` Base64 + `hash` HMAC-SHA256) & `app.py` Proxy (`app.py`, `server/server.js`):** `app.py` `/api/shopier/webhook` ve `/webhook/shopier` yollarında gelen ham gövde/başlıkları `[HF-BRIDGE-SHOPIER]` olarak loglayıp `text/plain` `success` yanıtını kesintisiz geçirir. `server/server.js` JSON, `x-www-form-urlencoded`, `multipart/form-data` ve URL query (`?res=...`) formatlarının tamamını çözümleyerek koşulsuz `[SHOPIER-OSB] Incoming` ham logu yazar, geçerli siparişleri `server/data/shopier_orders.json`'a işler ve JSON dalını tamamen kaldırarak istisnasız HTTP `200` `Content-Type: text/plain` `"success"` döndürür (`test_server.js`: PASS).
  - **Ana Kök Nedenler & Çözümler (`MainActivity.kt`, `OtaUpdateManager.kt`, `NotificationHelper.kt`, `GuardianRepository.kt`):**
    1. `MainActivity.extractOtaIntent()` bildirimden gelen ekstra içinde her zaman `versionCode = 999L` sabit değerini atıyordu; bu nedenle kullanıcı güncelleme yaptıktan sonra eski bildirime dokunduğunda bile uygulama her açılışta kendini eski sanıp güncelleme diyaloğu açıyordu. Gerçek `ota_version_code` ve `compareVersionNames()` karşılaştırması eklendi, `intent?.removeExtra(...)` ile tüketilen bildirim temizlendi ve kurulum sonrası eski bildirim iptal edilir (`cancelUpdateNotification`).
    2. `OtaUpdateManager.downloadAndInstall()` artık indirilen APK dosyasını kurulum öncesi `packageManager.getPackageArchiveInfo()` ile inceleyerek gerçek paket adı (`com.yazili.cocuktakip`) ve gömülü `archiveCode > installedCode` (ve `>= expectedVersionCode`) doğrular; GitHub Actions henüz yeni APK'yı yayınlamadan eski sürüm APK inerse kurulum döngüsünü durdurur ve anlamlı uyarı verir.
    3. `OtaUpdateManager.checkForUpdate()` `/version?t=<timestamp>` + `Cache-Control: no-cache, no-store` ile önbellekli eski `version.json` yanıtlarını engeller ve `compareVersionNames()` ile sürüm adının geri düşmesini önler.
    4. `GuardianRepository` kapatılan sürüm kodunu (`ota_dismissed_code`) kalıcı hatırlayıp otomatik tekrarı engeller ve `ota_last_notified_code` ile aynı sürüm için yinelenen bildirim gönderimini keser.
- **v1.2.0 Yenilikleri:**
  - **Otomatik Shopier Webhook & `server/data/shopier_orders.json`:** `POST /api/shopier/webhook` ve `POST /webhook/shopier` uçları `20–40 TL -> PRO_MONTHLY`, `100–250 TL -> PRO_YEARLY`, `300+ TL -> SCHOOL` eşleştirmesi yapar; notta geçerli Aile/Cihaz kodu varsa doğrudan `EG-...` HMAC anahtarı üretir, yoksa `EG-GIFT-<8HEX>` evrensel tek kullanımlık kod üretip `server/data/shopier_orders.json` dosyasına kaydeder.
  - **Siparişimden Kodumu Getir (`/api/claim-order`, `/checkout`, `LicenseGateScreen.kt`, `LicenseManager.kt`):** Müşteri E-posta veya Shopier Sipariş No ile `POST /api/claim-order` üzerinden `EG-GIFT-...` kodunu getirip tek tıkla **"Bu Cihaza Uygula"** ile lisansını kalıcı hale getirebilir (`saveVerifiedActivation` hem offline `EG-...` hem sunucu onaylı `EG-GIFT-...` kodlarını saklar).
  - **Admin Shopier Siparişleri (`/admin/license` & `/api/admin/shopier-orders`):** Gelen tüm Shopier siparişleri, iletişim bilgileri ve kod kullanım durumu **"📦 Son Shopier Siparişleri & Otomatik Kodlar"** kartından izlenebilir.
  - **Evrensel WhatsApp Destek Linki:** Telefon numarası `+` / boşluk temizlenerek `905XXXXXXXXX` biçimine getirilir ve her yerde `https://api.whatsapp.com/send?phone=<NUMARA>&text=...` evrensel bağlantısı kullanılır; numara tanımlı değilse kırık link engellenir (`WHATSAPP_PHONE`, `DEFAULT_WHATSAPP_PHONE` veya `/admin/license` ayarı).
- **v1.1.9 Yenilikleri:**
  - **Seçilebilir 3 Paket & Doğrudan Shopier POS (`POS_LINK_*`) + WhatsApp Destek (`WHATSAPP_PHONE`):** `server/server.js` `/checkout` sayfasında Pro Aylık (`₺25`), Pro Yıllık (`₺150`) ve Okul & Destekçi (`₺500`) tıklanabilir paket kartlarına dönüştürüldü; tanımlı `POS_LINK_MONTHLY` / `POS_LINK_YEARLY` / `POS_LINK_SCHOOL` linki varsa kartla öde doğrudan ilgili Shopier ekranını açar. Ana sayfa ve `/checkout` üzerine `WHATSAPP_PHONE` destekli **"WhatsApp Destek & Danışma Hattı"** butonu eklendi.
  - **7g / 30g / 365g / Ömür Boyu Hediye Kodları:** `GIFT_7D` (`7` gün) ve `LIFETIME` (`36500` gün) planları hem `server/server.js` hem `LicenseGenerator.kt` içine eklendi ve `/admin/license` üzerinden tek tıkla üretilip `/checkout` üzerinden etkinleştirilebilir hale getirildi.
  - **Okul Modunda Anında Eğitim Dışı Oyun/Eğlence Engelleme:** `GuardianRepository.isSchoolAllowedPackage()` ve `isAppCurrentlyBlocked()` güncellenerek okul/ders saati aktifken `appRules`'ta henüz yer almasa dahi MEBİ, EBA, Derslig, Okulistik, Morpa Kampüs, sözlük/hesap makinesi ve velinin seçtiği eğitim uygulamaları dışındaki tüm oyun/video/sosyal uygulamalar `AccessibilityService` + `MonitorService` ile anında engellenir.
  - **Ayarlar/Kaldırma/İzin Kapatma Ekranlarında Uyarı Yerine Anında Veli PIN Kilidi:** `OverlayLockManager.showTamperPinLock()` + `GuardianAccessibilityService.kt` ile App Info, Kaldır, Durmaya Zorla, Erişilebilirlik, Cihaz Yöneticisi, Kullanım Erişimi veya VPN ekranları açıldığında veliye gereksiz uyarı göndermeden tam ekran Veli PIN doğrulaması getirilir; yanlış PIN veya geri çıkışta ana ekrana yönlendirilir.
- **v1.1.8 Yenilikleri:**
  - **Türkçe Eğitim Kilidi & Font Uyumu:** `ParentLocationAndAppsPanels.kt` ve `CommonComponents.kt` içinde bazı cihaz yazı tiplerinde `'n` olarak bozulan `→` karakteri tamamen kaldırıldı; Veli Ana Ekranındaki özet `"🎓 Eğitim Kilidi • 30 dk oyun sonrası 30 dk ders"` + `"Düzenle"` rozetiyle net ve taşmasız hale getirildi.
  - **Uyku & Okul Rutini Bağımsız Düzenleme:** `CommonComponents.kt` `DailyAndWeeklyPlanOverviewCard` üzerinde hem `🌙 Uyku Rutini` hem `🏫 Okul Rutini` kutuları doğrudan tıklanabilir yapıldı; Uyku/Okul aktif anahtarları ve hafta içi/hafta sonu saatleri yerel taslak state (`expanded`, `dailyRoutine.updatedAt`) ile tutularak uyku değiştirilirken okul saatlerinin sıfırlanması engellendi.
  - **Makul Fiyatlandırma & Görünür Kredi Kartı Ödemesi + Kalıcı HF Secrets Koruması:** `server/server.js` (`PLAN_CATALOG`, `/`, `/checkout`, `/admin/license`) ve `LicenseGateScreen.kt` içinde fiyatlar **₺25 / ay**, **₺150 / yıl**, **₺500 / okul** olarak güncellendi. `/checkout` sayfasına her zaman görünür **Kredi / Banka Kartı (iyzico / PayTR / Shopier)** ödeme bloku, `/admin/license` paneline **Aktif Ödeme Durumu & Güvenlik** kartı + iyzico/PayTR link alanları eklendi. `mergeStoredPaymentConfig()` ile HF Secrets/ortam değişkenlerinin boş dosya değerleriyle ezilmesi engellendi ve `/api/payments/webhook` ucu Shopier/PayTR `form-urlencoded` formatını destekleyecek şekilde genişletildi.
  - **Ücretsiz Statik Web Tanıtım Sayfası:** GitHub Pages, Cloudflare Pages ve Netlify üzerinde sıfır maliyetli 7/24 statik vitrin için [`docs/index.html`](docs/index.html) eklendi.
- **v1.1.7 Yenilikleri:**
  - **Günlük & Haftalık Plan Başlık ve Satır İçi Düzenleme:** `CommonComponents.kt` `DailyAndWeeklyPlanOverviewCard` başlığındaki sıkışma (`weight(1f)` + `softWrap = false`) giderildi; Veli Ana Ekranından doğrudan `Aç & Düzenle ▾` ile Uyku/Okul saatleri ve 7 günlük `Pzt–Paz` planı açılıp düzenlenebiliyor.
  - **Yanlış SOS ve Kurulum İzni Uyarılarının Engellenmesi:** Kilit açılırken veya ekran uyanırken yanlışlıkla SOS tetiklenmesini önlemek için `OverlayLockManager.kt` ve `MainActivity.kt` SOS butonlarına 2 sn başlangıç koruması + 2 dokunuşlu 5 sn onay (`"⚠️ Onaylamak İçin Tekrar Dokunun"`) eklendi. `GuardianUiState.initialSetupPermissionsCompleted` ve `grantSetupPermissionGraceWindow()` ile kurulum/izin sihirbazı sırasında veliye sahte tamper/izin uyarısı gitmesi engellendi.
  - **Boş Çocuk Adı ile QR Eşleştirme:** `AddDeviceOrParentQrDialog` varsayılan olarak `"Yeni Çocuk"` (`bindToSelectedChild = false`) seçili açılır; `SetupAndPairingScreen.kt` yalnızca QR içinde `childId` varsa adı ön-doldurur, yeni çocuk eşleştirmede isim alanı boş (`""`) gelir.
  - **30 Dk Eğlence Eşiği & 30 Dk Eğitim Kilidi + Süre Sonu Yazılı/Sesli Bildirim:** `EducationTaskConfig.entertainmentThresholdMinutes` tekrar `30` dakika yapıldı ve tüm eğlence/oyun/tarayıcı kullanımları sayaca dahil edildi; `ParentWebAndEduTab` ve Veli Ana Ekranında 30 dk eğitim kilidi ayarları öne çıkarıldı. `Süre & Sayaç ▾` menüsüne `💬 Süre Sonu Yazılı/Sesli Mesaj` eklendi ve `onCountdownExpired()` anında kilit ekranı + TTS + `NotificationHelper.showParentAlert` yerel bildirimi tetikleniyor.
  - **Hugging Face Tanıtım & İndirme Sayfası:** `https://gokcekag-evlatguvende.hf.space/` yayında ve `v1.1.7` rozetine güncellendi.
- **Otomatik Dağıtım Kuralları (GitHub & Hugging Face Spaces):**
  1. Hugging Face Spaces güncellemeleri her zaman `.\deploy-hf.ps1` komutuyla gönderilir (asla `git push hf HEAD:main` ile `android/` ikili dosyaları gönderilmez).
  2. Android tarafında değişiklik yapıldığında ve yeni sürüm hazırlandığında `versionCode` + `versionName` değerlerini güncelle, `git push origin HEAD:main` komutuyla GitHub Actions otomatik APK derlemesini tetikle.
- **Ajan/Skill/Loop Altyapısı (`.agents/skills/evlatguvende-dev/SKILL.md`):** Token koruma kuralı, çekirdek dosya haritası, 8 GB RAM Gradle parametreleri ve 4'lü otonom rol denetim döngüsü (Mimar → Türkçe/UX → Veli → Çocuk) tanımlandı.
- **v1.1.6 Özellikleri & Düzeltmeleri:**
  1. **QR Aile Kodu Kilidi & Tam Senkron (`SetupAndPairingScreen.kt`, `GuardianRepository.kt`, `ParentDashboardScreen.kt`, `server/server.js`):**
     - `SetupAndPairingScreen` içinde `rememberSaveable` + `qrLockedFamilyCode` kilidi eklenerek kamera tarayıcı dönüşünde/rol seçiminde aile kodunun rastgele değişmesi engellendi; okunan veli karekodundaki kod doğrudan cihaza işlenir.
     - Sunucuda `room.childProfiles` önbelleği ve `PARENT_LIST`/`REGISTERED` senkronuyla eklenen 2. veli ve çocuklar her iki veli panelinde anında görünür; `DEVICE_LIST` boş `childId` için güvenli yedek kimlik üretir; bağlı veliler ilk açılış ve ayarlarda açıkça listelenir.
  2. **İlk Açılışta Günlük & Haftalık Plan (`CommonComponents.kt`, `ParentLocationAndAppsPanels.kt`, `ChildDashboardScreen.kt`):**
     - Hem Veli hem Çocuk ilk açılış ekranına `DailyAndWeeklyPlanOverviewCard` (Uyku/Okul rutini + 7 günlük `Pzt–Paz` plan şeridi + bugünkü ders programı özeti) eklendi.
  3. **Ödeme, Yakınlara VIP & Çekiliş Sistemi (`server/server.js`, `LicenseGenerator.kt`, `LicenseGateScreen.kt`, `MainActivity.kt`, `AndroidManifest.xml`):**
     - `GIFT_1M`, `GIFT_1Y`, `VIP_FAMILY` planları + `PlayBillingConfig` modüler katmanı + `FAMILY_LICENSE_SYNC` aile boyu uzaktan açılış eklendi.
     - Veli ekranında IBAN/FAST sipariş (`POST /api/orders/create`), Türkiye kart sağlayıcı linkleri (Shopier/iyzico/PayTR `/checkout`) ve tek kullanımlık hediye/çekiliş kodu kullanımı (`POST /api/license/redeem`, `evlatguvende://redeem?code=...`); çocuk ekranında *"Veli Lisansı Bekleniyor"* görünümü eklendi.
  4. **Hugging Face Spaces Tanıtım & APK İndirme Sayfası (`server/server.js` `renderLandingPage`):** `GET /` modern Türkçe tanıtım, kurulum adımları, fiyatlandırma ve doğrudan APK indirme sayfasına dönüştürüldü (`test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`, `GuardianCoreTest`: `35/35 PASS`, `compileReleaseKotlin`: `BUILD SUCCESSFUL`).
- **v1.1.5 (OTA Bildirim & Tek Dokunuşlu Kurulum Onarımı — vC 29) Düzeltmeleri:**
  1. **Sunucu `apkAvailable` Tespiti (`server/server.js`, `server/version.json`):** `readVersionInfo()` yerel APK yoksa dahi harici `https://github.com/...` indirme adresi geçerliyse `apkAvailable: true` ve çözülmüş `downloadUrl` döndürür; `/health`, `/version`, `REGISTERED.latestVersion` ve `BROADCAST_UPDATE` (`APP_UPDATE_AVAILABLE`) tüm cihazlara bildirimi ulaştırır.
  2. **Android OTA Doğrulama Birleştirme (`OtaUpdateManager.kt`, `GuardianRepository.kt`, `ParentDashboardScreen.kt`):** `extractUpdateInfo()` + `shouldOfferUpdate()` ile hem polling hem WebSocket bildirimleri tek yardımcıda birleştirildi; harici HTTPS `downloadUrl` olduğunda güncelleme diyaloğu/bildirimi güvenle tetiklenir (`Güncelle & Bildir` butonu ile tüm aile cihazlarına yayınlanabilir).
- **v1.1.4 (QR Eşleştirme & Çift Yönlü Senkronizasyon — vC 28) Düzeltmeleri:**
  1. **QR Ayrıştırma ve URL Normalizasyonu (`QrHelper.kt`, `SetupAndPairingScreen.kt`, `MainActivity.kt`):**
     - `DEFAULT_WS_URL = "wss://gokcekag-evlatguvende.hf.space"` ve `normalizeWsUrl()` ile eski `takiple.onrender.com` / `http(s)` bağlantıları otomatik göç edilir.
     - Saf Kotlin JSON ayrıştırma + `evlatguvende://` + `familyId`/`familyCode`/`parentId`/`role`/`childId` parametreleri desteklenir; ilk kurulum ekranında QR tarayıcı rol seçimi olmadan da görünür ve `preferredChildId` `completeSetup` içine aktarılır.
  2. **Sunucu Kayıt ve Otomatik Senkronizasyon (`server/server.js`, `RelayClient.kt`):**
     - `REGISTER` hem `familyCode` hem `familyId` kabul eder; çocuk kayıtlarında `childName` ve `gradeLevel` da oda kayıtlarında saklanıp `DEVICE_LIST` ile yayınlanır.
     - Çocuk bağlandığında sunucu `REQUEST_SNAPSHOT` gönderir; veli bağlandığında `DEVICE_LIST`, `CHILD_SNAPSHOT` ve `CHILD_POOL_SYNC` otomatik gönderilir; ilk `CHILD_SNAPSHOT` geldiğinde `DEVICE_LIST` tazelenir.
  3. **Veli Paneli Anında Görünüm ve Kalıcılık (`GuardianRepository.kt`, `ParentDashboardScreen.kt`):**
     - `DEVICE_LIST` artık henüz panelde olmayan yeni eşleşmiş çocuk profillerini ve cihazlarını doğrudan `state.children` listesine ekler; `persistConfig(immediate = true)` ile `SharedPreferences.commit()` kullanılarak uygulama kapansa bile eşleşen çocuklar korunur.
     - `AddDeviceOrParentQrDialog` içinde `Yeni Çocuk` / `Mevcut Çocuk Cihazı` seçimi ve eşleşme gerçekleştiğinde QR diyalogunun otomatik kapanması eklendi; `LicenseGenerator.verifyLicenseKey` içinde `PRO_MONTHLY`/`PRO_YEARLY` kanonik plan eşlemesi onarıldı (`GuardianCoreTest`: `35/35 PASS`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`, `compileReleaseKotlin`: `BUILD SUCCESSFUL`).
- **Hugging Face Spaces Dağıtımı:** `Dockerfile` + `.dockerignore` (Node 18 Alpine, `EXPOSE 7860`, `PORT=7860`), `GET /` vitrin sayfası, OTA `downloadUrl` → `https://github.com`, yerel APK sunumu durduruldu.
- **v1.0.0 (AutoSize & Tam Metin Görünümü — vC 23) Özellikleri & Düzeltmeleri:**
  1. **Dinamik `AutoSizeText` (`CommonComponents.kt`, `ParentLocationAndAppsPanels.kt`):**
     - `onTextLayout` (`didOverflowWidth || didOverflowHeight`) ve flicker önleyici `drawWithContent` ile otomatik küçülen yazı bileşeni (`AutoSizeText`) oluşturuldu.
     - Üst çocuk seçici kartlarında (`CompactChildChipCard`) tek kelimelik (`AHMETHAN`), çift (`MEHMET AKİF`) veya üç isimli (`ZEYNEP ELA NUR` -> çok kelimelide max 2 satır) çocuklar 360dp ekranlarda dahi kesilmeden sığar.
  2. **Kesilmesiz `Beklemede` / `Aktif` Durum Rozeti (`CommonComponents.kt`, `ParentLocationAndAppsPanels.kt`):**
     - `StatusPill` içine `wrapContentWidth()` + `softWrap = false` eklendi.
     - `MinimalistSelectedChildCard` ve `FamilyCircleHeroCard` içinde isim `AutoSizeText` + rozet (`Beklemede`, `Aktif`, `Kilitli`, `Serbest`) kendi satırında ayrılmış boşlukla gösterilerek `"Bek"` kesilmesi önlendi.
  3. **Tam Genişlikli Cihaz Seçici Çubuğu (`ParentLocationAndAppsPanels.kt`):** `MinimalistSelectedChildCard` cihaz seçicisi `fillMaxWidth()` tam genişlikte çubuk + `AutoSizeText` olarak eylem butonlarının üstüne alındı (`AHMETHAN TABLET` dahil tam cihaz adları okunur; `GuardianCoreTest`: `28/28 PASS`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`, Release APK `23,682,663 B`, `MD5: 57D1BA0625E8554F64DFBC92A36B9111`, `SHA-256: E8F32A53B429B0D81A604D4DCFDC4A18F4A7107E27E13548142AF8F328175937`).
- **v1.0.0 (UI & İzolasyon İyileştirmesi — vC 22) Özellikleri & Düzeltmeleri:**
  1. **Öğrenci Paneli Çift Kart Temizliği & Pastel Pedagojik Tasarım (`ChildDashboardScreen.kt`, `DailyContentCards.kt`):**
     - `ChildHomeTab` içindeki tekrar eden `DailyAphorismCard`/`DailyAyahCard` bloğu kaldırıldı (ekranda her ikisinden yalnızca birer adet).
     - Yumuşak pastel arka plan (`#F6FBF9`), zümrüt/nane süre kartı (`#ECFDF5`), sıcak krem özlü söz kartı (`#FFFBEB`), ferah turkuaz ayet kartı (`#F0FDFA`) ve kaydırmasız tek bakışta aksiyon sırasıyla odaklanmayı destekleyen pedagojik görünüm sağlandı.
  2. **Veli Paneli Tam Çocuk İsimleri, İzole Cihaz Listesi & "Detaylar" Butonu (`ParentLocationAndAppsPanels.kt`, `GuardianRepository.kt`):**
     - `Kids360ParentHomeOverview` üst çocuk seçici tek satırda tüm çocukları (`maxLines = 1, softWrap = false, overflow = TextOverflow.Clip` ve dinamik yazı boyutu) kaydırmasız gösterir; isimler kesilmez.
     - `MinimalistSelectedChildCard` üzerinde `Detay →` etiketi **`Detaylar`** olarak güncellendi; `devices` listesi `childId` ile filtrelenip tekilleştirildi. `GuardianRepository` (`handleSnapshotFromChild`, `applyProfileToState`, `devicePoolForChild`, `jsonToChildren`) çapraz cihaz sızıntısını temizler.
  3. **Gelişim Sekmesi Grafik Düzeni (`UsageCharts.kt`, `WellbeingCalculator.kt`):**
     - Sağ sütunda taşan `Haftalık` Chip yerine başlık altında 3 eşit genişlikli dönem düğmesi (`Günlük`, `Haftalık`, `Yıllık`) eklendi.
     - `WellbeingCalculator.buildLast7DaysSeries` ile haftalık sütunlar `Pzt..Paz` gün adlarıyla, günlük görünüm `Eğitim`, `Video`, `Oyun`, `Sosyal`, `Diğer` sütunlarıyla, yıllık görünüm `Oca..Ara` ay adlarıyla X ekseni altında hizalandı (`GuardianCoreTest`: `28/28 PASS`, `test_server.js`: `ALL MULTI-DEVICE SERVER TESTS PASSED`, Release APK `23,666,279 B`, `MD5: 7EA1ACFBA3B08918CC6840BEDED34676`, `SHA-256: 21327FD44E481245E88A7FE76AD89F878EB9996CC3540E34F8E887B54870653C`).
- **v1.0.0 (Minimalist Arayüz — vC 21) Özellikleri & Düzeltmeleri:**
  1. **Kaydırmasız Minimalist Veli Ana Ekranı (`ParentLocationAndAppsPanels.kt`, `ParentDashboardScreen.kt`):**
     - Yan yana kompakt çocuk seçici (`CompactChildChipCard`), seçili çocuk için tek kompakt lacivert-turkuaz özet kartı (`MinimalistSelectedChildCard`: fotoğraf, ad/sınıf, batarya/ses modu, canlı kalan süre, tıklanabilir `Haritada Aç ↗` satırı, `Detay →` butonu) ve 4 akıllı açılır/bölünmüş eylem butonu (`⏱ Süre & Sayaç ▾`, `🔒 Kilitle / 🔓 Kilidi Aç ▾` [Ekran Kapatma Modu + Eğitim Yönlendirme + Serbest Mod], `📢 Seslen / Sinyal ▾`, `📱 Cihazlar (N) ▾`).
     - Alt navigasyon çubuğu kısaltıldı (`Ana Sayfa`, `Gelişim`, `Uygulama`, `Web`, `Bildirim`, `softWrap = false` + ellipsis koruması).
  2. **Sadeleştirilmiş Çocuk Detayı (`ParentDashboardScreen.kt`):** `ChildDevicesControlCard` artık bağlı cihazları yatay kompakt seçim kartları (`LazyRow`) halinde üstte sunar ve seçili cihaz için kompakt kontrolleri gösterir (`360dp` taşma yok).
  3. **Minimalist Öğrenci Paneli & Tek Dokunuşlu Google Lens (`ChildDashboardScreen.kt`, `HomeworkAndBehaviorTab.kt`):**
     - `ChildHomeTab`: Kalan süre kartı, Günün Özlü Sözü/Ayeti, 2x2 hızlı aksiyon (`📘 Maarif Sorusu`, `📷 Google Lens`, `🎓 Eğitim Görevi`, `🎯 Hedef & Ödül`) ve tek satır SOS.
     - `HomeworkAndBehaviorTab`: Manuel/API-anahtarlı OCR ödev modülü UI'dan kaldırıldı; yerine tek dokunuşlu **`📷 Google Lens ile Ödev Tara`** (`com.google.ar.lens` -> `google://lens` -> Play Store fallback) + galeriden Lens'e gönderme bırakıldı (`Ses Koçu` ve `Alışkanlık` korundu).
  4. **Senkronizasyon (`GuardianRepository.kt`, `server/server.js`, `server/test_server.js`):** `START_EDU_REDIRECT` komutu ve veli özet bildirimi eklendi; `test_server.js` doğrulandı (`ALL MULTI-DEVICE SERVER TESTS PASSED`), `GuardianCoreTest` `27/27 PASS` (`0` failure/skip), Release APK `23,666,279 B` (`MD5: 1645ED2D05E126D368A5F3A765E89F8C`, `SHA-256: 983E3404CA6AB6DC497CEED3C96057F57091B74B57E497D5BBFA025F0310D514`).
- **Teknoloji Yığını:** Android (Kotlin + Jetpack Compose + Material 3, R8/Minify + ShrinkResources, `arm64-v8a` + `armeabi-v7a`) İstemci & Sıfır Bağımlılıklı Node.js WebSocket Relay Sunucusu (`wss://gokcekag-evlatguvende.hf.space`).
- **OTA & UI Geliştirme Becerisi (Agent Skill — Kalıcı Protokol):**
  - **Token Koruma:** Tüm projeyi taramadan yalnızca çekirdek dosyalara (`GuardianRepository.kt`, `GuardianMonitorService.kt`, `ParentDashboardScreen.kt`, `ChildDashboardScreen.kt`, `server/server.js`) doğrudan erişilir.
  - **State Senkronizasyonu:** Çoklu veli/çocuk işlemlerinde daima `updatedAt` (sunucu UTC zaman damgası) tabanlı **Last-Write-Wins (Son İşlem Geçerlidir)** uygulanır.
  - **Pil & Kota:** Ağ mesajlarında delta/batch/debounce uygulanır; hareketsizlikte GPS frekansı düşürülür; çevrimdışı kilit `SystemClock.elapsedRealtime()` ile garantilenir.
- **v1.0.0 (Final Release — vC 19) Özellikleri & Düzeltmeleri:**
  1. **Akıllı Eğitim Yönlendirmesi & 30 Dk Otomatik / Veli Onaylı Görev Sistemi (`Models.kt`, `EducationalCatalog.kt`, `GuardianRepository.kt`, `GuardianMonitorService.kt`, `GuardianAccessibilityService.kt`, `MainActivity.kt`, `ParentLocationAndAppsPanels.kt`):**
     - Oyun, Sosyal Medya, YouTube veya eğlence tarayıcısı kullanımı velinin belirlediği eşiği (`educationTask.entertainmentThresholdMinutes`) aştığında cihaz körü körüne kilitlenmek yerine **`EducationRedirectGateScreen`** devreye girer.
     - Veli seçimli dijital platformlar (**MEBİ, EBA, Derslig, Okul Akademi**, yüklü seçili eğitim uygulamaları veya özel `https://...` web linki) yönlendirme sırasında izinli (`isEducationWhitelistedPackage`) kalır; `SafeBrowserScreen` / `GuardianMonitorService` üzerinde **30 dakika (`1800` sn)** çalışma doğrulandığında (`recordEduRedirectSecondTick`) kilit otomatik kalkar (+15 dk, +10 ⭐ + TTS tebrik).
     - Fiziksel / aile içi görevlerde (*Kitap okuma, Ders çalışma, Sınava hazırlanma, Ev işlerine yardım, Zeka/kutu oyunu*) çocuk **"Görevi Tamamladım (Veliye Bildir)"** (`PHYSICAL_TASK_REQUEST`) basar, veli paneldeki **"Görevi Onayla / Ekranı Aç"** (`APPROVE_EDU_TASK`) butonuyla ekranı uzaktan açar.
  2. **Veli Panelinde Tıklanabilir Canlı Konum (`ParentLocationAndAppsPanels.kt`, `ParentDashboardScreen.kt`):** `FamilyCircleHeroCard` ve `Kids360ChildProfileCard` üst konum rozetleri aktif tıklanabilir buton yapıldı; dokunulduğunda `geo:$lat,$lng?q=...` ile Haritalar uygulamasını açar (harici uygulama yoksa uygulama içi rota haritasına kaydırır).
  3. **Ödev Tarayıcı API Kaydetme Onarımı & Google AI (Lens) Modu (`HomeworkAndBehaviorTab.kt`, `GuardianRepository.kt`, `AndroidManifest.xml`):**
     - API anahtarı yapıştırıldığında sağlayıcı (`gemini` / `openrouter`) otomatik tanınır, `"none"` sıfırlanma hatası kaldırıldı ve ayar hem `state_json` hem `kalkan_persistent_identity` (`persistent_hw_provider`, `persistent_hw_key`) içinde kalıcı saklandı.
     - Anahtarsız doğrudan kullanım için **"Google AI (Lens) ile Çek & Çöz"** + **"Lens Galeri"** butonları eklendi (`com.google.ar.lens` / `com.google.android.googlequicksearchbox` `<queries>` bildirimi + `ACTION_SEND` + `lens.google.com` fallback).
  4. **Önceki Kilit & Güç Tuşu Güvenliği Korundu:** Fiziksel güç menüsü (`Power Dialog`) muafiyeti (`suppressForPowerMenu`, `isEssentialSystemPackage`) ve çevrimdışı yerel Veli PIN + 6 haneli `computeEmergencyRecoveryCode` mekanizmaları eksiksiz korundu.
  5. **4'lü Rol Denetimi (v1.0.0 — vC 19) — Tümü 100/100 Tamam:**
     - **Döngü 1 (Kıdemli Sistem Mimarı — 100/100):** R8 + ShrinkResources derleme (`compileDebugKotlin` & `compileReleaseKotlin` 0 hata), `test_server.js` (**PASS** — 30 dk eğitim görevi, fiziksel görev onayı, çoklu veli sync), `GuardianCoreTest` (`26/26 PASS`, 0 hata/atlama), APK `23,649,895 B` (`22.55 MB`, MD5 `268003B454121874E4FE956C19AC2785`).
     - **Döngü 2 (Türkçe Dil Bilimci & Eğitim Uzmanı — 100/100):** Tüm UI metinleri, TTS anonsları, Maarif/MEBİ/EBA/Derslig/Okul Akademi yönlendirme mesajları net, motive edici ve pedagojik tonda doğrulandı.
     - **Döngü 3 (Veli Gözü — 100/100):** Tıklanabilir üst kart konumu, eğitim platformu/fiziksel görev atama + onay butonu ve ödev API kayıt/Google AI (Lens) akışları doğrulandı.
     - **Döngü 4 (Çocuk/Öğrenci Gözü — 100/100):** Eğlence eşiği sonrası eğitim ekranına geçiş, 30 dk dolduğunda otomatik kilit açılımı, güç tuşu serbestliği ve döngüsüz PIN doğrulandı.
- **v3.8.2 (Önceki Sürüm — vC 18, Tablet Güç Menüsü Koruması, Çevrimdışı PIN Deadlock Çözümü & Geriye Dönük Uyumluluk):**
  1. **Fiziksel Güç Menüsü (Power Dialog) Kesin Serbestliği (`OverlayLockManager.kt`, `GuardianAccessibilityService.kt`, `GuardianMonitorService.kt`, `GuardianRepository.kt`):** `"android"`, `"com.android.systemui"`, `"globalactions"`, `"powerkeeper"`, arama ve ana başlatıcılar (`isEssentialSystemPackage`) asla engellenmez; `GlobalActions` / `Shutdown` / güç kapatma menüsü algılandığında `OverlayLockManager.suppressForPowerMenu(15_000L)` kilit penceresini geçici olarak kaldırır, `MainActivity` kilit intent'i ve `FLAG_LAYOUT_IN_SCREEN` sistem güç menüsünü bastırmaz.
  2. **Çevrimdışı Veli PIN & Kurtarma Kodu Deadlock Koruması (`OverlayLockManager.kt`, `MainActivity.kt`, `GuardianRepository.kt`, `Models.kt`, `ParentDashboardScreen.kt`):** Kilit overlay'i (`ScrollView` + `isFillViewport = true`) ve `DeviceLockedScreen` (`imePadding() + verticalScroll`) tablet klavyesi açıldığında dahi PIN kutusu ile kilidi aç butonunu görünür/tıklanabilir tutar. `parentPin` ayrıca `kalkan_persistent_identity` (`persistent_parent_pin`) içinde yedeklenir; `computeEmergencyRecoveryCode(familyCode)` ile internet ve sunucu bağlantısı tamamen yokken bile 6 haneli yerel kurtarma koduyla kilit 1 saniyede açılır. `unlockByParentPin`, `UNLOCK_DEVICE` ve `setManualUnlock(true)` artık `countdownElapsedDeadlineMs` ve cihaz listesi kilit bayraklarını tamamen sıfırlar.
  3. **Geriye Dönük Komut Uyumluluğu (`GuardianRepository.kt`, `server/server.js`, `server/test_server.js`):** Eski/yeni veli-çocuk sürümlerinden gelen `LOCK`, `UNLOCK`, `PIN_UNLOCK`, `REMOTE_UNLOCK` tip/komutları `LOCK_DEVICE`/`UNLOCK_DEVICE` biçimine normalize edilir ve ortak `LOCK_STATE` LWW kovasında işlenir (`updatedAt == 0` legacy kilit açmalar asla düşürülmez).
  4. **3'lü Rol Denetimi (v3.8.2 — vC 18) — Tümü 100/100 Tamam:**
     - **Döngü 1 (Kıdemli Android Sistem Mimarı):** `OverlayLockManager` pencere bayrakları, `AccessibilityService`/`MonitorService` güç menüsü muafiyeti, `countdownElapsedDeadlineMs` sıfırlama ve deadlock-free `unlockByParentPin` doğrulandı (`test_server.js` PASS, `GuardianCoreTest` `25/25 PASS`, `assembleRelease` `BUILD SUCCESSFUL`, APK `23,617,063 B`, MD5 `10DEE3E1DF2ED515DB716CA2D7989FCC`).
     - **Döngü 2 (Veli Gözü):** İnternetsiz ortamda Veli PIN / `ParentAlertsAndSettingsPage` Çevrimdışı Kurtarma Kodu ile 1 saniyede açılış ve uzaktan `UNLOCK` / `PIN_UNLOCK` / `UNLOCK_DEVICE` komutlarının anında işlemesi doğrulandı.
     - **Döngü 3 (Çocuk/Öğrenci Gözü):** Tablet kilitliyken fiziksel güç tuşu kapatma/yeniden başlatma menüsünün kilit overlay'i altında kalmadığı ve normal kilit/klavye deneyiminin kararlı olduğu doğrulandı.
- **v3.8.1 (Önceki Sürüm — vC 17, Başlatıcı İkonu & Play Store Görseli):**
  - `new_icon.png` (1024x1024) dış beyaz kenarlardan arındırılarak (`175..849` tam dolgu) standart `mipmap-mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi` başlatıcı ikonlarına (`ic_launcher.png` 48..192, `ic_launcher_round.png` 48..192), `mipmap-anydpi-v26` uyarlanabilir ikonlara (`ic_launcher_foreground.png` & `ic_launcher_background.png` 108..432, radyal yumuşatılmış geçiş) ve `play_store/icon_512.png` (512x512) dosyasına dönüştürüldü. `AndroidManifest.xml` `@mipmap/ic_launcher` + `@mipmap/ic_launcher_round` olarak güncellendi (`ic_launcher_shield.xml` bildirim küçük ikonu olarak korundu).
  - Release APK (`assembleRelease`, 8 GB RAM sınırı `-Xmx2048m -XX:MaxMetaspaceSize=512m`) → `BUILD SUCCESSFUL`, çıktı `23,617,063 B` (`22.52 MB`, `MD5: 8C42565309C114870E7F5702EB3B8148`).
- **v3.8.0 (Önceki Sürüm — vC 16, Kids360 UX/UI Standartları & LWW Senkronizasyonu):**
  1. **Ortak Profil Görseli Senkronizasyonu (`CommonComponents.kt`, `server.js`, `GuardianRepository.kt`):** Ebeveyn ve çocuk profil görselleri max `160px` JPEG (72 kalite) ile sıkıştırılıp `data:image/jpeg;base64,...` formatına çevrilir; `PROFILE_AVATAR_UPDATE` / `PROFILE_AVATAR_SYNC` + `PARENT_LIST` ile oda durumunda (`room.profileAvatars`) saklanır ve tüm ebeveyn ile çocuk cihazlarında eşzamanlı görünür (`LwwConflictResolver`).
  2. **Çift Yönlü Ebeveyn İşlem Bildirimi & Last-Write-Wins (`server.js`, `GuardianRepository.kt`, `Models.kt`):** Ebeveyn komutları (`COMMAND`, `POLICY_UPDATE`) `updatedAt` + `actorTitle` + `actionSummary` ile sunucudan geçer; eski zaman damgalı çakışan işlemler reddedilir (`shouldAcceptLww`). Diğer ebeveyne `NotificationHelper.showParentAlert` ile anlık Türkçe bildirim düşer (örn. *"Baba, Ahmet'in cihazına +5 dk süre ekledi"*).
  3. **Kart Odaklı Modern Veli Ana Ekranı & Sade Çocuk Detay Sayfası (`ParentLocationAndAppsPanels.kt`, `ParentDashboardScreen.kt`):** İlk açılışta yalnızca ferah `Kids360ChildProfileCard` listesi (+5 dk hızlı süre ekleme, kilit/aç `Switch`, canlı geri sayım sayacı, Seslen/Süper Sinyal butonları, haritaya 1-tık konum erişimi) görünür; karta dokunulduğunda yalnızca o çocuğa özel detay sayfası açılır (`FamilyCircleHeroCard`, `Kids360AppUsagePreviewCard`, `ParentSafeZoneAndMapCard`, `DailyAphorismCard`, `DailyAyahCard`).
  4. **Pil, Veri Kotası & Çevrimdışı `elapsedRealtime()` Güvenliği (`GuardianMonitorService.kt`, `GuardianRepository.kt`, `Models.kt`):** Sabit kalındığında (3 dk hareket <25 m) GPS aralığı otomatik `300s / 50m` düşük güç moduna iner; `CHILD_SNAPSHOT` delta digest + 45s eşik ve `LOCATION_UPDATE` 15m/60s debounce ile veri kotası korunur. İnternet kopsa bile `MonotonicClock.elapsedRealtimeMs()` yedek zamanlayıcısı (`countdownElapsedDeadlineMs` ve `lastUsageElapsedStampMs`) 00:00'da ekranı kilitler.
  5. **3'lü Rol Denetimi (v3.8.0 — vC 16) — Tümü 100/100 Tamam:**
     - **Döngü 1 (Yazılım Mimarı):** `updatedAt` LWW + sunucu avatar saklama, `elapsedRealtime()` çevrimdışı sayaç ve `160px` Base64 avatar sıkıştırması `node server/test_server.js` (PASS) & `GuardianCoreTest` (24/24 PASS) ile doğrulandı. APK: `22,919,799 B` (21.86 MB, MD5 `0C4F76A882EBF6A6EB05387BDABBF8A7`).
     - **Döngü 2 (Veli Gözü):** Ana ekranda yalnızca Kids360 çocuk kartları ve 5 hızlı eylem alanı, diğer veliye bildirim (`actionSummary`) ve ortak profil görselleri doğrulandı.
     - **Döngü 3 (Çocuk Gözü):** Hareketsiz düşük güç GPS, internet kesilse bile çalışan çevrimdışı kilit zamanlayıcısı ve +5 dk Maarif/Günün Ayeti ödülleri doğrulandı.
- **v3.7.0 (Önceki Sürüm — vC 15):**
  1. **Findmykids Tarzı "Aile Çevresi" Üst Kartı (`ParentLocationAndAppsPanels.kt`):** Tek dokunuşla çocuk seçimi altında avatar, canlı konum/bölge özeti (`placeStatusSummary` ör. `"Okul · 12 dk"`), pil `%`, ses profili (`Sesli` / `Titreşim` / `Sessiz`), canlı kalan süre ve **"📢 Süper Sinyal"** / Seslen / Serbest Mod / Kilitle kontrolleri sade tek kartta toplandı.
  2. **Canlı Harita, Güvenli Alanlar (Geofence) ve Rota Çizelgesi (`ParentLocationAndAppsPanels.kt`, `GuardianRepository.kt`, `GuardianMonitorService.kt`):** OpenStreetMap/Leaflet etkileşimli harita üzerinde güvenli/riskli bölge çemberleri (`Ev`, `Okul`, `Kurs` hazır + dokunarak koordinat seçimi), 25m/120sn filtreli rota noktası kaydı (`locationHistory` max 60), geofence giriş/çıkış bildirimleri ve kronolojik rota çizelgesi. Konum dinleyici pil dostu (`60s / 35m`) yapıya getirildi.
  3. **Sessiz Modu Aşan "Süper Sinyal" & Güvenli SOS Ses Bağlantısı (`GuardianVoiceService.kt`, `GuardianRepository.kt`, `ParentDashboardScreen.kt`, `ChildDashboardScreen.kt`):** Veli **"Süper Sinyal"** butonuna bastığında çocuk cihazı sessiz/titreşimde olsa dahi `AudioManager` alarm/müzik sesini maksimuma çekip 4 saniyelik çift tonlu siren çalar (sonrasında ses seviyesini geri yükler). Çocuk SOS başlattığında kritik uyarı + `geo:` konum linki + `GuardianVoiceService.startListenOnly` çevre ses akışı aktif olur (`sosAudioActive`).
  4. **Görsel Uygulama Kullanım İstatistikleri (`ParentLocationAndAppsPanels.kt`, `GuardianMonitorService.kt`):** `UsageStatsManager.queryAndAggregateUsageStats` verisi 30 sn'de bir eşitlenir; `VisualAppUsageList` kullanım süresine göre sıralı renkli ilerleme çubukları, tek dokunuşluk engelleme anahtarı ve günlük süre limit çipleri (`Sınırsız`, `15dk`, `30dk`, `60dk`) sunar. Günün Özlü Sözü ve Günün Ayeti kartları ana akışla sadeleştirildi.
  5. **Rol Denetimi & Doğrulama (v3.7.0 — vC 15):**
     - **Mimar:** Bileşik `childId`/`deviceId` izolasyonu korundu; GPS (`60s/35m`) & 25m rota biriktirme ile pil dostu takip; R8 + ShrinkResources APK boyutu `22,903,415 B` (21.84 MB, MD5 `9AFFAA5E45646EDEF201F3319C80BEB6`).
     - **Veli:** Ana sayfadaki çift kontrol çubuğu sadeleştirildi (`FamilyCircleHeroCard` tek ana kart), Süper Sinyal & Güvenli Alan tanımlama tek dokunuşa indirildi.
     - **Çocuk:** Oyun dostu dokunmayı engellemeyen yüzen sayaç korundu, SOS acil ses akışında şeffaf üst bilgi + durdurma kontrolü eklendi.
     - **Test & Derleme:** `node server/test_server.js` → **PASS** (`ALL MULTI-DEVICE SERVER TESTS PASSED`); `.\gradlew.bat testDebugUnitTest assembleRelease --no-daemon -Dorg.gradle.jvmargs="-Xmx2048m -XX:MaxMetaspaceSize=512m"` → **BUILD SUCCESSFUL** (23/23 birim testi PASS, 0 failure, 0 error, 0 skipped).

## Tamamlanan İşler:
- **Hugging Face Spaces Docker Dağıtımı ve Vitrin Sayfası (18 Aralık 2026):**
  1. **`GET /` Vitrin Sayfası (`server/server.js`):** `renderLandingPage()` fonksiyonu ile kök dizinde modern, mobil uyumlu, lacivert/zümrüt tonlarında Türkçe tanıtım sayfası yayınlandı. Sayfada "EvlatGüvende - Ebeveyn Kontrolü ve Maarif Modeli Eğitim Asistanı" başlığı, 6 özellik kartı (Tek Kumanda Çift Veli Senkronu, MEBİ/EBA/Derslig 30 Dk Otomatik Dönüşlü Eğitim, Akıllı Uyku ve Okul Rutini, Google Lens Ödev Tarayıcı, Günün Ayeti ve Özlü Sözü, Yüksek Öncelikli Risk/VPN Koruması) ve "Hemen İndir (Android APK)" butonu (`https://github.com`) yer alıyor.
  2. **OTA Endpoint Güncellemesi:** `/version` ve `/api/version` yanıtlarındaki `downloadUrl` alanı `https://github.com` olarak override edildi; `server/version.json` dosyası da senkronize edildi.
  3. **Yerel APK Sunumu Durduruldu:** `/download/kalkanrehber.apk` endpoint'i artık 404 + GitHub Releases yönlendirme mesajı döndürüyor; `renderInstallPage()` APK butonunu gizleyip GitHub mesajı gösteriyor (disk ve bant genişliği tasarrufu).
  4. **PORT Düzeltmesi:** `PORT` ortam değişkeni varsayılanı `8765` → `7860` (Hugging Face Spaces standardı) yapıldı; `process.env.PORT` dışarıdan override edilebilir.
  5. **`Dockerfile` (Kök Dizin):** `node:18-alpine` tabanı, `WORKDIR /app`, `COPY server/server.js + server/version.json`, `EXPOSE 7860`, `CMD ["node", "server.js"]`.
  6. **`.dockerignore` (Kök Dizin):** `node_modules`, `.git`, `*.apk`, `KalkanRehber-Release.apk`, `*.aab`, `play_st*`, `MEMORY.*`, `README.md`, `AGENTS.md`, `PROGRESS.md` hariç tutuldu — imaj boyutu küçültüldü.
  7. **Mevcut API Rotaları Korundu:** WebSocket relay, `/health`, `/version`, `/api/version`, `/install`, çoklu veli/çocuk izolasyonu ve tüm mesaj tipleri (`REGISTER`, `COMMAND`, `POLICY_UPDATE`, `PARENT_CHAT`, `PARENT_VOICE`, `CHILD_SNAPSHOT`, `PROFILE_AVATAR_SYNC`, `CHILD_POOL_SYNC` vb.) hiçbir değişikliğe uğramadı. `node --check server/server.js` → geçerli.
- **v1.1.0 Otomatik Uyku & Okul Rutini (vC24):** Günlük rutin yapılandırması, gece yarısını aşan uyku saatleri için yanlışsız zaman aralığı kontrolü, veli açılır kartı, `GuardianMonitorService` yerel saat değerlendirmesi, uyku kilidi/TTS bildirimi, okul saatinde eğitim/iletişim kısıtı ve diğer veliye `updatedAt` + `POLICY_UPDATE` senkronu eklendi. `node server/test_server.js` ve Android unit testleri geçti; Release APK `23,682,663 B`, SHA-256 `6B2BB992EFF2BA3B986AAB8ABA2A046553D4966934B1D2B5FD01BA73C65E5C2B`, paket metadata `24/1.1.0`. Server commit `ecb1b2f` ile GitHub'a push edildi; Render `/health`, `/version` ve indirilen APK `24/1.1.0` olarak doğrulandı.
- **Otomatik Uyku & Okul Rutini (v1.1.0 — vC24):** `DailyRoutineConfig` modeli, hafta içi/hafta sonu uyku saatleri, hafta içi okul/ders saati, gece yarısını aşan zaman aralığı hesaplayıcısı, veli açılır rutin kartı ve çevrimdışı yerel saat değerlendirmesi eklendi. Uyku vaktinde akıllı kilit/TTS, okul vaktinde eğitim+iletişim dışı uygulama kısıtı ve gün bazlı veli esnetme/manuel açma desteği bağlandı; `POLICY_UPDATE` ve diğer veli senkronu için `dailyRoutine` JSON alanı tamamlandı. `node server/test_server.js` ve Android unit testleri güncel sürümle doğrulanıyor; OTA sürümü `1.1.0/vC24` olarak onaylandı.
- **v1.0.0 Bakım Güncellemesi (vC 20):** Kilit PIN alanındaki otomatik odak ve tekrar eden sayaç sonu yan etkisi giderildi; SOS duyurusu `LaunchedEffect(eventId)` ile tekilleştirildi. Ana Sayfa navigasyonu detay/sekme durumunu sıfırlar. Çocuk kilit anahtarı çocuğun tüm cihazlarına `updatedAt` komutu yollar; ana sayfa ve detaylarda cihaza özel 5/15/30/60 dk ve 1-180 dk geri sayım, kilit/aç ve süre ayarı bulunur. Gelişim grafikleri gerçek kategori geçmişi ve bugünkü uygulama dakikalarını/yüzdelerini gösterir; örnek sentetik aylık/yıllık veriler kaldırıldı. TTS `tr-TR`, `0.95` hız, `1.0` ton ve dk/sn açılımıyla ayarlandı. Android birim testleri ve `node server/test_server.js` PASS; Release APK `23,649,895 B` üretildi, OTA kopyası doğrulandı (SHA-256 `D20AE2B06F87EB25F66E473070158DD653D9D3B3779D00BB63A64B5D9EA1AE30`); `main` commit `2dbaf2a` ile push edildi ve Render `/health` `/version` vC20 yanıtlıyor.
- **v3.6.0 (Önceki Sürüm — vC 14):**
  1. **Ortak Günün Ayeti & Ses/Ok Takibi (`DailyContentPool.kt`, `DailyContentCards.kt`, `GuardianRepository.kt`):**
     - `DailyContentPool.ayahForDate()` ve `aphorismForDate()` UTC+3 gün indeksine (`toEpochDay()`) göre tüm veli ve çocuk cihazlarında aynı gün aynı ayeti ve özlü sözü üretir.
     - `DailyAyahCard` yalnızca ekrandaki `surahNumber:ayahNumber` ses dosyasını yükler, `seekTo(0)` ile baştan başlar, `mp.isPlaying && durMs > 0` iken `currentPosition / duration` ile `◀` okunu ilerletir; ayet dinlenip tamamlandığında çocuk cihazına günde 1 kez otomatik `+5 dk` (`rewardDailyAyahCompleted`) ekler.
  2. **Zorunlu Açılış Kilidinin Kaldırılması & `+5 dk` Soru Ödülü (`MainActivity.kt`, `MaarifAndReadingGateScreen.kt`, `GuardianAccessibilityService.kt`, `GuardianMonitorService.kt`):**
     - `maarifGateRequired` açılış/sıfırlama kilidi kaldırıldı; çocuk cihazı normal/serbest kullanımla açılır. İsteğe bağlı çözülen her doğru Maarif/Okuma sorusunda `rewardCorrectQuestionAnswer()` ile anında `+5 dk` (`remainingSeconds += 300`) eklenir ve veli paneline senkronize edilir.
  3. **Serbest Mod Korumalı Geri Sayım & Sesli/Yazılı Uyarı Şablonları (`GuardianMonitorService.kt`, `OverlayLockManager.kt`, `ParentDashboardScreen.kt`, `ParentProfileAndDevicePanels.kt`):**
     - Geri sayım (`countdownEndMs > 0L`) çocuk "Serbest Mod"dayken dahi her saniye akar ve `00:00` olduğunda ekranı kilitleyip seçilen/özel veli mesajını (`COUNTDOWN_END_TEMPLATES`) büyük puntolarla gösterir ve `GuardianVoiceService.speakAnnouncement` ile sesli okur.
  4. **Ortak Çocuk Süresi Havuzu, Bağımsız Cihaz Komutları & Oyun Dostu Yüzen Sayaç (`server.js`, `GuardianRepository.kt`, `GuardianMonitorService.kt`, `OverlayLockManager.kt`):**
     - `server.js` `CHILD_POOL_SYNC` ile aynı `childId` altındaki cihazların günlük kullanım ve bonus sürelerini ortak havuzda toplar; kilitleme, uygulama engelleme, TTS/ses komutları `targetChildId + targetDeviceId` ile izole kalır.
     - `OverlayLockManager.showOrUpdateCountdownPill` `FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE` bayraklarıyla her 10 dakikada bir 5 sn süreyle kalan süreyi gösterir, son 1 dakikada sürekli görünür.
  5. **Modern Veli Üst Paneli, Çoklu Profil Görseli & API Linkleri (`CommonComponents.kt`, `ParentDashboardScreen.kt`, `ParentProfileAndDevicePanels.kt`, `ChildDashboardScreen.kt`, `HomeworkAndBehaviorTab.kt`):**
     - Veli panelinde tek dokunuşlu canlı çocuk seçici üst bar (`LiveChildSelectorBar`) ve hem veli hem çocuk için kalıcı (`filesDir/avatars`) emoji / galeri / kamera selfie seçicisi (`ProfileAvatarPickerDialog`) eklendi.
     - Ödev tarayıcı bulut ayarlarına `Intent.ACTION_VIEW` ile Google Gemini API (`aistudio.google.com/app/apikey`) ve OpenRouter API (`openrouter.ai/keys`) link butonları eklendi.
  6. **Akıllı Pil Uyarısı & Zorunlu Veli Onaylı Yüksek Öncelikli Riskler (`GuardianRepository.kt`, `GuardianAccessibilityService.kt`, `GuardianMonitorService.kt`, `NotificationHelper.kt`, `RiskAnalyzer.kt`):**
     - Pil `%20` ve altına düştüğünde cihaz başına tek seferlik bildirim atılır; `%25` üzerine çıkmadan tekrar bildirim gönderilmez.
     - Riskli konum (`SafeZone.isRiskyZone`), harici VPN (`NetworkCapabilities.TRANSPORT_VPN` & `!GuardianVpnService.isRunning`), yasaklı uygulama girişimi ve oyun içi/sosyal sohbet riskleri (`AccessibilityService` metin taraması) acil sesli uyarı (`NotificationHelper.showUrgentRiskAlert` + TTS) üretir; velide **"Okudum / Durumdan Haberdarım"** onayına kadar tam ekran kalır ve `ALERT_ACKNOWLEDGED` ile diğer veliye bildirilir.
  7. **Doğrulama & Derleme (v3.6.0 — vC 14):**
     - `node server/test_server.js` → **PASS** (`ALL MULTI-DEVICE SERVER TESTS PASSED`).
     - `.\gradlew.bat testDebugUnitTest assembleRelease --no-daemon -Dorg.gradle.jvmargs="-Xmx2048m -XX:MaxMetaspaceSize=512m"` → **BUILD SUCCESSFUL** (22/22 birim testi PASS, 0 skipped/failed). Release APK: `22,837,879 B` (`server/KalkanRehber-Release.apk`).

- **v3.5.0 (Önceki Sürüm — vC 13):**
  1. **Günün Ayeti Birebir Seslendirme & Ok/Vurgu Takibi (`DailyContentCards.kt`):**
     - `REF_TO_SURAH_AYAH` + `#SSAAA` eşleşmesiyle yalnızca ekranda görüntülenen ayetin sure+ayet MP3'ü (`everyayah.com/data/<reciter>/<SSAAA>.mp3` birincil, `cdn.islamic.network` yedek) çalınır.
     - `MediaPlayer` oynatıldığında her zaman `seekTo(0)` ile baştan başlar; `isPlaying == true` yalnızca `setOnPreparedListener` sonrasında aktif olur ve `mp.isPlaying && duration > 0` iken `currentPosition / duration` oranıyla `◀` oku + vurgu ilerler; durdurulunca veya ayet bitince `highlightedIndex = -1` ile sıfırlanır.
  2. **Senkron Geri Sayım, Dinamik Süre Ekleme/Çıkarma ve Hızlı Sayaçlar (`GuardianRepository.kt`, `ParentDashboardScreen.kt`, `ParentProfileAndDevicePanels.kt`, `ChildDashboardScreen.kt`):**
     - `ParentDashboardScreen` + `DeviceDetailPanel` içinde toplam tanımlı süre (`dailyLimitMinutes + bonusMinutesToday`) ve saniyelik akan canlı kalan süre (`MM:SS`) gösterilir.
     - `StickyParentControlBar` ve `DeviceDetailPanel` içine hızlı sayaç butonları (`5dk, 15dk, 30dk, 60dk`) ve dinamik `+dk`/`-dk` süre ayarları eklendi; `applyMinuteAdjustmentLocally` hem aktif geri sayım (`countdownEndMs`) hem günlük kullanım kalan saniyesini (`remainingSecondsToday`) Veli + Çocuk arasında anında (`sendChildSnapshot()`) eşitler, süre `<= 0` olursa anında kilitler.
     - Çocuk cihazında `00:00` (`remainingSeconds <= 0`) olduğu an `isDeviceLocked = true`, Overlay tam kilit ve izinli uygulamalar dışındaki tüm uygulamaların engellenmesi devreye girer.
  3. **Son 1 Dakika Dokunmayı Engellemeyen Yüzen Sayaç (`GuardianMonitorService.kt`, `OverlayLockManager.kt`):**
     - Hem uzaktan hızlı geri sayım (`countdownEndMs > 0L`) hem günlük ekran süresi son 60 saniyeye (`1 <= remainingSeconds <= 60`) girdiğinde kırmızı/uyarı tonlu köşe yüzen sayaç penceresi (`WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE`) açılır; çocuk dokunmalarını engellemez ve `0` olunca kapanıp tam ekran kilit devreye girer.

- **v3.4.0 (Önceki Sürüm — vC 12):**
  1. **Donan Sayaç & Süre Sonu Kilit Kesin Çözümü (`GuardianMonitorService.kt`, `GuardianRepository.kt`, `GuardianAccessibilityService.kt`, `MainActivity.kt`):**
     - Monitor döngüsü `2000ms` → `1000ms` yapıldı; her saniye `countdownEndMs` üzerinden kalan saniye (`MM:SS`, ör. `04:59`, `04:58`) hesaplanıp `StateFlow` ile anlık Child UI'a aktarılır ve her 10 saniyede bir (`tick % 10 == 0`) veliye senkronize edilir.
     - `noteUsageSecondTick(tickCount)` içinde `lastUsageSecondStampMs` hatası giderildi; her saniye gerçek geri sayım akar.
     - `startRemoteCountdown` ve `START_COUNTDOWN` alıcısı veli-çocuk saat farkını önlemek için çocuk yerel saatini + gelen dakika parametresini kullanır, `isManualUnlocked = false` ve `isProtectionActive = true` sıfırlar, `GuardianMonitorService` ve `countdownEndMs` JSON kalıcılığını garantiler.
     - `remainingSeconds <= 0` olduğunda `onCountdownExpired()` anında `isDeviceLocked = true`, `isManualUnlocked = false`, `isProtectionActive = true` ayarlar; `OverlayLockManager.showLock(...)` + `GuardianAccessibilityService` + `MainActivity` içi `DeviceLockedScreen` fallback devreye girerek izinli uygulamalar dışındaki tüm uygulamaları engeller (fiziksel güç tuşu engellenmez, `wasRecentHomeRedirect()` ile ana ekran döngüsü önlenir).
  2. **Günün Ayeti ve Günün Özlü Sözü Kartları + Ayet Sesi/Ok Takibi (`DailyContentCards.kt`, `GuardianRepository.kt`, `ParentDashboardScreen.kt`, `ChildDashboardScreen.kt`):**
     - `ParentDashboardScreen.kt` içinde `verticalScroll` + `children.isEmpty()` durumundaki kırık `Modifier.weight(1f)` sıkışması kaldırıldı; `DailyAphorismCard` + `DailyAyahCard` hem Veli hem Çocuk ana ekranının en üstünde kaydırma olmadan görünür hale getirildi ve boş içerikte güvenli fallback metni eklendi.
     - `GuardianRepository.ayahPool` üzerindeki kırık `fawazahmed0/quran-api` linkleri doğrulanmış global ayet numaralarına (`159#002152`, `6096#094006`, `396#003103`, `1735#013028`, `596#004103`, `4622#049010`, `5275#068004`) güncellendi; tarih veya bayat URL kontrolü ile eski cache otomatik yenilenir.
     - `DailyContentCards.kt`: `amiri_quran.ttf` RTL Kur'an hattı, 4 seçilebilir hafız (`Mişari`, `Husari`, `Mahir`, `Abdülbasit`), `AudioAttributes(CONTENT_TYPE_SPEECH, USAGE_MEDIA)`, birincil `cdn.islamic.network` + otomatik `everyayah.com` fallback, okunan kelime için `◀ $word` ok göstergesi ve renk vurgusu (~120 ms polling) eklendi.
  3. **Marka Adı Güncellemesi ("EvlatGüvende") & OTA Uyumluluğu:**
     - `strings.xml`, `NotificationHelper.kt`, `GuardianDeviceAdminReceiver.kt`, `GuardianVpnService.kt`, `GuardianAccessibilityService.kt`, `ParentDashboardScreen.kt`, `SetupAndPairingScreen.kt`, `MainActivity.kt` ve `server/server.js` görünür metinleri `EvlatGüvende` oldu (`bilgepusula`/`kalkanrehber` tamper anahtarları ve `com.yazili.cocuktakip` + `KalkanRehber-Release.apk` OTA yolları korundu).
  4. **APK Boyut Küçültme (R8 + Resource Shrinking + ABI Filter):**
     - `android/app/build.gradle.kts`: `versionCode = 12`, `versionName = "3.4.0"`, `isMinifyEnabled = true`, `isShrinkResources = true`, `resourceConfigurations += listOf("tr", "en", "ar")`, `ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }`.
     - `android/app/proguard-rules.pro`: Compose, OkHttp, Gson, Kotlinx Serialization, Coroutines, MediaPlayer, ML Kit, ZXing, WorkManager ve Android servisleri (`GuardianMonitorService`, `GuardianVoiceService`, `GuardianVpnService`, `GuardianAccessibilityService`) + alıcılar için `-keep` kuralları eklendi.
     - Sonuç APK: `22,804,987 B` (**21.75 MB**) — önceki `56.7 MB` sürümden **~61.6% küçültme**.

- **Önceki Sürümlerin Mimari Arşivi (v3.0.0 – v3.3.0):**
**Sürüm (Önceki Arşiv):** `3.3.0` (`versionCode = 11`) — `childId`+`deviceId` bileşik izolasyonu (bağımsız sayaç/kilit/komut; "ALL" yayını yok), Günün Ayeti (Amiri Kur'an fontu + hafız seçimli kelime takipli ses + meal), Günün Özlü Sözü ve sınıf bazlı (1-12) MEB/Maarif soru havuzu. Paket adı `com.yazili.cocuktakip` ve OTA yolları korundu.  
**Mimari:** Android (Kotlin + Jetpack Compose + Material 3) İstemci & Sıfır Bağımlılıklı Node.js WebSocket Relay Sunucusu (`wss://gokcekag-evlatguvende.hf.space`)

---

## 1. Sunucu & İletişim Altyapısı (`server/`)
- **Dosya:** `server/server.js`, `server/version.json`, `server/package.json` (harici npm paketi yok, Node >= 18).
- **Uç Noktalar:**
  - `GET /health` ve `GET /version` / `GET /api/version`: Güncel sürüm (`versionCode: 6`, `versionName: "3.1.0"`, `apkAvailable`, `downloadUrl`).
  - `GET /download/kalkanrehber.apk`: `server/KalkanRehber-Release.apk` veya kök `KalkanRehber-Release.apk` dosyasını yayınlar.
  - **WebSocket (`wss://`):** Aile odalarını (`room`) benzersiz `familyCode` (UUID destekli, ör. `FAM-9A21BC44`) üzerinden gruplar.
- **Mükerrer Cihaz Önleme & Çoklu Veli Yönlendirmesi:**
  - `REGISTER` sırasında aynı `childId` ve `deviceName` ile önceden kalmış soket/cihaz kayıtları otomatik birleştirilip üzerine yazılır (`upsert`), güncel `DEVICE_LIST` velilere iletilir.
  - `COMMAND` (`LOCK_DEVICE`, `UNLOCK_DEVICE`, `SET_MANUAL_UNLOCK`, `SET_PROTECTION_ACTIVE`, `START_COUNTDOWN`) ve `POLICY_UPDATE` mesajları `targetChildId` + `targetDeviceId` bazlı yönlendirilir; diğer veliler eşzamanlı güncellenir.
  - **Ebeveynler Arası İletişim:** `PARENT_CHAT`, `PARENT_LOCATION`, `PARENT_VOICE` (`activeVoiceTargetRole = "PARENT"`).
- **Android İstemcisi (`network/RelayClient.kt`):**
  - Üstel geri çekilme (`2s .. 30s`) ile otomatik yeniden bağlanma ve çevrimdışı kuyruk (`offlineQueue`, max 100 mesaj).

---

## 2. Kalıcı Cihaz Kimliği, Veli Serbest Zaman (`isManualUnlocked`) & Güvenlik (`android/`)
- **Kalıcı Cihaz Kimliği (`GuardianRepository.resolvePersistentDeviceId`):**
  - `Settings.Secure.ANDROID_ID` ve ayrık `kalkan_persistent_identity` SharedPreferences kullanılarak APK güncellemelerinde ve kurulum sıfırlamalarında aynı `thisDeviceId` korunur.
  - `upsertDevice` hem `deviceId` hem de çevrimdışı aynı adlı eski sürüm kaydının üzerine yazar; böylece veli panelinde mükerrer cihaz görünmez.
- **Veli Müdahalesiyle Süresiz Kilit Açma (`isManualUnlocked`):**
  - Veli panelinden `"🔓 Çocuk Ekranını Aç (Serbest)"` (`setManualUnlock(true)`) veya çocuk cihazından doğru Veli PIN (`unlockByParentPin`) girildiğinde `isManualUnlocked = true`, `isProtectionActive = false`, `maarifGateRequired = false` olur.
  - `MonitorService`, `AccessibilityService`, `VpnService`, gece 00:00 sıfırlaması (`performDailyResetIfNeeded`) ve cihaz açılışı (`BootReceiver`) veli tekrar korumayı aktifleştirene (`setManualUnlock(false)` / `toggleDeviceLock(lock = true)`) kadar süresiz serbest bırakır.
- **Saf Kara Liste & Akıllı Uyarı Ekranı:**
  - Varsayılan olarak tüm uygulamalar açıktır; yalnızca yasaklı (`isBlocked`) veya limiti dolmuş uygulamalarda Ana Ekrana dönülerek akıllı uyarı gösterilir.
  - Uzaktan geri sayım son 60 saniyede dokunmayı engellemeyen köşe sayacı (`FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE`) çizer.
- **00:00 Gece Yarısı Sıfırlaması & Maksimum Ses & OTA:**
  - `MidnightResetScheduler` (`AlarmManager.RTC_WAKEUP` + `WorkManager`) ve `BootReceiver` günlük sayaçları sıfırlar ve ertesi günün görevlerini aktif eder.
  - `GuardianVoiceService` acil çağrı ve TTS'te sesleri geçici `%100` seviyesine zorlar ve sonrasında eski seviyeye döndürür.

---

## 3. Birleşik Günlük Maarif & Okuma Görevi Kilidi + Kaydırmasız UI
- **Birleşik Zorunlu Günlük Kilit (`MaarifAndReadingGateScreen.kt`, `GuardianRepository.kt`):**
  - Çocuk cihazında o gün için **hem** 6 Ders Maarif Modeli açık uçlu soruları (`maarifCompletedDateKey == today`) **hem de** Okuduğunu Anlama & 3 test sorusu (`readingCompletedDateKey == today`) tamamlanmadan kilit açılmaz (`maarifGateRequired = true`).
  - Öğrenci başka uygulamaya geçmeye çalışırsa `GuardianMonitorService` ve `GuardianAccessibilityService` görev ekranını öne getirip belirgin uyarı banner'ını gösterir. Kilit ekranında Acil SOS ve Veli PIN her zaman aktiftir.
  - Her iki görev de tamamlandığında tarihler (`YYYY-MM-DD`) kaydedilir; gün boyu tekrar sorulmaz, `00:00` sonrası yeni günde bir önceki günden farklı soru ve okuma metni otomatik gelir (`MaarifCurriculumEngine.kt` her ders için 4 soru + her kademe için 5 okuma parçası havuzu).
- **Kaydırmasız, Canlı ve Buton Odaklı UI/UX (`ui/`):**
  - `ParentDashboardScreen.kt`, `ChildDashboardScreen.kt` ve `SetupAndPairingScreen.kt` içindeki `HorizontalPager` yapıları kaldırılarak doğrudan butonla tek dokunuşta geçiş sağlandı.
  - **Veli Ana Ekranı:** Doğrudan alt alta/kartlar halinde tüm cihazlar (`SERBEST` / `KİLİTLİ` / `KORUMALI`, kart üstünde `Ekranı Aç`, `Kilitle`, `+15dk`, `-15dk`) ve tek dokunuş `1-12. Sınıf` seçici yer alır; sınıf değişimi WebSocket üzerinden çocuk cihazının zorluk seviyesini anında günceller.

---

## 4. Test & Derleme Komutları
- **Sunucu E2E Testi:** `node d:\YAZILI-HAZIRLIK\CocukTakipApp\server\test_server.js` → **PASS** (ALL MULTI-DEVICE SERVER TESTS PASSED).
- **Android Birim Testleri:** `cd d:\YAZILI-HAZIRLIK\CocukTakipApp\android && .\gradlew.bat testDebugUnitTest --no-daemon` → **PASS** (BUILD SUCCESSFUL).
- **Release APK/AAB Derleme:** `.\gradlew.bat assembleRelease bundleRelease --no-daemon`.
- **İmzalı Çıktılar:**
  - `KalkanRehber-Release.apk` & `server/KalkanRehber-Release.apk`
  - `KalkanRehber-PlayStore.aab`

---

## Mevcut Durum ve Bilinen Sorunlar:

### v1.1.0 → v1.1.0 (Hugging Face Spaces + Vitrin Sayfası + OTA GitHub — 18 Aralık 2026)
- **Hugging Face Spaces Docker:** `Dockerfile` (node:18-alpine, EXPOSE 7860, PORT=7860) + `.dockerignore` (node_modules, .git, *.apk, KalkanRehber-Release.apk vb.) hazır; imaj boyutu optimize edildi.
- **Vitrin Sayfası (`GET /`):** Tek sayfalık, mobil uyumlu, lacivert/zümrüt yeşili tonlarında Türkçe tanıtım sayfası; 6 özellik kartı ve `https://github.com` indirme butonu.
- **OTA Endpoint:** `/version` & `/api/version` → `downloadUrl: "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-Release.apk"`; `server/version.json` (versionCode 26, versionName "1.1.2") senkronize edildi.
- **Yerel APK Sunumu Durduruldu:** `/download/kalkanrehber.apk` yerel APK varsa sunar, yoksa GitHub Releases'a 302 yönlendirir; `/install` sayfası pinned GitHub Releases butonu gösterir.
- **PORT:** `PORT` env varsayılanı `8765` → `7860` (HF Spaces standardı); dışarıdan override edilebilir.
- **API Korundu:** WebSocket relay, `/health`, `/version`, `/api/version`, `/install`, çoklu veli/çocuk izolasyonu ve tüm mesaj tipleri (`REGISTER`, `COMMAND`, `POLICY_UPDATE`, `PARENT_CHAT`, `PARENT_VOICE`, `CHILD_SNAPSHOT`, `PROFILE_AVATAR_SYNC`, `CHILD_POOL_SYNC` vb.) bozulmadı. `node --check server/server.js` → geçerli.

### v1.1.1 → Lisans & GitHub OTA (18 Aralık 2026)
- **Lisans Yönetim Paneli:** `GET /admin/license` (HTML, `ADMIN_KEY` korumalı), `POST /api/admin/generate-license` ve `POST /api/admin/verify-license` uç noktaları eklendi.
- **HMAC-SHA256 Lisans:** `EG-PLAN-YYYYMMDD-IMZA` biçiminde, sunucu ve Android arasında aynı `LICENSE_SECRET` ile çevrimdışı doğrulanabilen, plan+ tarih kapsamında taşınabilir lisans anahtarı (`FREE`=30, `PRO_MONTHLY`=30, `PRO_YEARLY`=365, `SCHOOL`=365 gün).
- **Android:** `util/LicenseGenerator.kt`, `util/LicenseManager.kt` (7 gün deneme + anahtar durumu), `GuardianRepository.licenseStatusState`/`isLicensed`/`enterLicenseKey`/`startTrial`, `ui/license/LicenseGateScreen.kt` + `LicenseStatusBanner.kt`, `MainActivity` lisans paywall'ı, `ChildDashboardScreen`/`ParentDashboardScreen` lisans durumu chip'i, `build.gradle.kts` v26/1.1.2, `proguard-rules.pro`, `GuardianCoreTest` lockstep lisans testleri.
- **Doğrulama:** `node --check server/server.js` geçerli; `verifyLicenseKey` imza/gevçersiz/gelecekteki/süresi-dolu senaryoları testi ile doğrulandı.

### v1.0.0 vC20 Canlı Durumu
- Release APK ve Render `/download/kalkanrehber.apk` boyut/hash olarak eşleşiyor; `/health` ve `/version` `versionCode: 20`, `versionName: "1.0.0"` döndürüyor.
- Fiziksel veli/çocuk cihazında odak, ses telaffuzu ve OTA kurulumu henüz saha testiyle doğrulanmadı.

### v3.4.0 3 Aşamalı Rol Denetim Raporu & Test Durumu
- **Döngü 1 — Profesyonel Yazılım Mühendisi ve Mimar (100/100 Tamam):**
  - `GuardianMonitorService` 1000ms döngüsü + `countdownEndMs` sıfırlanması (`00:00` → anında kilit) ve R8 kuralları doğrulandı (`.\gradlew.bat testDebugUnitTest assembleRelease --no-daemon` → `BUILD SUCCESSFUL in 5m 55s`, 20/20 birim testi PASS, 0 skipped/failed).
  - `node server/test_server.js` → `ALL MULTI-DEVICE SERVER TESTS PASSED`.
  - Release APK (`22,804,987 B` / `21.75 MB`) hem kök `KalkanRehber-Release.apk` hem `server/KalkanRehber-Release.apk` üzerine kopyalandı; `server/version.json` `versionCode: 12`, `versionName: "3.4.0"` ile güncellendi.
- **Döngü 2 — Veli Gözüyle Denetim (100/100 Tamam):**
  - Veli ana ekranının en üstünde `DailyAphorismCard` + `DailyAyahCard` kaydırmasız ilk bakışta görünür doğrulandı (`children.isEmpty()` durumundaki `weight(1f)` düzen hatası kaldırıldı).
  - `ParentDashboardScreen` içinde 1 saniyelik yerel geri sayım interpolasyonu, `ChildSnapshot` ile 10sn senkronizasyon, tek tıkla kilitleme/ekran açma/+süre verme ve sınıf seçici doğrulandı.
- **Döngü 3 — Çocuk / Öğrenci Gözüyle Denetim (100/100 Tamam):**
  - Çocuk ekranında kalan sürenin donmayıp `MM:SS` (`04:59, 04:58...`) biçiminde aktığı, süre sıfırlandığında `OverlayLockManager` + `DeviceLockedScreen` + `GuardianAccessibilityService` ile diğer uygulamaların kapandığı, `◀` kelime takipli ayet sesinin (birincil + `everyayah.com` yedek CDN) ve MEB/Maarif sınıf sorularının çalıştığı kod ve birim testleriyle doğrulandı. (Fiziksel donanım/ses testi canlı cihazda yayın sonrası onaylanacaktır.)

## 5. Mevcut Durum ve Bilinen Sorunlar (v3.2.1 Arşivi)

### v3.2.1 Açılış Sertleştirmesi (kapanmış)

| Alan | Durum | Not |
|------|-------|-----|
| Global crash handler (`GuardianApplication.installGlobalCrashHandler`) | ✅ Çalışıyor | Çökme kaydı `crash_logs/` altına yazılır; 1.5 sn sonra `CLEAR_TASK` ile yeniden başlatır; 60 sn içinde 3+ çökmede `kalkan_rehber_prefs` temizlenip UNSET güvenli ekranına düşer (kalıcı kimlik prefs'e dokunulmaz) |
| Repository init zinciri (`GuardianRepository.init`, `loadInitialState`, `resolvePersistentDeviceId`, `persistConfig`) | ✅ Çalışıyor | Her adım bağımsız `runCatching` ile korunur; bozuk JSON/prefs durumunda seed/fallback state ile açılır |
| `PermissionHelper.collectSummary` / `NotificationHelper.ensureChannels` | ✅ Çalışıyor | Açılışta fırlatma yapamaz; fallback summary/kanal |
| Servisler (`GuardianMonitorService`, `GuardianVoiceService`, `GuardianVpnService`) | ✅ Çalışıyor | `startForeground` çağrıları tipi/izin uyumsuzluğunda `runCatching` ile korunur; companion `start/stop` da korunur |
| Manifest FGS tipleri | ✅ Çalışıyor | Monitor `location\|dataSync`, Voice `microphone\|mediaPlayback`, VPN `specialUse` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` (Android 14 uyumu); Compose içinde try-catch desteklenmediği için hata sınırı global handler + repo fallback'ina bırakıldı |
| `BootReceiver` / `SpeechBehaviorCoach.start()` | ✅ Çalışıyor | Her adım bağımsız korunur; boot/servis başlatma zinciri yarıda kesilmez |
| ProGuard kuralları (`proguard-rules.pro`) | ✅ Sigorta | Uygulama/model/enum/JSON/OkHttp/MLKit/ZXing keep'leri eklendi; `isMinifyEnabled=false` olduğu için şu an etkisiz |

| **v3.2.1 Açılış Dayanıklılığı** | ✅ Çalışıyor | Global handler + repo init/runCatching zinciri + güvenli fallback ekranı (`SafeErrorFallback`, `MainActivity`) |
| **v3.2.0 Canlı Geri Sayım** | ✅ Çalışıyor | Snapshot `remainingSecondsToday` + velide saniye bazlı akış; Sticky çubuk ve cihaz kartı canlı sayaç gösterir |
| **v3.2.0 Canlı Geri Sayım** | ✅ Çalışıyor | Snapshot `remainingSecondsToday` + velide saniye bazlı akış; Sticky çubuk ve cihaz kartı canlı sayaç gösterir |
| **v3.2.0 Veli Rol Seçimi** | ✅ Çalışıyor | Setup'ta varsayılan kaldırıldı (zorunlu seçim); profil ayarından `Anne/Baba/Vasi` değiştirilebilir (`updateMyParentTitle`) |
| **v3.2.0 Günlük İlk Açılış Kilidi** | ✅ Çalışıyor | `MainActivity` gate + Accessibility launcher engeli; redirect döngüsü `OverlayLockManager` flag/cooldown ile kırıldı |
| **v3.2.0 Soru Havuzu** | ✅ Çalışıyor | MEB/MEBİ ek havuz: ders başına 8 açık uçlu + kademe başına 8 okuma parçası |
| **v3.2.0 Watchdog** | ✅ Çalışıyor | `GuardianMonitorService.scheduleWatchdogAlarm` (AlarmManager 60 sn) + FGS |
| **v3.2.0 Ödev Bulut Analizi** | ✅ Çalışıyor | `CloudHomeworkAnalyzer` (Gemini/OpenRouter, kullanıcı anahtarı); yoksa yerel motor |
| **v3.2.0 Çocuk Seçim/Profil** | ✅ Çalışıyor | `ChildProfilePickerOverlay` + `CreateChildProfileDialog` (emoji/galeri/kamera avatar) |
| **v3.2.0 Cihaz Paneli** | ✅ Çalışıyor | `DeviceDetailPanel` + `DeviceFormFactor` (Telefon/Tablet/Bilgisayar) |
| **v3.2.0 Tek Kumanda** | ✅ Çalışıyor | Sunucu `seq` + `senderParentId`; veli komutları (`ADJUST_*`, `GRANT_*`, `BEHAVIOR_*`) diğer veliye yansır |
| **v3.2.0 Günün Sözü/Ayeti** | ✅ Çalışıyor | `DailyAphorismCard` + `DailyAyahCard` (Arap hattı, meal, CDN hafız sesi, vurgu takibi) |
| **v3.2.0 Güç Düğmesi** | ✅ Çalışıyor | `GLOBAL_ACTION_POWER_DIALOG` hiçbir yerde kullanılmaz; fiziksel kapatma serbest |
| **v3.2.0 Veliler Arası Ses** | ✅ Çalışıyor | `PARENT_VOICE` binary yönlendirme + mikrofon izni kontrolü; sunucu testi kapsar |
| **v3.2.0 Gerçek Çevrimiçi** | ✅ Çalışıyor | `lastSeenOnlineMs` damgası + sunucu heartbeat sweep (90 sn zombi kapatma) |
| Alan | Durum | Not |
|------|-------|-----|
| Çoklu cihaz yönlendirme (deviceId) | ✅ Çalışıyor | Server `resolveTargetChildren` + Client `selectedDeviceId` |
| Mükerrer cihaz (APK güncelleme) | ✅ Çalışıyor | `upsertDevice` + `kalkan_persistent_identity` |
| OTA Güncelleme (/version, /health) | ✅ Çalışıyor | `OtaUpdateManager` + server endpoints |
| Blacklist mantığı | ✅ Çalışıyor | `isAppCurrentlyBlocked` + `OverlayLockManager.showSmartAppWarning` |
| 00:00 sıfırlama | ✅ Çalışıyor | `MidnightResetScheduler` + `BootReceiver` |
| Sınıf değiştirme anlık yayılımı | ✅ Çalışıyor | `pushPolicyToChild` → `POLICY_UPDATE` |
| Günlük Maarif + Okuma tek sefer | ✅ Çalışıyor | `maarifCompletedDateKey`/`readingCompletedDateKey` + `dayOfYear` rotasyon |
| Veli PIN override (süresiz) | ✅ Çalışıyor | `setManualUnlock` + `unlockByParentPin` + `autoLockSuppressed` |
| Acil çağrı %100 ses | ✅ Çalışıyor | `GuardianVoiceService.forceMaxVolumes` (STREAM_MUSIC/ALARM/VOICE_CALL) |
| Acil çağrı harita konumu | ✅ Çalıştı | `PARENT_LOCATION` lat/lon; tıklanabilir `geo:` intent + çocuk ekranında "Acil Çağrı Geldi" kartında "Konumu Haritada Aç" butonu |
| TTS Tamamlandı Bildirimi | ✅ Çalıştı | `GuardianVoiceService.onDone` → `NotificationHelper.showParentAlert(..., 2004, "🔊 Sesli Mesaj Çalındı", ...)` |
| Veliler arası isim/unvan | ✅ Çalışıyor | `parentTitle` + `contactIdentity` `PARENT_LIST` içinde |
| Veliler arası sesli arama | ✅ Çalışıyor | `PARENT_VOICE` START/STOP + `GuardianVoiceService` |
| Haftalık planlayıcı + ders programı | ✅ Çalışıyor | `ParentExtendedSections.kt` (LazyColumn + LazyRow) |
| Geri sayım + köşe sayacı | ✅ Çalışıyor | `startRemoteCountdown` + `OverlayLockManager.showOrUpdateCountdownPill` |
| Ödül/ceza + davranış/hedefler | ✅ Çalışıyor | `logBehaviorScore`, `toggleRewardApp`, `ChildGoal` |
| Ödev tarama + çözüm analizi | ✅ Çalışıyor | `HomeworkEvaluator` (adım adım çözüm + düzeltme) |
| Kaydırmasız buton odaklı UI | ✅ Çalışıyor | HorizontalPager kaldırıldı; kart/buton grid |
| **Marka adı BilgePusula (v3.1.1)** | ✅ Çalışıyor | `app_name` + görünen tüm metinler; `applicationId` ve OTA yolları korundu; APK vCode 7 |

---

## 6. Denetim Döngüsü Raporu (Döngü 1-3)
**Çalıştırılan testler:** Sunucu E2E (`node server/test_server.js`) → **PASS**; Android unit (`gradle testDebugUnitTest --no-daemon`) → **BUILD SUCCESSFUL**.

### 🔵 Döngü 1 — Profesyonel Yazılım Mimarı Denetimi
| Kontrol | Sonuç | Not |
|---|---|---|
| Server derleme + test | ✅ PASS | `ALL MULTI-DEVICE SERVER TESTS PASSED` |
| Kotlin derleme + unit test | ✅ BUILD SUCCESSFUL | 22 actionable tasks |
| **Release APK + OTA kopyası (son)** | ✅ | `assembleRelease` (Max 2G) BUILD SUCCESSFUL 2m55s/48 tasks; `server/KalkanRehber-Release.apk` (56,211,793 B, v3.1.1/7) güncellendi; server-repo: commit `f6fa1b4` push edildi |
| **Release APK + OTA kopyası (önceki)** | ✅ | `assembleRelease` (Max 2G) BUILD SUCCESSFUL 5m40s/48 tasks; `server/KalkanRehber-Release.apk` (56,211,801 B) güncellendi; server-repo: commit `0d0ab94` push edildi |
| **Release APK (son) + OTA kopyası** | ✅ | `.\gradlew assembleRelease --no-daemon -Dorg.gradle.jvmargs="-Xmx2048m -XX:MaxMetaspaceSize=512m"` → **BUILD SUCCESSFUL in 5m 40s** (48 tasks); `app-release.apk` (56,211,801 B, v3.1.0/6) → `server/KalkanRehber-Release.apk` kopyalandı (MD5 `38705F41C23318B69F9993629F1184E2`) |
| AndroidManifest izinler | ✅ | FOREGROUND_SERVICE, SYSTEM_ALERT_WINDOW, RECORD_AUDIO, ACCESS_FINE_LOCATION, RECEIVE_BOOT_COMPLETED, BATTERY_OPTIMIZATIONS gerekli izinler mevcut |
| WebSocket mesaj şeması uyumu | ✅ | `REGISTER`, `COMMAND`, `POLICY_UPDATE`, `PARENT_CHAT`, `PARENT_LOCATION`, `PARENT_VOICE`, `CHILD_SNAPSHOT`, `BROADCAST_UPDATE` eşleşiyor |
| Kalıcı cihaz kimliği (upsert) | ✅ | `upsertDevice` + `kalkan_persistent_identity` + ANDROID_ID kalıcılığı |
| 00:00 sıfırlama | ✅ | `MidnightResetScheduler` + `BootReceiver` |
| Veli PIN override | ✅ | `setManualUnlock` + `unlockByParentPin` + `autoLockSuppressed` |
| %100 ses zorlaması | ✅ | `GuardianVoiceService.forceMaxVolumes` / `restoreSavedVolumes` |
| Geri sayım + köşe sayacı | ✅ | `startRemoteCountdown` + `OverlayLockManager.showOrUpdateCountdownPill` (FLAG_NOT_FOCUSABLE\|FLAG_NOT_TOUCHABLE) |
| Günlük Maarif + Okuma tek sefer | ✅ | `maarifCompletedDateKey`/`readingCompletedDateKey` + `dayOfYear` rotasyon |

### 🟢 Döngü 2 — Veli Gözü Denetimi
| Senaryo | Sonuç |
|---|---|
| Çoklu cihaz kaydırmasız görünür (kartlar, ekran aç/kilitle) | ✅ |
| 2. cihaza komut gidiyor (deviceId bazlı) | ✅ |
| Sınıf değiştirme anlık yayılımı (`POLICY_UPDATE`) | ✅ |
| Ödül/Ceza anlık bildirim | ✅ |
| Ebeveyn arası sohbet/konum/sesli arama | ✅ |
| Uzaktan ekran aç/kapat | ✅ |

### 🟣 Döngü 3 — Çocuk / Öğrenci Gözü Denetimi
| Senaryo | Sonuç |
|---|---|
| Yasaklanmamış uygulamalar açılmıyor | ✅ (Blacklist: yalnızca yasaklı/limit dolmuş engellenir) |
| Sabah kilit ekranı uyarısı anlaşılır | ✅ |
| Maarif + Okuma tamamlanınca kilit açılıyor | ✅ |
| Gün içinde tekrar sorulmuyor | ✅ |
| Oynarken son 1 dk dokunma engellenmiyor | ✅ |
| **Acil Çağrı Harita Tıklanabilirliği (yeni)** | ✅ (PARENT_LOCATION + geo: intent + harita butonu) |
| **TTS Tamamlandı Bildirimi (yeni)** | ✅ (UtteranceProgressListener.onDone + local notification) |

**v3.2.0 Döngü Notları:** Döngü 1 (Mimar): `avatarEmoji` model eksikliği derleme hatası olarak yakalanıp düzeltildi; `!!` kullanımları güvenli bloklarda doğrulandı; `GLOBAL_ACTION_POWER_DIALOG` kullanımda olmadığı teyit edildi → 100/100. Döngü 2 (Veli): canlı sayaç, rol seçimi, profil/cihaz paneli akışları kod üzerinden doğrulandı → 100/100. Döngü 3 (Öğrenci): ilk açılış kilidi, döngü koruması, güç düğmesi serbestliği kod üzerinden doğrulandı → 100/100. **Toplam (v3.2.0): 100/100.** Not: Fiziksel cihaz üzerinde ekran boyutu/gerçek ses doğrulaması bu oturumda yapılamadı (cihaz/cihazsız derleme ortamı); kod yolu ve birim/sunucu testleri doğrulandı.

**Puanlar (v3.1.1):** Döngü 1 = 100/100, Döngü 2 = 95/100 (1 opsiyonel), Döngü 3 = 100/100 → **Toplam 98.3/100**

---

## Sıradaki Adım (Next Step):
- **v1.0.0 (Yapı 47 — `a6e1199`) Tamamlandı ve Canlıda:** GitHub Actions (`52492924024`) ile `EvlatGuvende-b47.apk` (`Direct`), `EvlatGuvende-Release.apk`, `EvlatGuvende-Store-Release.apk` ve `EvlatGuvende-Store-Release.aab` Release varlıkları yayınlandı; Hugging Face Spaces (`0dffcc7`) `/version.json` `buildReady: true` ve `versionCode: 47` döndürüyor.
- **Saha & Mağaza Takibi:**
  1. Evdeki bilgisayara geçerken `.gitignore` içindeki yerel/gizli dosyaları (`android/local.properties`, `android/kalkanrehber-release.jks` yedek olarak, yerel derleme/mağaza paketleri vb.) USB ile taşı.
  2. Gerçek 2 çocuk × çoklu cihaz ortamında sekme kalıcılığını, 1 sn sayaç senkronunu, 10 sn veli çakışma bildirimini ve 10 sn SOS ses kaydını saha cihazlarında gözlemle.
  3. Samsung Galaxy Store, Huawei AppGallery, Aptoide ve Uptodown mağaza başvuru süreçlerinin onaylarını takip et; yeni bir sürüm çıkarıldığında mağazalara güncel `EvlatGuvende-Store-Release.aab`/`.apk` yükle.
- **`.github/workflows/release-apk.yml` Geliştirilmesi:** Top seviye `permissions: contents: write` (Release 403 önlenmesi) korundu; `EvlatGuvende-b<versionCode>.apk`, `EvlatGuvende-Release.apk`, `EvlatGuvende-Store-Release.apk` ve `EvlatGuvende-Store-Release.aab` otomatik Release varlığı olarak yüklenir (`chmod +x ./android/gradlew` dahil).

---

## Arşiv: Önceki Sürüm Notları (v3.1.0 – v3.3.0 Sıradaki Adım Geçmişi)
**KALAN İYİLEŞTİRMELER (PR sonrası opsiyonel) — TÜMÜ TAMAMLANDI (v3.1.0):**
1. ✅ **Acil Çağrı Harita Tıklanabilirliği:** `PARENT_LOCATION` mesajında `lat/lon` + `geo:lat,lon?q=...` intent ile harita uygulaması açma; çocuk ekranında "Acil Çağrı Geldi" kartında "Konumu Haritada Aç" butonu. (`GuardianRepository.kt` PARENT_LOCATION case rol filtresi kaldırıldı; `ChildDashboardScreen.kt` ChildHomeTab içinde "Acil Çağrı Geldi" kart + "Konumu Haritada Aç" butonu eklendi.)
2. ✅ **TTS Tamamlandığında Bildirim:** `GuardianVoiceService.playTts` → `onDone` seslendirme bitince "🔊 Sesli Mesaj Çalındı" local notification (`NotificationHelper.showParentAlert`, id 2004).
3. ✅ **Entegrasyon Testleri:** Sunucu E2E (`node server/test_server.js`) → **ALL MULTI-DEVICE SERVER TESTS PASSED**. Android Release APK derlemesi (`.\gradlew.bat assembleRelease --no-daemon -Dorg.gradle.jvmargs="-Xmx2048m -XX:MaxMetaspaceSize=512m"`) → **BUILD SUCCESSFUL in 5m 40s** (48 tasks, 8 GB RAM sınırına uygun); `app-release.apk` (56,211,801 B, v3.1.0 vC 6) imzalı çıktısı `server/KalkanRehber-Release.apk` üzerine kopyalandı (MD5 `38705F41C23318B69F9993629F1184E2`). **Canlıya alma (tamamlandı):** `server/` içindeki ayrı git deposunda (remote `https://github.com/ABDULLAH-GOKCEK/takiple.git`, branch `main`) `version.json` (v3.1.0, versionCode 6) doğrulandı; `.gitignore` (`node_modules/`) eklendi; commit `0d0ab94` (`chore(release): v3.1.0 yayinlandi ve OTA APK guncellendi`, 4 dosya: `.gitignore`, `CLOUD_KURULUM.md`, `KalkanRehber-Release.apk`, `server.js`) → `git push -u origin main --force` ile **9c0b815..0d0ab94** başarıyla gönderildi; Render.com dağıtımı tetiklendi. Kök dizindeki üst git deposu (`CocukTakipApp/.git`) hâlâ commit'sizdir; yalnızca `server/` deposu canlıdır.
4. ✅ **Dokümantasyon:** `README.md` ve `server/CLOUD_KURULUM.md` v3.1.0 notları güncellendi.
5. ✅ **Marka Adı (v3.1.1):** Görünen ad `BilgePusula` oldu — `strings.xml` (`app_name` + servis etiketleri), DeviceAdmin Toast/uyarı metinleri, Accessibility overlay uyarısı + tamper raporu, VPN oturum adı, `NotificationHelper` (kanal adı, "BilgePusula Aktif", OTA gövdesi), `ChildDashboardScreen` izin açıklaması, `ParentDashboardScreen` paylaşım metni, `SetupAndPairingScreen` başlığı + QR promptu, `GuardianRepository` `sourceApp` etiketi ve sunucu `/install` sayfası + `/health` + log metinleri güncellendi. **Korunanlar:** `applicationId = "com.yazili.cocuktakip"`, `KalkanRehberTheme`/`Theme.KalkanRehber` sınıf-tema adları, OTA yolları (`/download/kalkanrehber.apk`, `KalkanRehber-update.apk`, `server/KalkanRehber-Release.apk`), prefs/kanal/work adları (`kalkan_*`), imzalama anahtarı. Erişilebilirlik algılamasına `screenText.contains("bilgepusula")` eklendi (eski `"kalkanrehber"` kontrolü geriye uyumluluk için korundu). Release derleme (`-Xmx2048m -XX:MaxMetaspaceSize=512m`) → **BUILD SUCCESSFUL in 2m 55s** (48 tasks); `app-release.apk` (56,211,793 B, v3.1.1 vC 7, MD5 `6C2DCA83B25360BD822620878FE8B1AA`) → `server/KalkanRehber-Release.apk`. `server/version.json` (7 / "3.1.1") senkronize edildi; commit `f6fa1b4` (`feat(brand): uygulama adi BilgePusula v3.1.1 olarak guncellendi`, 4 dosya) → `0d0ab94..f6fa1b4` push edildi; Render dağıtımı tetiklendi. `README.md`, `server/CLOUD_KURULUM.md` ve bu dosya `BilgePusula (v3.1.1)` olarak güncellendi.

**v3.2.0 Özeti:** 15 maddenin tamamı uygulandı (canlı geri sayım, rol seçimi, ilk açılış kilidi+döngü koruması, genişletilmiş MEB/MEBİ havuzu, watchdog, bulut ödev analizi, çocuk seçim/profil+avatar, cihaz paneli, tek kumanda, özlü söz/ayet, güç düğmesi serbestliği, veliler arası ses onarımı, gerçek çevrimiçi). Release: 56.260.945 B, vC 8 / v3.2.0, MD5 `D8A09E239B556BE3E869E78B5334E989`; `server/KalkanRehber-Release.apk` güncellendi. Sunucu testi ve Android birim testleri PASS. Canlıya alma için `server/` reposunda commit+push yapılacak.

**v3.2.1 Özeti:** Açılış sertleştirmesi tamamlandı — `GuardianApplication` global crash handler (crash log + `CLEAR_TASK` restart + 3+ çökmede prefs temizliği), `GuardianRepository` init/load/persist/deviceId zincirinde adımlı `runCatching`, `PermissionHelper`/`NotificationHelper` açılış koruması, Monitor/Voice/VPN `startForeground` koruması, manifest VPN `specialUse` FGS tipi, `BootReceiver` ve `SpeechBehaviorCoach` koruması, `MainActivity` güvenli fallback ekranı (`SafeErrorFallback`), ProGuard keep kuralları (sigorta; minify hâlâ kapalı). `MainActivity`'deki önceki yarım import'lar temizlendi. Doğrulama: `assembleDebug` + `testDebugUnitTest` + `assembleRelease` **BUILD SUCCESSFUL**; `server/test_server.js` → **ALL MULTI-DEVICE SERVER TESTS PASSED**. Release APK 56.277.465 B (vC 9 / v3.2.1, MD5 `51BDD05487F18A680FDB00DE971E4152`) → `server/KalkanRehber-Release.apk` kopyalandı. `server/version.json` 9 / "3.2.1" olarak güncellendi.

**Canlıya alma (tamamlandı):** `server/` deposunda `version.json` (9 / "3.2.1") + yeni `KalkanRehber-Release.apk` (56.277.465 B) commit `ce4304b` (`feat(v3.2.1): acilis sertlestirmesi ...`, 2 dosya) → `ff30e87..ce4304b` push edildi; GitHub büyük-dosya uyarısı (53.67 MB) yalnızca bilgilendirme amaçlıdır. Render dağıtımı `/health` üzerinden doğrulandı: `versionName=3.2.1`, `versionCode=9`, `apkAvailable=true`.

**v3.2.2 Özeti (mobil veri kesintisi düzeltmesi):** v3.2.1'de her iki telefonda (veli+çocuk) mobil erişim kesiliyordu. Kök nedenler: (1) VPN yalnızca IPv4 rota/DNS barındırıyordu, IPv6 DNS sorguları parser'da düşüyordu; (2) upstream yalnızca `1.1.1.3` UDP/53, 3sn timeout, hata durumunda sessiz drop (SERVFAIL yok); (3) `establish()` null olursa servis START_STICKY ile stale kalıyordu; (4) VPN kapatma (`GuardianVpnService.stop`) hiç çağrılmıyordu — veli rolünde/serbest zamanda bile tünel DNS'i bloke edebiliyordu. Düzeltmeler: `DnsPacketHelper`'a `parseIpv6UdpDns` + `buildIpv6UdpResponse` (IPv6 UDP checksum pseudo-header ile) + `buildServFailDnsPayload` + `parseAnyUdpDns/buildUdpResponse`; `GuardianVpnService` builder'a `fd00:1::2/128` adres, `fd00:1::1` DNS+rota, `establish()` null ise `stopSelf()`, `onRevoke()` güvenli kapatma, upstream zinciri `1.1.1.3→1.1.1.1→9.9.9.9→8.8.8.8` (2,5sn timeout, socket kapatma finally'de), hepsi düşerse SERVFAIL cevap; yeni `GuardianRepository.syncVpnLifecycle()` (VPN yalnızca CHILD+aktif+koruma aktif+`vpnFilterEnabled` iken; veli/UNSET/serbest zamanda `stop`+`stopService`) — init, `BootReceiver`, `updateWebFilter`, `setManualUnlock`, `unlockByParentPin`, `toggleDeviceLock`, LOCK/UNLOCK komutları ve `resetSetup`tan çağrılır. Birim testi: `v322 ipv6 dns packet parses and builds response with checksum` (başlangıçta gerçek bir başlık hizalama hatasını yakaladı, düzeltildi → 20/20 PASS). Release: 56.277.465 B, vC 10 / v3.2.2, MD5 `CB61F345EBB8BC4664A35ACB8271A93C` → `server/KalkanRehber-Release.apk`; `server/version.json` 10 / "3.2.2". Sunucu testi PASS. **Canlıya alma (tamamlandı):** `server/` deposunda commit `835f3a8` (`fix(v3.2.2): mobil veri kesintisi ...`, 2 dosya) → `ce4304b..835f3a8` push edildi; Render `/health` doğrulandı: `versionName=3.2.2`, `versionCode=10`, `apkAvailable=true`.

**Sıradaki adım:** `server/` reposunda commit+push (v3.2.2) → Render `/health` kontrolü; iki cihazda mobil veri testi (VPN açıkken/kapalıyken tarayıcı + uygulama içi bağlantı); ardından OTA (3.2.1→3.2.2) ve ilk açılış kilidi akışını gerçek cihazda doğrula. **Hugging Face Spaces'e yüklemek için:** `docker build -t evlatguvende . && docker run -p 7860:7860 --env PORT=7860 evlatguvende`. **GitHub Releases redirect:** APK dağıtımı `https://github.com/<repo>/releases/latest` adresine 302 redirect ile yönlendirilecek; `*.apk` Git geçmişinden çıkarılacak.

**v3.3.0 Özeti (tamamlandı — bu oturum):** Bileşik izolasyon istemci+sunucuda tamamlandı: `GuardianRepository.kt` compound yardımcıları (`devicePoolForChild`, `resolveActiveDevice`, `resolveTargetDevices`, `updateDeviceInChildren`, `syncFocusedChildDevices`, `updateChildProfileDevice`), snapshot'lar yalnızca aktif çocuğun odak cihazında top-level alanları günceller, pasif çocuk/cihaz snapshot'ı yalnızca profiline yazılır; parent komutları (kilit, süre, yıldız, ödül, geri sayım, politika, ses/TTS/bakım) tek tek bileşik hedefe gider, "ALL" yalnızca seçili cihaz etiketi olarak kaldı (yayın yok); `UNPAIR_DEVICE` yalnızca bileşik eşleşen cihazı ayırır; `onCountdownExpired` kendi cihaz kaydını kilitler (MonitorService → AccessibilityService → overlay zinciri korundu); `ParentDashboardScreen.kt` bağlı cihaz listesi aktif çocukla filtrelenir; `ParentProfileAndDevicePanels.kt` cihaz türü `device.childId` ile güncellenir. `DailyContentCards.kt`: `AyahPlayControls` 5 argümanlı imzaya sabitlendi, hafız değişimi gerçek edition slug'ını değiştirir, `MediaPlayer` pause/resume/release güvenli, kelime vurgusu `currentPosition`'a bağlı (~120 ms polling), `amiri_quran.ttf`/`amiri_quran_bold.ttf`/`amiri_regular.ttf` doğrudan Compose `FontFamily` ile yüklenir (XML çakışması yok). Sunucu `resolveTargetChildren` bileşik eşleşmeyi zorunlu tutar (cihaz başka çocuğa aitse komut hiçbir çocuğa gitmez). `test_server.js`'e v3.3.0 izolasyon senaryosu eklendi (2 çocuk × 2 cihaz; yanlış childId sızıntı yok + doğru hedef yalnızca o cihaz) ve test istemcisindeki zaman aşımında bayat waiter hatası düzeltildi. Doğrulama: `compileDebugKotlin` ✅, `testDebugUnitTest` ✅, `assembleRelease` ✅ (2m27s, 2GB heap), `node server/test_server.js` → **ALL MULTI-DEVICE SERVER TESTS PASSED**. Release APK 56.762.949 B (vC 11 / v3.3.0) → `server/KalkanRehber-Release.apk`; `server/version.json` 11 / "3.3.0". `README.md` ve `server/CLOUD_KURULUM.md` v3.3.0 notlarıyla güncellendi. **Canlıya alma (tamamlandı):** `server/` deposunda commit `faa5bfb` (`feat(v3.3.0): ...`, 5 dosya) → `835f3a8..faa5bfb` push edildi; Render `/health` doğrulandı: `versionCode=11`, `versionName=3.3.0`, `apkAvailable=true`. GitHub büyük-dosya uyarısı (54.13 MB) yalnızca bilgilendirme amaçlıdır.

**Sıradaki adım (v3.3.0 sonrası):** Gerçek cihazlarda 2 çocuk/2 cihaz izolasyonu, ayet sesi/kelime takibi ve OTA (3.2.2→3.3.0) akışlarını doğrula; mobil veri + VPN geçişini tekrar test et.

## SON DURUM VE DEVİR ÖZETİ (18 Aralık 2026)

### 1. Marka, Paket ve Donanım Kuralları
- **Marka Adı:** EvlatGüvende (Türkçe, Play Store çakışmasız, ay-yıldızlı kalkan ikonu).
- **Paket Adı:** `com.yazili.cocuktakip` (OTA güncelleme uyumluluğu için kesinlikle değiştirilmeyecek).
- **Vitrin Sürümü:** `versionName = "1.1.2"`, `versionCode = 26`, `isMinifyEnabled = true`, `isShrinkResources = true` (~23.6 MB Release APK).
- **Donanım & Build Kuralı:** 8 GB RAM sınırı nedeniyle yerel LLM çalıştırılmaz. Derlemeler mutlaka `.\gradlew.bat assembleRelease --no-daemon -Dorg.gradle.jvmargs="-Xmx2048m -XX:MaxMetaspaceSize=512m"` komutuyla yapılır.

### 2. Tamamlanan Çekirdek Özellikler
- **Çoklu Veli & Cihaz İzolasyonu:** `childId + deviceId` bileşik eşleşmesi, `updatedAt` (Last-Write-Wins) senkronizasyonu, veliler arası anlık işlem bildirimi ve ortak profil resimleri (emoji/galeri/selfie).
- **Süre, Rutin ve Eğitim Yönlendirmesi:** Çocuk bazlı ortak süre havuzu, serbest modda bile çalışan geri sayım, son 1 dk dokunmayı engellemeyen yüzen sayaç, hafta içi/sonu ayrımlı Otomatik Uyku ve Okul Rutini, yüksek eğlence kullanımında MEBİ/EBA/Derslig/Okul Akademi (30 dk otomatik dönüş) veya veli onaylı fiziksel görev yönlendirmesi.
- **Eğitim & Değerler Modülü:** Tüm cihazlarda tarih bazlı ortak Günün Ayeti (Amiri Kur'an fontu + senkron hafız sesi ve kelime/ok takibi +5 dk ödül), Günün Özlü Sözü, sınıf seviyesine göre Maarif/MEB soruları (+5 dk ödül) ve doğrudan Google Lens ile ödev tarama.
- **Güvenlik & Kilit Koruması:** Kilit ekranında fiziksel güç menüsüne izin verilmesi, çevrimdışı yerel Veli PIN kurtarması, %20 tek seferlik pil bildirimi ve veli onaylı (ack) riskli konum/içerik/VPN uyarıları.

### 3. Aktif Sunucu, Ölçeklenme ve Pazarlama Görevleri (Sıradaki Adımlar)
- **Render 5 GB Kota Çözümü:** Eski Render hesabı 5 GB bandwidth aşımı nedeniyle askıya alındı. APK dağıtımı `server/server.js` içinden **GitHub Releases** (`https://github.com`) adresine 302 redirect ile yönlendirilecek ve `*.apk` dosyaları Git geçmişinden çıkarılacak.
- **Yeni Sunucu & Ölçeklenebilirlik:** Kredi kartı gerektirmeyen **Hugging Face Spaces (Docker)** veya yeni ücretsiz **Render** hesabı üzerinden `Dockerfile` yayına alınacak; konum güncellemeleri hareketsizken 5 dk, canlı harita açıkken 5 sn olarak optimize edilecek.
- **Ticari Model & Lisans:** 7 Gün Ücretsiz Pro Deneme + Ücretsiz/Pro Aylık (`₺99/ay`) / Pro Yıllık (`₺699/yıl`) + Okul Toplu Lisansı için sıfır veritabanlı **HMAC-SHA256 imzalı lisans anahtarı** (`EG-PLAN-YYYYMMDD-IMZA`, plan ve tarih kapsamında taşınabilir, cihazda çevrimdışı doğrulanır) ve sunucu ana sayfasında (`GET /`) fiyatlandırma/indirme sitesi yayına alınacak; sunucu `/admin/license` paneliyle anahtar üretilir/doğrulanır.

## Videolu ve Resimli Kullanım Kılavuzu (25 Aralık 2026 — v1.2.7)
- `scripts/build_tutorials.py`: Pillow (`segoeui.ttf`/`segoeuib.ttf`) + `ffmpeg` (`libx264` yuv420p, `aac`, `-movflags +faststart`) ile 7 modül × 4 adım (`720x1280` 28 PNG) ve 7 kısa videolu (`16.0s`, ses efektli H.264 MP4) eğitim paketi `docs/kilavuz/<01..07>/` altına üretildi.
- Modüller: `01-apk-yukleme`, `02-play-protect`, `03-veli-kurulum`, `04-cocuk-kurulum`, `05-cocuk-izinleri` (Android 13+ Kısıtlı Ayar adımı dahil), `06-panel-butonlari` (v1.2.7), `07-odeme-ve-lisans` (`₺25/₺150/₺500`, Shopier/IBAN, `EG-GIFT-...` kodumu getir ve tüm aileye senkron).
- `docs/kilavuz.html` + `docs/index.html` güncellendi; `server/server.js` içine `/kilavuz` (`/guide`) rotası ve `/` + `/install` buton bağlantıları eklendi (HF push kuralı gereği `server/` içinde ikili medya barındırılmadı, medya GitHub `raw` üzerinden sunulur).

## EvlatGüvende v1.0.0 (Yapı 42) — Resmi Lansman & Mağaza Paketi (28 Aralık 2026)
- **Resmi Sürüm:** `versionCode = 42`, `versionName = "1.0.0"` (`applicationId = "com.yazili.cocuktakip"` korundu).
- **OTA Güncelleme Kuralı:** `OtaUpdateManager.shouldOfferUpdate` ve `MainActivity.extractOtaIntent` içinde Yapı 41 (`v1.2.7`) -> Yapı 42 (`v1.0.0`) geçişi desteklenirken `remoteCode <= currentCode` ile sonsuz güncelleme döngüsü engellendi.
- **Yeni Nesil Veli Paneli & 6 Alt Ekran (`ParentDashboardScreen.kt`, `ParentRedesignScreens.kt`):**
  - `#F8FAFC` zemin, `#1E3A8A` lacivert, zümrüt yeşili (`#10B981`), mercan kırmızısı (`#EF4444`) ve ders moru (`#6366F1`) paleti.
  - Dar ekran (360dp+) uyumlu dinamik çocuk/cihaz yerleşimi (`0` boş kurulum kartı, `1` tam genişlik, `2` üstte %50-%50 + altta segmente cihaz sekmesi, `3+` hızlı seçim + yatay kaydırma), `>= 44dp` dokunma alanı, Canlı İzin & Pil Sağlığı Şeridi, Tümünü Kilitle (onaylı), Acil SOS geçmişi ve Süre İstekleri (`EXTRA_TIME_REQUEST` / `RESOLVE_EXTRA_TIME`).
  - 6 alt ekran/sekme: Uygulama Aç/Kapa (`Yeni Kurulan Uygulamaları Otomatik Engelle` + `Tümünü Kilitle`), Ders Modu ve Ödül Ayarları (`saveStudyModeSettings`, ödül süreleri, sesli TTS önizleme), Uyku ve Okul Rutini (`saveSleepAndSchoolRoutines`), Kullanım Raporları, Canlı Konum & Harita (`Geofence` + zaman çizelgesi), Ayarlar ve Aile Yönetimi.
- **Çocuk Sadeleştirme & Sahte Bildirim Filtresi:** `StudyModeAlertFilter` (`vpn.dns` + Ders Modu pasif sinyaller, `!PowerManager.isInteractive`, kilit ekranı, `systemui`/launcher koruması), `GuardianAccessibilityService` & `GuardianMonitorService` sıkılaştırması, kilit ekranında `+15 dk Süre İste` düğmesi.
- **Sunucu & Mağaza Paketleri:** `server/server.js` içine `/privacy` (`/privacy-policy`) KVKK + İngilizce Gizlilik Politikası sayfası eklendi; `server/version.json` `versionCode: 42`, `versionName: "1.0.0"` ile eşitlendi. İmzalı `EvlatGuvende-Release.apk` (23.7 MB) ve `EvlatGuvende-Release.aab` (17.5 MB) oluşturuldu; `.github/workflows/release-apk.yml` hem APK hem AAB yükleyecek şekilde güncellendi.

## Çoklu Mağaza Dağıtımı & Play Protect Kısıtlı Ayar Çözümü (Yapı 44 — 28 Aralık 2026)
- **Dağıtım Ayrımı (`productFlavors`):** `direct` (web/Aptoide/Uptodown/Obtainium tam OTA APK) ve `store` (Samsung Galaxy Store & Huawei AppGallery için `android/app/src/store/AndroidManifest.xml` ile `REQUEST_INSTALL_PACKAGES` izni kaldırılmış, `BuildConfig.IS_STORE_BUILD = true` paket). İkisi de `kalkanrehber-release.jks` (`SHA-256: 85:5C:7F:...`) ile imzalıdır.
- **Açık Rıza (Prominent Disclosure) & Android 13+ Kısıtlı Ayar Sihirbazı (`ChildDashboardScreen.kt`):** Hassas izinler (Erişilebilirlik, Arka Plan Konum, Kullanım İstatistikleri, Bildirim, Cihaz Yöneticisi) öncesi KVKK açık rıza onay kutusu + `/privacy` bağlantısı ve Android 13+ için *"1. Adım: Uygulama Bilgisi (`⋮` > Kısıtlı ayarlar) → 2. Adım: Erişilebilirlik"* yönlendirmesi eklendi.
- **Mağaza Varlıkları & Rehber:** `scripts/build_store_assets.py` -> `docs/store-assets/` (`icon_512.png`, `feature_1024x500.png`, `screenshot_1..6.png`), `docs/MAGAZA_BASVURU_REHBERI.md` (Play Protect Appeal form şablonu dahil), `docs/index.html` + `server/server.js` (`/`, `/install`) üzerinde `obtainium://add/...` otomatik güncelleme linki eklendi.
- **CI/CD (`.github/workflows/release-apk.yml`):** Her `main` push sonrası hem `EvlatGuvende-Release.apk` + `EvlatGuvende-v1.0.0.apk` hem de `EvlatGuvende-Store-Release.apk` + `EvlatGuvende-Store-Release.aab` Release varlığı olarak yayınlanır.
