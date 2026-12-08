/**
 * KalkanRehber Relay Server v2
 * - Çoklu çocuk cihazı desteği (aynı çocuk profili için Telefon + Tablet vb. birden fazla cihaz).
 * - Karekod (QR) üzerinden APK indirme ve kurulum sayfası (/install & /download/kalkanrehber.apk).
 * - Veli aktivasyon kodu doğrulama ve cihaz hedefli komut/ses aktarımı.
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

function findApkPath() {
  for (const p of APK_CANDIDATES) {
    if (fs.existsSync(p)) return p;
  }
  return null;
}

const rooms = new Map();

function getOrCreateRoom(code) {
  let room = rooms.get(code);
  if (!room) {
    room = {
      parent: null,
      children: new Map(),
      pendingForParent: [],
      pendingForChild: new Map(),
    };
    rooms.set(code, room);
  }
  return room;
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
    this.childId = "child-1";
    this.deviceName = "Cihaz";
    this.activeVoiceTargetDeviceId = null;
    this.closed = false;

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
        const targetId = this.activeVoiceTargetDeviceId;
        if (targetId && room.children.has(targetId)) {
          const c = room.children.get(targetId).client;
          if (c) c.sendBinary(payload);
        } else {
          for (const info of room.children.values()) {
            if (info.client && !info.client.closed) {
              info.client.sendBinary(payload);
              break;
            }
          }
        }
      } else if (room.parent) {
        room.parent.sendBinary(payload);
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
      const code = String(msg.familyCode || "").replace(/[^0-9A-Za-z]/g, "").toUpperCase();
      const role = msg.role === "PARENT" ? "PARENT" : "CHILD";
      if (!code) {
        this.sendText(JSON.stringify({ type: "ERROR", message: "Geçersiz veli/aile kodu." }));
        return;
      }

      this.detachFromRoom();
      this.familyCode = code;
      this.role = role;
      this.deviceId = String(msg.deviceId || (role === "PARENT" ? "parent-1" : "child-dev-1"));
      this.childId = String(msg.childId || "child-1");
      this.deviceName = String(msg.deviceName || (role === "PARENT" ? "Veli Cihazı" : "Çocuk Cihazı"));

      const room = getOrCreateRoom(code);

      if (role === "PARENT") {
        if (room.parent && room.parent !== this) {
          room.parent.close();
        }
        room.parent = this;
        const anyChildOnline = Array.from(room.children.values()).some((c) => c.client && !c.client.closed);
        this.sendText(
          JSON.stringify({
            type: "REGISTERED",
            role,
            familyCode: code,
            peerOnline: anyChildOnline,
            activated: true,
          })
        );
        this.sendText(buildDeviceListPayload(room));

        for (const info of room.children.values()) {
          if (info.lastSnapshot) this.sendText(info.lastSnapshot);
          if (info.client && !info.client.closed) {
            info.client.sendText(JSON.stringify({ type: "PEER_STATUS", peerRole: "PARENT", online: true }));
          }
        }
        while (room.pendingForParent.length > 0) {
          this.sendText(room.pendingForParent.shift());
        }
      } else {
        const existing = room.children.get(this.deviceId);
        if (existing && existing.client && existing.client !== this) {
          existing.client.close();
        }
        room.children.set(this.deviceId, {
          client: this,
          childId: this.childId,
          deviceName: this.deviceName,
          lastSnapshot: existing ? existing.lastSnapshot : null,
          lastSeen: Date.now(),
        });

        this.sendText(
          JSON.stringify({
            type: "REGISTERED",
            role,
            familyCode: code,
            deviceId: this.deviceId,
            childId: this.childId,
            peerOnline: Boolean(room.parent),
            activated: true,
          })
        );

        const queue = room.pendingForChild.get(this.deviceId) || [];
        while (queue.length > 0) {
          this.sendText(queue.shift());
        }

        if (room.parent) {
          room.parent.sendText(JSON.stringify({ type: "PEER_STATUS", peerRole: "CHILD", online: true, deviceId: this.deviceId }));
          room.parent.sendText(buildDeviceListPayload(room));
        }
      }
      return;
    }

    if (msg.type === "PING") {
      this.sendText(JSON.stringify({ type: "PONG", ts: Date.now() }));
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
        if (msg.type === "CHILD_SNAPSHOT") {
          entry.lastSnapshot = enrichedRaw;
          entry.deviceName = msg.deviceName || entry.deviceName;
        }
      }

      if (room.parent) {
        room.parent.sendText(enrichedRaw);
      } else if (msg.type !== "CHILD_SNAPSHOT" && msg.type !== "LOCATION_UPDATE") {
        room.pendingForParent.push(enrichedRaw);
        if (room.pendingForParent.length > 150) room.pendingForParent.shift();
      }
    } else {
      const targetDeviceId = msg.targetDeviceId || "";
      if (msg.command === "VOICE_CALL_START") {
        this.activeVoiceTargetDeviceId = targetDeviceId || null;
      } else if (msg.command === "VOICE_CALL_STOP") {
        this.activeVoiceTargetDeviceId = null;
      }

      if (targetDeviceId && targetDeviceId !== "ALL") {
        const info = room.children.get(targetDeviceId);
        if (info && info.client && !info.client.closed) {
          info.client.sendText(raw);
        } else {
          if (!room.pendingForChild.has(targetDeviceId)) {
            room.pendingForChild.set(targetDeviceId, []);
          }
          const q = room.pendingForChild.get(targetDeviceId);
          q.push(raw);
          if (q.length > 50) q.shift();
        }
      } else {
        for (const [devId, info] of room.children.entries()) {
          if (info.client && !info.client.closed) {
            info.client.sendText(raw);
          } else {
            if (!room.pendingForChild.has(devId)) {
              room.pendingForChild.set(devId, []);
            }
            const q = room.pendingForChild.get(devId);
            q.push(raw);
            if (q.length > 50) q.shift();
          }
        }
      }
    }
  }

  detachFromRoom() {
    if (!this.familyCode || !this.role) return;
    const room = rooms.get(this.familyCode);
    if (!room) return;
    if (this.role === "PARENT" && room.parent === this) {
      room.parent = null;
      for (const info of room.children.values()) {
        if (info.client && !info.client.closed) {
          info.client.sendText(JSON.stringify({ type: "PEER_STATUS", peerRole: "PARENT", online: false }));
        }
      }
    } else if (this.role === "CHILD" && this.deviceId) {
      const entry = room.children.get(this.deviceId);
      if (entry && entry.client === this) {
        entry.client = null;
        entry.lastSeen = Date.now();
        if (room.parent) {
          const anyOnline = Array.from(room.children.values()).some((c) => c.client && !c.client.closed);
          room.parent.sendText(
            JSON.stringify({ type: "PEER_STATUS", peerRole: "CHILD", online: anyOnline, deviceId: this.deviceId })
          );
          room.parent.sendText(buildDeviceListPayload(room));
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
  const code = escapeHtml(query.get("code") || "482915");
  const childName = escapeHtml(query.get("childName") || "Çocuk");
  const childId = escapeHtml(query.get("childId") || "child-1");
  const apkAvailable = Boolean(findApkPath());

  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>KalkanRehber Çocuk Cihazı Kurulumu</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #0f2d52; color: #fff; margin: 0; padding: 20px; }
    .card { max-width: 440px; margin: 24px auto; background: #fff; color: #0f172a; border-radius: 20px; padding: 24px; box-shadow: 0 20px 40px rgba(0,0,0,0.25); }
    h1 { margin: 0 0 8px; font-size: 22px; color: #0f2d52; }
    .code-box { background: #ecfeff; border: 2px dashed #0d9488; border-radius: 14px; padding: 14px; text-align: center; margin: 16px 0; }
    .code { font-size: 30px; font-weight: 800; letter-spacing: 5px; color: #0f2d52; }
    .btn { display: block; width: 100%; box-sizing: border-box; text-align: center; background: #0d9488; color: #fff; text-decoration: none; font-weight: 700; padding: 15px; border-radius: 12px; font-size: 16px; margin-top: 12px; }
    .note { font-size: 13px; color: #475569; line-height: 1.5; margin-top: 14px; }
    ol { padding-left: 18px; font-size: 13px; color: #334155; line-height: 1.6; }
  </style>
</head>
<body>
  <div class="card">
    <h1>🛡️ KalkanRehber Kurulum</h1>
    <p><strong>${childName}</strong> (${childId}) cihazı için ebeveyn koruma kurulumu hazır.</p>
    <div class="code-box">
      <div style="font-size:12px;color:#0d9488;font-weight:700;">VELİ AKTİVASYON KODU</div>
      <div class="code">${code}</div>
    </div>
    ${
      apkAvailable
        ? `<a class="btn" href="/download/kalkanrehber.apk">⬇️ Uygulamayı İndir (APK)</a>`
        : `<p style="color:#dc2626;font-weight:700;">APK dosyası sunucu klasöründe bulunamadı.</p>`
    }
    <div class="note">
      <strong>Kurulum Adımları:</strong>
      <ol>
        <li>Yukarıdaki butona dokunup APK dosyasını indirin ve kurun.</li>
        <li>Uygulamayı açıp <strong>Çocuk Cihazı</strong>nı seçin ve <strong>${code}</strong> veli kodunu girin (veya QR kodu yeniden okutun).</li>
        <li>Açılan izin sihirbazında istenen tüm koruma izinlerini onaylayın.</li>
      </ol>
    </div>
  </div>
</body>
</html>`;
}

function createServer() {
  const server = http.createServer((req, res) => {
    const parsedUrl = new URL(req.url, `http://${req.headers.host || "localhost"}`);

    if (parsedUrl.pathname === "/health") {
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8" });
      res.end(
        JSON.stringify({
          status: "ok",
          service: "KalkanRehber Relay Server v2",
          activeRooms: rooms.size,
          apkAvailable: Boolean(findApkPath()),
          timestamp: new Date().toISOString(),
        })
      );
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
        "Content-Disposition": 'attachment; filename="KalkanRehber.apk"',
        "Content-Length": stat.size,
      });
      fs.createReadStream(apkPath).pipe(res);
      return;
    }

    res.writeHead(200, { "Content-Type": "text/plain; charset=utf-8" });
    res.end(
      "KalkanRehber Sunucusu Calisiyor.\n" +
        "WebSocket: ws://<IP>:" + PORT + "\n" +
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
  const server = createServer();
  server.listen(PORT, HOST, () => {
    const ips = getLocalIps();
    console.log(`[KalkanRehber v2] Sunucu baslatildi -> Port: ${PORT}`);
    for (const ip of ips) {
      console.log(`  - WebSocket: ws://${ip}:${PORT}`);
      console.log(`  - QR Kurulum: http://${ip}:${PORT}/install`);
    }
  });
}

module.exports = { createServer, rooms };
