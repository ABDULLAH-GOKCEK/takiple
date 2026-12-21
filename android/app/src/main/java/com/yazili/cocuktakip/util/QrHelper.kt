package com.yazili.cocuktakip.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

data class QrPairingPayload(
    val familyCode: String,
    val childId: String,
    val childName: String,
    val serverWsUrl: String
)

/**
 * Veli cihazında karekod (QR) oluşturma ve çocuk cihazında taranan karekoddan
 * eşleştirme/kurulum bilgilerini ayrıştırma yardımcısı.
 */
object QrHelper {

    fun buildInstallUrl(
        serverWsUrl: String,
        familyCode: String,
        childId: String,
        childName: String,
        role: String = "CHILD"
    ): String {
        val httpBase = wsToHttpBase(serverWsUrl).trimEnd('/')
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        return "$httpBase/install?code=${enc(familyCode.trim().uppercase())}" +
            "&childId=${enc(childId.ifBlank { "child-1" })}" +
            "&childName=${enc(childName.ifBlank { "Çocuk" })}" +
            "&role=${enc(role)}" +
            "&ws=${enc(serverWsUrl.trim())}"
    }

    fun wsToHttpBase(wsUrl: String): String {
        val trimmed = wsUrl.trim().trimEnd('/')
        return when {
            trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.substring(5)
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> "http://$trimmed"
        }
    }

    fun parseScannedText(raw: String): QrPairingPayload? {
        val text = raw.trim()
        if (text.isBlank()) return null

        if (text.startsWith("http://", true) || text.startsWith("https://", true) || text.contains("code=")) {
            return try {
                val uri = URI(text)
                val params = parseQueryParams(uri.rawQuery.orEmpty())
                val code = params["code"]?.filter { it.isLetterOrDigit() || it == '-' }?.uppercase()
                if (!code.isNullOrBlank()) {
                    val childId = params["childId"].orEmpty().ifBlank { "child-1" }
                    val childName = params["childName"].orEmpty().ifBlank { "Çocuk" }
                    val wsParam = params["ws"].orEmpty().ifBlank {
                        val host = uri.host ?: "gokcekag-evlatguvende.hf.space"
                        val scheme = if (uri.scheme.equals("https", true)) "wss" else "ws"
                        val portPart = if (uri.port > 0) ":${uri.port}" else ""
                        "$scheme://$host$portPart"
                    }
                    QrPairingPayload(code, childId, childName, wsParam)
                } else null
            } catch (_: Exception) {
                null
            }
        }

        val bareCode = text.filter { it.isLetterOrDigit() || it == '-' }.uppercase()
        if (bareCode.length in 4..36) {
            return QrPairingPayload(bareCode, "child-1", "", "")
        }
        return null
    }

    private fun parseQueryParams(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[key] = value
            }
        }
        return map
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        return try {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        } catch (_: Exception) {
            null
        }
    }
}
