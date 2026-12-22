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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Uygulama içi OTA sürüm kontrolü, APK indirme ve kullanıcı verilerini koruyarak
 * mevcut sürümün üzerine güncelleme başlatıcısı.
 */
object OtaUpdateManager {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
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

    const val FALLBACK_APK_URL = "https://github.com/ABDULLAH-GOKCEK/takiple/releases/latest/download/EvlatGuvende-Release.apk"

    fun shouldOfferUpdate(
        remoteCode: Long,
        currentCode: Long,
        remoteName: String,
        apkAvailable: Boolean,
        downloadUrl: String
    ): Boolean {
        val cleanUrl = downloadUrl.trim()
        val hasHttpUrl = cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)
        return remoteCode > currentCode && remoteName.isNotBlank() && (apkAvailable || hasHttpUrl)
    }

    fun extractUpdateInfo(root: JSONObject, currentCode: Long, serverUrl: String): OtaUpdateInfo? {
        val obj = root.optJSONObject("latestVersion") ?: root
        val remoteCode = obj.optLong("versionCode", 0L)
        val remoteName = obj.optString("versionName", "").trim()
        val rawDl = obj.optString("downloadUrl", "").trim().ifBlank { FALLBACK_APK_URL }
        val apkAvail = root.optBoolean("apkAvailable", obj.optBoolean("apkAvailable", true))
        if (!shouldOfferUpdate(remoteCode, currentCode, remoteName, apkAvail, rawDl)) return null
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
        executor.execute {
            try {
                val endpoints = listOf("$baseUrl/version", "$baseUrl/api/version", "$baseUrl/health")
                var found: OtaUpdateInfo? = null
                for (endpoint in endpoints) {
                    val req = Request.Builder().url(endpoint).build()
                    val ok = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val body = resp.body?.string() ?: return@use false
                        found = extractUpdateInfo(JSONObject(body), currentCode, serverUrl)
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

    fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit,
        onError: (String) -> Unit,
        onCompleted: () -> Unit
    ) {
        executor.execute {
            try {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(updatesDir, "KalkanRehber-update.apk")
                val req = Request.Builder().url(apkUrl).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        mainHandler.post { onError("APK indirilemedi (HTTP ${resp.code})") }
                        return@execute
                    }
                    val body = resp.body ?: run {
                        mainHandler.post { onError("Boş güncelleme dosyası") }
                        return@execute
                    }
                    val total = body.contentLength()
                    var downloaded = 0L
                    var lastPct = -1
                    body.byteStream().use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        mainHandler.post { onProgress(pct) }
                                    }
                                }
                            }
                        }
                    }
                }

                mainHandler.post {
                    GuardianRepository.get(context).allowTemporaryOtaBypass()
                    launchApkInstaller(context, outFile, onError, onCompleted)
                }
            } catch (e: Exception) {
                mainHandler.post { onError("İndirme hatası: ${e.localizedMessage ?: "Bağlantı hatası"}") }
            }
        }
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
