#!/usr/bin/env python3
"""
EvlatGuvende v1.2.7 - Hibrid Gorsel & Video Kullanim Kilavuzu Ureticisi
7 Modul x 4 Adim PNG (720x1280) + 7 H.264 MP4 Video (sesli dokunus efektli)
Segoe UI uyumlu sifir-tofu ikonlar + temiz 360dp uyumlu yerlesim.
"""

import math
import os
import shutil
import subprocess
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
OUT_BASE = ROOT / "docs" / "kilavuz"
TMP_BASE = ROOT / ".tmp_tutorial_frames"
APP_ICON_PATH = ROOT / "android" / "app" / "src" / "main" / "res" / "mipmap-xxxhdpi" / "ic_launcher_round.png"
FFMPEG = shutil.which("ffmpeg") or r"C:\Users\User\AppData\Local\Microsoft\WinGet\Links\ffmpeg.exe"

W, H = 720, 1280
FPS = 12
STEP_SECONDS = 4.0  # 4 * 4.0s = 16.0s per concise module video

NAVY = (11, 31, 58)
NAVY_DARK = (7, 20, 39)
TEAL = (20, 184, 166)
TEAL_DARK = (13, 148, 136)
TEAL_SOFT = (230, 250, 247)
BG = (241, 245, 249)
WHITE = (255, 255, 255)
SLATE_900 = (15, 23, 42)
SLATE_700 = (51, 65, 85)
SLATE_500 = (100, 116, 139)
SLATE_200 = (226, 232, 240)
AMBER = (245, 158, 11)
AMBER_SOFT = (254, 243, 199)
GREEN = (22, 163, 74)
GREEN_SOFT = (220, 252, 231)
RED = (220, 38, 38)
RED_SOFT = (254, 226, 226)
BLUE = (37, 99, 235)
BLUE_SOFT = (219, 234, 254)

FONT_REG_PATH = r"C:\Windows\Fonts\segoeui.ttf"
FONT_BOLD_PATH = r"C:\Windows\Fonts\segoeuib.ttf"
_FONTS = {}

PX1, PY1, PX2, PY2 = 86, 148, 634, 982
PW = PX2 - PX1


def font(size: int, bold: bool = False):
    key = (size, bold)
    if key not in _FONTS:
        p = FONT_BOLD_PATH if bold else FONT_REG_PATH
        _FONTS[key] = ImageFont.truetype(p, size)
    return _FONTS[key]


def load_app_icon(size: int):
    if APP_ICON_PATH.exists():
        im = Image.open(APP_ICON_PATH).convert("RGBA")
        return im.resize((size, size), Image.Resampling.LANCZOS)
    return Image.new("RGBA", (size, size), TEAL + (255,))


def wrap_text(draw: ImageDraw.ImageDraw, text: str, fnt, max_width: int):
    words = text.split()
    lines, cur = [], ""
    for w in words:
        trial = f"{cur} {w}".strip()
        if draw.textlength(trial, font=fnt) <= max_width:
            cur = trial
        else:
            if cur:
                lines.append(cur)
            cur = w
    if cur:
        lines.append(cur)
    return lines


def draw_rr(draw: ImageDraw.ImageDraw, box, r: int, fill=None, outline=None, width: int = 2):
    draw.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def draw_text_center(draw: ImageDraw.ImageDraw, cx: int, cy: int, text: str, fnt, fill):
    bbox = draw.textbbox((0, 0), text, font=fnt)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    draw.text((cx - tw / 2, cy - th / 2 - 2), text, font=fnt, fill=fill)


def draw_toggle(draw: ImageDraw.ImageDraw, x: int, y: int, on: bool):
    w, h = 68, 36
    bg = GREEN if on else (148, 163, 184)
    draw_rr(draw, (x, y, x + w, y + h), 18, fill=bg)
    kx = x + w - 32 if on else x + 4
    draw.ellipse((kx, y + 4, kx + 28, y + 32), fill=WHITE)


def draw_qr_pattern(draw: ImageDraw.ImageDraw, x: int, y: int, size: int):
    draw_rr(draw, (x, y, x + size, y + size), 16, fill=WHITE, outline=SLATE_200, width=2)
    pad = 18
    inner = size - pad * 2
    cell = inner // 9
    ox, oy = x + (size - cell * 9) // 2, y + (size - cell * 9) // 2
    pattern = [
        "111010111", "101001101", "111010111",
        "000110000", "101101101", "010011010",
        "111010101", "101011011", "111001110",
    ]
    for r_idx, row in enumerate(pattern):
        for c_idx, ch in enumerate(row):
            if ch == "1":
                rx, ry = ox + c_idx * cell, oy + r_idx * cell
                draw.rectangle((rx + 1, ry + 1, rx + cell - 2, ry + cell - 2), fill=NAVY)


def draw_badge_icon(draw: ImageDraw.ImageDraw, x: int, y: int, size: int, bg, fg, sym: str):
    draw_rr(draw, (x, y, x + size, y + size), size // 3, fill=bg)
    draw_text_center(draw, x + size // 2, y + size // 2, sym, font(max(12, int(size * 0.54)), True), fg)


def draw_tap_indicator(img: Image.Image, tx: int, ty: int, phase: float, label: str = "DOKUN"):
    overlay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    pulse = 0.5 + 0.5 * math.sin(phase * math.pi * 2)
    r1 = int(24 + 20 * pulse)
    r2 = int(15 + 9 * pulse)
    a1 = int(165 - 105 * pulse)
    od.ellipse((tx - r1, ty - r1, tx + r1, ty + r1), fill=(245, 158, 11, 52), outline=(245, 158, 11, a1), width=4)
    od.ellipse((tx - r2, ty - r2, tx + r2, ty + r2), fill=(245, 158, 11, 145), outline=(255, 255, 255, 235), width=3)
    od.ellipse((tx - 6, ty - 6, tx + 6, ty + 6), fill=WHITE)
    if label:
        fnt = font(15, True)
        tw = int(od.textlength(label, font=fnt)) + 20
        bx = max(24, min(W - tw - 24, tx - tw // 2))
        by = ty + r1 + 8 if ty + r1 + 42 < 1005 else ty - r1 - 38
        od.rounded_rectangle((bx, by, bx + tw, by + 28), radius=14, fill=(11, 31, 58, 240), outline=(245, 158, 11, 255), width=2)
        draw_text_center(od, bx + tw // 2, by + 14, label, fnt, WHITE)
    return Image.alpha_composite(img.convert("RGBA"), overlay).convert("RGB")


def phone_shell(draw: ImageDraw.ImageDraw, status_text: str = "Android"):
    draw_rr(draw, (PX1 - 10, PY1 - 12, PX2 + 10, PY2 + 12), 42, fill=(15, 23, 42), outline=(71, 85, 105), width=3)
    draw_rr(draw, (PX1, PY1, PX2, PY2), 32, fill=WHITE)
    # Status bar inside phone (kept clear of center camera notch!)
    draw.pieslice((PX1, PY1, PX1 + 64, PY1 + 64), 180, 270, fill=NAVY)
    draw.pieslice((PX2 - 64, PY1, PX2, PY1 + 64), 270, 360, fill=NAVY)
    draw.rectangle((PX1 + 32, PY1, PX2 - 32, PY1 + 32), fill=NAVY)
    draw.rectangle((PX1, PY1 + 28, PX2, PY1 + 42), fill=NAVY)
    draw.text((PX1 + 26, PY1 + 11), "14:25   4.5G", font=font(15, True), fill=(203, 213, 225))
    draw.text((PX2 - 110, PY1 + 11), "Wi-Fi 94%", font=font(15, True), fill=(203, 213, 225))
    draw_rr(draw, (PX1 + PW // 2 - 36, PY1 + 9, PX1 + PW // 2 + 36, PY1 + 24), 8, fill=(2, 6, 23))
    # Clean sub-header strip when needed
    if status_text:
        draw.rectangle((PX1, PY1 + 42, PX2, PY1 + 72), fill=(241, 245, 249))
        draw.text((PX1 + 20, PY1 + 46), status_text, font=font(14, True), fill=SLATE_500)


def app_bar(draw: ImageDraw.ImageDraw, img: Image.Image, title: str, subtitle: str = "", show_icons: bool = False):
    top = PY1 + 42
    draw.rectangle((PX1, top, PX2, top + 74), fill=NAVY)
    ic = load_app_icon(46)
    img.paste(ic, (PX1 + 18, top + 14), ic)
    draw.text((PX1 + 74, top + 12), title, font=font(21, True), fill=WHITE)
    if subtitle:
        draw.text((PX1 + 74, top + 41), subtitle, font=font(15, False), fill=(167, 243, 208))
    if show_icons:
        draw_rr(draw, (PX2 - 148, top + 17, PX2 - 106, top + 57), 10, fill=(30, 58, 95))
        draw_text_center(draw, PX2 - 127, top + 37, "↓", font(20, True), AMBER)
        draw_rr(draw, (PX2 - 100, top + 17, PX2 - 56, top + 57), 10, fill=(30, 58, 95))
        draw_text_center(draw, PX2 - 78, top + 37, "+V", font(16, True), WHITE)
        draw_rr(draw, (PX2 - 50, top + 17, PX2 - 10, top + 57), 10, fill=(30, 58, 95))
        draw_text_center(draw, PX2 - 30, top + 37, "QR", font(16, True), WHITE)


def render_screen(mod_idx: int, step_idx: int, img: Image.Image, draw: ImageDraw.ImageDraw):
    x1, y1, x2, y2 = PX1, PY1 + 42, PX2, PY2
    cx = PX1 + PW // 2

    # --- MODULE 1: APK DOWNLOAD & UNKNOWN SOURCES ---
    if mod_idx == 1:
        if step_idx == 1:
            phone_shell(draw, "Chrome Tarayıcı")
            y0 = y1 + 30
            draw.rectangle((x1, y0, x2, y0 + 52), fill=(248, 250, 252))
            draw_rr(draw, (x1 + 16, y0 + 8, x2 - 16, y0 + 44), 16, fill=SLATE_200)
            draw.text((x1 + 32, y0 + 15), "https://gokcekag-evlatguvende.hf.space", font=font(16, False), fill=SLATE_700)
            draw.rectangle((x1, y0 + 52, x2, y0 + 216), fill=NAVY)
            ic = load_app_icon(64)
            img.paste(ic, (cx - 32, y0 + 68), ic)
            draw_text_center(draw, cx, y0 + 150, "EvlatGüvende v1.2.7", font(24, True), WHITE)
            draw_text_center(draw, cx, y0 + 182, "Veli & Çocuk Tek Kurulum APK", font(16, False), (167, 243, 208))
            draw_rr(draw, (x1 + 28, y0 + 240, x2 - 28, y0 + 312), 18, fill=TEAL)
            draw_text_center(draw, cx, y0 + 276, "↓  EvlatGuvende-v1.2.7.apk İndir", font(20, True), WHITE)
            draw_rr(draw, (x1 + 28, y0 + 338, x2 - 28, y0 + 450), 16, fill=TEAL_SOFT, outline=TEAL, width=2)
            draw.text((x1 + 46, y0 + 354), "Bilgi: Aynı APK Her İki Cihaza", font=font(18, True), fill=TEAL_DARK)
            draw.text((x1 + 46, y0 + 386), "Hem Veli telefonuna hem Çocuk cihazına", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 46, y0 + 412), "bu tek APK dosyası kurulur.", font=font(17, False), fill=SLATE_700)
            return (cx, y0 + 276, "1. APK İNDİR")
        if step_idx == 2:
            phone_shell(draw, "İndirilenler > Dosya Kurulumu")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 20, y0 + 24, x2 - 20, y0 + 108), 16, fill=BLUE_SOFT, outline=BLUE, width=2)
            draw.text((x1 + 38, y0 + 40), "EvlatGuvende-v1.2.7.apk İndirildi", font=font(18, True), fill=BLUE)
            draw.text((x1 + 38, y0 + 69), "Kurulumu başlatmak için dokunun • 18 MB", font=font(16, False), fill=SLATE_700)
            draw_rr(draw, (x1 + 24, y0 + 168, x2 - 24, y0 + 454), 22, fill=WHITE, outline=SLATE_200, width=2)
            draw.text((x1 + 46, y0 + 196), "Güvenlik nedeniyle telefonunuzun", font=font(20, True), fill=SLATE_900)
            draw.text((x1 + 46, y0 + 228), "bu kaynaktan bilinmeyen uygulama", font=font(20, True), fill=SLATE_900)
            draw.text((x1 + 46, y0 + 260), "yüklemesine izin verilmiyor.", font=font(20, True), fill=SLATE_900)
            draw.text((x1 + 46, y0 + 312), "İzin vermek için Ayarlar'a dokunun.", font=font(17, False), fill=SLATE_500)
            draw_rr(draw, (x1 + 46, y0 + 370, x1 + 216, y0 + 424), 14, fill=SLATE_200)
            draw_text_center(draw, x1 + 131, y0 + 397, "İptal", font(19, True), SLATE_700)
            draw_rr(draw, (x2 - 230, y0 + 370, x2 - 46, y0 + 424), 14, fill=BLUE)
            draw_text_center(draw, x2 - 138, y0 + 397, "Ayarlar", font(19, True), WHITE)
            return (x2 - 138, y0 + 397, "AYARLARI AÇ")
        if step_idx == 3:
            phone_shell(draw, "Ayarlar > Bilinmeyen Uygulamalar")
            y0 = y1 + 30
            draw.rectangle((x1, y0, x2, y0 + 62), fill=(248, 250, 252))
            draw.text((x1 + 24, y0 + 16), "←  Bilinmeyen uygulamaları yükle", font=font(20, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 24, y0 + 90, x2 - 24, y0 + 202), 18, fill=GREEN_SOFT, outline=GREEN, width=2)
            draw.text((x1 + 42, y0 + 110), "Bu kaynaktan izin ver", font=font(21, True), fill=SLATE_900)
            draw.text((x1 + 42, y0 + 146), "Chrome / Dosyalarım", font=font(17, False), fill=SLATE_700)
            draw_toggle(draw, x2 - 114, y0 + 128, True)
            draw_rr(draw, (x1 + 24, y0 + 234, x2 - 24, y0 + 356), 16, fill=AMBER_SOFT, outline=AMBER, width=2)
            draw.text((x1 + 42, y0 + 252), "İpucu (Xiaomi / Redmi / Poco):", font=font(18, True), fill=(146, 64, 14))
            draw.text((x1 + 42, y0 + 284), "10 saniye geri sayım çıkarsa 'Olası risklerin", font=font(17, False), fill=SLATE_900)
            draw.text((x1 + 42, y0 + 310), "farkındayım' kutucuğunu işaretleyin.", font=font(17, False), fill=SLATE_900)
            return (x2 - 80, y0 + 146, "İZİN VER")
        if step_idx == 4:
            phone_shell(draw, "Paket Yükleyici")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 28, y0 + 96, x2 - 28, y0 + 446), 24, fill=WHITE, outline=SLATE_200, width=2)
            ic = load_app_icon(72)
            img.paste(ic, (cx - 36, y0 + 124), ic)
            draw_text_center(draw, cx, y0 + 222, "EvlatGüvende v1.2.7", font(24, True), SLATE_900)
            draw_text_center(draw, cx, y0 + 258, "Bu uygulama yüklensin mi?", font(19, False), SLATE_500)
            draw_text_center(draw, cx, y0 + 294, "Mevcut veriler ve aile kodu korunur.", font(17, True), TEAL_DARK)
            draw_rr(draw, (x1 + 52, y0 + 358, x1 + 220, y0 + 414), 14, fill=SLATE_200)
            draw_text_center(draw, x1 + 136, y0 + 386, "İptal", font(19, True), SLATE_700)
            draw_rr(draw, (x2 - 236, y0 + 358, x2 - 52, y0 + 414), 14, fill=GREEN)
            draw_text_center(draw, x2 - 144, y0 + 386, "Yükle", font(21, True), WHITE)
            return (x2 - 144, y0 + 386, "YÜKLE")

    # --- MODULE 2: PLAY PROTECT ---
    if mod_idx == 2:
        if step_idx == 1:
            phone_shell(draw, "Google Play Protect Uyarısı")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 22, y0 + 54, x2 - 22, y0 + 498), 24, fill=WHITE, outline=AMBER, width=3)
            draw_badge_icon(draw, cx - 22, y0 + 78, 44, RED_SOFT, RED, "!")
            draw_text_center(draw, cx, y0 + 144, "Play Protect Uyarısı", font(24, True), RED)
            draw.text((x1 + 46, y0 + 184), "Play Store dışından indirilen tüm APK'larda", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 46, y0 + 210), "Google standart güvenlik uyarısı gösterir.", font=font(17, False), fill=SLATE_700)
            draw_rr(draw, (x1 + 46, y0 + 252, x2 - 46, y0 + 312), 14, fill=AMBER_SOFT)
            draw_text_center(draw, cx, y0 + 282, "1) 'Diğer ayrıntılar'a dokunun", font(19, True), (146, 64, 14))
            draw_rr(draw, (x1 + 46, y0 + 334, x2 - 46, y0 + 398), 14, fill=GREEN, outline=(15, 118, 110), width=2)
            draw_text_center(draw, cx, y0 + 366, "2) Yine de yükle (Güvenle kur)", font(19, True), WHITE)
            draw_rr(draw, (x1 + 140, y0 + 422, x2 - 140, y0 + 474), 14, fill=SLATE_200)
            draw_text_center(draw, cx, y0 + 448, "Tamam / Kapat", font(18, True), SLATE_700)
            return (cx, y0 + 366, "YİNE DE YÜKLE")
        if step_idx == 2:
            phone_shell(draw, "Google Play Store > Profil")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 18, y0 + 18, x2 - 18, y0 + 78), 24, fill=SLATE_200)
            draw.text((x1 + 40, y0 + 36), "Google Play'de uygulama arayın", font=font(18, False), fill=SLATE_500)
            draw.ellipse((x2 - 74, y0 + 24, x2 - 26, y0 + 72), fill=TEAL_DARK)
            draw_text_center(draw, x2 - 50, y0 + 48, "A", font(22, True), WHITE)
            draw_rr(draw, (x1 + 32, y0 + 106, x2 - 32, y0 + 448), 22, fill=WHITE, outline=SLATE_200, width=2)
            draw.text((x1 + 56, y0 + 132), "Google Hesabım", font=font(20, True), fill=SLATE_900)
            items = ["Uygulamalar ve cihazları yönetin", "Bildirimler ve teklifler", "» Play Protect", "Ayarlar"]
            for idx_i, label_i in enumerate(items):
                iy = y0 + 188 + idx_i * 60
                if "Play Protect" in label_i:
                    draw_rr(draw, (x1 + 46, iy - 6, x2 - 46, iy + 46), 14, fill=TEAL_SOFT, outline=TEAL, width=2)
                draw.text((x1 + 64, iy + 6), label_i, font=font(19, "Play Protect" in label_i), fill=SLATE_900)
            return (cx, y0 + 332, "PLAY PROTECT")
        if step_idx == 3:
            phone_shell(draw, "Play Protect > Sağ Üst Ayarlar")
            y0 = y1 + 30
            draw.rectangle((x1, y0, x2, y0 + 62), fill=(248, 250, 252))
            draw.text((x1 + 24, y0 + 16), "←  Play Protect Ayarları", font=font(20, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 20, y0 + 90, x2 - 20, y0 + 228), 18, fill=AMBER_SOFT, outline=AMBER, width=2)
            draw.text((x1 + 38, y0 + 110), "Uygulamaları Play Protect ile tara", font=font(19, True), fill=SLATE_900)
            draw.text((x1 + 38, y0 + 144), "Kurulum sırasında geçici kapatın,", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 38, y0 + 170), "kurulum bitince geri açabilirsiniz.", font=font(17, True), fill=TEAL_DARK)
            draw_toggle(draw, x2 - 110, y0 + 126, False)
            draw_rr(draw, (x1 + 20, y0 + 252, x2 - 20, y0 + 356), 16, fill=WHITE, outline=SLATE_200, width=2)
            draw.text((x1 + 38, y0 + 276), "Zararlı uygulama tespitini geliştir", font=font(18, True), fill=SLATE_900)
            draw_toggle(draw, x2 - 110, y0 + 280, False)
            return (x2 - 76, y0 + 144, "GEÇİCİ KAPAT")
        if step_idx == 4:
            phone_shell(draw, "Kurulum Tamamlandı")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 28, y0 + 88, x2 - 28, y0 + 458), 24, fill=GREEN_SOFT, outline=GREEN, width=2)
            ic = load_app_icon(80)
            img.paste(ic, (cx - 40, y0 + 118), ic)
            draw_text_center(draw, cx, y0 + 224, "EvlatGüvende Yüklendi! (OK)", font(24, True), GREEN)
            draw_text_center(draw, cx, y0 + 266, "Artık uygulamayı açabilirsiniz.", font(18, False), SLATE_700)
            draw_text_center(draw, cx, y0 + 298, "İsterseniz Play Protect'i geri açın.", font(17, True), SLATE_700)
            draw_rr(draw, (x1 + 110, y0 + 358, x2 - 110, y0 + 418), 16, fill=NAVY)
            draw_text_center(draw, cx, y0 + 388, "Uygulamayı Aç", font(21, True), WHITE)
            return (cx, y0 + 388, "AÇ")

    # --- MODULE 3: PARENT SETUP & 2ND PARENT ---
    if mod_idx == 3:
        if step_idx == 1:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende", "İlk Kurulum • 7 Gün Ücretsiz Pro")
            draw.text((x1 + 28, y1 + 106), "Bu cihazı kim kullanacak?", font=font(22, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 24, y1 + 154, x2 - 24, y1 + 304), 20, fill=TEAL_SOFT, outline=TEAL, width=3)
            draw_badge_icon(draw, x1 + 42, y1 + 174, 42, NAVY, WHITE, "V")
            draw.text((x1 + 98, y1 + 180), "Veli (Anne / Baba)", font=font(22, True), fill=NAVY)
            draw.text((x1 + 44, y1 + 232), "• Çocukların ekran süresi ve güvenliğini yönet", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 44, y1 + 260), "• 7 Gün Tam Özellikli Ücretsiz Deneme", font=font(17, True), fill=TEAL_DARK)
            draw_rr(draw, (x1 + 24, y1 + 332, x2 - 24, y1 + 442), 20, fill=WHITE, outline=SLATE_200, width=2)
            draw_badge_icon(draw, x1 + 42, y1 + 354, 42, BLUE_SOFT, BLUE, "Ç")
            draw.text((x1 + 98, y1 + 360), "Çocuk Cihazı", font=font(21, True), fill=SLATE_700)
            draw.text((x1 + 44, y1 + 404), "Çocuğun telefon veya tabletine kurulur", font=font(17, False), fill=SLATE_500)
            return (cx, y1 + 228, "VELİ SEÇ")
        if step_idx == 2:
            phone_shell(draw, "")
            app_bar(draw, img, "Veli Profili", "Güvenlik PIN'i Belirleyin")
            draw.text((x1 + 28, y1 + 106), "Ünvanınız:", font=font(18, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 28, y1 + 140, x1 + 256, y1 + 194), 14, fill=NAVY)
            draw_text_center(draw, x1 + 142, y1 + 167, "Baba (Seçili)", font(19, True), WHITE)
            draw_rr(draw, (x1 + 276, y1 + 140, x2 - 28, y1 + 194), 14, fill=WHITE, outline=SLATE_200, width=2)
            draw_text_center(draw, (x1 + 276 + x2 - 28) // 2, y1 + 167, "Anne", font(19, True), SLATE_700)
            draw.text((x1 + 28, y1 + 220), "4–6 Haneli Veli PIN Kodu:", font=font(18, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 28, y1 + 254, x2 - 28, y1 + 312), 14, fill=BG, outline=TEAL, width=2)
            draw_text_center(draw, cx, y1 + 283, "•  •  •  •  (Örn: 2580)", font(19, True), SLATE_900)
            draw_rr(draw, (x1 + 28, y1 + 338, x2 - 28, y1 + 414), 14, fill=GREEN_SOFT, outline=GREEN, width=2)
            draw_text_center(draw, cx, y1 + 364, "Aile Kodunuz: FAM-0CF038CB", font(20, True), GREEN)
            draw_text_center(draw, cx, y1 + 394, "7 Gün Ücretsiz Deneme Aktif", font(16, False), SLATE_700)
            draw_rr(draw, (x1 + 28, y1 + 444, x2 - 28, y1 + 508), 16, fill=TEAL)
            draw_text_center(draw, cx, y1 + 476, "Kaydet ve Veli Paneline Geç", font(20, True), WHITE)
            return (cx, y1 + 476, "KAYDET")
        if step_idx == 3:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende • Baba", "Çocuk Eşleştirme", show_icons=True)
            draw_rr(draw, (x1 + 30, y1 + 106, x2 - 30, y1 + 540), 22, fill=WHITE, outline=TEAL, width=3)
            draw_text_center(draw, cx, y1 + 142, "Çocuk Cihazını Bağlamak İçin QR", font(20, True), NAVY)
            draw_qr_pattern(draw, cx - 120, y1 + 174, 240)
            draw_rr(draw, (x1 + 80, y1 + 432, x2 - 80, y1 + 478), 12, fill=TEAL_SOFT)
            draw_text_center(draw, cx, y1 + 455, "Aile Kodu: FAM-0CF038CB", font(20, True), TEAL_DARK)
            draw_text_center(draw, cx, y1 + 506, "Çocuk cihazından okutun", font(17, False), SLATE_500)
            return (PX2 - 30, PY1 + 79, "QR AÇ")
        if step_idx == 4:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende • Baba", "2 Veli Tek Kumanda", show_icons=True)
            draw_rr(draw, (x1 + 24, y1 + 108, x2 - 24, y1 + 474), 22, fill=TEAL_SOFT, outline=TEAL, width=2)
            draw_text_center(draw, cx, y1 + 144, "+V   2. Veliyi (Anne / Baba) Davet Et", font(20, True), NAVY)
            draw_qr_pattern(draw, cx - 105, y1 + 176, 210)
            draw.text((x1 + 44, y1 + 404), "2. Veli telefonunda 'QR ile Aileye Katıl' seçip", font=font(17, False), fill=SLATE_900)
            draw.text((x1 + 44, y1 + 430), "okuttuğunda iki telefon anlık senkron olur!", font=font(17, True), fill=TEAL_DARK)
            return (PX2 - 78, PY1 + 79, "VELİ DAVET")

    # --- MODULE 4: CHILD SETUP & QR ---
    if mod_idx == 4:
        if step_idx == 1:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende", "İlk Kurulum")
            draw.text((x1 + 28, y1 + 108), "Bu cihazı kim kullanacak?", font=font(22, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 24, y1 + 154, x2 - 24, y1 + 264), 20, fill=WHITE, outline=SLATE_200, width=2)
            draw_badge_icon(draw, x1 + 42, y1 + 176, 42, SLATE_200, SLATE_700, "V")
            draw.text((x1 + 98, y1 + 182), "Veli (Anne / Baba)", font=font(21, True), fill=SLATE_700)
            draw.text((x1 + 44, y1 + 226), "Yönetici ebeveyn telefonu", font=font(17, False), fill=SLATE_500)
            draw_rr(draw, (x1 + 24, y1 + 292, x2 - 24, y1 + 442), 20, fill=BLUE_SOFT, outline=BLUE, width=3)
            draw_badge_icon(draw, x1 + 42, y1 + 312, 42, BLUE, WHITE, "Ç")
            draw.text((x1 + 98, y1 + 318), "Çocuk Cihazı (Seçin)", font=font(22, True), fill=NAVY)
            draw.text((x1 + 44, y1 + 368), "• Veli karekoduyla aileye bağlanır", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 44, y1 + 396), "• Ders/uyku saatleri ve güvenliği uygular", font=font(17, False), fill=SLATE_700)
            return (cx, y1 + 367, "ÇOCUK SEÇ")
        if step_idx == 2:
            phone_shell(draw, "")
            app_bar(draw, img, "Aileye Bağlan", "Veli Telefonundaki QR'ı Okutun")
            draw_rr(draw, (x1 + 40, y1 + 114, x2 - 40, y1 + 364), 20, fill=(15, 23, 42), outline=TEAL, width=4)
            draw_text_center(draw, cx, y1 + 216, "[  Kamera QR Çerçevesi  ]", font(21, True), TEAL)
            draw_text_center(draw, cx, y1 + 252, "Veli ekranındaki karekodu gösterin", font(17, False), WHITE)
            draw_rr(draw, (x1 + 28, y1 + 388, x2 - 28, y1 + 448), 14, fill=GREEN_SOFT, outline=GREEN, width=2)
            draw_text_center(draw, cx, y1 + 418, "Aile Kodu Kilitlendi: FAM-0CF038CB", font(19, True), GREEN)
            draw_rr(draw, (x1 + 28, y1 + 470, x2 - 28, y1 + 528), 16, fill=TEAL)
            draw_text_center(draw, cx, y1 + 499, "Veli Karekodunu Tara", font(20, True), WHITE)
            return (cx, y1 + 499, "QR TARA")
        if step_idx == 3:
            phone_shell(draw, "")
            app_bar(draw, img, "Çocuk Profili", "Ad & Sınıf Seçimi")
            draw.text((x1 + 28, y1 + 106), "Çocuğun Adı (Boş gelir, siz yazın):", font=font(18, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 28, y1 + 140, x2 - 28, y1 + 196), 14, fill=WHITE, outline=TEAL, width=2)
            draw.text((x1 + 44, y1 + 155), "Örn: Ahmethan", font=font(20, True), fill=NAVY)
            draw.text((x1 + 28, y1 + 218), "Sınıf Düzeyi (1 - 12):", font=font(18, True), fill=SLATE_900)
            for idx_g, gr in enumerate(["5. Sınıf", "6. Sınıf", "7. Sınıf", "8. Sınıf"]):
                gx = x1 + 28 + idx_g * 124
                sel = (gr == "7. Sınıf")
                draw_rr(draw, (gx, y1 + 252, gx + 114, y1 + 302), 12, fill=NAVY if sel else BG)
                draw_text_center(draw, gx + 57, y1 + 277, gr, font(17, True), WHITE if sel else SLATE_700)
            draw.text((x1 + 28, y1 + 328), "Koruma Seviyesi:", font=font(18, True), fill=SLATE_900)
            for idx_s, lv in enumerate(["Sıkı", "Dengeli (Seçili)", "Esnek"]):
                lx = x1 + 28 + idx_s * 165
                sel = ("Dengeli" in lv)
                draw_rr(draw, (lx, y1 + 362, lx + 154, y1 + 414), 12, fill=TEAL if sel else BG)
                draw_text_center(draw, lx + 77, y1 + 388, lv, font(18, True), WHITE if sel else SLATE_700)
            return (cx, y1 + 168, "İSİM YAZ")
        if step_idx == 4:
            phone_shell(draw, "")
            app_bar(draw, img, "Çocuk Kaydı Tamam", "Sunucuya Bağlandı")
            draw_rr(draw, (x1 + 28, y1 + 116, x2 - 28, y1 + 340), 20, fill=GREEN_SOFT, outline=GREEN, width=2)
            draw_text_center(draw, cx, y1 + 158, "AHMETHAN Aileye Eklendi (OK)", font(22, True), GREEN)
            draw_text_center(draw, cx, y1 + 198, "Aile Kodu: FAM-0CF038CB", font(18, True), SLATE_700)
            draw_text_center(draw, cx, y1 + 234, "Veli panelindeki çocuk listesinde anında", font(17, False), SLATE_700)
            draw_text_center(draw, cx, y1 + 262, "görünür. Şimdi koruma izinlerini verelim.", font(17, False), SLATE_700)
            draw_rr(draw, (x1 + 28, y1 + 376, x2 - 28, y1 + 440), 16, fill=NAVY)
            draw_text_center(draw, cx, y1 + 408, "İleri: 7 Zorunlu İzni Ver →", font(20, True), WHITE)
            return (cx, y1 + 408, "İZİNLERE GEÇ")

    # --- MODULE 5: 7 CHILD PERMISSIONS + ANDROID 13 RESTRICTED SETTINGS ---
    if mod_idx == 5:
        if step_idx == 1:
            phone_shell(draw, "")
            app_bar(draw, img, "Koruma İzinleri", "Sırayla Açın (Veli Eşliğinde)")
            perms = [
                ("1. Kullanım Erişimi", True),
                ("2. Diğer Uygulamaların Üstünde", True),
                ("3. Pil Kısıtlaması Yok (Arka Plan)", True),
                ("4. Konum İzni (Her Zaman)", True),
                ("5. Cihaz Yöneticisi (Kaldırma Koruması)", False),
            ]
            for idx_p, (nm, ok) in enumerate(perms):
                py = y1 + 104 + idx_p * 74
                bg_p = GREEN_SOFT if ok else AMBER_SOFT
                out_p = GREEN if ok else AMBER
                draw_rr(draw, (x1 + 22, py, x2 - 22, py + 60), 14, fill=bg_p, outline=out_p, width=2)
                draw.text((x1 + 38, py + 17), nm, font=font(17, True), fill=SLATE_900)
                badge = "Açık" if ok else "İzin Ver"
                draw_rr(draw, (x2 - 122, py + 12, x2 - 34, py + 48), 10, fill=GREEN if ok else AMBER)
                draw_text_center(draw, x2 - 78, py + 30, badge, font(15, True), WHITE)
            return (x2 - 78, y1 + 104 + 4 * 74 + 30, "İZİN VER")
        if step_idx == 2:
            phone_shell(draw, "Android 13+ Kısıtlı Ayar Adımı")
            y0 = y1 + 30
            draw.rectangle((x1, y0, x2, y0 + 62), fill=(248, 250, 252))
            draw.text((x1 + 24, y0 + 16), "←  Uygulama Bilgisi", font=font(20, True), fill=SLATE_900)
            draw_rr(draw, (x2 - 66, y0 + 10, x2 - 20, y0 + 52), 10, fill=AMBER_SOFT, outline=AMBER, width=2)
            draw_text_center(draw, x2 - 43, y0 + 31, "...", font(22, True), RED)
            ic = load_app_icon(60)
            img.paste(ic, (x1 + 26, y0 + 82), ic)
            draw.text((x1 + 100, y0 + 88), "EvlatGüvende", font=font(21, True), fill=SLATE_900)
            draw.text((x1 + 100, y0 + 118), "Sürüm 1.2.7", font=font(15, False), fill=SLATE_500)
            # Clean dropdown popup below top-right without hiding app title!
            draw_rr(draw, (x1 + 140, y0 + 150, x2 - 20, y0 + 218), 16, fill=NAVY, outline=AMBER, width=3)
            draw_text_center(draw, (x1 + 140 + x2 - 20) // 2, y0 + 184, "» Kısıtlı ayarlara izin ver", font(19, True), AMBER)
            draw_rr(draw, (x1 + 24, y0 + 242, x2 - 24, y0 + 448), 18, fill=RED_SOFT, outline=RED, width=2)
            draw.text((x1 + 42, y0 + 260), "[!] ÖNEMLİ (Android 13 / 14 / 15):", font=font(18, True), fill=RED)
            draw.text((x1 + 42, y0 + 294), "Erişilebilirlik anahtarı gri/kilitli ise önce", font=font(17, False), fill=SLATE_900)
            draw.text((x1 + 42, y0 + 322), "Uygulama Bilgisi sağ üst 3 nokta (...) menüden", font=font(17, True), fill=SLATE_900)
            draw.text((x1 + 42, y0 + 350), "'Kısıtlı ayarlara izin ver' seçin ve", font=font(17, True), fill=NAVY)
            draw.text((x1 + 42, y0 + 378), "telefon ekran kilidi şifresini girin.", font=font(17, False), fill=SLATE_900)
            return ((x1 + 140 + x2 - 20) // 2, y0 + 184, "KISITLI AYAR")
        if step_idx == 3:
            phone_shell(draw, "Ayarlar > Erişilebilirlik")
            y0 = y1 + 30
            draw.rectangle((x1, y0, x2, y0 + 62), fill=(248, 250, 252))
            draw.text((x1 + 24, y0 + 16), "←  İndirilen Uygulamalar", font=font(20, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 24, y0 + 88, x2 - 24, y0 + 200), 18, fill=GREEN_SOFT, outline=GREEN, width=2)
            draw.text((x1 + 42, y0 + 110), "6. EvlatGüvende Erişilebilirlik", font=font(19, True), fill=SLATE_900)
            draw.text((x1 + 42, y0 + 144), "Açık • Site & Uygulama Koruması", font=font(17, True), fill=GREEN)
            draw_toggle(draw, x2 - 114, y0 + 124, True)
            draw_rr(draw, (x1 + 24, y0 + 224, x2 - 24, y0 + 336), 18, fill=GREEN_SOFT, outline=GREEN, width=2)
            draw.text((x1 + 42, y0 + 246), "7. Bildirim Erişimi", font=font(19, True), fill=SLATE_900)
            draw.text((x1 + 42, y0 + 280), "Açık • Riskli Mesaj Güvenliği", font=font(17, True), fill=GREEN)
            draw_toggle(draw, x2 - 114, y0 + 260, True)
            draw_rr(draw, (x1 + 24, y0 + 364, x2 - 24, y0 + 452), 16, fill=AMBER_SOFT)
            draw.text((x1 + 42, y0 + 384), "İpucu: İlk izinler verilirken veliye gereksiz", font=font(17, False), fill=SLATE_900)
            draw.text((x1 + 42, y0 + 410), "alarm gitmez; sade ve sessiz kurulum yapılır.", font=font(17, True), fill=TEAL_DARK)
            return (x2 - 80, y0 + 142, "AÇIK YAP")
        if step_idx == 4:
            phone_shell(draw, "Çocuk Cihazı Hazır")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 24, y0 + 82, x2 - 24, y0 + 472), 26, fill=WHITE, outline=SLATE_200, width=2)
            ic = load_app_icon(84)
            img.paste(ic, (cx - 42, y0 + 110), ic)
            draw_text_center(draw, cx, y0 + 222, "EvlatGüvende • v1.2.7", font(24, True), NAVY)
            draw_rr(draw, (cx - 145, y0 + 250, cx + 145, y0 + 294), 22, fill=GREEN)
            draw_text_center(draw, cx, y0 + 272, "Koruma Aktif (7/7 İzin Açık)", font(18, True), WHITE)
            draw.text((x1 + 50, y0 + 320), "Cihaz arka planda sessiz ve güvenli şekilde", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 50, y0 + 346), "korunmaktadır. Ayarlar Veli PIN'i ile açılır.", font=font(17, False), fill=SLATE_700)
            draw_rr(draw, (x1 + 44, y0 + 394, x2 - 44, y0 + 448), 14, fill=NAVY)
            draw_text_center(draw, cx, y0 + 421, "Veli Ayarları & İzinler (PIN)", font(19, True), WHITE)
            return (cx, y0 + 272, "TAMAMLANDI")

    # --- MODULE 6: PARENT & CHILD PANEL BUTTONS ---
    if mod_idx == 6:
        if step_idx == 1:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende • Baba", "Çocuk Çevrimiçi • FAM-0CF038CB", show_icons=True)
            draw_rr(draw, (x1 + 16, y1 + 92, x1 + 266, y1 + 158), 16, fill=TEAL, outline=AMBER, width=3)
            draw.text((x1 + 34, y1 + 104), "AHMETHAN", font=font(19, True), fill=WHITE)
            draw.ellipse((x1 + 224, y1 + 106, x1 + 240, y1 + 122), fill=GREEN)
            draw.text((x1 + 34, y1 + 132), "7. Sınıf • 1 cihaz", font=font(15, False), fill=WHITE)
            draw_rr(draw, (x1 + 278, y1 + 92, x2 - 16, y1 + 158), 16, fill=(30, 58, 95))
            draw.text((x1 + 296, y1 + 104), "PINAR", font=font(19, True), fill=WHITE)
            draw.ellipse((x2 - 56, y1 + 106, x2 - 40, y1 + 122), fill=SLATE_200)
            draw.text((x1 + 296, y1 + 132), "5. Sınıf • 1 cihaz", font=font(15, False), fill=(203, 213, 225))
            draw_rr(draw, (x1 + 16, y1 + 174, x2 - 16, y1 + 306), 18, fill=NAVY)
            draw.text((x1 + 34, y1 + 190), "Kalan Süre: 01:15:34", font=font(22, True), fill=WHITE)
            draw_rr(draw, (x1 + 30, y1 + 234, x2 - 30, y1 + 286), 14, fill=(22, 56, 89), outline=TEAL, width=2)
            draw.text((x1 + 46, y1 + 248), "Canlı GPS Konumu", font=font(17, True), fill=WHITE)
            draw.text((x2 - 168, y1 + 248), "Haritada Aç →", font=font(17, True), fill=AMBER)
            draw.rectangle((x1, y2 - 66, x2, y2), fill=(248, 250, 252))
            for idx_b, nav in enumerate(["Ana Sayfa", "Gelişim", "Uygulama", "Web", "Bildirim"]):
                nx = x1 + 54 + idx_b * 108
                draw_text_center(draw, nx, y2 - 32, nav, font(15, True), NAVY if idx_b == 0 else SLATE_500)
            return (x2 - 102, y1 + 260, "HARİTADA AÇ")
        if step_idx == 2:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende • Baba", "Tek Dokunuş Kontrol", show_icons=True)
            draw_rr(draw, (x1 + 18, y1 + 98, x2 - 18, y1 + 152), 14, fill=WHITE, outline=SLATE_200, width=2)
            draw.text((x1 + 36, y1 + 113), "AHMETHAN TABLET (Cihaz Seçili)  ▼", font=font(18, True), fill=SLATE_900)
            draw_rr(draw, (x1 + 18, y1 + 170, x1 + 266, y1 + 234), 16, fill=NAVY)
            draw_text_center(draw, x1 + 142, y1 + 202, "Süre & Sayaç ▼", font(19, True), WHITE)
            draw_rr(draw, (x1 + 278, y1 + 170, x2 - 18, y1 + 234), 16, fill=GREEN)
            draw_text_center(draw, (x1 + 278 + x2 - 18) // 2, y1 + 202, "Kilidi Aç / Kilitle", font(19, True), WHITE)
            draw_rr(draw, (x1 + 18, y1 + 248, x2 - 18, y1 + 308), 16, fill=TEAL_DARK)
            draw_text_center(draw, cx, y1 + 278, "Seslen / Süper Sinyal ▼", font(19, True), WHITE)
            draw_rr(draw, (x1 + 22, y1 + 332, x2 - 22, y1 + 492), 18, fill=AMBER_SOFT, outline=AMBER, width=2)
            draw.text((x1 + 40, y1 + 350), "Süre & Sayaç Özelliği:", font=font(19, True), fill=NAVY)
            draw.text((x1 + 40, y1 + 382), "5/15/30/60 dk ekleyin veya sayaç başlatın.", font=font(17, False), fill=SLATE_900)
            draw.text((x1 + 40, y1 + 412), "Sayaç bitince çocuk cihazına otomatik", font=font(17, False), fill=SLATE_900)
            draw.text((x1 + 40, y1 + 440), "yazılı ve sesli uyarı mesajı gider!", font=font(17, True), fill=TEAL_DARK)
            return ((x1 + 278 + x2 - 18) // 2, y1 + 202, "TEK TIK AÇ / KİLİTLE")
        if step_idx == 3:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende • Baba", "2 Sütunlu Ana Sayfa Kartları", show_icons=True)
            cards = [
                ("Sınıf & Ders", "Okul & Uyku Planı", BLUE_SOFT),
                ("Eğitim Kilidi", "MEBİ / EBA / Kitap", TEAL_SOFT),
                ("Uygulamalar", "İzin & Süre Limiti", GREEN_SOFT),
                ("Harita & Alan", "Güvenli Bölge Çit", AMBER_SOFT),
                ("Cihazlar", "Ekle / Sil / Yönet", BG),
                ("Yenile & Güncelle", "Anlık Eşitleme", BLUE_SOFT),
            ]
            for idx_c, (t_c, s_c, bg_c) in enumerate(cards):
                col, row = idx_c % 2, idx_c // 2
                cx1, cy1 = x1 + 18 + col * 260, y1 + 104 + row * 126
                draw_rr(draw, (cx1, cy1, cx1 + 248, cy1 + 112), 18, fill=bg_c, outline=TEAL if idx_c == 1 else SLATE_200, width=3 if idx_c == 1 else 2)
                draw.text((cx1 + 18, cy1 + 22), t_c, font=font(19, True), fill=NAVY)
                draw.text((cx1 + 18, cy1 + 60), s_c, font=font(16, False), fill=SLATE_700)
            return (x1 + 278 + 124, y1 + 160, "EĞİTİM KİLİDİ")
        if step_idx == 4:
            phone_shell(draw, "Çocuk Ekranı (Sade v1.2.7)")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 22, y0 + 48, x2 - 22, y0 + 506), 26, fill=WHITE, outline=SLATE_200, width=2)
            ic = load_app_icon(82)
            img.paste(ic, (cx - 41, y0 + 76), ic)
            draw_text_center(draw, cx, y0 + 184, "EvlatGüvende • v1.2.7", font(23, True), NAVY)
            draw_rr(draw, (cx - 145, y0 + 212, cx + 145, y0 + 256), 22, fill=GREEN)
            draw_text_center(draw, cx, y0 + 234, "Serbest Mod (Veli İzni Açık)", font(18, True), WHITE)
            draw_rr(draw, (x1 + 42, y0 + 286, x2 - 42, y0 + 350), 16, fill=TEAL)
            draw_text_center(draw, cx, y0 + 318, "Ana Ekrana Geç (Cihazı Kullan)", font(19, True), WHITE)
            draw_rr(draw, (x1 + 42, y0 + 372, x2 - 42, y0 + 430), 16, fill=NAVY)
            draw_text_center(draw, cx, y0 + 401, "Veli Ayarları & İzinler (PIN)", font(18, True), WHITE)
            draw_text_center(draw, cx, y0 + 466, "Tek PIN, sıfır kilit döngüsü!", font(17, True), TEAL_DARK)
            return (cx, y0 + 318, "CİHAZI KULLAN")

    # --- MODULE 7: CHECKOUT, SHOPIER/IBAN & AUTO FAMILY SYNC ---
    if mod_idx == 7:
        if step_idx == 1:
            phone_shell(draw, "Lisans & Paket Seçimi")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 16, y0 + 16, x2 - 16, y0 + 108), 16, fill=AMBER_SOFT, outline=AMBER, width=2)
            draw.text((x1 + 34, y0 + 30), "[!] Süre Bitimine 3 Gün Kala Uyarı", font=font(18, True), fill=(146, 64, 14))
            draw.text((x1 + 34, y0 + 60), "Yenileyin — kalan günleriniz üzerine eklenir!", font=font(16, False), fill=SLATE_900)
            pkgs = [
                ("Pro Aylık", "₺25 / ay", "30 Gün • Sınırsız cihaz", False),
                ("Pro Yıllık (Önerilen)", "₺150 / yıl", "365 Gün • Tüm aile dahil", True),
                ("Okul & Destekçi", "₺500 / yıl", "Kurumsal & destek paketi", False),
            ]
            for idx_k, (pn, pr, ps, sel) in enumerate(pkgs):
                py = y0 + 128 + idx_k * 112
                draw_rr(draw, (x1 + 20, py, x2 - 20, py + 94), 18, fill=TEAL_SOFT if sel else WHITE, outline=TEAL if sel else SLATE_200, width=3 if sel else 2)
                draw.text((x1 + 38, py + 16), pn, font=font(20, True), fill=NAVY)
                draw.text((x1 + 38, py + 50), ps, font=font(16, False), fill=SLATE_700)
                draw.text((x2 - 155, py + 26), pr, font=font(21, True), fill=TEAL_DARK if sel else SLATE_900)
            draw_rr(draw, (x1 + 20, y0 + 480, x2 - 20, y0 + 540), 16, fill=NAVY)
            draw_text_center(draw, cx, y0 + 510, "Devam Et ve Ödeme Seç →", font(20, True), WHITE)
            return (cx, y0 + 286, "PAKET SEÇ")
        if step_idx == 2:
            phone_shell(draw, "Kart (Shopier) veya IBAN")
            y0 = y1 + 30
            draw.rectangle((x1, y0, x2, y0 + 64), fill=NAVY)
            draw_text_center(draw, cx, y0 + 32, "Güvenli Ödeme Adımı", font(21, True), WHITE)
            draw_rr(draw, (x1 + 20, y0 + 88, x2 - 20, y0 + 228), 18, fill=TEAL_SOFT, outline=TEAL, width=3)
            draw.text((x1 + 38, y0 + 106), "1) Kredi / Banka Kartı (Shopier)", font=font(20, True), fill=NAVY)
            draw.text((x1 + 38, y0 + 140), "3D Secure ile ödeyin; siparişiniz otomatik", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 38, y0 + 168), "onaylanır ve lisans kodu üretilir.", font=font(17, True), fill=TEAL_DARK)
            draw_rr(draw, (x1 + 20, y0 + 250, x2 - 20, y0 + 408), 18, fill=WHITE, outline=SLATE_200, width=2)
            draw.text((x1 + 38, y0 + 270), "2) IBAN / FAST Havale (EFT)", font=font(20, True), fill=NAVY)
            draw.text((x1 + 38, y0 + 304), "• IBAN'ı tek tıkla kopyalayın", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 38, y0 + 332), "• Açıklamaya Aile Kodunuzu yazın", font=font(17, False), fill=SLATE_700)
            draw.text((x1 + 38, y0 + 360), "• Yönetici onayıyla anında açılır.", font=font(17, False), fill=SLATE_700)
            return (cx, y0 + 158, "KART İLE ÖDE")
        if step_idx == 3:
            phone_shell(draw, "Kodumu Getir & Hediye Kodu")
            y0 = y1 + 30
            draw_rr(draw, (x1 + 20, y0 + 26, x2 - 20, y0 + 260), 20, fill=BLUE_SOFT, outline=BLUE, width=2)
            draw.text((x1 + 38, y0 + 46), "Shopier Siparişimden Kodumu Getir", font=font(19, True), fill=NAVY)
            draw_rr(draw, (x1 + 38, y0 + 88, x2 - 38, y0 + 140), 12, fill=WHITE, outline=SLATE_200, width=2)
            draw.text((x1 + 52, y0 + 102), "E-posta veya Shopier Sipariş No", font=font(17, False), fill=SLATE_500)
            draw_rr(draw, (x1 + 38, y0 + 158, x2 - 38, y0 + 212), 14, fill=BLUE)
            draw_text_center(draw, cx, y0 + 185, "Kodumu Getir ve Bu Cihaza Uygula", font(19, True), WHITE)
            draw_rr(draw, (x1 + 20, y0 + 286, x2 - 20, y0 + 466), 20, fill=GREEN_SOFT, outline=GREEN, width=2)
            draw.text((x1 + 38, y0 + 308), "Hediye / Çekiliş Kodu Kullan", font=font(20, True), fill=GREEN)
            draw_rr(draw, (x1 + 38, y0 + 348, x2 - 38, y0 + 400), 12, fill=WHITE, outline=GREEN, width=2)
            draw.text((x1 + 52, y0 + 362), "EG-GIFT-A8F31C2B", font=font(19, True), fill=NAVY)
            draw_text_center(draw, cx, y0 + 432, "Uygula → Anında Aktif!", font(18, True), GREEN)
            return (cx, y0 + 185, "KODU UYGULA")
        if step_idx == 4:
            phone_shell(draw, "")
            app_bar(draw, img, "EvlatGüvende Pro Aktif", "FAMILY_LICENSE_SYNC", show_icons=False)
            draw_rr(draw, (x1 + 24, y1 + 118, x2 - 24, y1 + 438), 22, fill=GREEN_SOFT, outline=GREEN, width=3)
            draw_text_center(draw, cx, y1 + 162, "Aile Lisansı Aktifleştirildi! (OK)", font(22, True), GREEN)
            draw_text_center(draw, cx, y1 + 202, "Kalan günlerinize +365 gün eklendi", font(18, True), SLATE_900)
            rows = ["1. Baba Telefonu — Pro Aktif", "2. Anne Telefonu — Otomatik Eşitlendi", "3. Eymen & Ahmethan — Koruma Aktif"]
            for idx_r, rtxt in enumerate(rows):
                draw_rr(draw, (x1 + 44, y1 + 238 + idx_r * 58, x2 - 44, y1 + 284 + idx_r * 58), 12, fill=WHITE)
                draw.text((x1 + 60, y1 + 250 + idx_r * 58), rtxt, font=font(17, True), fill=SLATE_900)
            return (cx, y1 + 162, "AİLE SENKRON")

    return (cx, 560, "DOKUN")


MODULES = [
    {
        "slug": "01-apk-yukleme",
        "num": 1,
        "title": "1. APK İndirme ve Bilinmeyen Kaynak İzni",
        "steps": [
            ("Adım 1/4: APK İndir", "Tanıtım veya indirme sayfasından EvlatGuvende-v1.2.7.apk dosyasını hem veli hem çocuk cihazına indirin."),
            ("Adım 2/4: Ayarlara Geç", "İndirilen dosyaya dokunun. Telefon bilinmeyen uygulama uyarısı verirse 'Ayarlar' butonuna basın."),
            ("Adım 3/4: Kaynağa İzin Ver", "'Bu kaynaktan izin ver' anahtarını açın. Xiaomi cihazlarda çıkarsa 10 sn uyarısını onaylayın."),
            ("Adım 4/4: Kurulumu Başlat", "Geri dönüp 'Yükle' butonuna dokunun. Önceki verileriniz silinmeden uygulama kurulur."),
        ],
    },
    {
        "slug": "02-play-protect",
        "num": 2,
        "title": "2. Google Play Protect Uyarısı ve Kurulum",
        "steps": [
            ("Adım 1/4: Yine de Yükle", "Play Protect penceresi çıkarsa 'Diğer ayrıntılar' ardından 'Yine de yükle' seçeneğine dokunun."),
            ("Adım 2/4: Play Store Profil", "Kurulum yine engellenirse Play Store'u açıp sağ üstteki Profil Simgesine dokunun."),
            ("Adım 3/4: Taramayı Duraklat", "Play Protect > Ayarlar içinden 'Play Protect ile tara' anahtarını kurulum boyunca kapatın."),
            ("Adım 4/4: Aç ve Geri Aç", "Yükleme bitince 'Aç' butonuna basın; ardından Play Protect taramasını güvenle tekrar açabilirsiniz."),
        ],
    },
    {
        "slug": "03-veli-kurulum",
        "num": 3,
        "title": "3. Veli Cihazı Kurulum ve 2. Veli Ekleme",
        "steps": [
            ("Adım 1/4: Veli Rolünü Seç", "Uygulamayı açın ve 'Veli (Anne / Baba)' seçin. 7 Günlük Ücretsiz Pro Deneme hemen başlar."),
            ("Adım 2/4: Ünvan ve PIN Belirle", "Anne veya Baba seçip 4-6 haneli Veli PIN belirleyin. Aile Kodunuz (FAM-...) otomatik oluşur."),
            ("Adım 3/4: Aile Karekodunu Aç", "Sağ üstteki QR simgesine dokunun; bu karekodu çocuk cihazına ve 2. veliye okutacaksınız."),
            ("Adım 4/4: 2. Veliyi Bağla", "Diğer ebeveyn için sağ üst '+V' butonunu kullanın; Anne ve Baba tek kumanda gibi yönetir!"),
        ],
    },
    {
        "slug": "04-cocuk-kurulum",
        "num": 4,
        "title": "4. Çocuk Cihazı Kurulum ve Karekod",
        "steps": [
            ("Adım 1/4: Çocuk Rolünü Seç", "Çocuğun telefon/tabletinde EvlatGüvende'yi açıp 'Çocuk Cihazı' seçeneğine dokunun."),
            ("Adım 2/4: Veli Karekodunu Tara", "'Veli Karekodunu Tara' ile Veli ekranındaki QR'ı okutun. Aile Kodu otomatik kilitlenir."),
            ("Adım 3/4: İsim ve Sınıf Gir", "Çocuğun adını kendiniz yazın, sınıfını (1-12) ve koruma seviyesini (Sıkı/Dengeli/Esnek) seçin."),
            ("Adım 4/4: Aileye Kaydet", "Kaydet dediğiniz an çocuk cihazı Veli panelinde belirir; sonraki adımda 7 izni verin."),
        ],
    },
    {
        "slug": "05-cocuk-izinleri",
        "num": 5,
        "title": "5. Çocuk Cihazı 7 İzin (Android 13+ Dahil)",
        "steps": [
            ("Adım 1/4: İlk 5 İzni Aç", "Kullanım Erişimi, Üstte Gösterme, Pil Kısıtlamasız, Konum ve Cihaz Yöneticisi izinlerini açın."),
            ("Adım 2/4: Android 13+ Kısıtlı Ayar", "Erişilebilirlik kilitliyse Uygulama Bilgisi > Sağ Üst '...' > 'Kısıtlı ayarlara izin ver' onaylayın!"),
            ("Adım 3/4: Erişilebilirlik & Bildirim", "Erişilebilirlik > İndirilen Uygulamalar > EvlatGüvende ve Bildirim Erişimi'ni açın."),
            ("Adım 4/4: Sade Koruma Aktif", "Tüm 7 izin yeşil olunca çocuk cihazı sade 'Koruma Aktif' durumuna geçer; PIN olmadan kapanmaz."),
        ],
    },
    {
        "slug": "06-panel-butonlari",
        "num": 6,
        "title": "6. Veli ve Çocuk Paneli Butonları (v1.2.7)",
        "steps": [
            ("Adım 1/4: Çocuk & Canlı GPS", "Üstten çocuğu seçin. 'Haritada Aç' konumu açar; sağ üst '↓' butonu güncellemeyi kontrol eder."),
            ("Adım 2/4: Süre, Kilit ve Seslen", "Tek dokunuşla 'Kilitle / Kilidi Aç' yapın; 'Süre & Sayaç' bitince çocuğa yazılı ve sesli uyarı gider."),
            ("Adım 3/4: 2 Sütunlu Kartlar", "Sınıf & Ders, Eğitim Kilidi (MEBİ/EBA/Kitap), Uygulamalar, Harita ve Cihazları büyük kartlardan yönetin."),
            ("Adım 4/4: Çocuk Sade Ekran", "Çocukta tek koruma ekranı vardır: Veli açınca 'Ana Ekrana Geç', ayarlar ise PIN korumalıdır."),
        ],
    },
    {
        "slug": "07-odeme-ve-lisans",
        "num": 7,
        "title": "7. Satın Alma, Hediye Kodu ve Lisans",
        "steps": [
            ("Adım 1/4: Paketini Seç", "Bitime 3 gün kala uyarı çıkar. Aylık ₺25, Yıllık ₺150 veya Okul ₺500 paketinden birini seçin."),
            ("Adım 2/4: Kart veya IBAN Öde", "Shopier Kredi/Banka Kartı ile anında veya IBAN açıklamasına Aile Kodunu yazarak ödeyin."),
            ("Adım 3/4: Kodunu Al ve Uygula", "'Siparişimden Kodumu Getir'e E-posta veya Sipariş No yazın; EG-GIFT kodu tek tıkla uygulanır."),
            ("Adım 4/4: Tüm Aileye Senkron", "Lisans açıldığı an Anne, Baba ve tüm Çocuk cihazlarına otomatik işlenir; kalan günler yanmaz!"),
        ],
    },
]


def render_annotated_frame(mod, step_idx: int, phase: float) -> Image.Image:
    step_title, step_desc = mod["steps"][step_idx - 1]
    img = Image.new("RGB", (W, H), BG)
    draw = ImageDraw.Draw(img)

    draw.rectangle((0, 0, W, 128), fill=NAVY_DARK)
    draw_rr(draw, (24, 18, 166, 52), 14, fill=TEAL)
    draw_text_center(draw, 95, 35, f"BÖLÜM {mod['num']}/7", font(18, True), WHITE)
    draw_rr(draw, (W - 154, 18, W - 24, 52), 14, fill=AMBER)
    draw_text_center(draw, W - 89, 35, f"ADIM {step_idx}/4", font(18, True), NAVY_DARK)
    draw.text((24, 66), mod["title"], font=font(24, True), fill=WHITE)
    seg_w = (W - 48 - 24) // 4
    for i in range(1, 5):
        sx = 24 + (i - 1) * (seg_w + 8)
        col = TEAL if i < step_idx else (AMBER if i == step_idx else (41, 61, 92))
        draw_rr(draw, (sx, 108, sx + seg_w, 118), 5, fill=col)

    tap_x, tap_y, tap_lbl = render_screen(mod["num"], step_idx, img, draw)

    draw.rectangle((0, 1010, W, H), fill=NAVY_DARK)
    draw.rectangle((0, 1010, W, 1016), fill=TEAL)
    draw.text((28, 1030), step_title, font=font(25, True), fill=AMBER)
    lines = wrap_text(draw, step_desc, font(21, False), W - 56)
    ly = 1072
    for ln in lines[:3]:
        draw.text((28, ly), ln, font=font(21, False), fill=WHITE)
        ly += 33
    prog = ((step_idx - 1) + phase) / 4.0
    draw.rectangle((0, H - 10, W, H), fill=(30, 41, 59))
    draw.rectangle((0, H - 10, int(W * prog), H), fill=TEAL)

    return draw_tap_indicator(img, tap_x, tap_y, phase, tap_lbl)


def generate_soft_chime_wav(wav_path: Path, total_sec: float):
    step_times = [0.08 + i * STEP_SECONDS for i in range(4)]
    filters, inputs = [], []
    for idx_t, t_off in enumerate(step_times):
        freq = [523.25, 587.33, 659.25, 783.99][idx_t]
        inputs.extend(["-f", "lavfi", "-t", "0.26", "-i", f"sine=frequency={freq}:sample_rate=44100"])
        ms = int(t_off * 1000)
        filters.append(f"[{idx_t}:a]afade=t=in:st=0:d=0.02,afade=t=out:st=0.06:d=0.20,volume=0.14,adelay={ms}|{ms}[a{idx_t}]")
    mix_in = "".join(f"[a{i}]" for i in range(4))
    filter_complex = ";".join(filters) + f";{mix_in}amix=inputs=4:normalize=0,apad=whole_dur={total_sec:.2f}[outa]"
    cmd = [FFMPEG, "-y"] + inputs + ["-filter_complex", filter_complex, "-map", "[outa]", "-ac", "1", "-ar", "44100", str(wav_path)]
    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def build_module(mod):
    slug = mod["slug"]
    mod_out = OUT_BASE / slug
    mod_tmp = TMP_BASE / slug
    if mod_tmp.exists():
        shutil.rmtree(mod_tmp)
    mod_tmp.mkdir(parents=True, exist_ok=True)
    mod_out.mkdir(parents=True, exist_ok=True)

    for s_idx in range(1, 5):
        png_img = render_annotated_frame(mod, s_idx, 0.35)
        png_img.save(mod_out / f"step{s_idx}.png", format="PNG", optimize=True)

    frames_per_step = int(FPS * STEP_SECONDS)
    frame_no = 0
    for s_idx in range(1, 5):
        for f in range(frames_per_step):
            phase = f / float(frames_per_step)
            frame_img = render_annotated_frame(mod, s_idx, phase)
            frame_img.save(mod_tmp / f"f_{frame_no:04d}.png", format="PNG")
            frame_no += 1

    total_sec = frame_no / float(FPS)
    wav_path = mod_tmp / "chime.wav"
    generate_soft_chime_wav(wav_path, total_sec)

    mp4_path = mod_out / "video.mp4"
    cmd = [
        FFMPEG, "-y",
        "-framerate", str(FPS),
        "-i", str(mod_tmp / "f_%04d.png"),
        "-i", str(wav_path),
        "-c:v", "libx264", "-pix_fmt", "yuv420p", "-preset", "fast", "-crf", "26",
        "-c:a", "aac", "-b:a", "64k", "-movflags", "+faststart", "-shortest",
        str(mp4_path),
    ]
    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    shutil.rmtree(mod_tmp, ignore_errors=True)
    size_kb = mp4_path.stat().st_size // 1024
    print(f"[OK] {slug}: 4 PNG + video.mp4 ({total_sec:.1f}s, {size_kb} KB)")


def main():
    if not os.path.exists(FFMPEG):
        print(f"HATA: ffmpeg bulunamadi: {FFMPEG}", file=sys.stderr)
        sys.exit(1)
    if TMP_BASE.exists():
        shutil.rmtree(TMP_BASE, ignore_errors=True)
    OUT_BASE.mkdir(parents=True, exist_ok=True)
    for mod in MODULES:
        build_module(mod)
    if TMP_BASE.exists():
        shutil.rmtree(TMP_BASE, ignore_errors=True)
    print(f"\nTum 7 modul (28 PNG + 7 MP4) hazir -> {OUT_BASE}")


if __name__ == "__main__":
    main()
