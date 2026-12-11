/**
 * BilgePusula Relay Server v4
 * - UUID tabanlı benzersiz familyId oda izolasyonu.
 * - Benzersiz deviceId bazlı bağımsız çoklu çocuk cihazı yönlendirmesi.
 * - Çoklu veli senkronizasyonu (eklenen çocuk/cihaz/politika tüm velilere anlık gider).
 * - Ebeveynler arası sohbet (PARENT_CHAT), konum paylaşımı (PARENT_LOCATION) ve sesli iletişim (PARENT_VOICE).
 * - /health, /version, /api/version, /install ve /download/kalkanrehber.apk uç noktaları.
 */

const http = require("http");
const fs = require("fs");
const path = require("path");
const os = require("os");
const crypto = require("crypto");

const PORT = parseInt(process.env.PORT || "8765", 10);
const HOST = process.env.HOST || "0.0.0.0";

const APK_CANDIDATES = [
  path.resolve(__dirname, "KalkanRehber-Release.apk"),
  path.resolve(__dirname, "..", "KalkanRehber-Release.apk"),
  path.resolve(__dirname, "..", "android", "app", "build", "outputs", "apk", "release", "app-release.apk"),
  path.resolve(__dirname, "..", "KalkanRehber.apk"),
];

const VERSION_FILE = path.resolve(__dirname, "version.json");

function findApkPath() {
  for (const p of APK_CANDIDATES) {
    if (fs.existsSync(p)) return p;
  }
  return null;
}

function readVersionInfo() {
  const fallback = {
    versionCode: 8,
    versionName: "3.2.0",
    downloadUrl: "/download/kalkanrehber.apk",
    releaseNotes: "Kalıcı ANDROID_ID ile cihaz tekrarı önlendi, birleşik günlük Maarif + Okuma görev kilidi, isManualUnlocked sınırsız veli serbest zamanı ve kaydırmasız buton odaklı yeni tasarım.",
    mandatory: false,
  };
  try {
    if (fs.existsSync(VERSION_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(VERSION_FILE, "utf8"));
      return { ...fallback, ...parsed, apkAvailable: Boolean(findApkPath()) };
    }
  } catch {
    // ignore invalid json
  }
  return { ...fallback, apkAvailable: Boolean(findApkPath()) };
}

const rooms = new Map();

function getOrCreateRoom(code) {
  let room = rooms.get(code);
  if (!room) {
    room = {
      parents: new Map(),
      children: new Map(),
      pendingForParents: [],
      pendingForChild: new Map(),
      parentLocations: new Map(),
    };
    rooms.set(code, room);
  }
  return room;
}

function sendToAllParents(room, text, excludeClient = null) {
  let delivered = false;
  for (const p of room.parents.values()) {
    if (p && !p.closed && p !== excludeClient) {
      if (p.sendText(text)) delivered = true;
    }
  }
  return delivered;
}

function sendBinaryToParents(room, buf, excludeClient = null) {
  for (const p of room.parents.values()) {
    if (p && !p.closed && p !== excludeClient) {
      p.sendBinary(buf);
    }
  }
}

function hasOnlineParent(room) {
  for (const p of room.parents.values()) {
    if (p && !p.closed) return true;
  }
  return false;
}

function buildParentListPayload(room) {
  const parents = [];
  for (const [deviceId, client] of room.parents.entries()) {
    if (client && !client.closed) {
      parents.push({
        deviceId,
        deviceName: client.deviceName,
        parentTitle: client.parentTitle || "Veli",
        contactIdentity: client.contactIdentity || "",
        online: true,
      });
    }
  }
  return JSON.stringify({
    type: "PARENT_LIST",
    parents,
  });
}

function buildDeviceListPayload(room) {
  const devices = [];
  for (const [deviceId, info] of room.children.entries()) {
    devices.push({
      deviceId,
      childId: info.childId,
      deviceName: info.deviceName,
      online: Boolean(info.client && !info.client.closed),
      lastSeen: info.lastSeen,
    });
  }
  return JSON.stringify({
    type: "DEVICE_LIST",
    devices,
  });
}

function resolveTargetChildren(room, targetDeviceId, targetChildId) {
  if (targetDeviceId && targetDeviceId !== "ALL") {
    const info = room.children.get(targetDeviceId);
    return info ? [[targetDeviceId, info]] : [];
  }
  const matched = [];
  for (const [devId, info] of room.children.entries()) {
    if (!targetChildId || info.childId === targetChildId) {
      matched.push([devId, info]);
    }
  }
  return matched;
}

function deliverOrQueueToChild(room, devId, info, raw) {
  if (info && info.client && !info.client.closed) {
    info.client.sendText(raw);
  } else {
    if (!room.pendingForChild.has(devId)) {
      room.pendingForChild.set(devId, []);
    }
    const q = room.pendingForChild.get(devId);
    q.push(raw);
    if (q.length > 80) q.shift();
  }
}

function createWsAcceptKey(secWsKey) {
  return crypto
    .createHash("sha1")
    .update(secWsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
    .digest("base64");
}

function encodeWsFrame(opcode, payloadBuffer) {
  const payload = Buffer.isBuffer(payloadBuffer)
    ? payloadBuffer
    : Buffer.from(payloadBuffer, "utf8");
  const len = payload.length;

  let header;
  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x80 | opcode;
    header[1] = len;
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode;
    header[1] = 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x80 | opcode;
    header[1] = 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }
  return Buffer.concat([header, payload]);
}

function parseWsFrames(buffer, onFrame) {
  let offset = 0;
  while (offset + 2 <= buffer.length) {
    const firstByte = buffer[offset];
    const secondByte = buffer[offset + 1];
    const fin = (firstByte & 0x80) !== 0;
    const opcode = firstByte & 0x0f;
    const masked = (secondByte & 0x80) !== 0;
    let payloadLen = secondByte & 0x7f;
    let cursor = offset + 2;

    if (payloadLen === 126) {
      if (cursor + 2 > buffer.length) break;
      payloadLen = buffer.readUInt16BE(cursor);
      cursor += 2;
    } else if (payloadLen === 127) {
      if (cursor + 8 > buffer.length) break;
      payloadLen = Number(buffer.readBigUInt64BE(cursor));
      cursor += 8;
    }

    const maskLen = masked ? 4 : 0;
    if (cursor + maskLen + payloadLen > buffer.length) break;

    let maskKey = null;
    if (masked) {
      maskKey = buffer.subarray(cursor, cursor + 4);
      cursor += 4;
    }

    const payload = Buffer.alloc(payloadLen);
    buffer.copy(payload, 0, cursor, cursor + payloadLen);
    if (masked && maskKey) {
      for (let i = 0; i < payloadLen; i++) {
        payload[i] ^= maskKey[i % 4];
      }
    }

    onFrame({ fin, opcode, payload });
    offset = cursor + payloadLen;
  }
  return buffer.subarray(offset);
}

class WsClient {
  constructor(socket) {
    this.socket = socket;
    this.buffer = Buffer.alloc(0);
    this.fragmentOpcode = null;
    this.fragmentChunks = [];
    this.role = null;
    this.familyCode = null;
    this.deviceId = null;
    this.childId = "";
    this.deviceName = "Cihaz";
    this.parentTitle = "Veli";
    this.contactIdentity = "";
    this.activeVoiceTargetDeviceId = null;
    this.activeVoiceTargetChildId = null;
    this.activeVoiceTargetRole = "CHILD";
    this.closed = false;
    // Madde 15: Heartbeat damgası — zombi soket tespiti için kullanılır
    this.lastSeenMs = Date.now();
    this.lastPongMs = Date.now();

    socket.on("data", (chunk) => this.handleData(chunk));
    socket.on("close", () => this.handleClose());
    socket.on("error", () => this.handleClose());
  }

  sendText(text) {
    if (this.closed || this.socket.destroyed) return false;
    try {
      this.socket.write(encodeWsFrame(0x1, Buffer.from(text, "utf8")));
      return true;
    } catch {
      return false;
    }
  }

  sendBinary(buf) {
    if (this.closed || this.socket.destroyed) return false;
    try {
      this.socket.write(encodeWsFrame(0x2, buf));
      return true;
    } catch {
      return false;
    }
  }

  sendPong(payload) {
    if (this.closed || this.socket.destroyed) return;
    try {
      this.socket.write(encodeWsFrame(0xA, payload));
    } catch {
      // ignore
    }
  }

  handleData(chunk) {
    this.lastSeenMs = Date.now();
    this.lastPongMs = Date.now();
    this.buffer = Buffer.concat([this.buffer, chunk]);
    this.buffer = parseWsFrames(this.buffer, ({ fin, opcode, payload }) => {
      if (opcode === 0x8) {
        this.close();
        return;
      }
      if (opcode === 0x9) {
        this.sendPong(payload);
        return;
      }
      if (opcode === 0xA) {
        this.lastPongMs = Date.now();
        return;
      }

      if (opcode === 0x1 || opcode === 0x2) {
        if (fin) {
          this.dispatchMessage(opcode, payload);
        } else {
          this.fragmentOpcode = opcode;
          this.fragmentChunks = [payload];
        }
      } else if (opcode === 0x0 && this.fragmentOpcode !== null) {
        this.fragmentChunks.push(payload);
        if (fin) {
          const full = Buffer.concat(this.fragmentChunks);
          const op = this.fragmentOpcode;
          this.fragmentOpcode = null;
          this.fragmentChunks = [];
          this.dispatchMessage(op, full);
        }
      }
    });
  }

  dispatchMessage(opcode, payload) {
    if (opcode === 0x2) {
      if (!this.familyCode || !this.role) return;
      const room = rooms.get(this.familyCode);
      if (!room) return;
      if (this.role === "PARENT") {
        if (this.activeVoiceTargetRole === "PARENT") {
          sendBinaryToParents(room, payload, this);
        } else {
          const targets = resolveTargetChildren(
            room,
            this.activeVoiceTargetDeviceId,
            this.activeVoiceTargetChildId
          );
          for (const [, info] of targets) {
            if (info.client && !info.client.closed) {
              info.client.sendBinary(payload);
            }
          }
        }
      } else {
        sendBinaryToParents(room, payload);
      }
      return;
    }

    const raw = payload.toString("utf8");
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch {
      return;
    }

    if (msg.type === "REGISTER") {
      // UUID ve kısa kodların tümünü destekle (tireler korunur)
      const code = String(msg.familyCode || "").replace(/[^0-9A-Za-z-]/g, "").toUpperCase();
      const role = msg.role === "PARENT" ? "PARENT" : "CHILD";
      if (!code) {
        this.sendText(JSON.stringify({ type: "ERROR", message: "Geçersiz aile kimliği (familyId)." }));
        return;
      }

      this.detachFromRoom();
      this.familyCode = code;
      this.role = role;
      this.deviceId = String(msg.deviceId || (role === "PARENT" ? `parent-${Date.now()}` : `child-${Date.now()}`));
      this.childId = String(msg.childId || "");
      this.deviceName = String(msg.deviceName || (role === "PARENT" ? "Veli Cihazı" : "Çocuk Cihazı"));
      this.parentTitle = String(msg.parentTitle || "Veli");
      this.contactIdentity = String(msg.contactIdentity || "");

      const room = getOrCreateRoom(code);
      const versionInfo = readVersionInfo();

      if (role === "PARENT") {
        // Eski sürümden kalıcı kimliğe geçerken aynı deviceName + parentTitle sahip çevrimdışı kopyaları temizle (upsert)
        for (const [oldId, oldClient] of room.parents.entries()) {
          if (oldId !== this.deviceId && (oldClient.closed || oldClient.socket.destroyed) && oldClient.deviceName === this.deviceName) {
            room.parents.delete(oldId);
          }
        }
        const prev = room.parents.get(this.deviceId);
        if (prev && prev !== this) {
          prev.close();
        }
        room.parents.set(this.deviceId, this);
        const anyChildOnline = Array.from(room.children.values()).some((c) => c.client && !c.client.closed);
        this.sendText(
          JSON.stringify({
            type: "REGISTERED",
            role,
            familyCode: code,
            deviceId: this.deviceId,
            peerOnline: anyChildOnline,
            parentCount: room.parents.size,
            latestVersion: versionInfo,
            activated: true,
          })
        );
        this.sendText(buildDeviceListPayload(room));
        sendToAllParents(room, buildParentListPayload(room));

        for (const locJson of room.parentLocations.values()) {
          this.sendText(locJson);
        }

        for (const info of room.children.values()) {
          if (info.lastSnapshot) this.sendText(info.lastSnapshot);
          if (info.client && !info.client.closed) {
            info.client.sendText(JSON.stringify({ type: "PEER_STATUS", peerRole: "PARENT", online: true }));
          }
        }
        while (room.pendingForParents.length > 0) {
          this.sendText(room.pendingForParents.shift());
        }
      } else {
        // Güncelleme sonrası mükerrer çocuk cihazı oluşumunu önle: aynı childId + deviceName sahip eski kaydı devral
        let inheritedSnapshot = null;
        for (const [oldId, info] of room.children.entries()) {
          if (oldId !== this.deviceId && info.childId === this.childId && info.deviceName === this.deviceName) {
            if (!inheritedSnapshot && info.lastSnapshot) inheritedSnapshot = info.lastSnapshot;
            if (info.client && info.client !== this && !info.client.closed) {
              info.client.close();
            }
            room.children.delete(oldId);
          }
        }
        const existing = room.children.get(this.deviceId);
        if (existing && existing.client && existing.client !== this) {
          existing.client.close();
        }
        room.children.set(this.deviceId, {
          client: this,
          childId: this.childId,
          deviceName: this.deviceName,
          lastSnapshot: existing ? existing.lastSnapshot : inheritedSnapshot,
          lastSeen: Date.now(),
        });

        this.sendText(
          JSON.stringify({
            type: "REGISTERED",
            role,
            familyCode: code,
            deviceId: this.deviceId,
            childId: this.childId,
            peerOnline: hasOnlineParent(room),
            latestVersion: versionInfo,
            activated: true,
          })
        );

        const queue = room.pendingForChild.get(this.deviceId) || [];
        while (queue.length > 0) {
          this.sendText(queue.shift());
        }

        if (hasOnlineParent(room)) {
          sendToAllParents(
            room,
            JSON.stringify({ type: "PEER_STATUS", peerRole: "CHILD", online: true, deviceId: this.deviceId })
          );
          sendToAllParents(room, buildDeviceListPayload(room));
        }
      }
      return;
    }

    if (msg.type === "PING") {
      this.lastSeenMs = Date.now();
      this.lastPongMs = Date.now();
      this.sendText(JSON.stringify({ type: "PONG", ts: Date.now() }));
      return;
    }
    if (msg.type === "PONG") {
      this.lastPongMs = Date.now();
      return;
    }

    if (!this.familyCode || !this.role) return;
    const room = rooms.get(this.familyCode);
    if (!room) return;

    if (this.role === "CHILD") {
      msg.deviceId = msg.deviceId || this.deviceId;
      msg.deviceName = msg.deviceName || this.deviceName;
      msg.childId = msg.childId || this.childId;
      const enrichedRaw = JSON.stringify(msg);

      const entry = room.children.get(this.deviceId);
      if (entry) {
        entry.lastSeen = Date.now();
        entry.childId = msg.childId || entry.childId;
        if (msg.type === "CHILD_SNAPSHOT") {
          entry.lastSnapshot = enrichedRaw;
          entry.deviceName = msg.deviceName || entry.deviceName;
        }
      }

      if (hasOnlineParent(room)) {
        sendToAllParents(room, enrichedRaw);
      } else if (msg.type !== "CHILD_SNAPSHOT" && msg.type !== "LOCATION_UPDATE") {
        room.pendingForParents.push(enrichedRaw);
        if (room.pendingForParents.length > 150) room.pendingForParents.shift();
      }
    } else {
      if (msg.type === "BROADCAST_UPDATE") {
        const updatePayload = JSON.stringify({
          type: "APP_UPDATE_AVAILABLE",
          ...readVersionInfo(),
        });
        sendToAllParents(room, updatePayload);
        for (const info of room.children.values()) {
          if (info.client && !info.client.closed) info.client.sendText(updatePayload);
        }
        return;
      }

      // Ebeveynler arası sohbet, konum paylaşımı ve sesli arama
      if (msg.type === "PARENT_CHAT" || msg.type === "PARENT_LOCATION" || msg.type === "PARENT_VOICE") {
        const payloadObj = {
          ...msg,
          senderParentId: this.deviceId,
          senderTitle: msg.senderTitle || this.parentTitle || "Veli",
          timestamp: msg.timestamp || Date.now(),
        };
        const outRaw = JSON.stringify(payloadObj);
        if (msg.type === "PARENT_LOCATION") {
          room.parentLocations.set(this.deviceId, outRaw);
        }
        if (msg.type === "PARENT_VOICE") {
          if (msg.action === "START") {
            this.activeVoiceTargetRole = "PARENT";
          } else if (msg.action === "STOP") {
            this.activeVoiceTargetRole = "CHILD";
          }
        }
        sendToAllParents(room, outRaw, this);
        // Veli konumu çocuk cihazlarına da iletilir (çocuk ekranı "Konumu Haritada Aç" butonu)
        if (msg.type === "PARENT_LOCATION") {
          for (const info of room.children.values()) {
            if (info.client && !info.client.closed) info.client.sendText(outRaw);
          }
        }
        return;
      }

      // Veli profil ekleme / silme / senkronizasyon
      if (msg.type === "CHILD_PROFILE_SYNC" || msg.type === "CHILD_REMOVED") {
        const syncMsg = JSON.stringify({
          ...msg,
          senderParentId: this.deviceId,
        });
        if (msg.type === "CHILD_REMOVED" && msg.childId) {
          for (const [dId, info] of Array.from(room.children.entries())) {
            if (info.childId === msg.childId) {
              deliverOrQueueToChild(room, dId, info, JSON.stringify({
                type: "COMMAND",
                command: "UNPAIR_DEVICE",
                targetChildId: msg.childId,
                targetDeviceId: dId,
              }));
              room.children.delete(dId);
            }
          }
          sendToAllParents(room, buildDeviceListPayload(room));
        }
        sendToAllParents(room, syncMsg, this);
        return;
      }

      const targetDeviceId = msg.targetDeviceId || "";
      const targetChildId = msg.targetChildId || "";
      if (msg.command === "VOICE_CALL_START") {
        this.activeVoiceTargetRole = "CHILD";
        this.activeVoiceTargetDeviceId = targetDeviceId || null;
        this.activeVoiceTargetChildId = targetChildId || null;
      } else if (msg.command === "VOICE_CALL_STOP") {
        this.activeVoiceTargetRole = "CHILD";
        this.activeVoiceTargetDeviceId = null;
        this.activeVoiceTargetChildId = null;
      }

      const targets = resolveTargetChildren(room, targetDeviceId, targetChildId);
      for (const [devId, info] of targets) {
        deliverOrQueueToChild(room, devId, info, raw);
      }

      if (msg.command === "UNPAIR_DEVICE" && targetDeviceId && targetDeviceId !== "ALL") {
        room.children.delete(targetDeviceId);
        sendToAllParents(room, buildDeviceListPayload(room));
      }

      // Aynı oda içindeki diğer veliye senkronize et (Madde 10: tek kumanda)
      // senderParentId + seq eklenir; alıcı veli yalnızca kendi gönderdiği
      // komutu yok sayar, diğer velinin komutunu uygular. Sıra numarası ile
      // çakışan/eski komutlar istemcide elenir.
      if (room.parents.size > 1 && (msg.type === "POLICY_UPDATE" || msg.type === "COMMAND")) {
        room.commandSeq = (room.commandSeq || 0) + 1;
        const syncMsg = JSON.stringify({
          ...msg,
          senderParentId: this.deviceId,
          seq: room.commandSeq,
        });
        sendToAllParents(room, syncMsg, this);
      }
    }
  }

  detachFromRoom() {
    if (!this.familyCode || !this.role) return;
    const room = rooms.get(this.familyCode);
    if (!room) return;
    if (this.role === "PARENT" && this.deviceId && room.parents.get(this.deviceId) === this) {
      room.parents.delete(this.deviceId);
      const anyParentLeft = hasOnlineParent(room);
      for (const info of room.children.values()) {
        if (info.client && !info.client.closed) {
          info.client.sendText(JSON.stringify({ type: "PEER_STATUS", peerRole: "PARENT", online: anyParentLeft }));
        }
      }
      if (anyParentLeft) {
        sendToAllParents(room, buildParentListPayload(room));
      }
    } else if (this.role === "CHILD" && this.deviceId) {
      const entry = room.children.get(this.deviceId);
      if (entry && entry.client === this) {
        entry.client = null;
        entry.lastSeen = Date.now();
        if (hasOnlineParent(room)) {
          const anyOnline = Array.from(room.children.values()).some((c) => c.client && !c.client.closed);
          sendToAllParents(
            room,
            JSON.stringify({ type: "PEER_STATUS", peerRole: "CHILD", online: anyOnline, deviceId: this.deviceId })
          );
          sendToAllParents(room, buildDeviceListPayload(room));
        }
      }
    }
  }

  close() {
    if (this.closed) return;
    this.closed = true;
    this.detachFromRoom();
    try {
      this.socket.end();
    } catch {
      // ignore
    }
  }

  handleClose() {
    if (!this.closed) {
      this.closed = true;
      this.detachFromRoom();
    }
  }
}

function escapeHtml(str) {
  return String(str || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function renderInstallPage(query) {
  const code = escapeHtml(query.get("code") || "");
  const childName = escapeHtml(query.get("childName") || "Çocuk");
  const roleHint = escapeHtml(query.get("role") || "CHILD");
  const versionInfo = readVersionInfo();
  const apkAvailable = Boolean(findApkPath());
  const roleLabel = roleHint === "PARENT" ? "İkinci Veli Cihazı" : `${childName} Cihazı`;

  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>BilgePusula Kurulumu (v${escapeHtml(versionInfo.versionName)})</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #0b1f3a; color: #fff; margin: 0; padding: 20px; }
    .card { max-width: 440px; margin: 24px auto; background: #fff; color: #0f172a; border-radius: 20px; padding: 24px; box-shadow: 0 20px 40px rgba(0,0,0,0.25); }
    h1 { margin: 0 0 8px; font-size: 22px; color: #0b1f3a; }
    .code-box { background: #ecfeff; border: 2px dashed #0d9488; border-radius: 14px; padding: 14px; text-align: center; margin: 16px 0; }
    .code { font-size: 18px; font-weight: 800; word-break: break-all; color: #0b1f3a; }
    .btn { display: block; width: 100%; box-sizing: border-box; text-align: center; background: #0d9488; color: #fff; text-decoration: none; font-weight: 700; padding: 15px; border-radius: 12px; font-size: 16px; margin-top: 12px; }
    .note { font-size: 13px; color: #475569; line-height: 1.5; margin-top: 14px; }
    ol { padding-left: 18px; font-size: 13px; color: #334155; line-height: 1.6; }
  </style>
</head>
<body>
  <div class="card">
    <h1>🛡️ BilgePusula v${escapeHtml(versionInfo.versionName)}</h1>
    <p><strong>${roleLabel}</strong> kurulumu veya güncellemesi için hazır.</p>
    <div class="code-box">
      <div style="font-size:12px;color:#0d9488;font-weight:700;">AİLE KİMLİĞİ (UUID)</div>
      <div class="code">${code}</div>
    </div>
    ${
      apkAvailable
        ? `<a class="btn" href="/download/kalkanrehber.apk">⬇️ Uygulamayı İndir / Güncelle (APK)</a>`
        : `<p style="color:#dc2626;font-weight:700;">APK dosyası sunucu klasöründe bulunamadı.</p>`
    }
    <div class="note">
      <strong>Kurulum / Güncelleme Adımları:</strong>
      <ol>
        <li>Butona dokunup APK dosyasını indirin ve mevcut uygulamanın üzerine yükleyin (veriler korunur).</li>
        <li>İlk kurulumsa rolünüzü seçip karekodu okutun veya aile kimliğini girin.</li>
      </ol>
    </div>
  </div>
</body>
</html>`;
}

// Madde 15: Heartbeat sweep — 90 sn'den uzun süredir pong göndermeyen
// zombi soketleri kapatır ve çevrimiçi durumunu anında düzeltir.
function startHeartbeatSweep() {
  const interval = setInterval(() => {
    const now = Date.now();
    for (const room of rooms.values()) {
      for (const client of Array.from(room.parents.values())) {
        if (!client.closed && now - (client.lastPongMs || now) > 90000) {
          try { client.close(); } catch { /* yoksay */ }
        }
      }
      for (const info of Array.from(room.children.values())) {
        const c = info.client;
        if (c && !c.closed && now - (c.lastPongMs || now) > 90000) {
          try { c.close(); } catch { /* yoksay */ }
        }
      }
    }
  }, 30000);
  if (interval.unref) interval.unref();
  return interval;
}

function createServer() {
  const server = http.createServer((req, res) => {
    const parsedUrl = new URL(req.url, `http://${req.headers.host || "localhost"}`);

    if (parsedUrl.pathname === "/health") {
      const versionInfo = readVersionInfo();
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8" });
      res.end(
        JSON.stringify({
          status: "ok",
          service: "BilgePusula Relay Server v4",
          activeRooms: rooms.size,
          apkAvailable: Boolean(findApkPath()),
          ...versionInfo,
          latestVersion: versionInfo,
          timestamp: new Date().toISOString(),
        })
      );
      return;
    }

    if (parsedUrl.pathname === "/version" || parsedUrl.pathname === "/api/version") {
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8" });
      res.end(JSON.stringify(readVersionInfo()));
      return;
    }

    if (parsedUrl.pathname === "/install") {
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(renderInstallPage(parsedUrl.searchParams));
      return;
    }

    if (parsedUrl.pathname === "/download/kalkanrehber.apk") {
      const apkPath = findApkPath();
      if (!apkPath) {
        res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
        res.end("APK dosyasi bulunamadi.");
        return;
      }
      const stat = fs.statSync(apkPath);
      res.writeHead(200, {
        "Content-Type": "application/vnd.android.package-archive",
        "Content-Disposition": 'attachment; filename="KalkanRehber-Release.apk"',
        "Content-Length": stat.size,
      });
      fs.createReadStream(apkPath).pipe(res);
      return;
    }

    res.writeHead(200, { "Content-Type": "text/plain; charset=utf-8" });
    res.end(
      "BilgePusula Sunucusu v4 Calisiyor.\n" +
        "WebSocket: ws://<IP>:" + PORT + "\n" +
        "Surum Kontrol: http://<IP>:" + PORT + "/version\n" +
        "Karekod Kurulum Sayfasi: http://<IP>:" + PORT + "/install\n"
    );
  });

  server.on("upgrade", (req, socket) => {
    const key = req.headers["sec-websocket-key"];
    if (!key) {
      socket.destroy();
      return;
    }
    const acceptKey = createWsAcceptKey(key);
    const headers = [
      "HTTP/1.1 101 Switching Protocols",
      "Upgrade: websocket",
      "Connection: Upgrade",
      `Sec-WebSocket-Accept: ${acceptKey}`,
      "",
      "",
    ].join("\r\n");
    socket.write(headers);
    new WsClient(socket);
  });

  return server;
}

function getLocalIps() {
  const ips = [];
  const ifaces = os.networkInterfaces();
  for (const list of Object.values(ifaces)) {
    for (const info of list || []) {
      if (info.family === "IPv4" && !info.internal) {
        ips.push(info.address);
      }
    }
  }
  return ips;
}

if (require.main === module) {
  startHeartbeatSweep();
  const server = createServer();
  server.listen(PORT, HOST, () => {
    const ips = getLocalIps();
    console.log(`[BilgePusula v4] Sunucu baslatildi -> Port: ${PORT}`);
    for (const ip of ips) {
      console.log(`  - WebSocket: ws://${ip}:${PORT}`);
      console.log(`  - QR Kurulum: http://${ip}:${PORT}/install`);
    }
  });
}

module.exports = { createServer, rooms, startHeartbeatSweep };
