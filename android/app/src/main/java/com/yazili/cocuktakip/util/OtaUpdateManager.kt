package com.yazili.cocuktakip.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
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

    fun shouldOfferUpdate(
        remoteCode: Long,
        currentCode: Long,
        remoteName: String,
        apkAvailable: Boolean,
        downloadUrl: String,
        currentName: String = ""
    ): Boolean {
        val cleanUrl = downloadUrl.trim()
        val hasHttpUrl = cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)
        if (remoteCode <= currentCode || remoteName.isBlank() || !(apkAvailable || hasHttpUrl)) {
            return false
        }
        if (currentName.isNotBlank() && compareVersionNames(remoteName, currentName) < 0) {
            return false
        }
        return true
    }

    fun extractUpdateInfo(
        root: JSONObject,
        currentCode: Long,
        serverUrl: String,
        currentName: String = ""
    ): OtaUpdateInfo? {
        val obj = root.optJSONObject("latestVersion") ?: root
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

    fun checkForUpdate(
        context: Context,
        serverUrl: String,
        onResult: (OtaUpdateInfo?) -> Unit
    ) {
        val baseUrl = wsToHttpBase(serverUrl)
        val currentCode = currentVersionCode(context)
        val currentName = currentVersionName(context)
        val stamp = System.currentTimeMillis()
        executor.execute {
            try {
                val endpoints = listOf(
                    "$baseUrl/version?t=$stamp",
                    "$baseUrl/api/version?t=$stamp",
                    "$baseUrl/health?t=$stamp"
                )
                var found: OtaUpdateInfo? = null
                for (endpoint in endpoints) {
                    val req = Request.Builder()
                        .url(endpoint)
                        .header("Cache-Control", "no-cache, no-store")
                        .build()
                    val ok = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val body = resp.body?.string() ?: return@use false
                        found = extractUpdateInfo(JSONObject(body), currentCode, serverUrl, currentName)
                        true
                    }
                    if (ok) break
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
        val baseUrl = wsToHttpBase(serverUrl)
        val currentCode = currentVersionCode(context)
        val currentName = currentVersionName(context)
        val stamp = System.currentTimeMillis()
        executor.execute {
            try {
                val endpoints = listOf(
                    "$baseUrl/version?t=$stamp",
                    "$baseUrl/api/version?t=$stamp",
                    "$baseUrl/health?t=$stamp"
                )
                var found: OtaUpdateInfo? = null
                var anyHttpSuccess = false
                for (endpoint in endpoints) {
                    val req = Request.Builder()
                        .url(endpoint)
                        .header("Cache-Control", "no-cache, no-store")
                        .build()
                    val ok = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val body = resp.body?.string() ?: return@use false
                        anyHttpSuccess = true
                        found = extractUpdateInfo(JSONObject(body), currentCode, serverUrl, currentName)
                        true
                    }
                    if (ok) break
                }
                mainHandler.post { onResult(found, !anyHttpSuccess) }
            } catch (_: Exception) {
                mainHandler.post { onResult(null, true) }
            }
        }
    }

    fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        expectedVersionCode: Long = 0L,
        onProgress: (OtaDownloadProgress) -> Unit,
        onError: (String) -> Unit,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit = {}
    ): OtaDownloadHandle {
        val handle = OtaDownloadHandle()
        val installedCode = currentVersionCode(context)
        executor.execute {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "KalkanRehber-update.apk")
            try {
                val sep = if (apkUrl.contains("?")) "&" else "?"
                val bustedUrl = if (apkUrl.contains("github.com", ignoreCase = true)) apkUrl else "$apkUrl${sep}t=${System.currentTimeMillis()}"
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
                        mainHandler.post { onError("APK indirilemedi (HTTP ${resp.code})") }
                        return@execute
                    }
                    val cType = resp.header("Content-Type").orEmpty().lowercase()
                    if (cType.contains("text/html")) {
                        mainHandler.post { onError("Sunucudan geçersiz APK yanıtı alındı; biraz sonra tekrar deneyin.") }
                        return@execute
                    }
                    val body = resp.body ?: run {
                        mainHandler.post { onError("Boş güncelleme dosyası") }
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
                    mainHandler.post { onError("İndirilen dosya geçerli bir EvlatGüvende APK paketi değil.") }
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
                        onError("Yeni sürüm APK derlemesi henüz hazırlanıyor (sunucudaki: v$archiveName #$archiveCode, cihazdaki: #$installedCode). Birkaç dakika sonra tekrar deneyin.")
                    }
                    return@execute
                }

                mainHandler.post {
                    GuardianRepository.get(context).allowTemporaryOtaBypass()
                    launchApkInstaller(context, outFile, onError, onCompleted)
                }
            } catch (e: Exception) {
                runCatching { outFile.delete() }
                if (handle.isCancelled()) {
                    mainHandler.post { onCancelled() }
                } else {
                    mainHandler.post { onError("İndirme zaman aşımına uğradı veya kesildi (${e.localizedMessage ?: "Bağlantı hatası"}). İsterseniz 'Tarayıcıdan İndir' butonunu kullanabilirsiniz.") }
                }
            }
        }
        return handle
    }

    private fun launchApkInstaller(
        context: Context,
        apkFile: File,
        onError: (String) -> Unit,
        onCompleted: () -> Unit
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permIntent)
                onError("Önce 'Bilinmeyen uygulamaları yükle' iznini açıp 'İndir ve Güncelle'ye tekrar dokunun.")
                return
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            onCompleted()
        } catch (e: Exception) {
            onError("Kurulum başlatılamadı: ${e.localizedMessage ?: "Hata"}")
        }
    }
}
