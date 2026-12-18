# R8 / ProGuard Kuralları - EvlatGüvende (v3.4.0)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**
-dontwarn java.lang.invoke.StringConcatFactory

# Material Icons & UI kullanilmayan kisimlar R8 tarafindan temizlenebilsin (model/servisler korunur)
-keep class com.yazili.cocuktakip.GuardianApplication { *; }
-keep class com.yazili.cocuktakip.MainActivity { *; }
-keep class com.yazili.cocuktakip.service.** { *; }
-keep class com.yazili.cocuktakip.data.GuardianRepository { *; }
-keep class com.yazili.cocuktakip.network.** { *; }
-keep class com.yazili.cocuktakip.util.OtaUpdateManager { *; }
-keep class com.yazili.cocuktakip.model.** { *; }

-keep class * extends android.app.Service { *; }
-keep class * extends android.accessibilityservice.AccessibilityService { *; }
-keep class * extends android.service.notification.NotificationListenerService { *; }
-keep class * extends android.net.VpnService { *; }
-keep class * extends android.app.admin.DeviceAdminReceiver { *; }
-keep class * extends android.content.BroadcastReceiver { *; }
-keep class * extends android.app.Application { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }

# Enum isimleri (name / valueOf JSON eslestirmeleri icin)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# JSON, Kotlinx Serialization, Gson & Coroutines
-keep class org.json.** { *; }
-keep class com.google.gson.** { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class kotlinx.serialization.** { *; }
-keepattributes *Annotation*
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn sun.misc.Unsafe

# OkHttp & Okio (WebSocket + OTA HTTP)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep interface okhttp3.** { *; }

# Jetpack Compose & Runtime
-keep class androidx.compose.runtime.** { *; }
-keepclassmembers class ** {
    @androidx.compose.runtime.Composable <methods>;
}

# MediaPlayer & TTS dinleyicileri
-keepclassmembers class * implements android.media.MediaPlayer$OnPreparedListener { *; }
-keepclassmembers class * implements android.media.MediaPlayer$OnCompletionListener { *; }
-keepclassmembers class * implements android.media.MediaPlayer$OnErrorListener { *; }

# ML Kit OCR & ZXing QR
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.zxing.**
-keep class com.google.mlkit.** { *; }
-keep class com.journeyapps.** { *; }
-keep class com.google.zxing.** { *; }

# v1.1.1: Lisans (HMAC-SHA256) sınıfları — doğrudan referanslandığı için korunur
-keep class com.yazili.cocuktakip.util.LicenseGenerator { *; }
-keep class com.yazili.cocuktakip.util.LicenseManager { *; }
-keep class com.yazili.cocuktakip.util.LicenseStatus { *; }
-keep class com.yazili.cocuktakip.ui.license.LicenseGateScreen { *; }
-keep class com.yazili.cocuktakip.ui.license.LicenseStatusBanner { *; }
