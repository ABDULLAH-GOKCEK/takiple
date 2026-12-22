package com.yazili.cocuktakip.network

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.yazili.cocuktakip.model.DeviceRole
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * OkHttp tabanlı WebSocket istemcisi.
 * - Bağlantı koptuğunda üstel geri çekilme (exponential backoff: 2s..30s) ile yeniden bağlanır.
 * - Sunucu uykudayken (HF Spaces) gönderilen komutları çevrimdışı kuyrukta biriktirip bağlanınca iletir.
 */
class RelayClient(
    private val onConnectionChanged: (connected: Boolean, peerOnline: Boolean) -> Unit,
    private val onJsonReceived: (JSONObject) -> Unit,
    private val onBinaryAudioReceived: (ByteArray) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var webSocket: WebSocket? = null
    @Volatile
    private var socketOpen = false

    private var currentUrl: String = ""
    private var currentRole: DeviceRole = DeviceRole.UNSET
    private var currentFamilyCode: String = ""
    private var currentDeviceId: String = ""
    private var currentChildId: String = ""
    private var currentChildName: String = ""
    private var currentGradeLevel: Int = 5
    private var currentDeviceName: String = ""
    private var currentParentTitle: String = "Veli"
    private var currentContactIdentity: String = ""

    private var shouldReconnect = false
    private var reconnectScheduled = false
    private var reconnectAttempt = 0
    private val offlineQueue = ConcurrentLinkedQueue<String>()

    fun connect(
        url: String,
        role: DeviceRole,
        familyCode: String,
        deviceId: String,
        childId: String,
        deviceName: String,
        parentTitle: String = "Veli",
        contactIdentity: String = "",
        childName: String = "",
        gradeLevel: Int = 5
    ) {
        if (role == DeviceRole.UNSET || url.isBlank() || familyCode.isBlank()) return
        currentUrl = url.trim()
        currentRole = role
        currentFamilyCode = familyCode.trim()
        currentDeviceId = deviceId
        currentChildId = childId
        currentChildName = childName
        currentGradeLevel = gradeLevel
        currentDeviceName = deviceName
        currentParentTitle = parentTitle
        currentContactIdentity = contactIdentity
        shouldReconnect = true
        reconnectAttempt = 0
        openSocket()
    }

    fun disconnect() {
        shouldReconnect = false
        socketOpen = false
        offlineQueue.clear()
        webSocket?.close(1000, "Kapatıldı")
        webSocket = null
        mainHandler.post { onConnectionChanged(false, false) }
    }

    private fun openSocket() {
        socketOpen = false
        webSocket?.cancel()
        val request = try {
            Request.Builder().url(currentUrl).build()
        } catch (e: Exception) {
            Log.w("RelayClient", "Geçersiz WS adresi: $currentUrl", e)
            mainHandler.post { onConnectionChanged(false, false) }
            return
        }

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                socketOpen = true
                reconnectAttempt = 0
                val reg = JSONObject().apply {
                    put("type", "REGISTER")
                    put("role", currentRole.name)
                    put("familyCode", currentFamilyCode)
                    put("deviceId", currentDeviceId)
                    put("childId", currentChildId)
                    put("childName", currentChildName)
                    put("gradeLevel", currentGradeLevel)
                    put("deviceName", currentDeviceName)
                    put("parentTitle", currentParentTitle)
                    put("contactIdentity", currentContactIdentity)
                }
                ws.send(reg.toString())

                // Çevrimdışı kuyrukta biriken mesajları sırayla gönder
                while (offlineQueue.isNotEmpty()) {
                    val queued = offlineQueue.poll() ?: break
                    ws.send(queued)
                }

                mainHandler.post { onConnectionChanged(true, false) }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                try {
                    val obj = JSONObject(text)
                    when (obj.optString("type")) {
                        "REGISTERED" -> {
                            val peer = obj.optBoolean("peerOnline", false)
                            mainHandler.post {
                                onConnectionChanged(true, peer)
                                onJsonReceived(obj)
                            }
                        }
                        "PEER_STATUS" -> {
                            val online = obj.optBoolean("online", false)
                            mainHandler.post { onConnectionChanged(true, online) }
                        }
                        else -> mainHandler.post { onJsonReceived(obj) }
                    }
                } catch (e: Exception) {
                    Log.w("RelayClient", "JSON ayrıştırma hatası", e)
                }
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                onBinaryAudioReceived(bytes.toByteArray())
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                socketOpen = false
                mainHandler.post { onConnectionChanged(false, false) }
                scheduleReconnect()
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                socketOpen = false
                mainHandler.post { onConnectionChanged(false, false) }
                scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect || reconnectScheduled) return
        reconnectScheduled = true
        val backoffMs = min(30_000L, 2_000L shl min(reconnectAttempt, 4))
        reconnectAttempt++
        mainHandler.postDelayed({
            reconnectScheduled = false
            if (shouldReconnect) {
                openSocket()
            }
        }, backoffMs)
    }

    fun sendJson(obj: JSONObject): Boolean {
        val raw = obj.toString()
        val ws = webSocket
        if (ws != null && socketOpen && ws.send(raw)) {
            return true
        }
        // Bağlantı yoksa (ör. sunucu uyanıyorken) kuyruğa ekle
        if (obj.optString("type") != "PING") {
            if (offlineQueue.size >= 100) offlineQueue.poll()
            offlineQueue.offer(raw)
        }
        return false
    }

    fun sendBinaryAudio(pcmBytes: ByteArray): Boolean {
        val ws = webSocket ?: return false
        if (!socketOpen) return false
        return ws.send(pcmBytes.toByteString(0, pcmBytes.size))
    }

    fun pendingQueueSize(): Int = offlineQueue.size
}
