---
title: EvlatGüvende Relay Sunucusu (HF Spaces)
emoji: 🛡️
colorFrom: indigo
colorTo: teal
sdk: gradio
sdk_version: 5.x
app_port: 7860
pinned: false
license: mit
---

# EvlatGüvende — Hugging Face Spaces

Bu Space, `EvlatGüvende` ebeveyn kontrol ve akıllı eğitim yönlendirme uygulamasının
Node.js WebSocket relay sunucusunu (`server/server.js`) Hugging Face Spaces üzerinde
**PORT 7860**'de çalıştıran bir başlatıcı köprüsüdür.

## Mimari

- `app.py`: Python `subprocess` ile `node server/server.js` sürecini `PORT=7860` ortam
  değişkeniyle başlatır; Node süreci kapanırsa otomatik yeniden başlatır.
- `server/server.js`: Gerçek WebSocket relay, `/health`, `/version`, `/api/version`,
  `/install`, `/download` OTA uç noktaları ve çoklu veli/çocuk izolasyonunu sağlar.

## Yapılandırma

HF Space ayarları (`HF_README.md` başlığında):

| Anahtar | Değer | Açıklama |
|---------|-------|----------|
| `sdk` | `gradio` | Hugging Face Gradio SDK ortamı |
| `app_port` | `7860` | Node relay sunucusunun dışarıya açıldığı port |
| `sdk_version` | `5.x` | Gradio SDK sürümü |

## Ortam Değişkenleri (HF Space → Settings → Repository secrets / Environment variables)

| Değişken | Örnek | Açıklama |
|----------|-------|----------|
| `PORT` | `7860` | Uygulama portu (`app.py` tarafından okunur) |
| `HOST` | `0.0.0.0` | Dinlenecek arayüz |
| `LICENSE_SECRET` | *(gizli)* | HMAC-SHA256 lisans gizli anahtarı |
| `ADMIN_KEY` | *(gizli)* | `/admin/license` paneli girişi |

## Notlar

- HF `sdk: gradio` imajında **Node.js varsayılan olarak kurulu değildir**. Space'i çalıştırmak
  için HF Space ayarlarından **SDK: Docker** seçilip `Dockerfile`'a Node.js kurulumu eklenebilir,
  veya HF tarafından desteklenen bir Node imajı kullanılabilir.
- Ana proje `README.md` dosyası bu Space yapılandırması için **değiştirilmedi**; HF özel
  metadata bu dosya (`HF_README.md`) üzerinden sağlanır.
