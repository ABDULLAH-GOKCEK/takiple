/**
 * KalkanRehber Relay Server v4 automated end-to-end verification test.
 */

const assert = require("assert");
const http = require("http");
const net = require("net");
const crypto = require("crypto");
const { createServer } = require("./server");

function encodeClientFrame(opcode, payloadBuf) {
  const payload = Buffer.isBuffer(payloadBuf) ? payloadBuf : Buffer.from(payloadBuf, "utf8");
  const mask = crypto.randomBytes(4);
  const len = payload.length;
  let header;
  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x80 | opcode;
    header[1] = 0x80 | len;
  } else {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode;
    header[1] = 0x80 | 126;
    header.writeUInt16BE(len, 2);
  }
  const masked = Buffer.alloc(len);
  for (let i = 0; i < len; i++) {
    masked[i] = payload[i] ^ mask[i % 4];
  }
  return Buffer.concat([header, mask, masked]);
}

function connectTestWs(port) {
  return new Promise((resolve, reject) => {
    const socket = net.createConnection({ port, host: "127.0.0.1" }, () => {
      const key = crypto.randomBytes(16).toString("base64");
      socket.write(
        [
          "GET / HTTP/1.1",
          `Host: 127.0.0.1:${port}`,
          "Upgrade: websocket",
          "Connection: Upgrade",
          `Sec-WebSocket-Key: ${key}`,
          "Sec-WebSocket-Version: 13",
          "",
          "",
        ].join("\r\n")
      );
    });

    let upgraded = false;
    let buf = Buffer.alloc(0);
    const messages = [];
    const waiters = [];

    function pushMsg(msg) {
      if (waiters.length > 0) {
        waiters.shift()(msg);
      } else {
        messages.push(msg);
      }
    }

    socket.on("data", (chunk) => {
      buf = Buffer.concat([buf, chunk]);
      if (!upgraded) {
        const idx = buf.indexOf("\r\n\r\n");
        if (idx === -1) return;
        const head = buf.subarray(0, idx).toString("utf8");
        assert(head.includes("101 Switching Protocols"));
        upgraded = true;
        buf = buf.subarray(idx + 4);
        resolve({
          sendJson(obj) {
            socket.write(encodeClientFrame(0x1, JSON.stringify(obj)));
          },
          sendBinary(b) {
            socket.write(encodeClientFrame(0x2, b));
          },
          nextMessage(timeoutMs = 2000) {
            if (messages.length > 0) return Promise.resolve(messages.shift());
            return new Promise((res, rej) => {
              const t = setTimeout(() => rej(new Error("Timeout waiting for WS message")), timeoutMs);
              waiters.push((m) => {
                clearTimeout(t);
                res(m);
              });
            });
          },
          close() {
            socket.destroy();
          },
        });
      }

      while (buf.length >= 2) {
        const op = buf[0] & 0x0f;
        let len = buf[1] & 0x7f;
        let cur = 2;
        if (len === 126) {
          if (buf.length < 4) break;
          len = buf.readUInt16BE(2);
          cur = 4;
        }
        if (buf.length < cur + len) break;
        const payload = buf.subarray(cur, cur + len);
        buf = buf.subarray(cur + len);
        if (op === 0x1) {
          pushMsg({ kind: "text", data: JSON.parse(payload.toString("utf8")) });
        } else if (op === 0x2) {
          pushMsg({ kind: "binary", data: Buffer.from(payload) });
        }
      }
    });

    socket.on("error", reject);
  });
}

function httpGetText(url) {
  return new Promise((resolve, reject) => {
    http.get(url, (res) => {
      let body = "";
      res.on("data", (d) => (body += d));
      res.on("end", () => resolve({ status: res.statusCode, body }));
    }).on("error", reject);
  });
}

async function waitForType(client, predicate) {
  for (let i = 0; i < 12; i++) {
    const m = await client.nextMessage();
    if (predicate(m)) return m;
  }
  throw new Error("Expected message not received");
}

async function run() {
  const server = createServer();
  await new Promise((res) => server.listen(0, "127.0.0.1", res));
  const port = server.address().port;

  try {
    const familyUuid = "FAM-9B1DEB4D-3B7D-4BAD-9BDD";

    const health = await httpGetText(`http://127.0.0.1:${port}/health`);
    const healthJson = JSON.parse(health.body);
    assert.strictEqual(healthJson.status, "ok");
    assert(healthJson.versionCode >= 5);

    const verResp = await httpGetText(`http://127.0.0.1:${port}/version`);
    assert.strictEqual(verResp.status, 200);
    assert(JSON.parse(verResp.body).versionCode >= 5);

    const installPage = await httpGetText(`http://127.0.0.1:${port}/install?code=${familyUuid}&childName=Elif`);
    assert.strictEqual(installPage.status, 200);
    assert(installPage.body.includes(familyUuid));

    // Aynı çocuk için 2 ayrı cihaz (dev-phone, dev-tablet)
    const childPhone = await connectTestWs(port);
    childPhone.sendJson({
      type: "REGISTER",
      role: "CHILD",
      familyCode: familyUuid,
      childId: "c-elif",
      deviceId: "dev-phone",
      deviceName: "Elif Telefon",
    });
    await waitForType(childPhone, (m) => m.data && m.data.type === "REGISTERED");

    const childTablet = await connectTestWs(port);
    childTablet.sendJson({
      type: "REGISTER",
      role: "CHILD",
      familyCode: familyUuid,
      childId: "c-elif",
      deviceId: "dev-tablet",
      deviceName: "Elif Tablet",
    });
    await waitForType(childTablet, (m) => m.data && m.data.type === "REGISTERED");

    // 2 eş zamanlı veli (Anne + Baba)
    const parent1 = await connectTestWs(port);
    parent1.sendJson({
      type: "REGISTER",
      role: "PARENT",
      familyCode: familyUuid,
      deviceId: "parent-a",
      deviceName: "Anne Tel",
      parentTitle: "Anne",
      contactIdentity: "anne@ornek.com",
    });
    const pr1 = await waitForType(parent1, (m) => m.data && m.data.type === "REGISTERED");
    assert.strictEqual(pr1.data.peerOnline, true);

    const parent2 = await connectTestWs(port);
    parent2.sendJson({
      type: "REGISTER",
      role: "PARENT",
      familyCode: familyUuid,
      deviceId: "parent-b",
      deviceName: "Baba Tel",
      parentTitle: "Baba",
      contactIdentity: "+905551112233",
    });
    const pr2 = await waitForType(parent2, (m) => m.data && m.data.type === "REGISTERED");
    assert.strictEqual(pr2.data.parentCount, 2);

    // 2. cihaza (dev-tablet) özel deviceId ile bağımsız komut
    parent1.sendJson({
      type: "COMMAND",
      command: "START_COUNTDOWN",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      minutes: 10,
    });
    const tabletCountdown = await waitForType(childTablet, (m) => m.data && m.data.command === "START_COUNTDOWN");
    assert.strictEqual(tabletCountdown.data.minutes, 10);

    // Ebeveynler arası sohbet & konum senkronu
    parent1.sendJson({
      type: "PARENT_CHAT",
      text: "Elif ödevini bitirdi, 15 dk ekledim.",
    });
    const p2Chat = await waitForType(parent2, (m) => m.data && m.data.type === "PARENT_CHAT");
    assert.strictEqual(p2Chat.data.senderTitle, "Anne");

    parent2.sendJson({
      type: "PARENT_LOCATION",
      lat: 41.02,
      lon: 29.01,
      addressLabel: "Kadıköy",
    });
    const p1Loc = await waitForType(parent1, (m) => m.data && m.data.type === "PARENT_LOCATION");
    assert.strictEqual(p1Loc.data.addressLabel, "Kadıköy");

    // Korumayı uzaktan pasif/aktif yapma komutu dev-phone'a özel
    parent2.sendJson({
      type: "COMMAND",
      command: "SET_PROTECTION_ACTIVE",
      targetChildId: "c-elif",
      targetDeviceId: "dev-phone",
      active: false,
    });
    const p1Off = await waitForType(childPhone, (m) => m.data && m.data.command === "SET_PROTECTION_ACTIVE");
    assert.strictEqual(p1Off.data.active, false);

    // Sesli binary yönlendirme (sadece dev-tablet)
    parent1.sendJson({
      type: "COMMAND",
      command: "VOICE_CALL_START",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
    });
    await waitForType(childTablet, (m) => m.data && m.data.command === "VOICE_CALL_START");
    const pcm = Buffer.from([10, 20, 30, 40]);
    parent1.sendBinary(pcm);
    const tabVoice = await waitForType(childTablet, (m) => m.kind === "binary");
    assert(tabVoice.data.equals(pcm));

    // Kalıcı cihaz ID'ye geçişte (APK güncellemesi sonrası) eski offline cihaz kaydının üzerine yazılır (mükerrer oluşmaz)
    childPhone.close();
    await new Promise((r) => setTimeout(r, 80));
    const childPhoneUpgraded = await connectTestWs(port);
    childPhoneUpgraded.sendJson({
      type: "REGISTER",
      role: "CHILD",
      familyCode: familyUuid,
      childId: "c-elif",
      deviceId: "dev-android-fixed-01",
      deviceName: "Elif Telefon",
    });
    await waitForType(childPhoneUpgraded, (m) => m.data && m.data.type === "REGISTERED");
    const devListMsg = await waitForType(
      parent1,
      (m) => m.data && m.data.type === "DEVICE_LIST" && m.data.devices.some((d) => d.deviceId === "dev-android-fixed-01")
    );
    const phoneEntries = devListMsg.data.devices.filter((d) => d.deviceName === "Elif Telefon");
    assert.strictEqual(phoneEntries.length, 1);
    assert.strictEqual(phoneEntries[0].deviceId, "dev-android-fixed-01");

    // Veli müdahalesiyle kalıcı serbest mod (SET_MANUAL_UNLOCK) senkronu
    parent1.sendJson({
      type: "COMMAND",
      command: "SET_MANUAL_UNLOCK",
      targetChildId: "c-elif",
      targetDeviceId: "dev-android-fixed-01",
      unlocked: true,
    });
    const manualOnChild = await waitForType(childPhoneUpgraded, (m) => m.data && m.data.command === "SET_MANUAL_UNLOCK");
    assert.strictEqual(manualOnChild.data.unlocked, true);

    // v3.2.0 Madde 10: Tek kumanda senkronu — parent1 komutu parent2'ye seq ile yansır
    parent1.sendJson({
      type: "COMMAND",
      command: "ADJUST_MINUTES",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      deltaMinutes: 15,
    });
    const p2Sync = await waitForType(parent2, (m) => m.data && m.data.command === "ADJUST_MINUTES");
    assert.strictEqual(p2Sync.data.senderParentId, "parent-a");
    assert(typeof p2Sync.data.seq === "number" && p2Sync.data.seq > 0);

    // v3.2.0 Madde 15: PING/PONG heartbeat
    parent2.sendJson({ type: "PING" });
    const pong = await waitForType(parent2, (m) => m.data && m.data.type === "PONG");
    assert(typeof pong.data.ts === "number");

    // v3.2.0 Madde 14: Veliler arası ses (PARENT_VOICE) yönlendirmesi
    parent1.sendJson({ type: "PARENT_VOICE", action: "START" });
    const pv = await waitForType(parent2, (m) => m.data && m.data.type === "PARENT_VOICE" && m.data.action === "START");
    assert.strictEqual(pv.data.senderParentId, "parent-a");

    childPhoneUpgraded.close();
    childTablet.close();
    parent1.close();
    parent2.close();
    console.log("ALL MULTI-DEVICE SERVER TESTS PASSED");
  } finally {
    http.globalAgent.destroy();
    if (typeof server.closeAllConnections === "function") {
      server.closeAllConnections();
    }
    server.close();
  }
}

run().catch((err) => {
  console.error(err);
  process.exit(1);
});
