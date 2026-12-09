/**
 * KalkanRehber Relay Server v2 automated end-to-end verification test.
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

async function run() {
  const server = createServer();
  await new Promise((res) => server.listen(0, "127.0.0.1", res));
  const port = server.address().port;

  try {
    const health = await httpGetText(`http://127.0.0.1:${port}/health`);
    assert.strictEqual(JSON.parse(health.body).status, "ok");

    const verResp = await httpGetText(`http://127.0.0.1:${port}/api/version`);
    assert.strictEqual(verResp.status, 200);
    assert(JSON.parse(verResp.body).versionCode >= 4);

    const installPage = await httpGetText(`http://127.0.0.1:${port}/install?code=482915&childName=Elif`);
    assert.strictEqual(installPage.status, 200);
    assert(installPage.body.includes("482915"));
    assert(installPage.body.includes("Elif"));

    const child1 = await connectTestWs(port);
    child1.sendJson({
      type: "REGISTER",
      role: "CHILD",
      familyCode: "482915",
      childId: "c-elif",
      deviceId: "dev-elif",
      deviceName: "Elif Telefon",
    });
    const r1 = await child1.nextMessage();
    assert.strictEqual(r1.data.type, "REGISTERED");

    const child2 = await connectTestWs(port);
    child2.sendJson({
      type: "REGISTER",
      role: "CHILD",
      familyCode: "482915",
      childId: "c-ahmet",
      deviceId: "dev-ahmet",
      deviceName: "Ahmet Tablet",
    });
    const r2 = await child2.nextMessage();
    assert.strictEqual(r2.data.type, "REGISTERED");

    // 2 eş zamanlı veli bağlanıyor
    const parent1 = await connectTestWs(port);
    parent1.sendJson({
      type: "REGISTER",
      role: "PARENT",
      familyCode: "482915",
      deviceId: "parent-a",
      deviceName: "Anne Telefonu",
    });
    const pr1 = await parent1.nextMessage();
    assert.strictEqual(pr1.data.type, "REGISTERED");
    assert.strictEqual(pr1.data.peerOnline, true);

    const devList = await parent1.nextMessage();
    assert.strictEqual(devList.data.type, "DEVICE_LIST");
    assert.strictEqual(devList.data.devices.length, 2);
    await parent1.nextMessage(); // PARENT_LIST

    const parent2 = await connectTestWs(port);
    parent2.sendJson({
      type: "REGISTER",
      role: "PARENT",
      familyCode: "482915",
      deviceId: "parent-b",
      deviceName: "Baba Telefonu",
    });
    const pr2 = await parent2.nextMessage();
    assert.strictEqual(pr2.data.type, "REGISTERED");
    assert.strictEqual(pr2.data.parentCount, 2);

    // İki veli farklı çocuklara bağımsız komut gönderebiliyor
    parent1.sendJson({
      type: "COMMAND",
      command: "LOCK_DEVICE",
      targetChildId: "c-elif",
      targetDeviceId: "ALL",
      reason: "Elif Mola",
    });
    parent2.sendJson({
      type: "COMMAND",
      command: "GRANT_REWARD",
      targetChildId: "c-ahmet",
      targetDeviceId: "ALL",
      stars: 10,
      bonusMinutes: 15,
    });

    // Çocuk 1 sadece Elif komutunu almalı (PEER_STATUS mesajlarını atla)
    let c1Cmd = null;
    for (let i = 0; i < 6; i++) {
      const m = await child1.nextMessage();
      if (m.data.type === "COMMAND") { c1Cmd = m.data; break; }
    }
    assert.strictEqual(c1Cmd.command, "LOCK_DEVICE");
    assert.strictEqual(c1Cmd.targetChildId, "c-elif");

    let c2Cmd = null;
    for (let i = 0; i < 6; i++) {
      const m = await child2.nextMessage();
      if (m.data.type === "COMMAND") { c2Cmd = m.data; break; }
    }
    assert.strictEqual(c2Cmd.command, "GRANT_REWARD");
    assert.strictEqual(c2Cmd.targetChildId, "c-ahmet");

    // Sesli çağrı hedef izolasyonu (sadece c-ahmet)
    parent2.sendJson({
      type: "COMMAND",
      command: "VOICE_CALL_START",
      targetChildId: "c-ahmet",
      targetDeviceId: "dev-ahmet",
    });
    const voiceStart = await child2.nextMessage();
    assert.strictEqual(voiceStart.data.command, "VOICE_CALL_START");

    const pcm = Buffer.from([10, 20, 30, 40]);
    parent2.sendBinary(pcm);
    const tabVoice = await child2.nextMessage();
    assert.strictEqual(tabVoice.kind, "binary");
    assert(tabVoice.data.equals(pcm));

    child1.close();
    child2.close();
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
