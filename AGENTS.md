# PROJE KİMLİĞİ VE AJAN KURALLARI — evlatgüvende

## Proje Amacı
Çocuk güvenliği, aile takibi ve acil durum bilgilendirme odaklı mobil/web uygulama ekosistemi (KalkanRehber / BilgePusula modülleri dahil).

## Araç Geçiş Protokolü (Antigravity <-> VS Code Cline)
- **Antigravity:** UI/UX düzenlemeleri, tarayıcı tabanlı canlı akış testleri ve çoklu dosya planlamaları için kullanılır.
- **VS Code Cline:** Antigravity kotası dolduğunda veya hızlı hata ayıklama (debug), API entegrasyonu ve tekil dosya düzenlemeleri gerektiğinde devreye girer.

## Zorunlu Çalışma Kuralları (Tüm Yapay Zeka Araçları İçin)
- **Kod Bütünlüğü:** Mevcut çalışan bileşenleri (harita entegrasyonu, acil çağrı butonu, TTS sesli bildirim servisleri ve yerel sunucu bağlantıları) bozmadan modüler geliştirme yap.
- **Güvenlik ve İzinler:** Mobil/Android izin politikalarına ve güvenlik kısıtlamalarına tam uyumlu kod üret; gereksiz arka plan izni talep etme.
- **Devir Teslim Kuralı:** Antigravity kotası azaldığında veya Cline'a / ev bilgisayarına geçmeden önce son durumu mutlaka `PROGRESS.md` dosyasına özetle.
- **Otomatik Dağıtım Kuralları:**
  1. Sunucu veya vitrin dosyalarında (`server/server.js`, `server/version.json`, `app.py`, `requirements.txt`) değişiklik yapıldığında her zaman `git push hf HEAD:main --force` (Android `.ttf`/`.png` ikili dosyaları HF Xet sınırına takılmaması için kök dizinde `.\scripts\push_hf.ps1` üzerinden yalnızca Space dosyalarını göndererek) komutuyla Hugging Face Spaces sunucusunu da otomatik güncelle.
  2. Android tarafında değişiklik yapıldığında ve yeni sürüm hazırlandığında `versionCode` + `versionName` değerlerini güncelle, `git push origin HEAD:main` komutuyla GitHub Actions otomatik APK derlemesini tetikle.
