package com.yazili.cocuktakip.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

data class QrPairingPayload(
    val familyCode: String,
    val childId: String,
    val childName: String,
    val serverWsUrl: String,
    val role: String = "",
    val parentId: String = ""
)

/**
 * Veli cihazında karekod (QR) oluşturma ve çocuk cihazında taranan karekoddan
 * eşleştirme/kurulum bilgilerini ayrıştırma yardımcısı.
 */
object QrHelper {

    const val DEFAULT_WS_URL = "wss://gokcekag-evlatguvende.hf.space"

    fun normalizeWsUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return DEFAULT_WS_URL
        val lowered = trimmed.lowercase()
        val normalized = when {
            lowered.startsWith("https://") -> "wss://" + trimmed.substring(8)
            lowered.startsWith("http://") -> "ws://" + trimmed.substring(7)
            lowered.startsWith("wss://") || lowered.startsWith("ws://") -> trimmed
            else -> "wss://$trimmed"
        }
        return if (normalized.contains("takiple.onrender.com", ignoreCase = true)) {
            DEFAULT_WS_URL
        } else normalized
    }

    fun buildInstallUrl(
        serverWsUrl: String,
        familyCode: String,
        childId: String,
        childName: String,
        role: String = "CHILD",
        parentId: String = ""
    ): String {
        val cleanWs = normalizeWsUrl(serverWsUrl)
        val httpBase = wsToHttpBase(cleanWs).trimEnd('/')
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        val cleanChildId = childId.trim().takeIf { it.isNotBlank() && it != "child-1" }.orEmpty()
        val cleanChildName = childName.trim().takeIf { it.isNotBlank() && !it.equals("Çocuk", ignoreCase = true) }.orEmpty()
        return buildString {
            append("$httpBase/install?code=${enc(familyCode.trim().uppercase())}")
            if (cleanChildId.isNotBlank()) append("&childId=${enc(cleanChildId)}")
            if (cleanChildName.isNotBlank()) append("&childName=${enc(cleanChildName)}")
            append("&role=${enc(role)}")
            if (parentId.isNotBlank()) append("&parentId=${enc(parentId.trim())}")
            append("&ws=${enc(cleanWs)}")
        }
    }

    fun wsToHttpBase(wsUrl: String): String {
        val trimmed = wsUrl.trim().trimEnd('/')
        return when {
            trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.substring(5)
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }
    }

    fun parseScannedText(raw: String): QrPairingPayload? {
        val text = raw.trim()
        if (text.isBlank()) return null

        // JSON biçimli QR desteği (saf Kotlin ayrıştırma — JVM unit testlerinde org.json stub'ına bağımlı kalmaz)
        if (text.startsWith("{") && text.endsWith("}")) {
            val jsonParsed = runCatching {
                val fields = mutableMapOf<String, String>()
                val pairRegex = Regex("\"([a-zA-Z0-9_]+)\"\\s*:\\s*\"([^\"]*)\"")
                pairRegex.findAll(text).forEach { m ->
                    fields[m.groupValues[1]] = m.groupValues[2]
                }
                if (fields.isEmpty()) {
                    val obj = JSONObject(text)
                    listOf("familyCode", "familyId", "code", "ws", "serverUrl", "childId", "childName", "role", "parentId")
                        .forEach { k ->
                            val v = obj.optString(k)
                            if (!v.isNullOrBlank()) fields[k] = v
                        }
                }
                val code = (fields["familyCode"].orEmpty().ifBlank { fields["familyId"].orEmpty() })
                    .ifBlank { fields["code"].orEmpty() }
                    .filter { it.isLetterOrDigit() || it == '-' }
                    .uppercase()
                if (code.length >= 4) {
                    val wsRaw = fields["ws"].orEmpty().ifBlank { fields["serverUrl"].orEmpty() }
                    QrPairingPayload(
                        familyCode = code,
                        childId = fields["childId"].orEmpty().trim(),
                        childName = fields["childName"].orEmpty().trim(),
                        serverWsUrl = if (wsRaw.isNotBlank()) normalizeWsUrl(wsRaw) else "",
                        role = fields["role"].orEmpty().trim().uppercase(),
                        parentId = fields["parentId"].orEmpty().trim()
                    )
                } else null
            }.getOrNull()
            if (jsonParsed != null) return jsonParsed
        }

        if (text.startsWith("http://", true) ||
            text.startsWith("https://", true) ||
            text.startsWith("evlatguvende://", true) ||
            text.contains("code=") ||
            text.contains("familyId=") ||
            text.contains("familyCode=")
        ) {
            return try {
                val rawQuery = if (text.contains("?")) text.substringAfter("?") else text
                val uri = runCatching { URI(text) }.getOrNull()
                val params = parseQueryParams(uri?.rawQuery?.takeIf { it.isNotBlank() } ?: rawQuery)
                val rawCode = params["code"] ?: params["familyId"] ?: params["familyCode"]
                val code = rawCode?.filter { it.isLetterOrDigit() || it == '-' }?.uppercase()
                if (!code.isNullOrBlank()) {
                    val parsedChildId = params["childId"].orEmpty().trim().takeUnless { it == "child-1" }.orEmpty()
                    val parsedChildName = params["childName"].orEmpty().trim().takeUnless {
                        it.equals("Çocuk", ignoreCase = true)
                    }.orEmpty()
                    val parsedRole = params["role"].orEmpty().trim().uppercase()
                    val parsedParentId = params["parentId"].orEmpty().trim()
                    val wsParam = params["ws"].orEmpty().ifBlank { params["serverUrl"].orEmpty() }.ifBlank {
                        val host = uri?.host?.takeIf { it.isNotBlank() } ?: "gokcekag-evlatguvende.hf.space"
                        val scheme = if (uri?.scheme.equals("http", true)) "ws" else "wss"
                        val portPart = if (uri != null && uri.port > 0) ":${uri.port}" else ""
                        "$scheme://$host$portPart"
                    }
                    QrPairingPayload(
                        familyCode = code,
                        childId = parsedChildId,
                        childName = parsedChildName,
                        serverWsUrl = normalizeWsUrl(wsParam),
                        role = parsedRole,
                        parentId = parsedParentId
                    )
                } else null
            } catch (_: Exception) {
                null
            }
        }

        val bareCode = text.filter { it.isLetterOrDigit() || it == '-' }.uppercase()
        if (bareCode.length in 4..36) {
            return QrPairingPayload(bareCode, "", "", "")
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
