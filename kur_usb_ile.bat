@echo off
chcp 65001 >nul
echo ======================================================
echo  KalkanRehber - USB (ADB) ile Hizli APK Kurulumu
echo ======================================================
echo 1. Telefonda Ayarlar ^> Telefon Hakkinda ^> Yapim Numarasi'na 7 kez dokunun.
echo 2. Ayarlar ^> Gelistirici Secenekleri ^> USB Hata Ayiklama'yi acin.
echo 3. Telefonu USB ile bilgisayara baglayip ekrandaki izni onaylayin.
echo.
set ADB="%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
if not exist %ADB% (
    echo [HATA] adb.exe bulunamadi: %ADB%
    pause
    exit /b 1
)
%ADB% devices
echo.
echo KalkanRehber-Release.apk yukleniyor...
%ADB% install -r -d "%~dp0KalkanRehber-Release.apk"
echo.
pause
