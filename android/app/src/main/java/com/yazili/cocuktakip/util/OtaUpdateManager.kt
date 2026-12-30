package com.yazili.cocuktakip.util

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import com.yazili.cocuktakip.data.GuardianRepository
import com.yazili.cocuktakip.model.OtaUpdateInfo
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class OtaDownloadProgress(
    val percent: Int?,
    val downloadedBytes: Long,
    val totalBytes: Long
)

class OtaDownloadHandle {
    private val cancelled = AtomicBoolean(false)
    @Volatile
    private var activeCall: Call? = null

    fun attachCall(call: Call) {
        activeCall = call
        if (cancelled.get()) {
            runCatching { call.cancel() }
        }
    }

    fun isCancelled(): Boolean = cancelled.get()

    fun cancel() {
        cancelled.set(true)
        runCatching { activeCall?.cancel() }
    }
}

interface OtaInstallCallback {
    fun onStatusMessage(message: String)
    fun onInstalled()
    fun onAwaitingExternalInstaller(message: String)
    fun onFailed(errorMessage: String)
}

/**
 * Android PackageInstaller.Session sonucunu (onay isteği / başarı / iptal / hata)
 * yakalayarak gerçek kurulum durumunu OtaUpdateManager'a iletir.
 */
class OtaInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val confirmIntent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        OtaUpdateManager.dispatchInstallResult(context, status, statusMsg, confirmIntent)
    }
}

/**
 * APK güncellemesi tamamlandığında Android sisteminden gelen MY_PACKAGE_REPLACED yayınını
 * yakalayarak bekleyen güncelleme bildirimlerini temizler ve uygulamayı otomatik yeniden açar.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { NotificationHelper.cancelUpdateNotification(context) }
        val repo = runCatching { GuardianRepository.get(context) }.getOrNull()
        runCatching {
            repo?.dismissAvailableUpdate(installLaunched = true)
            val st = repo?.state?.value
            if (st?.role == com.yazili.cocuktakip.model.DeviceRole.CHILD && st.childActivated) {
                com.yazili.cocuktakip.service.GuardianMonitorService.start(context)
            }
        }
        val relaunchIntent = Intent(context, com.yazili.cocuktakip.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("post_update_launch", true)
        }
        runCatching { context.startActivity(relaunchIntent) }
    }
}

/**
 * Uygulama içi OTA sürüm kontrolü, APK indirme ve kullanıcı verilerini koruyarak
 * mevcut sürümün üzerine güncelleme başlatıcısı.
 */
object OtaUpdateManager {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun wsToHttpBase(wsUrl: String): String {
        val trimmed = wsUrl.trim().trimEnd('/')
        return when {
            trimmed.startsWith("wss://") -> "https://" + trimmed.removePrefix("wss://")
            trimmed.startsWith("ws://") -> "http://" + trimmed.removePrefix("ws://")
            trimmed.startsWith("https://") || trimmed.startsWith("http://") -> trimmed
            else -> "https://$trimmed"
        }
    }

    fun resolveApkUrl(serverUrl: String, downloadPathOrUrl: String): String {
        val clean = downloadPathOrUrl.trim()
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val base = wsToHttpBase(serverUrl)
        val suffix = if (clean.startsWith("/")) clean else "/$clean"
        return "$base$suffix"
    }

    fun currentVersionCode(context: Context): Long {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        } catch (_: Exception) {
            1L
        }
    }

    fun currentVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0)?.versionName?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun compareVersionNames(remote: String, current: String): Int {
        val rParts = remote.trim().removePrefix("v").removePrefix("V")
            .split(".", "-", "_")
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = current.trim().removePrefix("v").removePrefix("V")
            .split(".", "-", "_")
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val len = maxOf(rParts.size, cParts.size)
        for (i in 0 until len) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return 0
    }

    const val FALLBACK_APK_URL = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-Release.apk"
    const val GITHUB_RELEASES_PAGE_URL = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest"

    private val isDownloadingFlag = java.util.concurrent.atomic.AtomicBoolean(false)

    fun isDownloadingNow(): Boolean = isDownloadingFlag.get()

    fun shouldOfferUpdate(
        remoteCode: Long,
        currentCode: Long,
        remoteName: String,
        apkAvailable: Boolean,
        downloadUrl: String,
        currentName: String = "",
        buildPending: Boolean = false
    ): Boolean {
        val cleanUrl = downloadUrl.trim()
        val hasHttpUrl = cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)
        if (buildPending || remoteCode <= currentCode || remoteName.isBlank() || !(apkAvailable || hasHttpUrl)) {
            return false
        }
        // Resmi v1.0.0 (Yapı 42+) geçişi hariç, uzak versionName mevcut sürümden eskiyse döngüyü önle.
        val isOfficialV1Launch = remoteName.trim().removePrefix("v") == "1.0.0" && remoteCode >= 42L
        if (!isOfficialV1Launch && currentName.isNotBlank() && compareVersionNames(remoteName, currentName) < 0) {
            return false
        }
        return true
    }

    fun isRemoteAssetReady(assetUrl: String): Boolean {
        return runCatching {
            val probeReq = Request.Builder()
                .url(assetUrl)
                .head()
                .header("Cache-Control", "no-cache, no-store")
                .build()
            client.newCall(probeReq).execute().use { resp ->
                resp.isSuccessful
            }
        }.getOrDefault(false)
    }

    fun extractUpdateInfo(
        root: JSONObject,
        currentCode: Long,
        serverUrl: String,
        currentName: String = ""
    ): OtaUpdateInfo? {
        val obj = root.optJSONObject("latestVersion") ?: root
        if (obj.optBoolean("buildPending", root.optBoolean("buildPending", false))) {
            return null
        }
        val remoteCode = obj.optLong("versionCode", 0L)
        val remoteName = obj.optString("versionName", "").trim()
        val rawDl = obj.optString("downloadUrl", "").trim().ifBlank { FALLBACK_APK_URL }
        val apkAvail = root.optBoolean("apkAvailable", obj.optBoolean("apkAvailable", true))
        if (!shouldOfferUpdate(remoteCode, currentCode, remoteName, apkAvail, rawDl, currentName)) return null
        return OtaUpdateInfo(
            versionCode = remoteCode,
            versionName = remoteName,
            downloadUrl = resolveApkUrl(serverUrl, rawDl),
            releaseNotes = obj.optString("releaseNotes", "Yeni sürüm yayınlandı.").ifBlank { "Yeni sürüm yayınlandı." }
        )
    }

    fun buildVersionCheckEndpoints(serverUrl: String, stamp: Long = System.currentTimeMillis()): List<String> {
        val baseUrl = wsToHttpBase(serverUrl)
        val candidates = linkedSetOf(
            "$baseUrl/version.json?t=$stamp",
            "$baseUrl/version?t=$stamp",
            "$baseUrl/api/version?t=$stamp",
            "https://gokcekag-evlatguvende.hf.space/version.json?t=$stamp",
            "https://gokcekag-evlatguvende.hf.space/version?t=$stamp",
            "https://raw.githubusercontent.com/ABDULLAH-GOKCEK/takiple/main/server/version.json?t=$stamp"
        )
        return candidates.toList()
    }

    fun checkForUpdate(
        context: Context,
        serverUrl: String,
        onResult: (OtaUpdateInfo?) -> Unit
    ) {
        val currentCode = currentVersionCode(context)
        val currentName = currentVersionName(context)
        val stamp = System.currentTimeMillis()
        executor.execute {
            try {
                val endpoints = buildVersionCheckEndpoints(serverUrl, stamp)
                var found: OtaUpdateInfo? = null
                for (endpoint in endpoints) {
                    runCatching {
                        val req = Request.Builder()
                            .url(endpoint)
                            .header("Cache-Control", "no-cache, no-store")
                            .header("Pragma", "no-cache")
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@runCatching
                            val body = resp.body?.string() ?: return@runCatching
                            val candidate = extractUpdateInfo(JSONObject(body), currentCode, serverUrl, currentName)
                            if (candidate != null) {
                                val ready = if (endpoint.contains("raw.githubusercontent.com")) {
                                    isRemoteAssetReady(candidate.downloadUrl)
                                } else true
                                if (ready) found = candidate
                            }
                        }
                    }
                    if (found != null) break
                }
                mainHandler.post { onResult(found) }
            } catch (_: Exception) {
                mainHandler.post { onResult(null) }
            }
        }
    }

    fun isDownloadedApkNewer(
        archiveCode: Long,
        installedCode: Long,
        expectedVersionCode: Long = 0L
    ): Boolean {
        return archiveCode > installedCode && (expectedVersionCode <= 0L || archiveCode >= expectedVersionCode)
    }

    const val AUTO_DISMISS_COOLDOWN_MS = 12L * 60L * 60L * 1000L

    fun shouldSuppressAutoOffer(
        dismissedCode: Long,
        dismissedAtMs: Long,
        remoteCode: Long,
        nowMs: Long = System.currentTimeMillis(),
        cooldownMs: Long = AUTO_DISMISS_COOLDOWN_MS
    ): Boolean {
        if (dismissedCode <= 0L || dismissedCode < remoteCode) return false
        if (dismissedAtMs <= 0L) return false
        return (nowMs - dismissedAtMs) in 0L until cooldownMs
    }

    fun formatByteSizeMb(bytes: Long): String {
        val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    fun checkForUpdateDetailed(
        context: Context,
        serverUrl: String,
        onResult: (update: OtaUpdateInfo?, networkError: Boolean) -> Unit
    ) {
        val currentCode = currentVersionCode(context)
        val currentName = currentVersionName(context)
        val stamp = System.currentTimeMillis()
        executor.execute {
            try {
                val endpoints = buildVersionCheckEndpoints(serverUrl, stamp)
                var found: OtaUpdateInfo? = null
                var anyHttpSuccess = false
                for (endpoint in endpoints) {
                    runCatching {
                        val req = Request.Builder()
                            .url(endpoint)
                            .header("Cache-Control", "no-cache, no-store")
                            .header("Pragma", "no-cache")
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@runCatching
                            val body = resp.body?.string() ?: return@runCatching
                            anyHttpSuccess = true
                            val candidate = extractUpdateInfo(JSONObject(body), currentCode, serverUrl, currentName)
                            if (candidate != null) {
                                val ready = if (endpoint.contains("raw.githubusercontent.com")) {
                                    isRemoteAssetReady(candidate.downloadUrl)
                                } else true
                                if (ready) found = candidate
                            }
                        }
                    }
                    if (found != null) break
                }
                mainHandler.post { onResult(found, !anyHttpSuccess) }
            } catch (_: Exception) {
                mainHandler.post { onResult(null, true) }
            }
        }
    }

    fun versionedApkFileName(versionCode: Long): String {
        val tag = if (versionCode > 0L) "v$versionCode" else "latest"
        return "EvlatGuvende-$tag.apk"
    }

    fun mapInstallFailureMessage(status: Int, rawMessage: String?): String {
        val detail = rawMessage?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                "Kurulum kullanıcı tarafından iptal edildi. Güncelleme Kontrol üzerinden tekrar kurabilirsiniz."
            PackageInstaller.STATUS_FAILURE_BLOCKED ->
                "Cihaz politikası veya bilinmeyen kaynak kısıtı kurulumu engelledi$detail."
            PackageInstaller.STATUS_FAILURE_CONFLICT ->
                "İmza veya paket çakışması nedeniyle kurulum yapılamadı$detail."
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                "APK paketi bu cihazla uyumlu değil$detail."
            PackageInstaller.STATUS_FAILURE_INVALID ->
                "İndirilen APK paketi bozuk veya geçersiz$detail."
            PackageInstaller.STATUS_FAILURE_STORAGE ->
                "Cihazda güncelleme kurulumu için yeterli depolama alanı yok$detail."
            else ->
                "Kurulum tamamlanamadı$detail. 'Tarayıcıdan İndir' seçeneğini deneyebilirsiniz."
        }
    }

    @Volatile
    private var activeInstallCallback: OtaInstallCallback? = null

    fun clearInstallCallback() {
        activeInstallCallback = null
    }

    internal fun dispatchInstallResult(
        context: Context,
        status: Int,
        rawMessage: String?,
        confirmIntent: Intent?
    ) {
        val cb = activeInstallCallback
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                GuardianRepository.get(context).allowTemporaryOtaBypass()
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    mainHandler.post {
                        cb?.onStatusMessage("Sistem kurulum onayı açıldı; lütfen ekranda 'Yükle / Güncelle'ye dokunun.")
                        runCatching { context.startActivity(confirmIntent) }.onFailure { err ->
                            cb?.onFailed("Kurulum onay penceresi açılamadı: ${err.localizedMessage ?: "Hata"}")
                        }
                    }
                } else {
                    mainHandler.post { cb?.onFailed("Sistem kurulum onayı başlatılamadı.") }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                GuardianRepository.get(context).dismissAvailableUpdate(installLaunched = true)
                activeInstallCallback = null
                val relaunch = Intent(context, com.yazili.cocuktakip.MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("post_update_launch", true)
                }
                mainHandler.post {
                    cb?.onInstalled()
                    runCatching { context.startActivity(relaunch) }
                }
            }
            else -> {
                val errMsg = mapInstallFailureMessage(status, rawMessage)
                activeInstallCallback = null
                mainHandler.post { cb?.onFailed(errMsg) }
            }
        }
    }

    fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        expectedVersionCode: Long = 0L,
        onProgress: (OtaDownloadProgress) -> Unit,
        installCallback: OtaInstallCallback,
        onCancelled: () -> Unit = {}
    ): OtaDownloadHandle {
        val handle = OtaDownloadHandle()
        if (com.yazili.cocuktakip.BuildConfig.IS_STORE_BUILD) {
            mainHandler.post {
                val targetUrl = com.yazili.cocuktakip.BuildConfig.STORE_UPDATE_URL.ifBlank { "https://gokcekag-evlatguvende.hf.space/" }
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                installCallback.onAwaitingExternalInstaller(
                    "Bu sürüm resmi uygulama mağazası üzerinden güncellenir. Mağaza sayfası açılarak güncelleme yönlendirildi."
                )
            }
            return handle
        }
        if (!isDownloadingFlag.compareAndSet(false, true)) {
            mainHandler.post {
                installCallback.onStatusMessage("Güncelleme indirmesi zaten devam ediyor, lütfen bekleyin...")
            }
            return handle
        }
        val installedCode = currentVersionCode(context)
        runCatching { GuardianRepository.get(context).allowTemporaryOtaBypass(300_000L) }
        executor.execute {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val targetName = versionedApkFileName(expectedVersionCode)
            updatesDir.listFiles()?.forEach { oldFile ->
                if (oldFile.name != targetName && oldFile.name.endsWith(".apk", ignoreCase = true)) {
                    runCatching { oldFile.delete() }
                }
            }
            val outFile = File(updatesDir, targetName)
            try {
                // Daha önce aynı sürüm başarıyla indirildiyse tekrar 24 MB indirmeden doğrudan yükleyiciyi aç
                val cachedInfo = if (outFile.exists() && outFile.length() > 1_000_000L) {
                    runCatching { context.packageManager.getPackageArchiveInfo(outFile.absolutePath, 0) }.getOrNull()
                } else null
                val cachedCode = cachedInfo?.let {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
                } ?: 0L
                val cacheValid = cachedInfo != null &&
                    cachedInfo.packageName == context.packageName &&
                    isDownloadedApkNewer(cachedCode, installedCode, expectedVersionCode)

                if (!cacheValid) {
                    val sep = if (apkUrl.contains("?")) "&" else "?"
                    val bustedUrl = "$apkUrl${sep}v=${expectedVersionCode.coerceAtLeast(1L)}&t=${System.currentTimeMillis()}"
                    val req = Request.Builder()
                        .url(bustedUrl)
                        .header("Cache-Control", "no-cache, no-store")
                        .build()
                    val call = downloadClient.newCall(req)
                    handle.attachCall(call)
                    call.execute().use { resp ->
                        if (handle.isCancelled()) {
                            runCatching { outFile.delete() }
                            mainHandler.post { onCancelled() }
                            return@execute
                        }
                        if (!resp.isSuccessful) {
                            mainHandler.post { installCallback.onFailed("APK indirilemedi (HTTP ${resp.code})") }
                            return@execute
                        }
                        val cType = resp.header("Content-Type").orEmpty().lowercase()
                        if (cType.contains("text/html")) {
                            mainHandler.post { installCallback.onFailed("Sunucudan geçersiz APK yanıtı alındı; biraz sonra tekrar deneyin.") }
                            return@execute
                        }
                        val body = resp.body ?: run {
                            mainHandler.post { installCallback.onFailed("Boş güncelleme dosyası") }
                            return@execute
                        }
                        val total = body.contentLength()
                        var downloaded = 0L
                        var lastPct = -1
                        var lastUiBytes = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(outFile).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    if (handle.isCancelled()) {
                                        throw java.io.InterruptedIOException("İndirme kullanıcı tarafından iptal edildi.")
                                    }
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    downloaded += read
                                    if (total > 0L) {
                                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                        if (pct != lastPct || downloaded - lastUiBytes >= 512 * 1024L) {
                                            lastPct = pct
                                            lastUiBytes = downloaded
                                            val snap = OtaDownloadProgress(pct, downloaded, total)
                                            mainHandler.post { onProgress(snap) }
                                        }
                                    } else if (downloaded - lastUiBytes >= 256 * 1024L) {
                                        lastUiBytes = downloaded
                                        val snap = OtaDownloadProgress(null, downloaded, -1L)
                                        mainHandler.post { onProgress(snap) }
                                    }
                                }
                            }
                        }
                        if (total <= 0L && downloaded > 0L) {
                            val snap = OtaDownloadProgress(100, downloaded, downloaded)
                            mainHandler.post { onProgress(snap) }
                        }
                    }
                }

                if (handle.isCancelled()) {
                    runCatching { outFile.delete() }
                    mainHandler.post { onCancelled() }
                    return@execute
                }

                // İndirilen APK içindeki gerçek versionCode değerini kontrol et (sonsuz yeniden kurulum döngüsü koruması)
                val pkgInfo = if (outFile.exists() && outFile.length() > 100_000L) {
                    context.packageManager.getPackageArchiveInfo(outFile.absolutePath, 0)
                } else {
                    null
                }
                if (pkgInfo == null || pkgInfo.packageName != context.packageName) {
                    runCatching { outFile.delete() }
                    mainHandler.post { installCallback.onFailed("İndirilen dosya geçerli bir EvlatGüvende APK paketi değil.") }
                    return@execute
                }
                val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
                }
                if (!isDownloadedApkNewer(archiveCode, installedCode, expectedVersionCode)) {
                    val archiveName = pkgInfo.versionName ?: archiveCode.toString()
                    runCatching { outFile.delete() }
                    mainHandler.post {
                        installCallback.onFailed("Yeni sürüm APK derlemesi henüz hazırlanıyor (sunucudaki: v$archiveName #$archiveCode, cihazdaki: #$installedCode). Birkaç dakika sonra tekrar deneyin.")
                    }
                    return@execute
                }

                GuardianRepository.get(context).allowTemporaryOtaBypass(300_000L)
                mainHandler.post {
                    installCallback.onStatusMessage("v${pkgInfo.versionName ?: archiveCode} sistem yükleyicisi açılıyor...")
                }
                launchApkInstaller(context, outFile, installCallback)
            } catch (e: Exception) {
                runCatching { outFile.delete() }
                if (handle.isCancelled()) {
                    mainHandler.post { onCancelled() }
                } else {
                    mainHandler.post {
                        installCallback.onFailed("İndirme zaman aşımına uğradı veya kesildi (${e.localizedMessage ?: "Bağlantı hatası"}). İsterseniz 'Tarayıcıdan İndir' butonunu kullanabilirsiniz.")
                    }
                }
            } finally {
                isDownloadingFlag.set(false)
            }
        }
        return handle
    }

    private fun launchApkInstaller(
        context: Context,
        apkFile: File,
        installCallback: OtaInstallCallback
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            GuardianRepository.get(context).allowTemporaryOtaBypass(300_000L)
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            mainHandler.post {
                runCatching { context.startActivity(permIntent) }
                installCallback.onFailed("Önce 'Bilinmeyen uygulamaları yükle' iznini açıp 'Uygulamayı Güncelle'ye tekrar dokunun.")
            }
            return
        }

        // Ön plandan doğrudan FileProvider ACTION_VIEW başlatmak Android 12-15 arka plan (BAL) kısıtlarına takılmaz.
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            mainHandler.post {
                GuardianRepository.get(context).allowTemporaryOtaBypass(300_000L)
                runCatching {
                    context.startActivity(installIntent)
                    installCallback.onAwaitingExternalInstaller(
                        "Sistem yükleyicisi açıldı. Açılan pencerede 'Güncelle'yi onaylayın; kurulum sonrası uygulama otomatik açılır."
                    )
                }.onFailure {
                    launchPackageInstallerSession(context, apkFile, installCallback)
                }
            }
        } catch (_: Exception) {
            launchPackageInstallerSession(context, apkFile, installCallback)
        }
    }

    private fun launchPackageInstallerSession(
        context: Context,
        apkFile: File,
        installCallback: OtaInstallCallback
    ) {
        activeInstallCallback = installCallback
        var session: PackageInstaller.Session? = null
        try {
            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val sessionId = packageInstaller.createSession(params)
            session = packageInstaller.openSession(sessionId)
            session.openWrite("evlatguvende_ota", 0L, apkFile.length()).use { out ->
                apkFile.inputStream().use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                }
                session.fsync(out)
            }
            val callbackIntent = Intent(context, OtaInstallReceiver::class.java)
            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val statusPendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, piFlags)
            session.commit(statusPendingIntent.intentSender)
            session.close()
            session = null
            mainHandler.post {
                installCallback.onStatusMessage("Kurulum başlatıldı; sistem penceresinde 'Güncelle / Yükle'yi onaylayın.")
            }
        } catch (e2: Exception) {
            runCatching { session?.abandon() }
            activeInstallCallback = null
            mainHandler.post {
                installCallback.onFailed("Kurulum başlatılamadı: ${e2.localizedMessage ?: "Hata"}")
            }
        }
    }
}
