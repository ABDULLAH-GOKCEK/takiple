/**
 * KalkanRehber Relay Server v4 automated end-to-end verification test.
 */

const assert = require("assert");
const http = require("http");
const net = require("net");
const os = require("os");
const path = require("path");
const fs = require("fs");
const crypto = require("crypto");
const tempStoreFile = path.join(os.tmpdir(), `evlat_test_store_${Date.now()}.json`);
const tempShopierOrdersFile = path.join(os.tmpdir(), `evlat_test_shopier_${Date.now()}.json`);
process.env.LICENSE_STORE_FILE = tempStoreFile;
process.env.SHOPIER_ORDERS_FILE = tempShopierOrdersFile;
const { createServer, setReleaseAssetProbe } = require("./server");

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
              const waiter = (m) => {
                clearTimeout(t);
                res(m);
              };
              const t = setTimeout(() => {
                // Zaman aşımında kuyruktaki bayat waiter'ı kaldır (sonraki meşru mesajı kaptırmasın)
                const idx = waiters.indexOf(waiter);
                if (idx >= 0) waiters.splice(idx, 1);
                rej(new Error("Timeout waiting for WS message"));
              }, timeoutMs);
              waiters.push(waiter);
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

function httpPostJson(url, payload) {
  return new Promise((resolve, reject) => {
    const data = Buffer.from(JSON.stringify(payload), "utf8");
    const u = new URL(url);
    const req = http.request(
      {
        hostname: u.hostname,
        port: u.port,
        path: u.pathname + u.search,
        method: "POST",
        headers: { "Content-Type": "application/json", "Content-Length": data.length },
      },
      (res) => {
        let body = "";
        res.on("data", (d) => (body += d));
        res.on("end", () => resolve({ status: res.statusCode, body }));
      }
    );
    req.on("error", reject);
    req.write(data);
    req.end();
  });
}

async function waitForType(client, predicate, timeoutMs = 3000) {
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    const remaining = deadline - Date.now();
    if (remaining <= 0) throw new Error("Expected message not received (timeout)");
    const m = await client.nextMessage(remaining);
    if (predicate(m)) return m;
  }
}

async function run() {
  const server = createServer();
  setReleaseAssetProbe(async () => true);
  await new Promise((res) => server.listen(0, "127.0.0.1", res));
  const port = server.address().port;

  try {
    const familyUuid = "FAM-9B1DEB4D-3B7D-4BAD-9BDD";

    const health = await httpGetText(`http://127.0.0.1:${port}/health`);
    const healthJson = JSON.parse(health.body);
    assert.strictEqual(healthJson.status, "ok");
    assert(healthJson.versionCode >= 29);
    assert.strictEqual(healthJson.apkAvailable, true);

    const verResp = await httpGetText(`http://127.0.0.1:${port}/version`);
    assert.strictEqual(verResp.status, 200);
    const verJson = JSON.parse(verResp.body);
    assert(verJson.versionCode >= 36);
    assert.strictEqual(verJson.apkAvailable, true);
    assert(String(verJson.downloadUrl).startsWith("https://github.com/"));

    const verDotJson = await httpGetText(`http://127.0.0.1:${port}/version.json`);
    assert.strictEqual(verDotJson.status, 200);
    assert.strictEqual(JSON.parse(verDotJson.body).versionCode, verJson.versionCode);
    assert.strictEqual(JSON.parse(verDotJson.body).versionName, verJson.versionName);

    const installPage = await httpGetText(`http://127.0.0.1:${port}/install?code=${familyUuid}&childName=Elif`);
    assert.strictEqual(installPage.status, 200);
    assert(installPage.body.includes(familyUuid));
    assert(installPage.body.includes("/kilavuz"));

    const landingPage = await httpGetText(`http://127.0.0.1:${port}/`);
    assert.strictEqual(landingPage.status, 200);
    assert(landingPage.body.includes("/kilavuz"));
    assert(!landingPage.body.includes("Günün Ayeti"));
    assert(!landingPage.body.includes("Özlü Sözü"));
    assert(landingPage.body.includes("Cihaz Bazlı Tam İzolasyon") || landingPage.body.includes("Cihaz İzolasyonu"));
    assert(landingPage.body.includes("Sesli SOS"));
    assert(landingPage.body.includes("Ders Çalışma"));

    // Pre-announce Release kapisi: APK asset henuz 404 ise yeni versionCode (54) yayinlanmaz!
    setReleaseAssetProbe(async () => false);
    const pendingVerRes = await httpGetText(`http://127.0.0.1:${port}/version.json`);
    const pendingVerJson = JSON.parse(pendingVerRes.body);
    assert.strictEqual(pendingVerJson.buildPending, true);
    assert.strictEqual(pendingVerJson.versionCode, 53);
    setReleaseAssetProbe(async () => true);

    const guidePage = await httpGetText(`http://127.0.0.1:${port}/kilavuz`);
    assert.strictEqual(guidePage.status, 200);
    assert(guidePage.body.includes("01-apk-yukleme/video.mp4"));
    assert(guidePage.body.includes("07-odeme-ve-lisans/step4.png"));

    const privacyPage = await httpGetText(`http://127.0.0.1:${port}/privacy`);
    assert.strictEqual(privacyPage.status, 200);
    assert(privacyPage.body.includes("KVKK") && privacyPage.body.includes("AccessibilityService"));
    assert(landingPage.body.includes("/privacy"));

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

    // 2. cihaza (dev-tablet) özel deviceId ile bağımsız komut; sibling dev-phone'a asla sızmamalı
    parent1.sendJson({
      type: "COMMAND",
      command: "START_COUNTDOWN",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      minutes: 10,
    });
    const tabletCountdown = await waitForType(childTablet, (m) => m.data && m.data.command === "START_COUNTDOWN");
    assert.strictEqual(tabletCountdown.data.minutes, 10);
    let siblingPhoneLeak = null;
    try {
      siblingPhoneLeak = await waitForType(childPhone, (m) => m.data && m.data.command === "START_COUNTDOWN", 450);
    } catch {
      siblingPhoneLeak = null;
    }
    assert.strictEqual(siblingPhoneLeak, null, "Ayni cocugun diger cihazina (dev-phone) komut sizmamali");

    // 10 saniye icinde farkli veli ayni deviceId'ye komut gonderirse tum velilere cakisma uyarisi gider
    parent2.sendJson({
      type: "COMMAND",
      command: "UNLOCK_DEVICE",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      actorTitle: "Baba",
      updatedAt: Date.now() + 200,
    });
    const conflictOnP1 = await waitForType(parent1, (m) => m.data && m.data.type === "PARENT_COMMAND_CONFLICT");
    assert(conflictOnP1.data.conflictMessage.includes("Baba"));
    assert(conflictOnP1.data.conflictMessage.includes("Elif Tablet"));

    // SOS_VOICE_MESSAGE cocuktan geldiginde tum velilere iletilir (canli cagri acilmaz)
    childTablet.sendJson({
      type: "SOS_VOICE_MESSAGE",
      childId: "c-elif",
      deviceId: "dev-tablet",
      audioBase64: "UklGRg==",
      durationSeconds: 12,
      latitude: 41.01,
      longitude: 28.97,
      addressLabel: "Okul Önü",
    });
    const sosMsgP1 = await waitForType(parent1, (m) => m.data && m.data.type === "SOS_VOICE_MESSAGE");
    assert.strictEqual(sosMsgP1.data.durationSeconds, 12);
    assert.strictEqual(sosMsgP1.data.deviceId, "dev-tablet");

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

    // v3.3.0: Bileşik izolasyon — 2. çocuk (c-ahmet) + kendi cihazı (dev-ahmet-tablet)
    const childAhmetTablet = await connectTestWs(port);
    childAhmetTablet.sendJson({
      type: "REGISTER",
      role: "CHILD",
      familyCode: familyUuid,
      childId: "c-ahmet",
      deviceId: "dev-ahmet-tablet",
      deviceName: "Ahmet Tablet",
    });
    await waitForType(childAhmetTablet, (m) => m.data && m.data.type === "REGISTERED");

    // Yanlış childId + doğru deviceId -> komut HİÇBİR çocuğa iletilmemeli (sızıntı yok)
    parent1.sendJson({
      type: "COMMAND",
      command: "LOCK_DEVICE",
      targetChildId: "c-elif",
      targetDeviceId: "dev-ahmet-tablet",
      reason: "izolasyon testi",
    });
    let leaked = null;
    try { leaked = await waitForType(childAhmetTablet, (m) => m.data && m.data.type === "COMMAND", 700); } catch (e) { leaked = null; }
    assert.strictEqual(leaked, null, "Bilesik eslesme hatasi: yanlis cocugun cihazina komut gitti");

    // Doğru bileşik hedef -> yalnızca Ahmet tablete gider, Elif tablete gitmez
    parent1.sendJson({
      type: "COMMAND",
      command: "LOCK_DEVICE",
      targetChildId: "c-ahmet",
      targetDeviceId: "dev-ahmet-tablet",
      reason: "ahmet kilit",
    });
    await waitForType(childAhmetTablet, (m) => m.data && m.data.command === "LOCK_DEVICE");
    // Elif tablet kuyruğunda önceden kanıtlanmamış meşru mesajlar (örn. ADJUST_MINUTES) olabilir;
    // sızıntı yalnızca Ahmet'e kilit komutunun Elif'e ulaşmasıdır.
    let elifLeak = null;
    try {
      elifLeak = await waitForType(childTablet, (m) => m.data && m.data.command === "LOCK_DEVICE", 700);
    } catch (e) { elifLeak = null; }
    assert.strictEqual(elifLeak, null, "Komut yanlis cocugun cihazina sizdi");
    childAhmetTablet.close();

    // v3.6.0: Cocuk bazli ortak ekran suresi havuzu (telefon + tablet birlikte toplam kullanimi paylasir)
    const todayTr = new Date(Date.now() + 3 * 3600 * 1000).toISOString().slice(0, 10);
    childPhoneUpgraded.sendJson({
      type: "CHILD_SNAPSHOT",
      childId: "c-elif",
      deviceId: "dev-android-fixed-01",
      dateKey: todayTr,
      dailyLimitMinutes: 120,
      localUsedSecondsToday: 900,
      localEarnedBonusMinutes: 5,
    });
    await waitForType(childTablet, (m) => m.data && m.data.type === "CHILD_POOL_SYNC" && m.data.totalUsedSeconds === 900);

    childTablet.sendJson({
      type: "CHILD_SNAPSHOT",
      childId: "c-elif",
      deviceId: "dev-tablet",
      dateKey: todayTr,
      dailyLimitMinutes: 120,
      localUsedSecondsToday: 600,
      localEarnedBonusMinutes: 5,
    });
    const poolPhone = await waitForType(
      childPhoneUpgraded,
      (m) => m.data && m.data.type === "CHILD_POOL_SYNC" && m.data.totalUsedSeconds === 1500
    );
    assert.strictEqual(poolPhone.data.totalBonusMinutes, 25); // 15 ADJUST_MINUTES + 5 + 5

    // v3.8.0: Ortak profil gorseli (Base64) + Cift yonlu ebeveyn islem bildirimi + LWW
    const sampleAvatarData = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQAB";
    parent1.sendJson({
      type: "PROFILE_AVATAR_UPDATE",
      targetRole: "CHILD",
      targetChildId: "c-elif",
      emoji: "🦊",
      imageUri: sampleAvatarData,
      updatedAt: Date.now() + 1000,
    });
    const avSyncP2 = await waitForType(parent2, (m) => m.data && m.data.type === "PROFILE_AVATAR_SYNC" && m.data.targetChildId === "c-elif");
    assert.strictEqual(avSyncP2.data.imageUri, sampleAvatarData);
    const avSyncChild = await waitForType(childTablet, (m) => m.data && m.data.type === "PROFILE_AVATAR_SYNC" && m.data.targetChildId === "c-elif");
    assert.strictEqual(avSyncChild.data.emoji, "🦊");

    // Otomatik Uyku ve Okul Rutini: vC24 günlük rutin politikası çocuk ve diğer veliye iletilmeli
    const routineTs = Date.now() + 4000;
    parent1.sendJson({
      type: "POLICY_UPDATE",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      actorTitle: "Anne",
      updatedAt: routineTs,
      dailyRoutine: {
        bedtimeEnabled: true,
        weekdayBedStartHour: 22,
        weekdayBedStartMinute: 0,
        weekdayBedEndHour: 7,
        weekdayBedEndMinute: 0,
        weekendBedStartHour: 23,
        weekendBedStartMinute: 30,
        weekendBedEndHour: 8,
        weekendBedEndMinute: 30,
        schoolEnabled: true,
        weekdaySchoolStartHour: 8,
        weekdaySchoolStartMinute: 30,
        weekdaySchoolEndHour: 15,
        weekdaySchoolEndMinute: 30,
        updatedAt: routineTs,
      },
    });
    const routineChild = await waitForType(childTablet, (m) =>
      m.data && m.data.type === "POLICY_UPDATE" &&
      m.data.dailyRoutine && m.data.dailyRoutine.bedtimeEnabled === true &&
      m.data.dailyRoutine.schoolEnabled === true
    );
    assert.strictEqual(routineChild.data.dailyRoutine.weekdayBedStartHour, 22);
    assert.strictEqual(routineChild.data.dailyRoutine.weekdaySchoolStartHour, 8);
    const routineParent = await waitForType(parent2, (m) =>
      m.data && m.data.type === "POLICY_UPDATE" &&
      m.data.dailyRoutine && m.data.dailyRoutine.updatedAt === routineTs
    );
    assert.strictEqual(routineParent.data.actionSummary.includes("Anne"), true);

    // Ebeveyn islemi diger ebeveyne okunabilir actionSummary ve updatedAt ile gider
    const freshTs = Date.now() + 5000;
    parent1.sendJson({
      type: "COMMAND",
      command: "ADJUST_MINUTES",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      childName: "Elif",
      actorTitle: "Baba",
      deltaMinutes: 5,
      updatedAt: freshTs,
    });
    const noticeP2 = await waitForType(parent2, (m) => m.data && m.data.command === "ADJUST_MINUTES" && m.data.deltaMinutes === 5);
    assert(noticeP2.data.actionSummary.includes("Baba"));
    assert(noticeP2.data.actionSummary.includes("+5 dk"));
    assert(noticeP2.data.updatedAt >= freshTs);

    // Eski zaman damgali (stale) LWW komutu reddedilmeli
    parent2.sendJson({
      type: "COMMAND",
      command: "ADJUST_MINUTES",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      deltaMinutes: -99,
      updatedAt: freshTs - 2000,
    });
    let staleBroadcast = null;
    try {
      staleBroadcast = await waitForType(parent1, (m) => m.data && m.data.command === "ADJUST_MINUTES" && m.data.deltaMinutes === -99, 600);
    } catch (e) {
      staleBroadcast = null;
    }
    assert.strictEqual(staleBroadcast, null, "LWW eski zaman damgali islem reddedilmeliydi");

    // v3.8.2: Geriye donuk uyumlu eski UNLOCK / PIN_UNLOCK / LOCK komut tipleri desteklenmeli
    parent1.sendJson({
      type: "PIN_UNLOCK",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
    });
    const legacyUnlock = await waitForType(childTablet, (m) => m.data && m.data.command === "UNLOCK_DEVICE");
    assert.strictEqual(legacyUnlock.data.type, "COMMAND");

    parent1.sendJson({
      type: "COMMAND",
      command: "UNLOCK",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
    });
    const legacyCmdUnlock = await waitForType(parent2, (m) => m.data && m.data.command === "UNLOCK_DEVICE" && m.data.senderParentId === "parent-a");
    assert.strictEqual(legacyCmdUnlock.data.command, "UNLOCK_DEVICE");

    // v1.0.0: Akilli egitim yonlendirmesi, START_EDU_REDIRECT + 30 dk tamamlanma snapshot'i & Veli gorev onayi + coklu veli bildirimi
    parent1.sendJson({
      type: "COMMAND",
      command: "START_EDU_REDIRECT",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      childName: "Elif",
      actorTitle: "Anne",
      updatedAt: Date.now() + 8500,
    });
    const eduStartChild = await waitForType(childTablet, (m) => m.data && m.data.command === "START_EDU_REDIRECT");
    assert.strictEqual(eduStartChild.data.targetDeviceId, "dev-tablet");
    const eduStartP2 = await waitForType(parent2, (m) => m.data && m.data.command === "START_EDU_REDIRECT");
    assert(eduStartP2.data.actionSummary.includes("eğitim yönlendirmesini"));

    childTablet.sendJson({
      type: "PHYSICAL_TASK_REQUEST",
      childId: "c-elif",
      childName: "Elif",
      taskTitle: "Kitap okuma (en az 20 sayfa)",
    });
    const physReqP1 = await waitForType(parent1, (m) => m.data && m.data.type === "PHYSICAL_TASK_REQUEST" && m.data.childId === "c-elif");
    assert.strictEqual(physReqP1.data.taskTitle, "Kitap okuma (en az 20 sayfa)");

    const eduApproveTs = Date.now() + 9000;
    parent1.sendJson({
      type: "COMMAND",
      command: "APPROVE_EDU_TASK",
      targetChildId: "c-elif",
      targetDeviceId: "dev-tablet",
      childName: "Elif",
      actorTitle: "Anne",
      updatedAt: eduApproveTs,
    });
    const eduApprovedChild = await waitForType(childTablet, (m) => m.data && m.data.command === "APPROVE_EDU_TASK");
    assert.strictEqual(eduApprovedChild.data.targetDeviceId, "dev-tablet");
    const eduApprovedP2 = await waitForType(parent2, (m) => m.data && m.data.command === "APPROVE_EDU_TASK");
    assert(eduApprovedP2.data.actionSummary.includes("Anne"));
    assert(eduApprovedP2.data.actionSummary.includes("onaylayıp"));

    // 30 dakikalik (1800 sn) dijital egitim gorevi tamamlama snapshot'i her iki veliye de ulasmali
    childTablet.sendJson({
      type: "CHILD_SNAPSHOT",
      childId: "c-elif",
      deviceId: "dev-tablet",
      dateKey: todayTr,
      eduRedirectGateActive: false,
      eduRedirectProgressSeconds: 1800,
      eduRedirectCompletedDateKey: todayTr,
    });
    const snap30P2 = await waitForType(parent2, (m) => m.data && m.data.type === "CHILD_SNAPSHOT" && m.data.eduRedirectProgressSeconds === 1800);
    assert.strictEqual(snap30P2.data.eduRedirectGateActive, false);

    // v3.6.0: Veli uyari onay teyidi (ALERT_ACKNOWLEDGED) diger veliye iletilir
    parent1.sendJson({
      type: "ALERT_ACKNOWLEDGED",
      alertId: "al-1",
      alertTitle: "Riskli Konum",
    });
    const ackOnP2 = await waitForType(parent2, (m) => m.data && m.data.type === "ALERT_ACKNOWLEDGED");
    assert.strictEqual(ackOnP2.data.acknowledgedByTitle, "Anne");

    // v1.1.4: QR ile eslestirilen cocuk cihazinin REGISTER / DEVICE_LIST / REQUEST_SNAPSHOT ve yeniden baglanan veliye senkronizasyonu
    const qrChild = await connectTestWs(port);
    qrChild.sendJson({
      type: "REGISTER",
      familyId: "family-qr-114",
      deviceId: "child-qr-dev-1",
      childId: "child-qr-profile-1",
      childName: "Zeynep",
      gradeLevel: 6,
      role: "CHILD",
      deviceName: "Zeynep Tablet",
    });
    await waitForType(qrChild, (m) => m.data && m.data.type === "REGISTERED");
    await waitForType(qrChild, (m) => m.data && m.data.type === "REQUEST_SNAPSHOT");

    const qrParent = await connectTestWs(port);
    qrParent.sendJson({
      type: "REGISTER",
      familyCode: "family-qr-114",
      deviceId: "parent-qr-dev-1",
      role: "PARENT",
      parentTitle: "Anne",
      deviceName: "Anne Telefon",
    });
    await waitForType(qrParent, (m) => m.data && m.data.type === "REGISTERED");
    const listOnQrParent = await waitForType(qrParent, (m) => m.data && m.data.type === "DEVICE_LIST");
    const qrChildEntry = listOnQrParent.data.devices.find((c) => c.deviceId === "child-qr-dev-1");
    assert(qrChildEntry, "QR child device must appear in DEVICE_LIST");
    assert.strictEqual(qrChildEntry.childId, "child-qr-profile-1");
    assert.strictEqual(qrChildEntry.childName, "Zeynep");
    assert.strictEqual(qrChildEntry.gradeLevel, 6);

    qrChild.sendJson({
      type: "CHILD_SNAPSHOT",
      data: {
        childId: "child-qr-profile-1",
        childName: "Zeynep",
        gradeLevel: 6,
        deviceId: "child-qr-dev-1",
        deviceName: "Zeynep Tablet",
        remainingSeconds: 1800,
        dailyQuotaSeconds: 3600,
      },
    });
    const snapOnQrParent = await waitForType(
      qrParent,
      (m) => m.data && m.data.type === "CHILD_SNAPSHOT" && m.data.data && m.data.data.childId === "child-qr-profile-1"
    );
    assert.strictEqual(snapOnQrParent.data.data.childName, "Zeynep");

    // v1.1.6: 1. Veli manuel çocuk eklediğinde sonradan bağlanan 2. Veli odayı açınca CHILD_PROFILE_SYNC alır
    qrParent.sendJson({
      type: "CHILD_PROFILE_SYNC",
      childId: "manual-child-2",
      childName: "Ömer",
      gradeLevel: 4,
      securityLevel: "BALANCED",
    });
    const qrParent2 = await connectTestWs(port);
    qrParent2.sendJson({
      type: "REGISTER",
      familyCode: "family-qr-114",
      deviceId: "parent-qr-dev-2",
      role: "PARENT",
      parentTitle: "Baba",
      deviceName: "Baba Telefon",
    });
    await waitForType(qrParent2, (m) => m.data && m.data.type === "REGISTERED");
    const syncedManualChild = await waitForType(
      qrParent2,
      (m) => m.data && m.data.type === "CHILD_PROFILE_SYNC" && m.data.childId === "manual-child-2"
    );
    assert.strictEqual(syncedManualChild.data.childName, "Ömer");
    qrParent2.close();

    // v1.1.5: BROADCAST_UPDATE tüm bağlı cihazlara APP_UPDATE_AVAILABLE (apkAvailable: true) iletilir
    qrParent.sendJson({ type: "BROADCAST_UPDATE" });
    const updateOnChild = await waitForType(qrChild, (m) => m.data && m.data.type === "APP_UPDATE_AVAILABLE");
    assert.strictEqual(updateOnChild.data.apkAvailable, true);
    assert(String(updateOnChild.data.downloadUrl).startsWith("https://github.com/"));

    // v1.1.6: Tanıtım + APK indirme sayfası (GET /)
    const landing = await httpGetText(`http://127.0.0.1:${port}/`);
    assert.strictEqual(landing.status, 200);
    assert(landing.body.includes("/download/kalkanrehber.apk"));
    assert(landing.body.includes("EvlatGüvende"));

    // v1.1.6: Çekiliş tek kullanımlık kupon (1. ailede çalışır + FAMILY_LICENSE_SYNC gönderir, 2. ailede reddedilir)
    const adminKey = process.env.ADMIN_KEY || "evlat-admin-2026";
    const giftRes = await httpPostJson(`http://127.0.0.1:${port}/api/admin/generate-gift-batch`, {
      adminKey,
      plan: "GIFT_1Y",
      count: 1,
      maxUses: 1,
      note: "Çekiliş Kazananı",
    });
    assert.strictEqual(giftRes.status, 200);
    const giftJson = JSON.parse(giftRes.body);
    assert.strictEqual(giftJson.ok, true);
    const giftCode = giftJson.coupons[0].code;

    const redeem1 = await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: "family-qr-114",
      code: giftCode,
    });
    assert.strictEqual(redeem1.status, 200);
    assert.strictEqual(JSON.parse(redeem1.body).ok, true);
    const syncOnChildGift = await waitForType(qrChild, (m) => m.data && m.data.type === "FAMILY_LICENSE_SYNC");
    assert.strictEqual(syncOnChildGift.data.plan, "GIFT_1Y");

    const redeem2 = await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: "FAMILY-OTHER-999",
      code: giftCode,
    });
    assert.strictEqual(redeem2.status, 400);
    assert.strictEqual(JSON.parse(redeem2.body).ok, false);

    const payInfo = await httpGetText(`http://127.0.0.1:${port}/api/payment-info`);
    assert.strictEqual(payInfo.status, 200);
    const payInfoJson = JSON.parse(payInfo.body);
    assert.strictEqual(payInfoJson.plans.find((p) => p.id === "PRO_MONTHLY").priceTry, 25);
    assert.strictEqual(payInfoJson.plans.find((p) => p.id === "PRO_YEARLY").priceTry, 150);

    const checkoutPage = await httpGetText(`http://127.0.0.1:${port}/checkout`);
    assert.strictEqual(checkoutPage.status, 200);
    assert(checkoutPage.body.includes("Kredi / Banka Kartı"));
    assert(checkoutPage.body.includes('data-plan="PRO_MONTHLY"'));
    assert(checkoutPage.body.includes('data-plan="PRO_YEARLY"'));
    assert(checkoutPage.body.includes('data-plan="SCHOOL"'));
    assert(checkoutPage.body.includes("Shopier Siparişimden Kodumu Getir"));
    assert(checkoutPage.body.includes("₺25"));
    assert(checkoutPage.body.includes("₺150"));

    // v1.1.9: 7 Gün / 30 Gün / 365 Gün / Ömür Boyu hediye kodu üretimi ve doğrulaması
    const gift7Res = await httpPostJson(`http://127.0.0.1:${port}/api/admin/generate-gift-batch`, {
      adminKey,
      plan: "GIFT_7D",
      count: 1,
      note: "7 gunluk cekilis",
    });
    assert.strictEqual(gift7Res.status, 200);
    const gift7Code = JSON.parse(gift7Res.body).coupons[0].code;
    const redeem7 = await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: "family-qr-114",
      code: gift7Code,
    });
    assert.strictEqual(redeem7.status, 200);
    assert.strictEqual(JSON.parse(redeem7.body).plan, "GIFT_7D");
    await waitForType(qrChild, (m) => m.data && m.data.type === "FAMILY_LICENSE_SYNC" && m.data.plan === "GIFT_7D");

    const giftLifeRes = await httpPostJson(`http://127.0.0.1:${port}/api/admin/generate-gift-batch`, {
      adminKey,
      plan: "LIFETIME",
      count: 1,
      note: "Omur boyu VIP",
    });
    assert.strictEqual(giftLifeRes.status, 200);
    const giftLifeCode = JSON.parse(giftLifeRes.body).coupons[0].code;
    const redeemLife = await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: "family-qr-114",
      code: giftLifeCode,
    });
    assert.strictEqual(redeemLife.status, 200);
    assert.strictEqual(JSON.parse(redeemLife.body).plan, "LIFETIME");
    await waitForType(qrChild, (m) => m.data && m.data.type === "FAMILY_LICENSE_SYNC" && m.data.plan === "LIFETIME");

    // WhatsApp + POS link güncelleme testi (/admin/payment-config)
    const cfgSave = await httpPostJson(`http://127.0.0.1:${port}/api/admin/payment-config`, {
      adminKey,
      shopierMonthlyUrl: "https://www.shopier.com/test-aylik-25",
      whatsappPhone: "05551234567",
    });
    assert.strictEqual(cfgSave.status, 200);
    const cfgJson = JSON.parse(cfgSave.body);
    assert.strictEqual(cfgJson.paymentConfig.whatsappPhone, "905551234567");
    const checkoutAfterCfg = await httpGetText(`http://127.0.0.1:${port}/checkout?plan=PRO_MONTHLY`);
    assert(checkoutAfterCfg.body.includes("https://www.shopier.com/test-aylik-25"));
    assert(checkoutAfterCfg.body.includes("https://api.whatsapp.com/send?phone=905551234567&amp;text="));

    // v1.2.0: Shopier otomatik webhook (/api/shopier/webhook & /webhook/shopier) + /api/claim-order + admin listesi
    // Tum webhook yanitlari Shopier standardina uygun olarak HTTP 200 text/plain "success" donmelidir.
    const shpMonthly = await httpPostJson(`http://127.0.0.1:${port}/api/shopier/webhook`, {
      order_id: "SHP-25-TEST",
      email: "aylik@ornek.com",
      phone: "05550001122",
      price: "25.00",
      status: "success",
      note: "",
    });
    assert.strictEqual(shpMonthly.status, 200);
    assert.strictEqual(shpMonthly.body, "success");

    const shpYearly = await httpPostJson(`http://127.0.0.1:${port}/webhook/shopier`, {
      order_id: "SHP-150-TEST",
      email: "veli@example.com",
      phone: "05559998877",
      total_order_value: "150",
      status: "success",
      buyer_note: "Henuz indirmedim",
    });
    assert.strictEqual(shpYearly.status, 200);
    assert.strictEqual(shpYearly.body, "success");

    const claimByEmail = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, {
      query: "veli@example.com",
    });
    assert.strictEqual(claimByEmail.status, 200);
    const claimByEmailJson = JSON.parse(claimByEmail.body);
    assert.strictEqual(claimByEmailJson.plan, "PRO_YEARLY");
    const claimedCode = claimByEmailJson.code;
    assert(claimedCode.startsWith("EG-GIFT-"));

    const claimByOrderId = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, {
      query: "SHP-25-TEST",
    });
    assert.strictEqual(claimByOrderId.status, 200);
    const claimMonthlyJson = JSON.parse(claimByOrderId.body);
    assert.strictEqual(claimMonthlyJson.plan, "PRO_MONTHLY");
    assert(claimMonthlyJson.code.startsWith("EG-GIFT-"));

    const redeemShopierGift = await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: "family-qr-114",
      code: claimedCode,
    });
    assert.strictEqual(redeemShopierGift.status, 200);
    assert.strictEqual(JSON.parse(redeemShopierGift.body).plan, "PRO_YEARLY");
    await waitForType(qrChild, (m) => m.data && m.data.type === "FAMILY_LICENSE_SYNC" && m.data.plan === "PRO_YEARLY");

    // Tek kullanımlık EG-GIFT kodu başka ailede reddedilmeli
    const redeemShopierOther = await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: "FAM-OTHER-777",
      code: claimedCode,
    });
    assert.strictEqual(redeemShopierOther.status, 400);

    // 500 TL + aile kodu içeren nota doğrudan HMAC EG-SCHOOL-... üretimi
    const shpSchool = await httpPostJson(`http://127.0.0.1:${port}/api/shopier/webhook`, {
      order_id: "SHP-500-TEST",
      email: "okul@ornek.com",
      total_order_value: 500,
      note: "Aile kodum FAM-QR-114",
    });
    assert.strictEqual(shpSchool.status, 200);
    assert.strictEqual(shpSchool.body, "success");
    const claimSchool = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, { query: "SHP-500-TEST" });
    assert.strictEqual(claimSchool.status, 200);
    assert.strictEqual(JSON.parse(claimSchool.body).plan, "SCHOOL");
    assert(JSON.parse(claimSchool.body).code.startsWith("EG-SCHOOL-"));

    const adminShopierOrders = await httpPostJson(`http://127.0.0.1:${port}/api/admin/shopier-orders`, { adminKey });
    assert.strictEqual(adminShopierOrders.status, 200);
    assert(JSON.parse(adminShopierOrders.body).orders.length >= 3);

    // Shopier OSB (res Base64 + hash HMAC-SHA256) form-urlencoded doğrulama ve "success" düz metin yanıtı
    process.env.SHOPIER_OSB_USER = "test_osb_user";
    process.env.SHOPIER_OSB_KEY = "test_osb_secret_key";
    try {
      const osbPayloadJson = JSON.stringify({
        orderid: "OSB-991122",
        email: "osb@ornek.com",
        phone: "05554443322",
        price: "150.00",
        customernote: "",
        istatus: 1,
      });
      const osbResB64 = Buffer.from(osbPayloadJson, "utf8").toString("base64");
      const osbHash = crypto
        .createHmac("sha256", process.env.SHOPIER_OSB_KEY)
        .update(`${osbResB64}${process.env.SHOPIER_OSB_USER}`, "utf8")
        .digest("hex");

      const mismatchResB64 = Buffer.from(
        JSON.stringify({
          orderid: "OSB-MISMATCH-7788",
          email: "warn@ornek.com",
          price: "150.00",
          customernote: "",
        }),
        "utf8"
      ).toString("base64");
      const warnOsb = await new Promise((resolve, reject) => {
        const bodyStr = new URLSearchParams({ res: mismatchResB64, hash: "0".repeat(64) }).toString();
        const req = http.request(
          `http://127.0.0.1:${port}/api/shopier/webhook`,
          {
            method: "POST",
            headers: {
              "Content-Type": "application/x-www-form-urlencoded",
              "Content-Length": Buffer.byteLength(bodyStr),
            },
          },
          (res) => {
            let b = "";
            res.on("data", (d) => (b += d));
            res.on("end", () => resolve({ status: res.statusCode, body: b, contentType: res.headers["content-type"] }));
          }
        );
        req.on("error", reject);
        req.write(bodyStr);
        req.end();
      });
      // Base64 gecerli JSON cozuldugu icin imza uyusmasa da uyari loglayip siparisi islemeli (200 "success")
      assert.strictEqual(warnOsb.status, 200);
      assert.strictEqual(warnOsb.body, "success");
      assert(String(warnOsb.contentType).includes("text/plain"));
      const claimWarn = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, { query: "OSB-MISMATCH-7788" });
      assert.strictEqual(claimWarn.status, 200);
      assert.strictEqual(JSON.parse(claimWarn.body).plan, "PRO_YEARLY");

      const getProbe = await httpGetText(`http://127.0.0.1:${port}/api/shopier/webhook`);
      assert.strictEqual(getProbe.status, 200);
      assert.strictEqual(getProbe.body, "success");

      // res=e30=&hash=test ({} Bos Base64 test istegi) -> 200 text/plain "success" donmeli ve sahte siparis yazmamali
      const beforeProbeOrders = JSON.parse(
        (await httpPostJson(`http://127.0.0.1:${port}/api/admin/shopier-orders`, { adminKey })).body
      ).orders.length;
      const e30Probe = await new Promise((resolve, reject) => {
        const bodyStr = "res=e30=&hash=test";
        const req = http.request(
          `http://127.0.0.1:${port}/api/shopier/webhook`,
          {
            method: "POST",
            headers: {
              "Content-Type": "application/x-www-form-urlencoded",
              "Content-Length": Buffer.byteLength(bodyStr),
            },
          },
          (res) => {
            let b = "";
            res.on("data", (d) => (b += d));
            res.on("end", () => resolve({ status: res.statusCode, body: b, contentType: res.headers["content-type"] }));
          }
        );
        req.on("error", reject);
        req.write(bodyStr);
        req.end();
      });
      assert.strictEqual(e30Probe.status, 200);
      assert.strictEqual(e30Probe.body, "success");
      assert.strictEqual(e30Probe.contentType, "text/plain");
      const afterProbeOrders = JSON.parse(
        (await httpPostJson(`http://127.0.0.1:${port}/api/admin/shopier-orders`, { adminKey })).body
      ).orders.length;
      assert.strictEqual(afterProbeOrders, beforeProbeOrders);

      // Form-urlencoded (res olmadan) ve Shopier User-Agent testleri -> plain text "success" donmeli
      const formDirect = await new Promise((resolve, reject) => {
        const bodyStr = "order_id=OSB-FORM-99&email=form99@ornek.com&price=25&status=success";
        const req = http.request(
          `http://127.0.0.1:${port}/api/shopier/webhook`,
          {
            method: "POST",
            headers: {
              "Content-Type": "application/x-www-form-urlencoded",
              "Content-Length": Buffer.byteLength(bodyStr),
            },
          },
          (res) => {
            let b = "";
            res.on("data", (d) => (b += d));
            res.on("end", () => resolve({ status: res.statusCode, body: b, contentType: res.headers["content-type"] }));
          }
        );
        req.on("error", reject);
        req.write(bodyStr);
        req.end();
      });
      assert.strictEqual(formDirect.status, 200);
      assert.strictEqual(formDirect.body, "success");
      assert.strictEqual(formDirect.contentType, "text/plain");
      const claimForm99 = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, { query: "OSB-FORM-99" });
      assert.strictEqual(claimForm99.status, 200);
      assert.strictEqual(JSON.parse(claimForm99.body).plan, "PRO_MONTHLY");

      const okOsb = await new Promise((resolve, reject) => {
        const bodyStr = new URLSearchParams({ res: osbResB64, hash: osbHash }).toString();
        const req = http.request(
          `http://127.0.0.1:${port}/api/shopier/webhook`,
          {
            method: "POST",
            headers: {
              "Content-Type": "application/x-www-form-urlencoded",
              "Content-Length": Buffer.byteLength(bodyStr),
            },
          },
          (res) => {
            let b = "";
            res.on("data", (d) => (b += d));
            res.on("end", () => resolve({ status: res.statusCode, body: b, contentType: res.headers["content-type"] }));
          }
        );
        req.on("error", reject);
        req.write(bodyStr);
        req.end();
      });
      assert.strictEqual(okOsb.status, 200);
      assert.strictEqual(okOsb.body, "success");
      assert(String(okOsb.contentType).includes("text/plain"));

      const claimOsb = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, {
        query: "OSB-991122",
      });
      assert.strictEqual(claimOsb.status, 200);
      const claimOsbJson = JSON.parse(claimOsb.body);
      assert.strictEqual(claimOsbJson.plan, "PRO_YEARLY");
      assert(claimOsbJson.code.startsWith("EG-GIFT-"));

      // Alternatif imza sirasi (osbUser + res) + JSON OSB govdesi + buyername/buyersurname/currency/order_note + test ping
      const altJson = JSON.stringify({
        orderid: "OSB-ALT-3344",
        email: "altosb@ornek.com",
        buyername: "Ayse",
        buyersurname: "Demir",
        price: "25",
        currency: "0",
        order_note: "",
      });
      const altResB64 = Buffer.from(altJson, "utf8").toString("base64");
      const altHash = crypto
        .createHmac("sha256", process.env.SHOPIER_OSB_KEY)
        .update(`${process.env.SHOPIER_OSB_USER}${altResB64}`, "utf8")
        .digest("hex");
      const okAltOsb = await httpPostJson(`http://127.0.0.1:${port}/webhook/shopier`, {
        res: altResB64,
        hash: altHash,
      });
      assert.strictEqual(okAltOsb.status, 200);
      assert.strictEqual(okAltOsb.body, "success");

      const claimAlt = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, {
        query: "altosb@ornek.com",
      });
      assert.strictEqual(claimAlt.status, 200);
      assert.strictEqual(JSON.parse(claimAlt.body).plan, "PRO_MONTHLY");

      const testPing = await httpPostJson(`http://127.0.0.1:${port}/api/shopier/webhook`, { test: true });
      assert.strictEqual(testPing.status, 200);
      assert.strictEqual(testPing.body, "success");

      // multipart/form-data Shopier/Guzzle OSB istegi testi
      const mpB64 = Buffer.from(JSON.stringify({
        orderid: "OSB-MP-5566",
        email: "mp@ornek.com",
        price: "150",
        note: "",
      }), "utf8").toString("base64");
      const mpBoundary = "----ShopierBoundary7MA4YWxkTrZu0gW";
      const mpBody = [
        `--${mpBoundary}`,
        'Content-Disposition: form-data; name="res"',
        "",
        mpB64,
        `--${mpBoundary}`,
        'Content-Disposition: form-data; name="hash"',
        "",
        "test",
        `--${mpBoundary}--`,
        "",
      ].join("\r\n");
      const mpRes = await new Promise((resolve, reject) => {
        const req = http.request(
          `http://127.0.0.1:${port}/api/shopier/webhook`,
          {
            method: "POST",
            headers: {
              "Content-Type": `multipart/form-data; boundary=${mpBoundary}`,
              "Content-Length": Buffer.byteLength(mpBody),
            },
          },
          (res) => {
            let b = "";
            res.on("data", (d) => (b += d));
            res.on("end", () => resolve({ status: res.statusCode, body: b, contentType: res.headers["content-type"] }));
          }
        );
        req.on("error", reject);
        req.write(mpBody);
        req.end();
      });
      assert.strictEqual(mpRes.status, 200);
      assert.strictEqual(mpRes.body, "success");
      assert.strictEqual(mpRes.contentType, "text/plain");
      const claimMp = await httpPostJson(`http://127.0.0.1:${port}/api/claim-order`, { query: "OSB-MP-5566" });
      assert.strictEqual(claimMp.status, 200);
      assert.strictEqual(JSON.parse(claimMp.body).plan, "PRO_YEARLY");
    } finally {
      delete process.env.SHOPIER_OSB_USER;
      delete process.env.SHOPIER_OSB_KEY;
    }

    // v1.1.8: Kart ödeme talebi ve IBAN siparişi oluşturma + Admin onayı ile aile cihazlarını otomatik açma
    const cardOrdRes = await httpPostJson(`http://127.0.0.1:${port}/api/orders/create`, {
      familyCode: "family-qr-114",
      plan: "PRO_MONTHLY",
      senderName: "Kart Deneme",
      provider: "CARD",
    });
    assert.strictEqual(cardOrdRes.status, 200);
    assert.strictEqual(JSON.parse(cardOrdRes.body).order.amountTry, 25);
    assert.strictEqual(JSON.parse(cardOrdRes.body).order.provider, "CARD");

    const ordRes = await httpPostJson(`http://127.0.0.1:${port}/api/orders/create`, {
      familyCode: "family-qr-114",
      plan: "PRO_YEARLY",
      senderName: "Ahmet Yilmaz",
    });
    assert.strictEqual(ordRes.status, 200);
    assert.strictEqual(JSON.parse(ordRes.body).order.amountTry, 150);
    const ordId = JSON.parse(ordRes.body).order.orderId;
    const approveRes = await httpPostJson(`http://127.0.0.1:${port}/api/admin/approve-order`, {
      adminKey,
      orderId: ordId,
    });
    assert.strictEqual(approveRes.status, 200);
    const approveJson = JSON.parse(approveRes.body);
    assert.strictEqual(approveJson.order.status, "APPROVED");
    const syncAfterApprove = await waitForType(qrChild, (m) => m.data && m.data.type === "FAMILY_LICENSE_SYNC");
    assert.strictEqual(syncAfterApprove.data.plan, "PRO_YEARLY");

    // v1.2.2: Kumulatif lisans suresi ekleme testi (kalan gunler yanmaz, mevcut bitis uzerine eklenir)
    const cumFam = "FAM-CUM-122";
    const c1Res = await httpPostJson(`http://127.0.0.1:${port}/api/admin/generate-gift-batch`, {
      adminKey,
      plan: "GIFT_7D",
      count: 1,
      note: "Ilk 7 gun",
    });
    const c1Code = JSON.parse(c1Res.body).coupons[0].code;
    const rCum1 = JSON.parse((await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: cumFam,
      code: c1Code,
    })).body);
    assert.strictEqual(rCum1.ok, true);
    const firstExp = rCum1.expiresAtMs;
    assert(firstExp > Date.now());

    const c2Res = await httpPostJson(`http://127.0.0.1:${port}/api/admin/generate-gift-batch`, {
      adminKey,
      plan: "GIFT_1M",
      count: 1,
      note: "Uzerine +30 gun",
    });
    const c2Code = JSON.parse(c2Res.body).coupons[0].code;
    const rCum2 = JSON.parse((await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: cumFam,
      code: c2Code,
    })).body);
    assert.strictEqual(rCum2.ok, true);
    const expectedCumExp = firstExp + 30 * 24 * 60 * 60 * 1000;
    assert.strictEqual(rCum2.expiresAtMs, expectedCumExp);

    // Ayni kupon ayni aileye tekrar uygulanirsa cift ekleme yapmamali
    const rCum2Dup = JSON.parse((await httpPostJson(`http://127.0.0.1:${port}/api/license/redeem`, {
      familyCode: cumFam,
      code: c2Code,
    })).body);
    assert.strictEqual(rCum2Dup.ok, true);
    assert.strictEqual(rCum2Dup.expiresAtMs, expectedCumExp);

    // Kumulatif uzatma IBAN siparisi onayiyla da +365 gun eklemeli
    const cumOrdRes = JSON.parse((await httpPostJson(`http://127.0.0.1:${port}/api/orders/create`, {
      familyCode: cumFam,
      plan: "PRO_YEARLY",
      senderName: "Kumulatif Veli",
    })).body);
    const cumAppRes = JSON.parse((await httpPostJson(`http://127.0.0.1:${port}/api/admin/approve-order`, {
      adminKey,
      orderId: cumOrdRes.order.orderId,
    })).body);
    assert.strictEqual(cumAppRes.ok, true);
    assert.strictEqual(cumAppRes.expiresAtMs, expectedCumExp + 365 * 24 * 60 * 60 * 1000);

    // Shopier / PayTR form-urlencoded webhook testi + admin status sayfası
    const formWebhookRes = await new Promise((resolve, reject) => {
      const formBody = "status=paid&provider=SHOPIER&plan=PRO_MONTHLY&custom_note=Siparis+Aile+FAM-QR-114";
      const req = http.request(
        `http://127.0.0.1:${port}/api/payments/webhook`,
        {
          method: "POST",
          headers: {
            "Content-Type": "application/x-www-form-urlencoded",
            "Content-Length": Buffer.byteLength(formBody),
          },
        },
        (res) => {
          let b = "";
          res.on("data", (d) => (b += d));
          res.on("end", () => resolve({ status: res.statusCode, body: b }));
        }
      );
      req.on("error", reject);
      req.write(formBody);
      req.end();
    });
    assert.strictEqual(formWebhookRes.status, 200);
    assert.strictEqual(JSON.parse(formWebhookRes.body).plan, "PRO_MONTHLY");
    const adminHtml = await httpGetText(`http://127.0.0.1:${port}/admin/license`);
    assert.strictEqual(adminHtml.status, 200);
    assert(adminHtml.body.includes("PAYMENT_IBAN"));

    // v1.2.3: Veli egitim gorevi (POLICY_UPDATE) kaydi sunucuda tutulur ve sonradan baglanan cocuk cihazina otomatik iletilir
    const eduFam = "FAM-EDU-123";
    const eduParent = await connectTestWs(port);
    eduParent.sendJson({
      type: "REGISTER",
      role: "PARENT",
      familyCode: eduFam,
      deviceId: "p-edu-1",
      deviceName: "Veli Tel",
      parentTitle: "Anne",
    });
    await waitForType(eduParent, (m) => m.data && m.data.type === "REGISTERED");
    eduParent.sendJson({
      type: "POLICY_UPDATE",
      targetChildId: "child-edu-1",
      targetDeviceId: "",
      dailyLimitMinutes: 90,
      weeklyGrid: {
        updatedAt: Date.now(),
        rooms: [
          { d: 1, i: 0, a: "HOMEWORK_TIME", sh: 21, sm: 0, eh: 21, em: 30 },
          { d: 1, i: 1, a: "SLEEP_TIME", sh: 22, sm: 0, eh: 7, em: 30 },
        ],
        activityPermissions: [
          { activity: "HOMEWORK_TIME", pkgs: ["tr.gov.meb.mebi"], domains: ["eba.gov.tr"] },
        ],
      },
      educationTask: {
        enabled: true,
        entertainmentThresholdMinutes: 30,
        requiredEduMinutes: 30,
        selectedPlatformIds: ["mebi", "eba"],
        customEduUrl: "https://derslig.com",
        physicalTaskEnabled: true,
        physicalTaskTitle: "Kitap okuma",
      },
      updatedAt: Date.now(),
    });
    await new Promise((r) => setTimeout(r, 120));
    const eduChild = await connectTestWs(port);
    eduChild.sendJson({
      type: "REGISTER",
      role: "CHILD",
      familyCode: eduFam,
      deviceId: "c-edu-dev-1",
      childId: "child-edu-1",
      childName: "Deniz",
      deviceName: "Deniz Tablet",
    });
    await waitForType(eduChild, (m) => m.data && m.data.type === "REGISTERED");
    const replayedPolicy = await waitForType(eduChild, (m) => m.data && m.data.type === "POLICY_UPDATE");
    assert.strictEqual(replayedPolicy.data.targetChildId, "child-edu-1");
    assert.strictEqual(replayedPolicy.data.educationTask.customEduUrl, "https://derslig.com");
    assert.strictEqual(replayedPolicy.data.educationTask.physicalTaskTitle, "Kitap okuma");
    assert(replayedPolicy.data.weeklyGrid && Array.isArray(replayedPolicy.data.weeklyGrid.rooms), "10-room weeklyGrid must sync in POLICY_UPDATE");
    assert.strictEqual(replayedPolicy.data.weeklyGrid.rooms[0].a, "HOMEWORK_TIME");
    assert.strictEqual(replayedPolicy.data.weeklyGrid.rooms[1].sh, 22);
    eduParent.close();
    eduChild.close();

    const verJsonRes100 = await httpGetText(`http://127.0.0.1:${port}/version.json`);
    assert.strictEqual(verJsonRes100.status, 200);
    const verJson100 = JSON.parse(verJsonRes100.body);
    assert.strictEqual(verJson100.versionCode, 54);
    assert.strictEqual(verJson100.versionName, "1.2.4");
    assert(String(verJson100.downloadUrl).includes("EvlatGuvende-b54.apk"));
    setReleaseAssetProbe(null);

    qrParent.close();
    qrChild.close();
    childPhoneUpgraded.close();
    childTablet.close();
    parent1.close();
    parent2.close();
    console.log("ALL MULTI-DEVICE SERVER TESTS PASSED");
  } finally {
    try { fs.unlinkSync(tempStoreFile); } catch {}
    try { fs.unlinkSync(tempShopierOrdersFile); } catch {}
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
