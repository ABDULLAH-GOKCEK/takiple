#!/usr/bin/env python3
"""
EvlatGuvende v1.0.0 - Magaza Basvuru Gorsel Paketi Ureticisi
Uretilen dosyalar (docs/store-assets/):
- icon_512.png (512x512)
- feature_1024x500.png (1024x500)
- screenshot_1.png .. screenshot_6.png (1080x1920 - Samsung, Huawei, Aptoide, Uptodown)
"""

from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "docs" / "store-assets"
ICON_PATH = ROOT / "android" / "app" / "src" / "main" / "res" / "mipmap-xxxhdpi" / "ic_launcher_round.png"
FONT_REG = r"C:\Windows\Fonts\segoeui.ttf"
FONT_BOLD = r"C:\Windows\Fonts\segoeuib.ttf"

NAVY = (30, 58, 138)
NAVY_DEEP = (15, 23, 42)
TEAL = (13, 148, 136)
GREEN = (16, 185, 129)
RED = (239, 68, 68)
PURPLE = (99, 102, 241)
AMBER = (245, 158, 11)
BG = (248, 250, 252)
WHITE = (255, 255, 255)
MUTED = (71, 85, 105)
BORDER = (226, 232, 240)

_F = {}


def fnt(sz: int, bold: bool = False):
    k = (sz, bold)
    if k not in _F:
        _F[k] = ImageFont.truetype(FONT_BOLD if bold else FONT_REG, sz)
    return _F[k]


def rr(d: ImageDraw.ImageDraw, box, r: int, fill=None, outline=None, w: int = 2):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=w)


def tc(d: ImageDraw.ImageDraw, cx: int, cy: int, txt: str, font_obj, fill):
    b = d.textbbox((0, 0), txt, font=font_obj)
    d.text((cx - (b[2] - b[0]) / 2, cy - (b[3] - b[1]) / 2 - 2), txt, font=font_obj, fill=fill)


def load_icon(sz: int):
    if ICON_PATH.exists():
        return Image.open(ICON_PATH).convert("RGBA").resize((sz, sz), Image.Resampling.LANCZOS)
    return Image.new("RGBA", (sz, sz), TEAL + (255,))


def build_icon_512():
    im = Image.new("RGBA", (512, 512), (11, 31, 58, 255))
    ic = load_icon(420)
    im.paste(ic, (46, 46), ic)
    im.convert("RGB").save(OUT / "icon_512.png", format="PNG", optimize=True)


def build_feature_1024x500():
    im = Image.new("RGB", (1024, 500), NAVY_DEEP)
    d = ImageDraw.Draw(im)
    # Subtle accent bands
    d.rectangle((0, 0, 1024, 500), fill=(15, 34, 74))
    d.ellipse((-80, -120, 440, 400), fill=(30, 58, 138))
    d.ellipse((680, 140, 1140, 620), fill=(13, 148, 136))
    ic = load_icon(148)
    im.paste(ic, (64, 96), ic)
    d.text((240, 96), "EvlatGüvende", font=fnt(62, True), fill=WHITE)
    d.text((242, 174), "Akıllı Ebeveyn Kontrolü ve Maarif Eğitim Asistanı", font=fnt(27, True), fill=(153, 246, 228))
    pills = [
        ("Anne & Baba Tek Kumanda", TEAL),
        ("MEBİ / EBA 30 Dk Ders Kilidi", PURPLE),
        ("Canlı Konum & Güvenli Alan", GREEN),
        ("Uyku & Okul Rutini", AMBER),
    ]
    px, py = 64, 290
    for idx, (lbl, col) in enumerate(pills):
        col_idx = idx % 2
        row_idx = idx // 2
        bx = 64 + col_idx * 452
        by = 285 + row_idx * 78
        rr(d, (bx, by, bx + 428, by + 58), 16, fill=(255, 255, 255, 255) if False else WHITE)
        d.ellipse((bx + 18, by + 17, bx + 42, by + 41), fill=col)
        d.text((bx + 56, by + 13), lbl, font=fnt(24, True), fill=NAVY_DEEP)
    im.save(OUT / "feature_1024x500.png", format="PNG", optimize=True)


def build_screenshot(idx: int, badge: str, headline: str, sub: str, accent, blocks):
    W, H = 1080, 1920
    im = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(im)

    # Top Store Promo Banner
    d.rectangle((0, 0, W, 370), fill=NAVY_DEEP)
    d.rectangle((0, 360, W, 372), fill=accent)
    rr(d, (64, 52, 340, 102), 18, fill=accent)
    tc(d, 202, 77, badge, fnt(24, True), WHITE)
    d.text((64, 128), headline, font=fnt(50, True), fill=WHITE)
    d.text((64, 204), sub, font=fnt(28, False), fill=(203, 213, 225))

    # Phone card frame
    px1, py1, px2, py2 = 76, 412, W - 76, H - 56
    rr(d, (px1 - 12, py1 - 12, px2 + 12, py2 + 12), 54, fill=NAVY_DEEP, outline=(100, 116, 139), w=4)
    rr(d, (px1, py1, px2, py2), 44, fill=BG)

    # In-phone top bar
    rr(d, (px1 + 20, py1 + 24, px2 - 20, py1 + 144), 24, fill=WHITE, outline=BORDER, w=2)
    ic = load_icon(74)
    im.paste(ic, (px1 + 42, py1 + 46), ic)
    d.text((px1 + 132, py1 + 46), "EvlatGüvende v1.0.0", font=fnt(30, True), fill=NAVY_DEEP)
    d.text((px1 + 132, py1 + 88), "Pro Aile Koruması · Aktif", font=fnt(22, True), fill=TEAL)

    # Render feature cards inside phone
    cy = py1 + 174
    for title, desc, pill_txt, pill_col in blocks:
        rr(d, (px1 + 20, cy, px2 - 20, cy + 250), 26, fill=WHITE, outline=BORDER, w=2)
        d.text((px1 + 50, cy + 28), title, font=fnt(32, True), fill=NAVY)
        d.text((px1 + 50, cy + 78), desc, font=fnt(24, False), fill=MUTED)
        rr(d, (px1 + 50, cy + 144, px1 + 380, cy + 208), 16, fill=pill_col)
        tc(d, px1 + 215, cy + 176, pill_txt, fnt(24, True), WHITE)
        cy += 276

    im.save(OUT / f"screenshot_{idx}.png", format="PNG", optimize=True)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    build_icon_512()
    build_feature_1024x500()

    screens = [
        (1, "ANA VELİ PANELİ", "Tüm Çocuklar Tek Ekranda", "Dinamik kartlar, +15 dk süre, SOS & canlı izin sağlığı", NAVY, [
            ("1. Çocuk · 5. Sınıf (A-Cep %84)", "Kalan Süre: 01:45 · Çevrimiçi ve Güvende", "KİLİTLE / AÇ  ·  +15 dk", NAVY),
            ("Hızlı Aile Kontrolleri Barı", "Tüm Cihazları Kilitle, Acil SOS Geçmişi & Süre İstekleri", "TEK DOKUNUŞ KONTROL", RED),
            ("Canlı Seslen & Sesli Mesaj", "Çocuğa anlık konuşma veya sesli hatırlatma gönderin", "CANLI SESLEN", TEAL),
            ("Canlı İzin & Pil Sağlığı Şeridi", "Erişilebilirlik, Konum ve Pil optimizasyonu takibi", "KORUMA SAĞLIKLI", GREEN),
        ]),
        (2, "UYGULAMA AÇ / KAPA", "Anlık Uygulama Kontrolü", "Kategori filtreleri ve yeni uygulama otomatik kilidi", TEAL, [
            ("Yeni Kurulan Uygulamaları Engelle", "Çocuk yeni oyun indirirse veli onayı olmadan açılmaz", "OTOMATİK ENGEL AÇIK", TEAL),
            ("YouTube & Oyun Limitleri", "Eğlence ve sosyal medya uygulamalarını tek anahtarla kapat", "KAPALI / AÇIK ANAHTARI", RED),
            ("Eğitim Uygulamaları Her Zaman Açık", "MEBİ, EBA, Duolingo ve okul araçları izinli kalır", "EĞİTİM İZİNLİ", GREEN),
            ("Tümünü Kilitle & Cihaza Gönder", "Değişiklikler WebSocket ile saniyede çocuğa işlenir", "ANLIK SENKRON", NAVY),
        ]),
        (3, "DERS MODU & ÖDÜL", "Maarif Odaklı Eğitim Kilidi", "MEBİ / EBA 30 dk çalışma ve sesli bitiş mesajı", PURPLE, [
            ("İzin Verilen Platform & Linkler", "MEBİ, EBA, Derslig, Okul Akademi + Özel Link Ekle", "+ CİHAZDAN SEÇ / LİNK", PURPLE),
            ("Ders Sonrası Ödül Süreleri", "Ders bitince Eğlence, Sosyal ve Oyun dakika ödülleri", "+20 DK ÖDÜL SÜRESİ", AMBER),
            ("Süre Bitişi Sesli Veli Mesajı", "Süre dolunca özel mesajınız çocuk cihazında sesli okunur", "SESLİ DİNLE & İLET", TEAL),
            ("Fiziksel Aile İçi Görevler", "Kitap okuma ve ödev tamamlama veli onayıyla açılır", "GÖREVİ ONAYLA / AÇ", GREEN),
        ]),
        (4, "UYKU & OKUL RUTİNİ", "Haftalık Otomatik Zaman Planı", "Pzt–Paz ders programı, okul saati ve gece kilidi", GREEN, [
            ("Uyku Saati Kilidi (21:30 - 07:00)", "Gece uykuda tüm eğlence ve ekranlar otomatik kilitlenir", "UYKU KİLİDİ AKTİF", NAVY),
            ("Okul Saati (08:30 - 15:20)", "Okuldayken sadece eğitim araçları ve acil arama açık", "OKUL MODU AKTİF", TEAL),
            ("Haftalık Pzt–Paz Etkinlik Tablosu", "Okul, Online Ders, Ödev Saati ve Özel Ders blokları", "+ YENİ PROGRAM EKLE", PURPLE),
            ("Anlık Cihaz Eşitleme", "Anne ve Baba telefonları ortak takvimde senkron kalır", "RUTİNİ KAYDET & EŞİTLE", GREEN),
        ]),
        (5, "CANLI KONUM & HARİTA", "Güvenli Alan ve Süper Sinyal", "Okul/Ev çemberi, konum geçmişi ve haritada takip", NAVY, [
            ("Çocuk Avatarlı Canlı Konum", "Son görülme adresi, pil yüzdesi ve çevrimiçi durumu", "HARİTALARDA AÇ", NAVY),
            ("Güvenli Bölge (Geofence)", "Okul veya Ev alanına giriş-çıkışta veliye anında bildirim", "GÜVENLİ ALANDA", GREEN),
            ("Süper Sinyal Çaldır", "Çocuk telefonu sessizde bile olsa yüksek sesle çaldır", "SÜPER SİNYAL", AMBER),
            ("Bugünkü Konum Geçmişi", "Gün boyu ziyaret edilen güvenli durakların zaman çizelgesi", "CANLI ROTA GEÇMİŞİ", TEAL),
        ]),
        (6, "ÇİFT VELİ & RAPORLAR", "Anne & Baba Tek Kumanda", "Günlük/Haftalık/Aylık grafikler ve sade çocuk ekranı", AMBER, [
            ("Kullanım Raporları (Eğitim vs Oyun)", "Renk kodlu sütun grafiklerle hangi uygulamada kaç dk?", "HAFTALIK ANALİZ", PURPLE),
            ("2. Veli (Anne & Baba) Eşitleme", "Karekod ile iki ebeveyn aynı anda çocukları yönetir", "2 VELİ SENKRON", TEAL),
            ("Sade Çocuk Koruma Ekranı", "Çocukta karmaşa yok; ayarlar yalnızca Veli PIN'i ile açılır", "VELİ PIN KORUMALI", NAVY),
            ("KVKK Şeffaf Gizlilik & Güvenlik", "Reklamsız, veri satışı olmayan güvenli aile yazılımı", "KVKK UYUMLU", GREEN),
        ]),
    ]
    for args in screens:
        build_screenshot(*args)

    print(f"Magaza gorsel paketi hazir -> {OUT}")


if __name__ == "__main__":
    main()
