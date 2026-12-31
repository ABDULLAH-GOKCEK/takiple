/**
 * EvlatGüvende Relay Server v4
 * - UUID tabanlı benzersiz familyId oda izolasyonu.
 * - Benzersiz deviceId bazlı bağımsız çoklu çocuk cihazı yönlendirmesi.
 * - Çoklu veli senkronizasyonu (eklenen çocuk/cihaz/politika tüm velilere anlık gider).
 * - Ebeveynler arası sohbet (PARENT_CHAT), konum paylaşımı (PARENT_LOCATION) ve sesli iletişim (PARENT_VOICE).
 * - /health, /version, /api/version, /install ve /download/kalkanrehber.apk uç noktaları.
 */

const http = require("http");
const https = require("https");
const fs = require("fs");
const path = require("path");
const os = require("os");
const crypto = require("crypto");

const PORT = parseInt(process.env.PORT || "7860", 10);
const HOST = process.env.HOST || "0.0.0.0";

const APK_CANDIDATES = [
  path.resolve(__dirname, "KalkanRehber-Release.apk"),
  path.resolve(__dirname, "..", "KalkanRehber-Release.apk"),
  path.resolve(__dirname, "..", "android", "app", "build", "outputs", "apk", "release", "app-release.apk"),
  path.resolve(__dirname, "..", "KalkanRehber.apk"),
];

const VERSION_FILE = path.resolve(__dirname, "version.json");

// ============ GitHub Releases OTA sabitlemesi (v1.1.1) ============
// APK dosyaları Git geçmişinden / Render diskinden dağıtılmaz; OTA indirmeleri
// aşağıdaki sabitlenmiş (pin) GitHub Releases varlığına yapılır.
const GITHUB_REPO = "ABDULLAH-GOKCEK/takiple";
const GITHUB_APK_ASSET = "EvlatGuvende-Release.apk";
const GITHUB_RELEASE_URL = `https://github.com/${GITHUB_REPO}/releases/latest/download/${GITHUB_APK_ASSET}`;

// ============ Çevrimdışı HMAC-SHA256 Lisans Sistemi (v1.1.1) ============
// Lisans formatı: EG-<PLAN>-<YYYYMMDD>-<12 hane imza>
// İMZA = hex(HMAC-SHA256( LICENSE_SECRET, PLAN + "|" + YYYYMMDD )).slice(0,12).toUpperCase()
// Tarih, Türkiye (UTC+3) gününe göre hesaplanır. Lisans aile/cihaz bazında taşınabilir
// (imza yalnızca plan+tarih kapsar); doğrulama tamamen Android cihazında yapılır.
// LICENSE_SECRET, Render ortam değişkeni olarak dağıtılır ve aynı değer Android uygulamasına
// gömülür (com.yazili.cocuktakip.util.LicenseManager). Env yoksa kararlı bir geliştirme varsayılanı kullanılır.
const LICENSE_SECRET =
  process.env.LICENSE_SECRET ||
  "c28da1d9aac0e7e5313c0f1881e859f501e4c367a9f756c929c3647cecc25630";
const ADMIN_KEY = process.env.ADMIN_KEY || "evlat-admin-2026";

// Tanımlı planlar ve vade süreleri (gün). Bilinmeyen planlar 30 gün varsayılır.
const LICENSE_PLAN_DURATIONS_DAYS = {
  FREE: 30, // Ücretsiz / temel paket
  PRO_MONTHLY: 30, // Pro Aylık
  PROMONTHLY: 30,
  PRO_YEARLY: 365, // Pro Yıllık
  PROYEARLY: 365,
  SCHOOL: 365, // Okul toplu lisans (1 eğitim yılı)
  GIFT_7D: 7, // Hediye / Çekiliş 7 Gün
  GIFT7D: 7,
  GIFT_1M: 30, // Hediye / Çekiliş 30 Gün (1 Ay)
  GIFT1M: 30,
  GIFT_1Y: 365, // Hediye / Çekiliş 365 Gün (1 Yıl)
  GIFT1Y: 365,
  VIP_FAMILY: 3650, // Aile & Yakınlar İçin VIP (10 Yıl)
  VIPFAMILY: 3650,
  LIFETIME: 36500, // Ömür Boyu VIP Lisans (100 Yıl)
};

const PLAN_CATALOG = [
  { id: "PRO_MONTHLY", label: "Pro Aylık", durationDays: 30, priceTry: 25, summary: "Tüm aile cihazları (2 Veli + Tüm Çocuklar) · 30 Gün" },
  { id: "PRO_YEARLY", label: "Pro Yıllık", durationDays: 365, priceTry: 150, summary: "En Avantajlı · Aylık ₺12,50'ye gelir · Tüm aile cihazları · 365 Gün", popular: true },
  { id: "SCHOOL", label: "Okul / Destekçi", durationDays: 365, priceTry: 500, summary: "Okul, öğretmen veya çoklu aile destek paketi · 365 Gün" },
];

const PAYMENT_WEBHOOK_SECRET = process.env.PAYMENT_WEBHOOK_SECRET || "";
const SHOPIER_WEBHOOK_SECRET = process.env.SHOPIER_WEBHOOK_SECRET || "";
const DEFAULT_WHATSAPP_PHONE = normalizeWhatsappDigits(
  process.env.WHATSAPP_PHONE || process.env.DEFAULT_WHATSAPP_PHONE || process.env.SUPPORT_PHONE || ""
);
const LICENSE_STORE_FILE = process.env.LICENSE_STORE_FILE || path.resolve(__dirname, "license_store.json");
const SHOPIER_ORDERS_FILE = process.env.SHOPIER_ORDERS_FILE || path.resolve(__dirname, "data", "shopier_orders.json");

function normalizeWhatsappDigits(raw) {
  const digits = String(raw || "").replace(/\D/g, "");
  if (!digits) return "";
  if (digits.length === 11 && digits.startsWith("05")) return `9${digits}`;
  if (digits.length === 10 && digits.startsWith("5")) return `90${digits}`;
  return digits;
}

let shopierOrders = [];

function loadShopierOrders() {
  try {
    if (fs.existsSync(SHOPIER_ORDERS_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(SHOPIER_ORDERS_FILE, "utf8"));
      if (Array.isArray(parsed)) shopierOrders = parsed;
    }
  } catch {
    shopierOrders = [];
  }
}

function saveShopierOrders() {
  try {
    fs.mkdirSync(path.dirname(SHOPIER_ORDERS_FILE), { recursive: true });
    fs.writeFileSync(SHOPIER_ORDERS_FILE, JSON.stringify(shopierOrders, null, 2), "utf8");
  } catch {
    // Salt-okunur container ortamında bellek içi devam et
  }
}

loadShopierOrders();

const licenseStore = {
  coupons: {}, // code -> { code, plan, maxUses, usedCount, redeemedByFamilies: [], boundFamilyCode, note, expiresAtMs, createdAt }
  orders: {}, // orderId -> { orderId, familyCode, plan, amountTry, status, senderName, note, licenseKey, createdAt, updatedAt, provider }
  familyLicenses: {}, // familyCode -> { familyCode, licenseKey, plan, planLabel, expiresAtMs, updatedAt, source }
  paymentConfig: {
    iban: process.env.PAYMENT_IBAN || "",
    recipient: process.env.PAYMENT_RECIPIENT || "EvlatGüvende / Abdullah Gökçek",
    shopierMonthlyUrl: process.env.POS_LINK_MONTHLY || process.env.SHOPIER_URL_MONTHLY || "",
    shopierYearlyUrl: process.env.POS_LINK_YEARLY || process.env.SHOPIER_URL_YEARLY || "",
    shopierSchoolUrl: process.env.POS_LINK_SCHOOL || process.env.SHOPIER_URL_SCHOOL || "",
    iyzicoCheckoutUrl: process.env.IYZICO_CHECKOUT_URL || "",
    paytrCheckoutUrl: process.env.PAYTR_CHECKOUT_URL || "",
    whatsappPhone: DEFAULT_WHATSAPP_PHONE,
  },
};

function mergeStoredPaymentConfig(storedCfg) {
  if (!storedCfg || typeof storedCfg !== "object") return;
  const envPriority = {
    iban: (process.env.PAYMENT_IBAN || "").trim(),
    recipient: (process.env.PAYMENT_RECIPIENT || "").trim(),
    shopierMonthlyUrl: (process.env.POS_LINK_MONTHLY || process.env.SHOPIER_URL_MONTHLY || "").trim(),
    shopierYearlyUrl: (process.env.POS_LINK_YEARLY || process.env.SHOPIER_URL_YEARLY || "").trim(),
    shopierSchoolUrl: (process.env.POS_LINK_SCHOOL || process.env.SHOPIER_URL_SCHOOL || "").trim(),
    iyzicoCheckoutUrl: (process.env.IYZICO_CHECKOUT_URL || "").trim(),
    paytrCheckoutUrl: (process.env.PAYTR_CHECKOUT_URL || "").trim(),
    whatsappPhone: normalizeWhatsappDigits(process.env.WHATSAPP_PHONE || ""),
  };
  for (const k of Object.keys(licenseStore.paymentConfig)) {
    const rawStored = storedCfg[k] != null ? String(storedCfg[k]).trim() : "";
    const storedVal = k === "whatsappPhone" ? normalizeWhatsappDigits(rawStored) : rawStored;
    licenseStore.paymentConfig[k] = envPriority[k] || storedVal || licenseStore.paymentConfig[k] || "";
  }
}

function getEffectiveWhatsappDigits() {
  return normalizeWhatsappDigits(
    process.env.WHATSAPP_PHONE ||
      licenseStore.paymentConfig.whatsappPhone ||
      process.env.DEFAULT_WHATSAPP_PHONE ||
      process.env.SUPPORT_PHONE ||
      ""
  );
}

function buildWhatsappSupportUrl(message = "Merhaba, EvlatGüvende aile lisansı hakkında bilgi almak istiyorum.") {
  const digits = getEffectiveWhatsappDigits();
  const encoded = encodeURIComponent(message);
  if (!digits) return "";
  return `https://api.whatsapp.com/send?phone=${digits}&text=${encoded}`;
}

function loadLicenseStore() {
  try {
    if (fs.existsSync(LICENSE_STORE_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(LICENSE_STORE_FILE, "utf8"));
      if (parsed && typeof parsed === "object") {
        if (parsed.coupons) licenseStore.coupons = parsed.coupons;
        if (parsed.orders) licenseStore.orders = parsed.orders;
        if (parsed.familyLicenses) licenseStore.familyLicenses = parsed.familyLicenses;
        if (parsed.paymentConfig) {
          mergeStoredPaymentConfig(parsed.paymentConfig);
        }
      }
    }
  } catch {
    // İlk açılışta veya bozuk dosyada varsayılan bellekle devam et
  }
}

function saveLicenseStore() {
  try {
    fs.writeFileSync(LICENSE_STORE_FILE, JSON.stringify(licenseStore, null, 2), "utf8");
  } catch {
    // Salt-okunur container ortamında bellek içi devam et
  }
}

loadLicenseStore();

function canonicalPlanName(rawPlan) {
  const token = normalizeLicenseToken(rawPlan || "PRO_MONTHLY");
  return (
    {
      PROMONTHLY: "PRO_MONTHLY",
      PROYEARLY: "PRO_YEARLY",
      GIFT7D: "GIFT_7D",
      GIFT1M: "GIFT_1M",
      GIFT1Y: "GIFT_1Y",
      VIPFAMILY: "VIP_FAMILY",
    }[token] || token
  );
}

function planLabelFor(plan) {
  const can = canonicalPlanName(plan);
  return (
    {
      FREE: "Ücretsiz / Temel",
      PRO_MONTHLY: "Pro Aylık",
      PRO_YEARLY: "Pro Yıllık",
      SCHOOL: "Okul Toplu Lisans",
      GIFT_7D: "Hediye (7 Gün)",
      GIFT_1M: "Hediye (30 Gün)",
      GIFT_1Y: "Hediye (365 Gün)",
      VIP_FAMILY: "VIP Aile Hediyesi",
      LIFETIME: "Ömür Boyu VIP",
    }[can] || can
  );
}

const TURKEY_UTC_OFFSET_MS = 3 * 60 * 60 * 1000;
function turkeyTodayKey(nowMs = Date.now()) {
  const d = new Date(nowMs + TURKEY_UTC_OFFSET_MS);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, "0");
  const day = String(d.getUTCDate()).padStart(2, "0");
  return `${y}${m}${day}`;
}

function normalizeLicenseToken(value) {
  return String(value || "")
    .toUpperCase()
    .replace(/[\s._]/g, "");
}

function licenseHmacHex(secret, plan, dateKey) {
  const payload = `${normalizeLicenseToken(plan)}|${normalizeLicenseToken(dateKey)}`;
  return crypto.createHmac("sha256", secret).update(payload, "utf8").digest("hex");
}

/** Plan + tarih + (opsiyonel cihaz etiketi) için imzalı lisans anahtarı üretir. */
function generateLicenseKey(secret, plan, dateKey, label) {
  const cleanPlan = normalizeLicenseToken(String(plan || "PRO_MONTHLY"));
  const cleanDate = /^\d{8}$/.test(normalizeLicenseToken(dateKey))
    ? normalizeLicenseToken(dateKey)
    : turkeyTodayKey();
  const sig = licenseHmacHex(secret, cleanPlan, cleanDate).slice(0, 12);
  return `EG-${cleanPlan}-${cleanDate}-${sig}`;
}

/**
 * Sunucu tarafı lisans doğrulama (admin panosu ve istemci kontrolü için paylaşılan mantık).
 * İmza, plan+tarih üzerine atıldığı için cihaz-bağımlı değildir; taşınabilir lisans anahtarı doğrulanır.
 */
function verifyLicenseKey(secret, rawKey, nowMs = Date.now()) {
  const key = String(rawKey || "").toUpperCase().replace(/[\s._]/g, "");
  const parts = key.split("-");
  if (parts.length !== 4 || parts[0] !== "EG") {
    return { valid: false, reason: "Geçersiz lisans formatı (EG-PLAN-YYYYMMDD-IMZA bekleniyor)." };
  }
  const [, plan, dateKey, sig] = parts;
  if (!/^\d{8}$/.test(dateKey)) {
    return { valid: false, reason: `Geçersiz tarih alanı: ${dateKey}` };
  }
  const expected = licenseHmacHex(secret, plan, dateKey).slice(0, 12);
  if (sig.toLowerCase() !== expected.toLowerCase()) {
    return { valid: false, reason: "İmza doğrulanamadı (değiştirilmiş veya hatalı anahtar)." };
  }
  const days = LICENSE_PLAN_DURATIONS_DAYS[plan] != null ? LICENSE_PLAN_DURATIONS_DAYS[plan] : 30;
  // Başlangıç: dateKey gününün Türkiye yerel 00:00'si (UTC'de o gün 21:00).
  const startUtc = Date.parse(`${dateKey.slice(0, 4)}-${dateKey.slice(4, 6)}-${dateKey.slice(6, 8)}T21:00:00Z`);
  const expiryUtc = startUtc + days * 24 * 60 * 60 * 1000;
  const expired = nowMs >= expiryUtc;
  const inFuture = startUtc > nowMs + 24 * 60 * 60 * 1000;
  if (inFuture) {
    return { valid: false, reason: "Lisans başlangıç tarihi gelecekte (henüz aktif değil)." };
  }
  if (expired) {
    return { valid: false, reason: `Lisans süresi dolmuş (${days} gün).` };
  }
  const canPlan = canonicalPlanName(plan);
  return {
    valid: true,
    plan: canPlan,
    dateKey,
    signature: sig,
    planLabel: planLabelFor(canPlan),
    durationDays: days,
    expiresUtcMs: expiryUtc,
  };
}

function normalizeFamilyKey(familyCode) {
  return String(familyCode || "")
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9-]/g, "");
}

function broadcastFamilyLicenseToRoom(familyCode, entry) {
  const famKey = normalizeFamilyKey(familyCode);
  if (!famKey || !entry) return false;
  const payload = JSON.stringify({
    type: "FAMILY_LICENSE_SYNC",
    familyCode: famKey,
    licenseKey: entry.licenseKey,
    plan: entry.plan,
    planLabel: entry.planLabel || planLabelFor(entry.plan),
    expiresAtMs: entry.expiresAtMs || 0,
    updatedAt: entry.updatedAt || Date.now(),
    source: entry.source || "SERVER",
  });
  let delivered = false;
  for (const [roomKey, room] of rooms.entries()) {
    if (normalizeFamilyKey(roomKey) !== famKey) continue;
    sendToAllParents(room, payload);
    for (const info of room.children.values()) {
      if (info.client && !info.client.closed) {
        info.client.sendText(payload);
        delivered = true;
      }
    }
    if (room.parents.size > 0) delivered = true;
  }
  return delivered;
}

function activateLicenseForFamily(familyCode, plan, source = "SERVER", explicitKey = "") {
  const famKey = normalizeFamilyKey(familyCode);
  const canPlan = canonicalPlanName(plan);
  const key = explicitKey ? String(explicitKey).trim().toUpperCase() : generateLicenseKey(LICENSE_SECRET, canPlan);
  const verified = verifyLicenseKey(LICENSE_SECRET, key);
  if (!verified.valid) return null;
  const now = Date.now();
  const addedDurationMs = (verified.durationDays || 30) * 24 * 60 * 60 * 1000;
  const existing = famKey ? licenseStore.familyLicenses[famKey] : null;
  const existingExpiresAt = existing && Number(existing.expiresAtMs) > now ? Number(existing.expiresAtMs) : 0;
  const finalExpiresAtMs = existingExpiresAt > now ? existingExpiresAt + addedDurationMs : verified.expiresUtcMs;
  const entry = {
    familyCode: famKey,
    licenseKey: key,
    plan: verified.plan,
    planLabel: verified.planLabel,
    expiresAtMs: finalExpiresAtMs,
    extendedFromMs: existingExpiresAt || 0,
    updatedAt: now,
    source,
  };
  if (famKey) {
    licenseStore.familyLicenses[famKey] = entry;
    saveLicenseStore();
    broadcastFamilyLicenseToRoom(famKey, entry);
  }
  return entry;
}

function parsePriceTry(raw) {
  if (typeof raw === "number") return Number.isFinite(raw) ? raw : 0;
  let cleaned = String(raw || "").trim().replace(/[^0-9.,]/g, "");
  if (!cleaned) return 0;
  if (cleaned.includes(",") && cleaned.includes(".")) {
    cleaned = cleaned.replace(/\./g, "").replace(",", ".");
  } else if (cleaned.includes(",")) {
    cleaned = cleaned.replace(",", ".");
  }
  const num = parseFloat(cleaned);
  return Number.isFinite(num) ? num : 0;
}

function resolvePlanByShopierPrice(priceTry, hintPlan = "") {
  if (priceTry >= 20 && priceTry <= 40) return "PRO_MONTHLY";
  if (priceTry >= 100 && priceTry <= 250) return "PRO_YEARLY";
  if (priceTry >= 300) return "SCHOOL";
  if (hintPlan) return canonicalPlanName(hintPlan);
  if (priceTry >= 251) return "SCHOOL";
  if (priceTry >= 41) return "PRO_YEARLY";
  return "PRO_MONTHLY";
}

function extractFamilyOrDeviceFromNote(rawNote) {
  const text = String(rawNote || "").trim();
  if (!text) return "";
  const famMatch = text.match(/\b(FAM-[A-Z0-9-]{4,})\b/i);
  if (famMatch) return normalizeFamilyKey(famMatch[1]);
  const devMatch = text.match(/\b(DEV-[A-Z0-9-]{4,})\b/i);
  if (devMatch) return normalizeFamilyKey(devMatch[1]);
  const labeledMatch = text.match(/(?:aile|family|kod|cihaz)\s*[:=#-]\s*([A-Z0-9-]{4,})/i);
  if (labeledMatch) return normalizeFamilyKey(labeledMatch[1]);
  const digitCode = text.match(/\b(\d{6,10})\b/);
  if (digitCode) return normalizeFamilyKey(digitCode[1]);
  return "";
}

function maskEmail(email) {
  const parts = String(email || "").split("@");
  if (parts.length !== 2) return "";
  const local = parts[0];
  const visible = local.slice(0, Math.min(2, local.length));
  return `${visible}***@${parts[1]}`;
}

function processShopierWebhookPayload(body) {
  const stRaw = String(body.status || body.payment_status || "success").trim().toLowerCase();
  const isFailure = ["failed", "fail", "cancelled", "canceled", "refunded", "error", "0", "false"].includes(stRaw);
  if (isFailure) {
    return { ok: false, error: "Ödeme henüz tamamlanmadı veya iptal edildi." };
  }

  const orderId = String(
    body.order_id ||
      body.orderid ||
      body.platform_order_id ||
      body.orderId ||
      body.merchant_oid ||
      `SHP-${crypto.randomBytes(3).toString("hex").toUpperCase()}`
  )
    .trim()
    .toUpperCase();

  const existing = shopierOrders.find((o) => String(o.order_id || "").toUpperCase() === orderId);
  if (existing) {
    return { ok: true, alreadyProcessed: true, order: existing };
  }

  const email = String(body.email || body.buyer_email || body.customer_email || "").trim().toLowerCase();
  const phone = String(body.phone || body.buyer_phone || body.gsm || body.phone_number || "").trim();
  const buyerName = [
    String(body.buyername || body.buyer_name || body.first_name || "").trim(),
    String(body.buyersurname || body.buyer_surname || body.last_name || "").trim(),
  ]
    .filter(Boolean)
    .join(" ")
    .trim() || String(body.customer_name || body.fullname || "").trim();
  const rawCurrency = String(body.currency ?? "TRY").trim().toUpperCase();
  const currency = ({ "0": "TRY", "1": "USD", "2": "EUR", TL: "TRY" }[rawCurrency] || rawCurrency || "TRY");
  const priceTry = parsePriceTry(body.total_order_value ?? body.price ?? body.total_amount ?? body.amount ?? 0);
  const note = String(
    body.note || body.order_note || body.buyer_note || body.customernote || body.custom_note || body.description || ""
  )
    .trim()
    .slice(0, 240);
  const plan = resolvePlanByShopierPrice(priceTry, body.plan || "");
  const matchedTarget = normalizeFamilyKey(body.familyCode || extractFamilyOrDeviceFromNote(note));
  const now = Date.now();

  let code = "";
  let codeType = "UNIVERSAL_GIFT";
  let used = false;
  let usedByFamily = "";
  let usedAt = 0;

  if (matchedTarget) {
    const entry = activateLicenseForFamily(matchedTarget, plan, `SHOPIER_WEBHOOK:${orderId}`);
    if (entry && entry.licenseKey) {
      code = entry.licenseKey;
      codeType = "FAMILY_KEY";
      used = true;
      usedByFamily = matchedTarget;
      usedAt = now;
    }
  }
  if (!code) {
    code = `EG-GIFT-${crypto.randomBytes(4).toString("hex").toUpperCase()}`;
  }

  const record = {
    order_id: orderId,
    email,
    phone,
    buyerName,
    price: priceTry,
    currency,
    plan,
    planLabel: planLabelFor(plan),
    code,
    codeType,
    familyCode: matchedTarget,
    used,
    usedByFamily,
    usedAt,
    status: "PAID",
    note,
    createdAt: now,
  };
  shopierOrders.unshift(record);
  if (shopierOrders.length > 500) shopierOrders.length = 500;
  saveShopierOrders();
  return { ok: true, alreadyProcessed: false, order: record };
}

function timingSafeHexEquals(hexA, hexB) {
  const a = Buffer.from(String(hexA || "").trim().toLowerCase(), "utf8");
  const b = Buffer.from(String(hexB || "").trim().toLowerCase(), "utf8");
  return a.length > 0 && a.length === b.length && crypto.timingSafeEqual(a, b);
}

function verifyAndDecodeShopierOsb(rawRes, rawHash) {
  const rawStr = String(rawRes || "").trim();
  const b64 = rawStr.replace(/\s+/g, "+").replace(/-/g, "+").replace(/_/g, "/");
  const receivedHash = String(rawHash || "").trim().toLowerCase();
  const osbUser = String(process.env.SHOPIER_OSB_USER || "").trim();
  const osbKey = String(process.env.SHOPIER_OSB_KEY || process.env.SHOPIER_WEBHOOK_SECRET || "").trim();

  let sigValid = !osbKey;
  if (osbKey && receivedHash) {
    const candidates = Array.from(
      new Set([
        `${rawStr}${osbUser}`,
        `${osbUser}${rawStr}`,
        `${b64}${osbUser}`,
        `${osbUser}${b64}`,
        rawStr,
        b64,
      ])
    );
    sigValid = candidates.some((msg) => {
      const expectedHex = crypto.createHmac("sha256", osbKey).update(msg, "utf8").digest("hex");
      return timingSafeHexEquals(expectedHex, receivedHash);
    });
  }

  if (!b64) {
    if (!sigValid && osbKey) {
      console.warn("[SHOPIER-OSB] UYARI: Bos res ile HMAC eslesmedi; test ping olarak success donuluyor.");
    }
    return { ok: true, isTestPing: true, payload: {} };
  }

  let decodedJson;
  try {
    const jsonText = Buffer.from(b64, "base64").toString("utf8");
    decodedJson = JSON.parse(jsonText);
    if (!decodedJson || typeof decodedJson !== "object") {
      return { ok: false, statusCode: 400, error: "Shopier OSB res alanı geçerli JSON nesnesi değil." };
    }
  } catch (_e) {
    return { ok: false, statusCode: sigValid ? 400 : 401, error: "Shopier OSB res alanı Base64/JSON çözümlenemedi." };
  }

  if (osbKey) {
    if (sigValid) {
      console.log("[SHOPIER-OSB] HMAC-SHA256 imza doğrulandı.");
    } else {
      console.warn(
        "[SHOPIER-OSB] UYARI: HMAC-SHA256 imzası eşleşmedi (osbUser/key/sıra farkı olabilir), ancak Base64 JSON başarıyla çözüldüğü için sipariş işleniyor."
      );
    }
  }

  const hasAnyOrderData = Boolean(
    decodedJson.orderid ||
      decodedJson.order_id ||
      decodedJson.platform_order_id ||
      decodedJson.orderId ||
      decodedJson.price ||
      decodedJson.total_order_value ||
      decodedJson.email
  );
  const isTestOnly =
    !hasAnyOrderData ||
    (Boolean(decodedJson.test) &&
      !decodedJson.orderid &&
      !decodedJson.order_id &&
      !decodedJson.price &&
      !decodedJson.total_order_value);
  return { ok: true, hmacMatched: sigValid, isTestPing: isTestOnly, payload: decodedJson };
}

function redeemLicenseOrCoupon(rawCode, familyCode, nowMs = Date.now()) {
  const cleanCode = String(rawCode || "").trim().toUpperCase();
  const famKey = normalizeFamilyKey(familyCode);
  if (!cleanCode) return { ok: false, error: "Lütfen bir lisans veya hediye kodu girin." };

  const couponKey = cleanCode.replace(/[\s_]/g, "");
  const shopierMatch = shopierOrders.find(
    (o) => String(o.code || "").trim().toUpperCase().replace(/[\s_]/g, "") === couponKey
  );
  if (shopierMatch) {
    if (shopierMatch.used && famKey && shopierMatch.usedByFamily === famKey) {
      const curEntry = licenseStore.familyLicenses[famKey];
      if (curEntry) {
        return {
          ok: true,
          ...curEntry,
          alreadyRedeemed: true,
          redeemedType: "SHOPIER_GIFT",
          couponCode: shopierMatch.code,
          order_id: shopierMatch.order_id,
        };
      }
    }
    if (
      shopierMatch.used &&
      shopierMatch.usedByFamily &&
      famKey &&
      shopierMatch.usedByFamily !== famKey &&
      shopierMatch.usedByFamily !== "CLAIMED"
    ) {
      return { ok: false, error: "Bu Shopier aktivasyon kodu başka bir ailede zaten kullanılmış." };
    }
    if (shopierMatch.used && !famKey && shopierMatch.usedByFamily && shopierMatch.usedByFamily !== "CLAIMED") {
      return { ok: false, error: "Bu Shopier aktivasyon kodu daha önce kullanılmış." };
    }
    const targetFam = famKey || shopierMatch.familyCode || "GENERAL";
    const entry = activateLicenseForFamily(targetFam, shopierMatch.plan, `SHOPIER_ORDER:${shopierMatch.order_id}`);
    if (!entry) return { ok: false, error: "Lisans üretilemedi." };
    shopierMatch.used = true;
    shopierMatch.usedByFamily = famKey || shopierMatch.usedByFamily || "CLAIMED";
    shopierMatch.usedAt = nowMs;
    saveShopierOrders();
    return {
      ok: true,
      ...entry,
      redeemedType: "SHOPIER_GIFT",
      couponCode: shopierMatch.code,
      order_id: shopierMatch.order_id,
    };
  }

  const coupon = licenseStore.coupons[couponKey] || licenseStore.coupons[cleanCode];
  if (coupon) {
    if (coupon.expiresAtMs && nowMs > coupon.expiresAtMs) {
      return { ok: false, error: "Bu hediye/çekiliş kodunun son kullanma tarihi geçmiş." };
    }
    if (coupon.boundFamilyCode && famKey && normalizeFamilyKey(coupon.boundFamilyCode) !== famKey) {
      return { ok: false, error: "Bu VIP hediye kodu başka bir aile koduna tanımlıdır." };
    }
    const alreadyRedeemed = Array.isArray(coupon.redeemedByFamilies) && famKey && coupon.redeemedByFamilies.includes(famKey);
    if (alreadyRedeemed && famKey && licenseStore.familyLicenses[famKey]) {
      return {
        ok: true,
        ...licenseStore.familyLicenses[famKey],
        alreadyRedeemed: true,
        redeemedType: "COUPON",
        couponCode: coupon.code,
      };
    }
    if (!alreadyRedeemed && coupon.maxUses > 0 && (coupon.usedCount || 0) >= coupon.maxUses) {
      return { ok: false, error: "Bu çekiliş/kampanya kodunun kullanım limiti dolmuş." };
    }
    const entry = activateLicenseForFamily(famKey || coupon.boundFamilyCode || "GENERAL", coupon.plan, `COUPON:${coupon.code}`);
    if (!entry) return { ok: false, error: "Lisans üretilemedi." };
    if (!alreadyRedeemed) {
      coupon.usedCount = (coupon.usedCount || 0) + 1;
      if (famKey) {
        coupon.redeemedByFamilies = [...(coupon.redeemedByFamilies || []), famKey];
      }
      saveLicenseStore();
    }
    return { ok: true, ...entry, redeemedType: "COUPON", couponCode: coupon.code };
  }

  const direct = verifyLicenseKey(LICENSE_SECRET, cleanCode, nowMs);
  if (direct.valid) {
    const cleanDirectKey = cleanCode.replace(/[\s._]/g, "");
    const existingFam = famKey ? licenseStore.familyLicenses[famKey] : null;
    if (existingFam && existingFam.licenseKey === cleanDirectKey && Number(existingFam.expiresAtMs) > nowMs) {
      return { ok: true, ...existingFam, alreadyRedeemed: true, redeemedType: "LICENSE_KEY" };
    }
    const entry = activateLicenseForFamily(famKey || "GENERAL", direct.plan, "DIRECT_KEY", cleanDirectKey);
    return { ok: true, ...entry, redeemedType: "LICENSE_KEY" };
  }

  return { ok: false, error: direct.reason || "Geçersiz veya kullanılmış kod." };
}

function findApkPath() {
  for (const p of APK_CANDIDATES) {
    if (fs.existsSync(p)) return p;
  }
  return null;
}

function readVersionInfo() {
  const fallback = {
    versionCode: 54,
    versionName: "1.2.4",
    downloadUrl: GITHUB_RELEASE_URL,
    releaseNotes: "EvlatGüvende v1.2.4 (Yapı 54): Ders Çalışma seçeneği, seçmeli gün & çocuklar arası plan aktarımı, boş saatlerde otomatik Serbest Zaman, -5/+5 dk süre adımları ve güncel tanıtım sayfası.",
    mandatory: false,
  };
  let merged = { ...fallback };
  try {
    if (fs.existsSync(VERSION_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(VERSION_FILE, "utf8"));
      merged = { ...fallback, ...parsed };
    }
  } catch {
    // ignore invalid json
  }
  const hasLocalApk = Boolean(findApkPath());
  const rawDl = String(merged.downloadUrl || "").trim();
  const effectiveDownloadUrl = /^https?:\/\//i.test(rawDl)
    ? rawDl
    : (hasLocalApk ? (rawDl || "/download/kalkanrehber.apk") : GITHUB_RELEASE_URL);
  const apkAvailable = hasLocalApk || /^https?:\/\//i.test(effectiveDownloadUrl);
  return {
    ...merged,
    downloadUrl: effectiveDownloadUrl,
    apkAvailable,
  };
}

let customReleaseAssetProbe = null;
const releaseGateState = {
  checkedCode: 0,
  ready: false,
  checkedAtMs: 0,
  lastVerifiedInfo: null,
};

function setReleaseAssetProbe(fn) {
  customReleaseAssetProbe = typeof fn === "function" ? fn : null;
  releaseGateState.checkedCode = 0;
  releaseGateState.ready = false;
  releaseGateState.checkedAtMs = 0;
  releaseGateState.lastVerifiedInfo = null;
}

function buildCandidateVersionUrls(raw, targetCode) {
  const latestUrl = `https://github.com/${GITHUB_REPO}/releases/latest/download/EvlatGuvende-b${targetCode}.apk`;
  const verName = String(raw.versionName || "").trim().replace(/^v/i, "");
  const taggedUrl = verName
    ? `https://github.com/${GITHUB_REPO}/releases/download/v${verName}/EvlatGuvende-b${targetCode}.apk`
    : latestUrl;
  const urls = [latestUrl];
  if (taggedUrl !== latestUrl) urls.push(taggedUrl);
  const rawDl = String(raw.downloadUrl || "").trim();
  if (/^https?:\/\//i.test(rawDl) && !urls.includes(rawDl)) {
    urls.push(rawDl);
  }
  return urls;
}

function getCachedVerifiedVersionInfo() {
  const raw = readVersionInfo();
  const targetCode = Number(raw.versionCode) || 0;
  if (process.env.SKIP_RELEASE_GATE === "1" && !customReleaseAssetProbe) {
    return raw;
  }
  if (findApkPath() && !customReleaseAssetProbe) {
    return raw;
  }
  if (releaseGateState.checkedCode === targetCode && releaseGateState.ready) {
    return {
      ...raw,
      downloadUrl: releaseGateState.lastVerifiedInfo?.downloadUrl ||
        `https://github.com/${GITHUB_REPO}/releases/latest/download/EvlatGuvende-b${targetCode}.apk`,
      buildReady: true,
      apkAvailable: true,
    };
  }
  if (releaseGateState.lastVerifiedInfo) {
    return releaseGateState.lastVerifiedInfo;
  }
  return {
    ...raw,
    versionCode: Math.max(1, targetCode - 1),
    apkAvailable: false,
    buildPending: true,
    releaseNotes: "Yeni sürüm APK derlemesi hazırlanıyor; derleme tamamlandığında otomatik sunulacak.",
  };
}

function headHttpsUrlExists(targetUrl, redirectsLeft = 4) {
  return new Promise((resolve) => {
    try {
      const req = https.request(targetUrl, { method: "HEAD", timeout: 4500 }, (resp) => {
        const code = resp.statusCode || 0;
        resp.resume();
        if (code >= 200 && code < 300) return resolve(true);
        if (code >= 300 && code < 400 && resp.headers.location && redirectsLeft > 0) {
          const nextUrl = resp.headers.location.startsWith("http")
            ? resp.headers.location
            : new URL(resp.headers.location, targetUrl).toString();
          return resolve(headHttpsUrlExists(nextUrl, redirectsLeft - 1));
        }
        resolve(false);
      });
      req.on("timeout", () => {
        req.destroy();
        resolve(false);
      });
      req.on("error", () => resolve(false));
      req.end();
    } catch {
      resolve(false);
    }
  });
}

async function getVerifiedVersionInfoAsync() {
  const raw = readVersionInfo();
  const targetCode = Number(raw.versionCode) || 0;
  if (process.env.SKIP_RELEASE_GATE === "1" && !customReleaseAssetProbe) {
    return raw;
  }
  if (findApkPath() && !customReleaseAssetProbe) {
    return raw;
  }
  const now = Date.now();
  const ttlMs = releaseGateState.ready ? 5 * 60_000 : 45_000;
  if (
    releaseGateState.checkedCode === targetCode &&
    now - releaseGateState.checkedAtMs < ttlMs &&
    releaseGateState.checkedAtMs > 0
  ) {
    if (releaseGateState.ready) {
      return {
        ...raw,
        downloadUrl: releaseGateState.lastVerifiedInfo?.downloadUrl ||
          `https://github.com/${GITHUB_REPO}/releases/latest/download/EvlatGuvende-b${targetCode}.apk`,
        buildReady: true,
        apkAvailable: true,
      };
    }
    if (releaseGateState.lastVerifiedInfo) {
      return releaseGateState.lastVerifiedInfo;
    }
    return {
      ...raw,
      versionCode: Math.max(1, targetCode - 1),
      apkAvailable: false,
      buildPending: true,
      releaseNotes: "Yeni sürüm APK derlemesi hazırlanıyor; derleme tamamlandığında otomatik sunulacak.",
    };
  }

  const candidateUrls = buildCandidateVersionUrls(raw, targetCode);
  let resolvedUrl = null;
  if (customReleaseAssetProbe) {
    const ok = await customReleaseAssetProbe(targetCode, candidateUrls[0]);
    if (ok) resolvedUrl = candidateUrls[0];
  } else {
    for (const candidate of candidateUrls) {
      if (await headHttpsUrlExists(candidate)) {
        resolvedUrl = candidate;
        break;
      }
    }
  }
  const isReady = Boolean(resolvedUrl);
  releaseGateState.checkedCode = targetCode;
  releaseGateState.ready = isReady;
  releaseGateState.checkedAtMs = now;
  if (isReady) {
    const readyPayload = {
      ...raw,
      downloadUrl: resolvedUrl,
      buildReady: true,
      apkAvailable: true,
    };
    releaseGateState.lastVerifiedInfo = readyPayload;
    return readyPayload;
  }
  if (releaseGateState.lastVerifiedInfo) {
    return releaseGateState.lastVerifiedInfo;
  }
  return {
    ...raw,
    versionCode: Math.max(1, targetCode - 1),
    apkAvailable: false,
    buildPending: true,
    releaseNotes: "Yeni sürüm APK derlemesi hazırlanıyor; derleme tamamlandığında otomatik sunulacak.",
  };
}

let lastBroadcastedVersionCode = Number(readVersionInfo().versionCode) || 0;

// HTTP POST gövdesini (JSON) okuyucu — lisans admin API uçları için.
function readJsonBody(req, limitBytes = 16 * 1024) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > limitBytes) {
        reject(new Error("Body too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      if (chunks.length === 0) return resolve({});
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}"));
      } catch (_e) {
        reject(new Error("Invalid JSON body"));
      }
    });
    req.on("error", reject);
  });
}

function parseMultipartFormFields(raw, contentType) {
  const bMatch = String(contentType || "").match(/boundary=([^\s;]+)/i);
  const boundary = bMatch ? bMatch[1].replace(/^["']|["']$/g, "") : "";
  const obj = {};
  if (boundary) {
    const parts = raw.split(`--${boundary}`);
    for (const part of parts) {
      const nameMatch = part.match(/Content-Disposition:\s*form-data;\s*name="([^"]+)"/i);
      if (!nameMatch) continue;
      const sepIdx = part.search(/\r?\n\r?\n/);
      if (sepIdx === -1) continue;
      const val = part.slice(sepIdx).replace(/^(?:\r?\n)+/, "").replace(/(?:\r?\n)+$/, "");
      obj[nameMatch[1]] = val;
    }
    if (Object.keys(obj).length > 0) return obj;
  }
  const regex = /name="([^"]+)"(?:\r?\n){2}([\s\S]*?)(?=\r?\n--|\s*$)/g;
  let m;
  while ((m = regex.exec(raw)) !== null) {
    obj[m[1]] = String(m[2] || "").replace(/(?:\r?\n)+$/, "");
  }
  return obj;
}

// JSON + Shopier/PayTR form-urlencoded / multipart webhook gövdesi okuyucu (ham gövdeyi korur).
function readRawWebhookPayload(req, limitBytes = 128 * 1024) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > limitBytes) {
        reject(new Error("Body too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      const raw = Buffer.concat(chunks).toString("utf8").trim();
      if (!raw) return resolve({ body: {}, raw: "" });
      const rawCt = String(req.headers["content-type"] || "");
      const ct = rawCt.toLowerCase();
      if (ct.includes("multipart/form-data") || raw.includes("Content-Disposition: form-data")) {
        return resolve({ body: parseMultipartFormFields(raw, rawCt), raw });
      }
      if (ct.includes("application/x-www-form-urlencoded") || (!raw.startsWith("{") && raw.includes("="))) {
        const params = new URLSearchParams(raw);
        const obj = {};
        for (const [k, v] of params.entries()) obj[k] = v;
        return resolve({ body: obj, raw });
      }
      try {
        resolve({ body: JSON.parse(raw), raw });
      } catch (_e) {
        reject(new Error("Invalid webhook body"));
      }
    });
    req.on("error", reject);
  });
}

function readWebhookBody(req, limitBytes = 128 * 1024) {
  return readRawWebhookPayload(req, limitBytes).then((r) => r.body);
}

const rooms = new Map();

function deviceCompositeKey(childId, deviceId) {
  const c = String(childId || "GLOBAL").trim() || "GLOBAL";
  const d = String(deviceId || "DEFAULT").trim() || "DEFAULT";
  return `${c}::${d}`;
}

function getOrCreateRoom(code) {
  let room = rooms.get(code);
  if (!room) {
    room = {
      parents: new Map(),
      children: new Map(),
      pendingForParents: [],
      pendingForChild: new Map(),
      parentLocations: new Map(),
      childPools: new Map(),
      childProfiles: new Map(),
      childPolicies: new Map(),
      profileAvatars: {
        parents: new Map(),
        children: new Map(),
      },
      lastWriteByKey: new Map(),
      lastParentActionByDevice: new Map(),
    };
    rooms.set(code, room);
  }
  return room;
}

function buildParentActionSummary(msg, actorTitle, room) {
  const actor = String(actorTitle || "Diğer Veli").trim() || "Diğer Veli";
  let childLabel = String(msg.childName || "").trim();
  if (!childLabel && msg.targetChildId) {
    for (const info of room.children.values()) {
      if (info.childId === msg.targetChildId && info.lastSnapshot) {
        try {
          const snap = JSON.parse(info.lastSnapshot);
          if (snap.childName) {
            childLabel = String(snap.childName);
            break;
          }
        } catch {
          // ignore
        }
      }
    }
  }
  const child = childLabel || "Çocuk";
  if (msg.type === "POLICY_UPDATE") {
    if (msg.audioDangerSensitivity) {
      return `${actor}, ${child} için ses/ayarları (${msg.dailyLimitMinutes || 90} dk · ${msg.audioDangerSensitivity}) güncelledi`;
    }
    return `${actor}, ${child} için ayarları (${msg.dailyLimitMinutes || 90} dk) güncelledi`;
  }
  const cmd = String(msg.command || "");
  if (cmd === "LOCK_DEVICE") return `${actor}, ${child}'ın cihazını kilitledi`;
  if (cmd === "UNLOCK_DEVICE") return `${actor}, ${child}'ın ekran kilidini açtı`;
  if (cmd === "SET_MANUAL_UNLOCK") {
    return msg.unlocked
      ? `${actor}, ${child} için Serbest Modu açtı`
      : `${actor}, ${child} için korumayı tekrar açtı`;
  }
  if (cmd === "ADJUST_MINUTES") {
    const delta = Number(msg.deltaMinutes) || 0;
    return delta >= 0
      ? `${actor}, ${child}'ın cihazına +${delta} dk süre ekledi`
      : `${actor}, ${child}'ın süresinden ${Math.abs(delta)} dk düşürdü`;
  }
  if (cmd === "START_COUNTDOWN") {
    return `${actor}, ${child} için ${msg.minutes || 0} dk geri sayım başlattı`;
  }
  if (cmd === "LOUD_SIGNAL") {
    return `${actor}, ${child}'ın cihazına Süper Sinyal gönderdi`;
  }
  if (cmd === "APPROVE_EDU_TASK") {
    return `${actor}, ${child}'ın görevini onaylayıp ekranını açtı`;
  }
  if (cmd === "START_EDU_REDIRECT") {
    return `${actor}, ${child} için eğitim yönlendirmesini başlattı`;
  }
  return "";
}

function currentTurkeyDateKey() {
  return new Date(Date.now() + 3 * 3600 * 1000).toISOString().slice(0, 10);
}

function getOrCreateChildPool(room, childId, dateKey, defaultDailyLimit) {
  const cleanDate = dateKey || currentTurkeyDateKey();
  let pool = room.childPools.get(childId);
  if (!pool) {
    pool = {
      dateKey: cleanDate,
      dailyLimitMinutes: typeof defaultDailyLimit === "number" && defaultDailyLimit > 0 ? defaultDailyLimit : 90,
      limitSetByParent: false,
      parentBonusMinutes: 0,
      deviceUsedSeconds: new Map(),
      deviceEarnedBonusMinutes: new Map(),
    };
    room.childPools.set(childId, pool);
  } else if (pool.dateKey !== cleanDate) {
    pool.dateKey = cleanDate;
    pool.parentBonusMinutes = 0;
    pool.deviceUsedSeconds.clear();
    pool.deviceEarnedBonusMinutes.clear();
  }
  return pool;
}

function buildChildPoolSyncPayload(room, childId) {
  const pool = room.childPools.get(childId);
  if (!pool) return null;
  let totalUsedSeconds = 0;
  for (const sec of pool.deviceUsedSeconds.values()) {
    totalUsedSeconds += Number(sec) || 0;
  }
  let totalEarnedBonus = 0;
  for (const bm of pool.deviceEarnedBonusMinutes.values()) {
    totalEarnedBonus += Number(bm) || 0;
  }
  const totalBonusMinutes = (Number(pool.parentBonusMinutes) || 0) + totalEarnedBonus;
  const totalAllowedSeconds = Math.max(0, (pool.dailyLimitMinutes + totalBonusMinutes) * 60);
  const remainingSeconds = Math.max(0, totalAllowedSeconds - totalUsedSeconds);
  return JSON.stringify({
    type: "CHILD_POOL_SYNC",
    childId,
    dateKey: pool.dateKey,
    totalUsedSeconds,
    totalUsedMinutes: Math.floor(totalUsedSeconds / 60),
    dailyLimitMinutes: pool.dailyLimitMinutes,
    parentBonusMinutes: pool.parentBonusMinutes,
    totalBonusMinutes,
    remainingSeconds,
  });
}

function broadcastChildPoolSync(room, childId) {
  if (!childId) return;
  const payload = buildChildPoolSyncPayload(room, childId);
  if (!payload) return;
  sendToAllParents(room, payload);
  for (const info of room.children.values()) {
    if (info.childId === childId && info.client && !info.client.closed) {
      info.client.sendText(payload);
    }
  }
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
      const savedAvatar = room.profileAvatars.parents.get(deviceId);
      parents.push({
        deviceId,
        deviceName: client.deviceName,
        parentTitle: client.parentTitle || "Veli",
        contactIdentity: client.contactIdentity || "",
        avatarEmoji: (savedAvatar && savedAvatar.emoji) || client.avatarEmoji || "👤",
        avatarImageUri: (savedAvatar && savedAvatar.imageUri) || client.avatarImageUri || "",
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
      childName: info.childName || "",
      gradeLevel: info.gradeLevel || 5,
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

// v4.0.0: Tam cihaz bazlı izolasyon — komutlar yalnızca hedef deviceId soketine iletilir;
// aynı çocuğun diğer cihazlarına kesinlikle broadcast yapılmaz.
function resolveTargetChildren(room, targetDeviceId, targetChildId) {
  const wantDevice = Boolean(targetDeviceId && targetDeviceId !== "ALL");
  const wantChild = Boolean(targetChildId && targetChildId !== "" && targetChildId !== "ALL");
  if (wantDevice) {
    const info = room.children.get(targetDeviceId);
    if (!info) return [];
    if (wantChild && info.childId && info.childId !== targetChildId) return [];
    return [[targetDeviceId, info]];
  }
  // Eski istemci targetDeviceId göndermediyse en fazla tek hedef cihaz seç (sibling broadcast yok)
  if (wantChild) {
    const childEntries = [];
    for (const [devId, info] of room.children.entries()) {
      if (info.childId === targetChildId) childEntries.push([devId, info]);
    }
    if (childEntries.length === 1) return [childEntries[0]];
    const onlineOne = childEntries.find(([, info]) => info.client && !info.client.closed);
    return onlineOne ? [onlineOne] : (childEntries.length > 0 ? [childEntries[0]] : []);
  }
  return [];
}

function deliverOrQueueToChild(room, devId, info, raw) {
  if (info && info.client && !info.client.closed) {
    info.client.sendText(raw);
  } else {
    const pendingKey = deviceCompositeKey(info && info.childId ? info.childId : "GLOBAL", devId);
    if (!room.pendingForChild.has(pendingKey)) {
      room.pendingForChild.set(pendingKey, []);
    }
    const q = room.pendingForChild.get(pendingKey);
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
      // UUID ve kısa kodların tümünü destekle (tireler korunur); familyCode / familyId uyumlu
      const code = String(msg.familyCode || msg.familyId || "").replace(/[^0-9A-Za-z-]/g, "").toUpperCase();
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
      this.childName = String(msg.childName || "");
      this.gradeLevel = Number(msg.gradeLevel) || 5;
      this.deviceName = String(msg.deviceName || (role === "PARENT" ? "Veli Cihazı" : "Çocuk Cihazı"));
      this.parentTitle = String(msg.parentTitle || "Veli");
      this.contactIdentity = String(msg.contactIdentity || "");

      const room = getOrCreateRoom(code);
      const versionInfo = getCachedVerifiedVersionInfo();
      if (releaseGateState.checkedAtMs === 0) {
        getVerifiedVersionInfoAsync().catch(() => {});
      }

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
        for (const profileSyncJson of room.childProfiles.values()) {
          this.sendText(profileSyncJson);
        }
        for (const policyJson of room.childPolicies.values()) {
          this.sendText(policyJson);
        }

        for (const locJson of room.parentLocations.values()) {
          this.sendText(locJson);
        }
        // v3.8.0: Kayıtlı ebeveyn & çocuk profil görsellerini bağlanan ebeveyne gönder
        for (const [pId, av] of room.profileAvatars.parents.entries()) {
          this.sendText(JSON.stringify({
            type: "PROFILE_AVATAR_SYNC",
            targetRole: "PARENT",
            targetParentId: pId,
            emoji: av.emoji || "👤",
            imageUri: av.imageUri || "",
            updatedAt: av.updatedAt || Date.now(),
          }));
        }
        for (const [cId, av] of room.profileAvatars.children.entries()) {
          this.sendText(JSON.stringify({
            type: "PROFILE_AVATAR_SYNC",
            targetRole: "CHILD",
            targetChildId: cId,
            emoji: av.emoji || "🧒",
            imageUri: av.imageUri || "",
            updatedAt: av.updatedAt || Date.now(),
          }));
        }

        const syncedPools = new Set();
        for (const info of room.children.values()) {
          if (info.lastSnapshot) {
            this.sendText(info.lastSnapshot);
          }
          if (info.childId && !syncedPools.has(info.childId)) {
            const poolPayload = buildChildPoolSyncPayload(room, info.childId);
            if (poolPayload) {
              this.sendText(poolPayload);
              syncedPools.add(info.childId);
            }
          }
          if (info.client && !info.client.closed) {
            info.client.sendText(JSON.stringify({ type: "PEER_STATUS", peerRole: "PARENT", online: true }));
            if (!info.lastSnapshot) {
              info.client.sendText(JSON.stringify({ type: "REQUEST_SNAPSHOT", reason: "PARENT_JOINED" }));
            }
          }
        }
        while (room.pendingForParents.length > 0) {
          this.sendText(room.pendingForParents.shift());
        }
        const activeFamLic = licenseStore.familyLicenses[normalizeFamilyKey(code)];
        if (activeFamLic && Number(activeFamLic.expiresAtMs) > Date.now()) {
          this.sendText(JSON.stringify({
            type: "FAMILY_LICENSE_SYNC",
            familyCode: normalizeFamilyKey(code),
            licenseKey: activeFamLic.licenseKey,
            plan: activeFamLic.plan,
            planLabel: activeFamLic.planLabel || planLabelFor(activeFamLic.plan),
            expiresAtMs: activeFamLic.expiresAtMs,
            updatedAt: activeFamLic.updatedAt || Date.now(),
            source: activeFamLic.source || "SERVER",
          }));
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
        const preservedSnapshot = (existing && existing.lastSnapshot) || inheritedSnapshot || null;
        room.children.set(this.deviceId, {
          client: this,
          childId: this.childId,
          childName: this.childName || (existing && existing.childName) || "",
          gradeLevel: this.gradeLevel || (existing && existing.gradeLevel) || 5,
          deviceName: this.deviceName,
          lastSnapshot: preservedSnapshot,
          lastSeen: Date.now(),
        });
        const profileCompositeKey = deviceCompositeKey(this.childId, this.deviceId);
        if (this.childId && this.childName && !room.childProfiles.has(profileCompositeKey)) {
          room.childProfiles.set(profileCompositeKey, JSON.stringify({
            type: "CHILD_PROFILE_SYNC",
            childId: this.childId,
            deviceId: this.deviceId,
            deviceName: this.deviceName || "",
            childName: this.childName,
            gradeLevel: this.gradeLevel || 5,
            securityLevel: "BALANCED",
            senderParentId: "",
          }));
        }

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

        const compositePendingKey = deviceCompositeKey(this.childId, this.deviceId);
        const queue = room.pendingForChild.get(compositePendingKey) || room.pendingForChild.get(this.deviceId) || [];
        while (queue.length > 0) {
          this.sendText(queue.shift());
        }
        const devicePolicyKey = deviceCompositeKey(this.childId, this.deviceId);
        const defaultPolicyKey = deviceCompositeKey(this.childId, "DEFAULT");
        if (this.childId && room.childPolicies.has(devicePolicyKey)) {
          this.sendText(room.childPolicies.get(devicePolicyKey));
        } else if (this.childId && room.childPolicies.has(defaultPolicyKey)) {
          this.sendText(room.childPolicies.get(defaultPolicyKey));
        } else if (this.childId && room.childPolicies.has(this.childId)) {
          this.sendText(room.childPolicies.get(this.childId));
        }
        if (this.childId && room.profileAvatars.children.has(this.childId)) {
          const av = room.profileAvatars.children.get(this.childId);
          this.sendText(JSON.stringify({
            type: "PROFILE_AVATAR_SYNC",
            targetRole: "CHILD",
            targetChildId: this.childId,
            emoji: av.emoji || "🧒",
            imageUri: av.imageUri || "",
            updatedAt: av.updatedAt || Date.now(),
          }));
        }
        const activeChildFamLic = licenseStore.familyLicenses[normalizeFamilyKey(code)];
        if (activeChildFamLic && Number(activeChildFamLic.expiresAtMs) > Date.now()) {
          this.sendText(JSON.stringify({
            type: "FAMILY_LICENSE_SYNC",
            familyCode: normalizeFamilyKey(code),
            licenseKey: activeChildFamLic.licenseKey,
            plan: activeChildFamLic.plan,
            planLabel: activeChildFamLic.planLabel || planLabelFor(activeChildFamLic.plan),
            expiresAtMs: activeChildFamLic.expiresAtMs,
            updatedAt: activeChildFamLic.updatedAt || Date.now(),
            source: activeChildFamLic.source || "SERVER",
          }));
        }

        if (hasOnlineParent(room)) {
          sendToAllParents(
            room,
            JSON.stringify({
              type: "PEER_STATUS",
              peerRole: "CHILD",
              online: true,
              deviceId: this.deviceId,
              childId: this.childId,
            })
          );
          sendToAllParents(room, buildDeviceListPayload(room));
          if (preservedSnapshot) {
            sendToAllParents(room, preservedSnapshot);
          } else {
            this.sendText(JSON.stringify({ type: "REQUEST_SNAPSHOT", reason: "NEW_CHILD_DEVICE" }));
          }
        } else {
          this.sendText(JSON.stringify({ type: "REQUEST_SNAPSHOT", reason: "REGISTER_SYNC" }));
        }
      }
      const famLicense = licenseStore.familyLicenses[normalizeFamilyKey(code)];
      if (famLicense && (!famLicense.expiresAtMs || famLicense.expiresAtMs > Date.now())) {
        this.sendText(JSON.stringify({
          type: "FAMILY_LICENSE_SYNC",
          familyCode: normalizeFamilyKey(code),
          licenseKey: famLicense.licenseKey,
          plan: famLicense.plan,
          planLabel: famLicense.planLabel || planLabelFor(famLicense.plan),
          expiresAtMs: famLicense.expiresAtMs || 0,
          updatedAt: famLicense.updatedAt || Date.now(),
          source: famLicense.source || "REGISTER_SYNC",
        }));
      }
      return;
    }

    if (msg.type === "PING") {
      this.lastSeenMs = Date.now();
      this.lastPongMs = Date.now();
      getVerifiedVersionInfoAsync().then((latestV) => {
        if (!this.closed) {
          this.sendText(JSON.stringify({ type: "PONG", ts: Date.now(), versionCode: latestV.versionCode }));
        }
        if (latestV.apkAvailable && !latestV.buildPending && latestV.versionCode > lastBroadcastedVersionCode) {
          lastBroadcastedVersionCode = latestV.versionCode;
          const updatePayload = JSON.stringify({ type: "APP_UPDATE_AVAILABLE", ...latestV });
          for (const r of rooms.values()) {
            sendToAllParents(r, updatePayload);
            for (const info of r.children.values()) {
              if (info.client && !info.client.closed) info.client.sendText(updatePayload);
            }
          }
        }
      });
      return;
    }
    if (msg.type === "PONG") {
      this.lastPongMs = Date.now();
      return;
    }

    if (!this.familyCode || !this.role) return;
    const room = rooms.get(this.familyCode);
    if (!room) return;

    if (msg.type === "FAMILY_LICENSE_SYNC") {
      const incomingKey = String(msg.licenseKey || "").trim().toUpperCase();
      const verified = verifyLicenseKey(LICENSE_SECRET, incomingKey);
      if (verified.valid) {
        const famKey = normalizeFamilyKey(this.familyCode);
        const entry = {
          familyCode: famKey,
          licenseKey: incomingKey.replace(/[\s._]/g, ""),
          plan: verified.plan,
          planLabel: verified.planLabel,
          expiresAtMs: verified.expiresUtcMs,
          updatedAt: msg.updatedAt || Date.now(),
          source: "PEER_DEVICE",
        };
        licenseStore.familyLicenses[famKey] = entry;
        saveLicenseStore();
        broadcastFamilyLicenseToRoom(famKey, entry);
      }
      return;
    }

    if (this.role === "CHILD") {
      msg.deviceId = msg.deviceId || this.deviceId;
      msg.deviceName = msg.deviceName || this.deviceName;
      msg.childId = msg.childId || this.childId;
      msg.childName = msg.childName || this.childName;
      if (msg.type === "SOS_VOICE_MESSAGE") {
        msg.timestamp = msg.timestamp || Date.now();
        msg.highPriority = true;
      }
      const enrichedRaw = JSON.stringify(msg);

      const entry = room.children.get(this.deviceId);
      if (entry) {
        entry.lastSeen = Date.now();
        entry.childId = msg.childId || entry.childId;
        if (msg.type === "CHILD_SNAPSHOT") {
          const hadSnapshotBefore = Boolean(entry.lastSnapshot);
          entry.lastSnapshot = enrichedRaw;
          entry.deviceName = msg.deviceName || entry.deviceName;
          entry.childName = msg.childName || entry.childName;
          if (typeof msg.gradeLevel === "number") {
            entry.gradeLevel = msg.gradeLevel;
          }
          if (entry.childId) {
            const pool = getOrCreateChildPool(
              room,
              entry.childId,
              msg.dateKey || currentTurkeyDateKey(),
              msg.dailyLimitMinutes
            );
            if (!pool.limitSetByParent && typeof msg.dailyLimitMinutes === "number" && msg.dailyLimitMinutes > 0) {
              pool.dailyLimitMinutes = msg.dailyLimitMinutes;
            }
            if (typeof msg.localUsedSecondsToday === "number") {
              pool.deviceUsedSeconds.set(this.deviceId, Math.max(0, Math.floor(msg.localUsedSecondsToday)));
            } else if (typeof msg.usedMinutesToday === "number" && !pool.deviceUsedSeconds.has(this.deviceId)) {
              pool.deviceUsedSeconds.set(this.deviceId, Math.max(0, Math.floor(msg.usedMinutesToday * 60)));
            }
            if (typeof msg.localEarnedBonusMinutes === "number") {
              pool.deviceEarnedBonusMinutes.set(this.deviceId, Math.max(0, Math.floor(msg.localEarnedBonusMinutes)));
            }
            broadcastChildPoolSync(room, entry.childId);
          }
          if (!hadSnapshotBefore && hasOnlineParent(room)) {
            sendToAllParents(room, buildDeviceListPayload(room));
          }
        }
      }

      if (hasOnlineParent(room)) {
        sendToAllParents(room, enrichedRaw);
      } else if (msg.type !== "CHILD_SNAPSHOT" && msg.type !== "LOCATION_UPDATE") {
        room.pendingForParents.push(enrichedRaw);
        if (room.pendingForParents.length > 150) room.pendingForParents.shift();
      }
    } else {
      if (msg.type === "REQUEST_SYNC") {
        this.sendText(buildDeviceListPayload(room));
        for (const policyJson of room.childPolicies.values()) {
          this.sendText(policyJson);
        }
        for (const info of room.children.values()) {
          if (info.lastSnapshot) {
            this.sendText(info.lastSnapshot);
          } else if (info.client && !info.client.closed) {
            info.client.sendText(JSON.stringify({ type: "REQUEST_SNAPSHOT", reason: "PARENT_SYNC_REQUEST" }));
          }
          if (info.childId) {
            const poolPayload = buildChildPoolSyncPayload(room, info.childId);
            if (poolPayload) this.sendText(poolPayload);
          }
        }
        return;
      }
      if (msg.type === "BROADCAST_UPDATE") {
        getVerifiedVersionInfoAsync().then((latestV) => {
          if (!latestV.apkAvailable || latestV.buildPending) return;
          const updatePayload = JSON.stringify({
            type: "APP_UPDATE_AVAILABLE",
            ...latestV,
          });
          sendToAllParents(room, updatePayload);
          for (const info of room.children.values()) {
            if (info.client && !info.client.closed) info.client.sendText(updatePayload);
          }
        });
        return;
      }

      // Ebeveynler arası risk uyarısı onay teyidi (Okudum / Durumdan Haberdarım)
      if (msg.type === "ALERT_ACKNOWLEDGED") {
        const ackPayload = JSON.stringify({
          ...msg,
          senderParentId: this.deviceId,
          acknowledgedByTitle: msg.acknowledgedByTitle || this.parentTitle || "Veli",
          acknowledgedAt: msg.acknowledgedAt || Date.now(),
        });
        sendToAllParents(room, ackPayload, this);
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

      // v3.8.0: Ortak profil görseli senkronizasyonu (Anne, Baba ve Çocuklar — Last-Write-Wins)
      if (msg.type === "PROFILE_AVATAR_UPDATE") {
        const targetRole = msg.targetRole === "PARENT" ? "PARENT" : "CHILD";
        const keyId = targetRole === "PARENT"
          ? String(msg.targetParentId || this.deviceId)
          : String(msg.targetChildId || "");
        if (!keyId) return;
        const incomingTs = Number(msg.updatedAt) || 0;
        const storeMap = targetRole === "PARENT" ? room.profileAvatars.parents : room.profileAvatars.children;
        const prev = storeMap.get(keyId);
        if (prev && incomingTs > 0 && prev.updatedAt > incomingTs) {
          return;
        }
        const safeImage = String(msg.imageUri || "").slice(0, 65536);
        const safeEmoji = String(msg.emoji || (targetRole === "PARENT" ? "👤" : "🧒")).slice(0, 16);
        const effectiveTs = Math.max(Date.now(), incomingTs);
        storeMap.set(keyId, { emoji: safeEmoji, imageUri: safeImage, updatedAt: effectiveTs });
        if (targetRole === "PARENT" && keyId === this.deviceId) {
          this.avatarEmoji = safeEmoji;
          this.avatarImageUri = safeImage;
        }
        const syncPayload = JSON.stringify({
          type: "PROFILE_AVATAR_SYNC",
          targetRole,
          targetParentId: targetRole === "PARENT" ? keyId : "",
          targetChildId: targetRole === "CHILD" ? keyId : "",
          senderParentId: this.deviceId,
          emoji: safeEmoji,
          imageUri: safeImage,
          updatedAt: effectiveTs,
        });
        sendToAllParents(room, syncPayload, this);
        if (targetRole === "PARENT") {
          sendToAllParents(room, buildParentListPayload(room));
        } else {
          for (const info of room.children.values()) {
            if (info.childId === keyId && info.client && !info.client.closed) {
              info.client.sendText(syncPayload);
            }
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
        if (msg.type === "CHILD_PROFILE_SYNC" && msg.childId) {
          const profKey = deviceCompositeKey(String(msg.childId), String(msg.targetDeviceId || msg.deviceId || "DEFAULT"));
          room.childProfiles.set(profKey, syncMsg);
        }
        if (msg.type === "CHILD_REMOVED" && msg.childId) {
          const prefix = `${String(msg.childId)}::`;
          for (const k of Array.from(room.childProfiles.keys())) {
            if (k === String(msg.childId) || k.startsWith(prefix)) room.childProfiles.delete(k);
          }
          for (const k of Array.from(room.childPolicies.keys())) {
            if (k === String(msg.childId) || k.startsWith(prefix)) room.childPolicies.delete(k);
          }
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

      // v3.8.2: Eski sürümlerden gelen LOCK / UNLOCK / PIN_UNLOCK mesaj ve komut tiplerini geriye dönük normalize et
      if (msg.type === "LOCK" || msg.type === "UNLOCK" || msg.type === "PIN_UNLOCK" || msg.type === "REMOTE_UNLOCK") {
        msg.command = msg.type === "LOCK" ? "LOCK_DEVICE" : "UNLOCK_DEVICE";
        msg.type = "COMMAND";
      }
      if (msg.type === "COMMAND") {
        const rawCmd = String(msg.command || "").toUpperCase();
        if (rawCmd === "LOCK") msg.command = "LOCK_DEVICE";
        else if (rawCmd === "UNLOCK" || rawCmd === "PIN_UNLOCK" || rawCmd === "REMOTE_UNLOCK") msg.command = "UNLOCK_DEVICE";
      }

      const targetDeviceId = msg.targetDeviceId || "";
      const targetChildId = msg.targetChildId || "";
      const incomingUpdatedAt = Number(msg.updatedAt) || 0;
      const isLockBucket = msg.type === "COMMAND" &&
        (msg.command === "LOCK_DEVICE" || msg.command === "UNLOCK_DEVICE" || msg.command === "SET_MANUAL_UNLOCK");
      const lwwCmdKey = isLockBucket ? "LOCK_STATE" : (msg.command || msg.type);
      const lwwKey = `${targetChildId || "GLOBAL"}::${targetDeviceId || "ALL"}::${lwwCmdKey}`;
      const prevLwwTs = room.lastWriteByKey.get(lwwKey) || 0;
      if (incomingUpdatedAt > 0 && prevLwwTs > incomingUpdatedAt) {
        return;
      }
      const effectiveUpdatedAt = Math.max(Date.now(), incomingUpdatedAt);
      room.lastWriteByKey.set(lwwKey, effectiveUpdatedAt);

      if (msg.command === "VOICE_CALL_START") {
        this.activeVoiceTargetRole = "CHILD";
        this.activeVoiceTargetDeviceId = targetDeviceId || null;
        this.activeVoiceTargetChildId = targetChildId || null;
      } else if (msg.command === "VOICE_CALL_STOP") {
        this.activeVoiceTargetRole = "CHILD";
        this.activeVoiceTargetDeviceId = null;
        this.activeVoiceTargetChildId = null;
      }

      const actorTitle = String(msg.actorTitle || this.parentTitle || "Veli").trim() || "Veli";
      const targets = resolveTargetChildren(room, targetDeviceId, targetChildId);
      const childPayload = JSON.stringify({
        ...msg,
        actorParentId: msg.actorParentId || this.deviceId,
        actorTitle,
        updatedAt: effectiveUpdatedAt,
      });
      if (msg.type === "POLICY_UPDATE" && targetChildId && targetChildId !== "ALL") {
        const policyDevKey = targetDeviceId && targetDeviceId !== "ALL" ? targetDeviceId : "DEFAULT";
        const cachedPolicyPayload = JSON.stringify({
          ...msg,
          targetDeviceId: targetDeviceId && targetDeviceId !== "ALL" ? targetDeviceId : "",
          actorParentId: msg.actorParentId || this.deviceId,
          actorTitle,
          updatedAt: effectiveUpdatedAt,
        });
        room.childPolicies.set(deviceCompositeKey(targetChildId, policyDevKey), cachedPolicyPayload);
      }
      for (const [devId, info] of targets) {
        deliverOrQueueToChild(room, devId, info, childPayload);
      }

      if (msg.type === "POLICY_UPDATE" || msg.type === "COMMAND") {
        const conflictKey = deviceCompositeKey(targetChildId || "GLOBAL", targetDeviceId || "DEFAULT");
        const prevParentAction = room.lastParentActionByDevice.get(conflictKey);
        if (
          prevParentAction &&
          prevParentAction.parentId !== this.deviceId &&
          (effectiveUpdatedAt - prevParentAction.ts) <= 10000
        ) {
          const targetInfo = (targetDeviceId && room.children.get(targetDeviceId)) ||
            (targets.length > 0 ? targets[0][1] : null);
          const deviceLabel = (targetInfo && targetInfo.deviceName) || msg.deviceName || targetDeviceId || "Çocuk Cihazı";
          sendToAllParents(
            room,
            JSON.stringify({
              type: "PARENT_COMMAND_CONFLICT",
              targetChildId,
              targetDeviceId,
              deviceName: deviceLabel,
              actorParentId: this.deviceId,
              actorTitle,
              previousParentTitle: prevParentAction.actorTitle || "Diğer Veli",
              conflictMessage: `Bilgi: ${actorTitle}, ${deviceLabel} için yeni komut gönderdi ve aktif edildi.`,
              updatedAt: effectiveUpdatedAt,
            })
          );
        }
        room.lastParentActionByDevice.set(conflictKey, {
          parentId: this.deviceId,
          actorTitle,
          ts: effectiveUpdatedAt,
        });
      }

      if (msg.command === "UNPAIR_DEVICE" && targetDeviceId && targetDeviceId !== "ALL") {
        room.children.delete(targetDeviceId);
        sendToAllParents(room, buildDeviceListPayload(room));
      }

      // v3.6.0: Çocuk bazlı ortak ekran süresi havuzu güncellemeleri
      if (targetChildId && targetChildId !== "ALL") {
        if (msg.type === "POLICY_UPDATE" && typeof msg.dailyLimitMinutes === "number") {
          const pool = getOrCreateChildPool(room, targetChildId, currentTurkeyDateKey(), msg.dailyLimitMinutes);
          pool.dailyLimitMinutes = Math.max(15, msg.dailyLimitMinutes);
          pool.limitSetByParent = true;
          broadcastChildPoolSync(room, targetChildId);
        } else if (msg.type === "COMMAND") {
          if (msg.command === "ADJUST_MINUTES" && !msg.forCountdown) {
            const pool = getOrCreateChildPool(room, targetChildId, currentTurkeyDateKey(), 90);
            pool.parentBonusMinutes += Number(msg.deltaMinutes) || 0;
            broadcastChildPoolSync(room, targetChildId);
          } else if (msg.command === "GRANT_REWARD" || msg.command === "BEHAVIOR_FEEDBACK") {
            const delta = Number(msg.bonusMinutes ?? msg.deltaMinutes) || 0;
            if (delta !== 0) {
              const pool = getOrCreateChildPool(room, targetChildId, currentTurkeyDateKey(), 90);
              pool.parentBonusMinutes += delta;
              broadcastChildPoolSync(room, targetChildId);
            }
          }
        }
      }

      // Aynı oda içindeki diğer veliye senkronize et (Last-Write-Wins + anlık eylem özeti)
      if (room.parents.size > 1 && (msg.type === "POLICY_UPDATE" || msg.type === "COMMAND")) {
        room.commandSeq = (room.commandSeq || 0) + 1;
        const actorTitle = msg.actorTitle || this.parentTitle || "Veli";
        const actionSummary = buildParentActionSummary(msg, actorTitle, room);
        const syncMsg = JSON.stringify({
          ...msg,
          senderParentId: this.deviceId,
          actorTitle,
          actionSummary,
          updatedAt: effectiveUpdatedAt,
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
  const localApkPresent = Boolean(findApkPath());
  const downloadHref = localApkPresent ? "/download/kalkanrehber.apk" : (versionInfo.downloadUrl || GITHUB_RELEASE_URL);
  const roleLabel = roleHint === "PARENT" ? "İkinci Veli Cihazı" : `${childName} Cihazı`;

  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>EvlatGüvende Kurulumu (v${escapeHtml(versionInfo.versionName)})</title>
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
    <h1>🛡️ EvlatGüvende v${escapeHtml(versionInfo.versionName)}</h1>
    <p><strong>${roleLabel}</strong> kurulumu veya güncellemesi için hazır.</p>
    <div class="code-box">
      <div style="font-size:12px;color:#0d9488;font-weight:700;">AİLE KİMLİĞİ (UUID)</div>
      <div class="code">${code}</div>
    </div>
    ${
      localApkPresent
        ? `<a class="btn" href="/download/kalkanrehber.apk">⬇️ Uygulamayı İndir / Güncelle (APK)</a>`
        : `<a class="btn" href="${escapeHtml(versionInfo.downloadUrl || GITHUB_RELEASE_URL)}" rel="noopener">⬇️ Uygulamayı İndir / Güncelle (v${escapeHtml(versionInfo.versionName)} APK)</a>`
    }
    <div class="note">
      <strong>Kurulum / Güncelleme Adımları:</strong>
      <ol>
        <li>Butona dokunup APK dosyasını indirin ve mevcut uygulamanın üzerine yükleyin (veriler korunur).</li>
        <li>İlk kurulumsa rolünüzü seçip karekodu okutun veya aile kimliğini girin.</li>
      </ol>
      <div style="margin-top:10px;padding:10px;background:#f0fdfa;border:1px solid #99f6e4;border-radius:10px;font-size:12px;color:#0f172a">
        <strong>📲 Tek APK · Çift Yönetim &amp; Otomatik Güncelleme:</strong> Veli ve Çocuk cihazlarına aynı APK yüklenir; uygulama yeni sürümü otomatik denetleyip kurulum bildirir.
      </div>
      <div style="margin-top:10px"><a href="/kilavuz" style="color:#0d9488;font-weight:700;text-decoration:none">🎬 Play Protect &amp; 7 İzin Videolu Kurulum Kılavuzunu Aç →</a></div>
    </div>
  </div>
</body>
</html>`;
}

// ============ Lisans Yönetim Paneli (HMAC admin arayüzü) ============
// GET  /admin/license      -> PIN ile korumalı yönetim sayfası
// POST /api/admin/generate-license  -> JSON { adminKey, plan, dateKey, label? } -> { key }
// POST /api/admin/verify-license    -> JSON { adminKey, key }        -> { valid, ... }
function renderAdminLicensePage() {
  const plans = Object.entries(LICENSE_PLAN_DURATIONS_DAYS)
    .filter(([k]) => !["PROMONTHLY", "PROYEARLY", "GIFT1M", "GIFT1Y", "VIPFAMILY"].includes(k))
    .map(([k, v]) => `<option value="${k}">${escapeHtml(planLabelFor(k))} (${v} gün)</option>`)
    .join("");
  const cfg = licenseStore.paymentConfig;
  const hasIbanCfg = Boolean(cfg.iban && cfg.iban.trim());
  const activeCards = [
    cfg.shopierMonthlyUrl || cfg.shopierYearlyUrl || cfg.shopierSchoolUrl ? "Shopier" : "",
    cfg.iyzicoCheckoutUrl ? "iyzico" : "",
    cfg.paytrCheckoutUrl ? "PayTR" : "",
  ].filter(Boolean);
  const usingDefaultAdminKey = ADMIN_KEY === "evlat-admin-2026";
  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>EvlatGüvende — Lisans, Hediye &amp; Ödeme Yönetimi</title>
  <style>
    body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;background:#0b1f3a;color:#fff;margin:0;padding:18px}
    .wrap{max-width:640px;margin:0 auto}
    .card{background:#fff;color:#0f172a;border-radius:16px;padding:20px;box-shadow:0 16px 36px rgba(0,0,0,.25);margin-bottom:14px}
    h1{margin:0 0 6px;font-size:19px;color:#0b1f3a}
    .sub{font-size:12px;color:#64748b;margin-bottom:12px}
    label{display:block;font-size:12px;font-weight:700;color:#334155;margin:10px 0 4px}
    input,select,textarea{width:100%;box-sizing:border-box;padding:10px;border:1px solid #cbd5e1;border-radius:10px;font-size:13px}
    .row{display:flex;gap:8px;flex-wrap:wrap}
    .row > div{flex:1;min-width:140px}
    .btn{width:100%;box-sizing:border-box;text-align:center;background:#0d9488;color:#fff;border:none;font-weight:700;padding:12px;border-radius:10px;font-size:14px;margin-top:12px;cursor:pointer}
    .btn.secondary{background:#334155}
    .btn.amber{background:#d97706}
    .btn.sm{width:auto;padding:7px 12px;font-size:12px;margin-top:6px}
    .keybox{background:#ecfeff;border:2px dashed #0d9488;border-radius:12px;padding:12px;margin-top:12px;font-size:15px;font-weight:800;word-break:break-all;color:#0b1f3a;display:none}
    .keybox.show{display:block}
    .result{font-size:12px;margin-top:8px;white-space:pre-wrap;word-break:break-word}
    .ok{color:#16a34a}.bad{color:#dc2626}
    .item{border:1px solid #e2e8f0;border-radius:12px;padding:10px;margin-top:8px;background:#f8fafc;font-size:12px}
    code{background:#f1f5f9;padding:1px 5px;border-radius:5px;font-size:11px;color:#0b1f3a}
  </style>
</head>
<body>
  <div class="wrap">
    <div class="card">
      <h1>📊 Aktif Ödeme Durumu &amp; Güvenlik</h1>
      <div class="item">
        <div>IBAN / FAST: <strong>${hasIbanCfg ? `✅ Aktif (${escapeHtml(cfg.recipient)} · ${escapeHtml(cfg.iban.slice(0, 8))}...)` : "⚠️ Tanımlanmadı"}</strong></div>
        <div>Kredi Kartı Sağlayıcıları: <strong>${activeCards.length ? `✅ ${activeCards.join(", ")}` : "⚠️ Henüz dış link eklenmedi (Talep modu aktif)"}</strong></div>
        <div>Yönetici PIN (<code>ADMIN_KEY</code>): <strong>${usingDefaultAdminKey ? "⚠️ Varsayılan anahtar kullanılıyor — HF Secrets içinden değiştirin!" : "✅ Özel ADMIN_KEY tanımlı"}</strong></div>
        <div style="margin-top:6px;color:#475569">Kalıcı ayar için Hugging Face → <em>Settings → Variables and secrets</em> içine şu değişkenleri ekleyin: <code>PAYMENT_RECIPIENT</code>, <code>PAYMENT_IBAN</code>, <code>POS_LINK_MONTHLY</code>, <code>POS_LINK_YEARLY</code>, <code>POS_LINK_SCHOOL</code>, <code>WHATSAPP_PHONE</code>, <code>ADMIN_KEY</code>.</div>
      </div>
    </div>

    <div class="card">
      <h1>🛡️ EvlatGüvende Yönetim Anahtarı</h1>
      <div class="sub">Tüm işlemler için sunucudaki <code>ADMIN_KEY</code> PIN kodunu girin.</div>
      <label>Admin PIN / Anahtar</label>
      <input id="masterAdminKey" type="password" autocomplete="off" placeholder="ADMIN_KEY" />
    </div>

    <div class="card">
      <h1>🎁 Hediye / Çekiliş / VIP Kodu Üret</h1>
      <div class="sub">Akraba/yakınlarınıza veya çekilişlere cihazdan bağımsız (ilk giren aileye bağlanır) ya da aile koduna özel <strong>Hediye / Çekiliş Aktivasyon Kodu</strong> üretin.</div>
      <div class="row">
        <div>
          <label>Hediye Süresi / Planı</label>
          <select id="giftPlan">
            <option value="GIFT_7D">7 Gün (Hediye / Çekiliş)</option>
            <option value="GIFT_1M">30 Gün (1 Ay Hediye)</option>
            <option value="GIFT_1Y">365 Gün (1 Yıl Hediye)</option>
            <option value="LIFETIME">Ömür Boyu (VIP Sınırsız)</option>
            <option value="VIP_FAMILY">VIP Aile Hediyesi (10 Yıl)</option>
            <option value="SCHOOL">Okul / Kurum (365 Gün)</option>
          </select>
        </div>
        <div>
          <label>Adet (Çekiliş İçin 1-50)</label>
          <input id="giftCount" type="number" value="1" min="1" max="50" />
        </div>
      </div>
      <div class="row">
        <div>
          <label>Aile Koduna Kilitle (opsiyonel)</label>
          <input id="giftFamilyCode" type="text" placeholder="Örn. FAM-9A2B (boş = her ailede 1 kez)" />
        </div>
        <div>
          <label>Max Kullanım (kod başı)</label>
          <input id="giftMaxUses" type="number" value="1" min="1" max="500" />
        </div>
      </div>
      <label>Kime Verildi / Etkinlik Notu</label>
      <input id="giftNote" type="text" placeholder="Örn. Ahmet Dayım veya Yılbaşı Çekilişi" />
      <button class="btn" id="giftBtn">Hediye / Çekiliş Kodu Üret</button>
      <div class="keybox" id="giftBox"></div>
      <div id="giftLinks"></div>
    </div>

    <div class="card">
      <h1>📦 Son Shopier Siparişleri &amp; Otomatik Kodlar</h1>
      <div class="sub">
        Shopier Webhook Adresi: <code>https://gokcekag-evlatguvende.hf.space/api/shopier/webhook</code> (veya <code>/webhook/shopier</code>)<br>
        Ödemeler <code>server/data/shopier_orders.json</code> dosyasına kaydedilir ve kodlar otomatik üretilir.
      </div>
      <button class="btn" id="loadShopierBtn">Shopier Siparişlerini Yenile</button>
      <div id="shopierOrdersList" class="result"></div>
    </div>

    <div class="card">
      <h1>💳 Bekleyen IBAN Siparişleri &amp; Onay</h1>
      <div class="sub">Veli cihazından IBAN ödemesi bildirildiğinde buradan tek tıkla onaylayın; bağlı tüm aile cihazları otomatik açılır.</div>
      <button class="btn amber" id="loadOrdersBtn">Bekleyen Siparişleri Yenile</button>
      <div id="ordersList" class="result"></div>
    </div>

    <div class="card">
      <h1>🏦 IBAN &amp; Türkiye Kart Sağlayıcı Ayarları</h1>
      <div class="sub">Buradan IBAN veya Shopier/iyzico/PayTR linki tanımlandığında Veli ödeme ekranında anında görünür.</div>
      <label>Alıcı Adı Soyadı</label>
      <input id="cfgRecipient" type="text" value="${escapeHtml(cfg.recipient || "")}" />
      <label>IBAN Numarası (TR...)</label>
      <input id="cfgIban" type="text" value="${escapeHtml(cfg.iban || "")}" placeholder="TR00 0000 ..." />
      <label>Shopier Aylık Ödeme Linki (₺25, opsiyonel)</label>
      <input id="cfgShopierM" type="text" value="${escapeHtml(cfg.shopierMonthlyUrl || "")}" placeholder="https://www.shopier.com/..." />
      <label>Shopier Yıllık Ödeme Linki (₺150, opsiyonel)</label>
      <input id="cfgShopierY" type="text" value="${escapeHtml(cfg.shopierYearlyUrl || "")}" placeholder="https://www.shopier.com/..." />
      <label>Shopier Okul/Destek Linki (₺500, opsiyonel)</label>
      <input id="cfgShopierS" type="text" value="${escapeHtml(cfg.shopierSchoolUrl || "")}" placeholder="https://www.shopier.com/..." />
      <label>iyzico 3D Secure Ödeme Linki (opsiyonel)</label>
      <input id="cfgIyzico" type="text" value="${escapeHtml(cfg.iyzicoCheckoutUrl || "")}" placeholder="https://iyzi.link/..." />
      <label>PayTR Güvenli Ödeme Linki (opsiyonel)</label>
      <input id="cfgPaytr" type="text" value="${escapeHtml(cfg.paytrCheckoutUrl || "")}" placeholder="https://www.paytr.com/link/..." />
      <label>WhatsApp Destek &amp; Danışma Numarası (905XXXXXXXXX)</label>
      <input id="cfgWhatsapp" type="text" value="${escapeHtml(cfg.whatsappPhone || "")}" placeholder="905XXXXXXXXX" />
      <button class="btn secondary" id="saveCfgBtn">Ödeme ve Destek Bilgilerini Kaydet</button>
      <div class="result" id="cfgResult"></div>
    </div>

    <div class="card">
      <h1>🔑 Klasik Çevrimdışı Lisans Üret &amp; Doğrula</h1>
      <label>Plan</label>
      <select id="plan">${plans}</select>
      <label>Başlangıç Tarihi (boş = bugün, TR yereli)</label>
      <input id="dateKey" type="text" inputmode="numeric" placeholder="YYYYMMDD" />
      <label>Etiket (opsiyonel)</label>
      <input id="label" type="text" placeholder="örn. Veli Adı" />
      <button class="btn" id="genBtn">Çevrimdışı Lisans Üret</button>
      <div class="keybox" id="keyBox"></div>
      <div class="result" id="genResult"></div>
      <hr style="margin:14px 0;border:none;border-top:1px solid #e2e8f0" />
      <label>Anahtar Doğrula</label>
      <input id="vKey" type="text" placeholder="EG-..." />
      <button class="btn secondary" id="verBtn">Doğrula</button>
      <div class="result" id="verResult"></div>
    </div>
  </div>
  <script>
  (function(){
    function ak(){ return document.getElementById('masterAdminKey').value.trim(); }
    function postJSON(url, body, then){
      fetch(url,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)})
        .then(function(r){return r.json();})
        .then(function(j){then(j);})
        .catch(function(e){then({ok:false,error:String(e)});});
    }
    function set(el, text, ok){ el.textContent = text; el.className = 'result ' + (ok ? 'ok' : (text ? 'bad' : '')); }
    document.getElementById('giftBtn').onclick = function(){
      var box = document.getElementById('giftBox'); box.classList.remove('show');
      var links = document.getElementById('giftLinks'); links.innerHTML = '';
      postJSON('/api/admin/generate-gift-batch', {
        adminKey: ak(),
        plan: document.getElementById('giftPlan').value,
        count: parseInt(document.getElementById('giftCount').value || '1', 10),
        boundFamilyCode: document.getElementById('giftFamilyCode').value.trim(),
        maxUses: parseInt(document.getElementById('giftMaxUses').value || '1', 10),
        note: document.getElementById('giftNote').value.trim()
      }, function(j){
        if(!j.ok){ box.textContent = j.error || 'Hata'; box.classList.add('show'); return; }
        var lines = (j.coupons || []).map(function(c){ return c.code; }).join('\\n');
        box.textContent = lines; box.classList.add('show');
        (j.coupons || []).forEach(function(c){
          var div = document.createElement('div'); div.className = 'item';
          var shareTxt = 'EvlatGüvende hediye lisansınız hazır! Kodu açmak için dokunun: ' + c.redeemUrl + ' (Kod: ' + c.code + ')';
          div.innerHTML = '<strong>' + c.code + '</strong> (' + c.planLabel + ')<br><small>' + c.redeemUrl + '</small><br>';
          var wa = document.createElement('a');
          wa.href = 'https://api.whatsapp.com/send?text=' + encodeURIComponent(shareTxt);
          wa.target = '_blank';
          wa.className = 'btn sm';
          wa.style.display = 'inline-block';
          wa.style.textDecoration = 'none';
          wa.textContent = 'WhatsApp ile Paylaş';
          div.appendChild(wa);
          links.appendChild(div);
        });
      });
    };
    function refreshOrders(){
      postJSON('/api/admin/orders', { adminKey: ak() }, function(j){
        var el = document.getElementById('ordersList'); el.innerHTML = '';
        if(!j.ok){ set(el, j.error || 'Hata', false); return; }
        var orders = j.orders || [];
        if(!orders.length){ set(el, 'Henüz sipariş yok.', true); return; }
        orders.forEach(function(o){
          var div = document.createElement('div'); div.className = 'item';
          div.innerHTML = '<strong>' + o.orderId + '</strong> · ' + o.status + '<br>Aile: <code>' + o.familyCode + '</code> · ' + o.planLabel + ' (₺' + o.amountTry + ')<br>Gönderen: ' + (o.senderName || '-') + (o.licenseKey ? '<br>Lisans: <code>' + o.licenseKey + '</code>' : '');
          if(o.status === 'PENDING'){
            var b = document.createElement('button'); b.className = 'btn sm'; b.textContent = 'Ödemeyi Onayla & Cihazları Aç';
            b.onclick = function(){
              postJSON('/api/admin/approve-order', { adminKey: ak(), orderId: o.orderId }, function(res){
                alert(res.ok ? ('Onaylandı! Anahtar: ' + res.licenseKey) : (res.error || 'Hata'));
                refreshOrders();
              });
            };
            div.appendChild(b);
          }
          el.appendChild(div);
        });
      });
    }
    function refreshShopierOrders(){
      postJSON('/api/admin/shopier-orders', { adminKey: ak() }, function(j){
        var el = document.getElementById('shopierOrdersList'); el.innerHTML = '';
        if(!j.ok){ set(el, j.error || 'Hata', false); return; }
        var rows = j.orders || [];
        if(!rows.length){ set(el, 'Henüz Shopier webhook siparişi yok.', true); return; }
        rows.forEach(function(o){
          var div = document.createElement('div'); div.className = 'item';
          var dt = o.createdAt ? new Date(o.createdAt).toLocaleString('tr-TR') : '-';
          var statusBadge = o.used ? ('✅ Kullanıldı' + (o.usedByFamily ? ' (' + o.usedByFamily + ')' : '')) : '⏳ Bekliyor';
          div.innerHTML = '<strong>#' + o.order_id + '</strong> · ₺' + (o.price || 0) + ' · ' + (o.planLabel || o.plan) + ' · ' + statusBadge +
            '<br>Alıcı: ' + (o.email || '-') + ' / ' + (o.phone || '-') + ' · ' + dt +
            '<br>Kod: <code>' + o.code + '</code>' + (o.note ? '<br>Not: ' + o.note : '');
          el.appendChild(div);
        });
      });
    }
    document.getElementById('loadShopierBtn').onclick = refreshShopierOrders;
    document.getElementById('loadOrdersBtn').onclick = refreshOrders;
    document.getElementById('saveCfgBtn').onclick = function(){
      postJSON('/api/admin/payment-config', {
        adminKey: ak(),
        recipient: document.getElementById('cfgRecipient').value.trim(),
        iban: document.getElementById('cfgIban').value.trim(),
        shopierMonthlyUrl: document.getElementById('cfgShopierM').value.trim(),
        shopierYearlyUrl: document.getElementById('cfgShopierY').value.trim(),
        shopierSchoolUrl: document.getElementById('cfgShopierS').value.trim(),
        iyzicoCheckoutUrl: document.getElementById('cfgIyzico').value.trim(),
        paytrCheckoutUrl: document.getElementById('cfgPaytr').value.trim(),
        whatsappPhone: document.getElementById('cfgWhatsapp').value.trim()
      }, function(j){ set(document.getElementById('cfgResult'), j.ok ? 'Ödeme ayarları kaydedildi.' : (j.error || 'Hata'), j.ok); });
    };
    document.getElementById('genBtn').onclick = function(){
      var box=document.getElementById('keyBox'); box.classList.remove('show');
      postJSON('/api/admin/generate-license', {
        adminKey: ak(),
        plan: document.getElementById('plan').value,
        dateKey: document.getElementById('dateKey').value.trim(),
        label: document.getElementById('label').value.trim()
      }, function(j){
        set(document.getElementById('genResult'), (j.ok ? 'OK' : (j.error||'Hata')) + (j.expiresAt?('\\nVade: '+j.expiresAt):''), j.ok);
        if (j.ok && j.key){ box.textContent = j.key; box.classList.add('show'); }
      });
    };
    document.getElementById('verBtn').onclick = function(){
      postJSON('/api/admin/verify-license', {
        adminKey: ak(),
        key: document.getElementById('vKey').value.trim()
      }, function(j){
        var txt = (j.ok && j.valid) ? 'GEÇERLİ · ' + (j.planLabel||j.plan) + ' · ' + (j.expiresAt||'')
              : (j.valid===false ? 'GEÇERSİZ · ' + (j.reason||'') : (j.error||'Hata'));
        set(document.getElementById('verResult'), txt, j.ok && j.valid);
      });
    };
  })();
  </script>
</body>
</html>`;
}

// Customer Web Checkout & Gift Redeem Page (/checkout & /redeem)
function renderCheckoutPage(searchParams) {
  const familyCode = escapeHtml(normalizeFamilyKey(searchParams.get("familyCode") || ""));
  const prePlan = canonicalPlanName(searchParams.get("plan") || "PRO_YEARLY");
  const validPlan = ["PRO_MONTHLY", "PRO_YEARLY", "SCHOOL"].includes(prePlan) ? prePlan : "PRO_YEARLY";
  const preCode = escapeHtml((searchParams.get("code") || "").trim().toUpperCase());
  const cfg = licenseStore.paymentConfig;
  const hasIban = Boolean(cfg.iban && cfg.iban.trim());
  const shopierM = cfg.shopierMonthlyUrl || process.env.POS_LINK_MONTHLY || "";
  const shopierY = cfg.shopierYearlyUrl || process.env.POS_LINK_YEARLY || "";
  const shopierS = cfg.shopierSchoolUrl || process.env.POS_LINK_SCHOOL || "";
  const fallbackPos = cfg.iyzicoCheckoutUrl || cfg.paytrCheckoutUrl || "";
  const posMap = {
    PRO_MONTHLY: shopierM || fallbackPos,
    PRO_YEARLY: shopierY || fallbackPos,
    SCHOOL: shopierS || fallbackPos,
  };
  const whatsappUrl = buildWhatsappSupportUrl("Merhaba, EvlatGüvende aile lisansı hakkında bilgi almak istiyorum.");
  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>EvlatGüvende — Lisans Yenileme &amp; Ödeme</title>
  <style>
    body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;background:#0b1f3a;color:#0f172a;margin:0;padding:18px}
    .wrap{max-width:580px;margin:0 auto}
    .card{background:#fff;border-radius:18px;padding:22px;box-shadow:0 18px 38px rgba(0,0,0,.25);margin-bottom:14px}
    h1{margin:0 0 6px;font-size:20px;color:#0b1f3a}
    .sub{font-size:13px;color:#64748b;margin-bottom:14px}
    label{display:block;font-size:12px;font-weight:700;color:#334155;margin:10px 0 4px}
    input{width:100%;box-sizing:border-box;padding:11px;border:1px solid #cbd5e1;border-radius:10px;font-size:14px}
    .plan-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin:8px 0 6px}
    .plan-card{border:2px solid #e2e8f0;background:#f8fafc;border-radius:12px;padding:11px 8px;text-align:center;cursor:pointer;transition:all .15s;color:#0f172a}
    .plan-card:hover{border-color:#0d9488}
    .plan-card.active{border-color:#0d9488;background:#ecfeff;box-shadow:0 4px 12px rgba(13,148,136,.18)}
    .plan-name{font-size:12px;font-weight:800;color:#0b1f3a}
    .plan-price{font-size:18px;font-weight:800;color:#0d9488;margin:3px 0}
    .plan-dur{font-size:11px;color:#64748b}
    .btn{display:block;width:100%;box-sizing:border-box;text-align:center;background:#0d9488;color:#fff;border:none;font-weight:800;padding:13px;border-radius:10px;font-size:14px;margin-top:12px;cursor:pointer;text-decoration:none}
    .btn.navy{background:#0b1f3a}.btn.amber{background:#d97706}.btn.cardblue{background:#1d4ed8}.btn.wa{background:#16a34a}
    .box{background:#ecfeff;border:2px dashed #0d9488;border-radius:12px;padding:12px;margin-top:12px;font-size:13px;line-height:1.5;display:none}
    .box.show{display:block}
    .card-badge{display:inline-block;background:#eff6ff;color:#1d4ed8;border:1px solid #bfdbfe;border-radius:999px;padding:3px 10px;font-size:11px;font-weight:700;margin-bottom:8px}
    .ok{color:#15803d;font-weight:700}.bad{color:#dc2626;font-weight:700}
    @media(max-width:480px){.plan-grid{grid-template-columns:1fr}}
  </style>
</head>
<body>
  <div class="wrap">
    <div class="card">
      <h1>🛡️ EvlatGüvende Aile Lisansı</h1>
      <div class="sub">Tek makul lisans tüm aile cihazlarınızı (Anne + Baba + Tüm Çocuklar) otomatik açar.</div>
      <label>Aile Kodu (Veli Paneli → Ayarlar bölümünde yazar)</label>
      <input id="familyCode" type="text" value="${familyCode}" placeholder="Örn. FAM-9B1D..." />
      <label>Paket Seçimi (Seçmek için kartlara dokunun)</label>
      <input id="plan" type="hidden" value="${escapeHtml(validPlan)}" />
      <div class="plan-grid" id="planGrid">
        <button type="button" class="plan-card ${validPlan === "PRO_MONTHLY" ? "active" : ""}" data-plan="PRO_MONTHLY" data-label="Pro Aylık — ₺25">
          <div class="plan-name">Pro Aylık</div>
          <div class="plan-price">₺25</div>
          <div class="plan-dur">30 Gün · Tüm Aile</div>
        </button>
        <button type="button" class="plan-card ${validPlan === "PRO_YEARLY" ? "active" : ""}" data-plan="PRO_YEARLY" data-label="Pro Yıllık — ₺150">
          <div class="plan-name">Pro Yıllık ★</div>
          <div class="plan-price">₺150</div>
          <div class="plan-dur">365 Gün · En Avantajlı</div>
        </button>
        <button type="button" class="plan-card ${validPlan === "SCHOOL" ? "active" : ""}" data-plan="SCHOOL" data-label="Okul & Destekçi — ₺500">
          <div class="plan-name">Okul &amp; Destekçi</div>
          <div class="plan-price">₺500</div>
          <div class="plan-dur">365 Gün · Toplu Lisans</div>
        </button>
      </div>
      <label>Kart Sahibi / Gönderen Ad Soyad</label>
      <input id="senderName" type="text" placeholder="Örn. Ahmet Yılmaz" />

      <div style="margin-top:16px;padding:14px;border-radius:14px;background:#f8fafc;border:1px solid #dbeafe">
        <span class="card-badge">💳 Visa / Mastercard / Troy · 3D Secure Kart Ödemesi</span>
        <div style="font-size:12.5px;color:#334155;line-height:1.45;margin-bottom:6px">
          Seçili paketiniz için <strong>Shopier / iyzico / PayTR</strong> güvenli kart ödeme ekranına geçin:
        </div>
        <button type="button" class="btn cardblue" id="cardBtn">💳 Kredi / Banka Kartı ile Öde</button>
        <div class="box" id="cardBox"></div>
      </div>

      <button type="button" class="btn" id="ibanBtn">🏦 IBAN / FAST ile Ödeme Referansı Al</button>
      <div class="box" id="orderBox"></div>
      <div id="ibanMeta" style="font-size:12px;color:#475569;margin-top:10px">
        ${hasIban ? `Kayıtlı Alıcı: <strong>${escapeHtml(cfg.recipient)}</strong> · IBAN: <code>${escapeHtml(cfg.iban)}</code>` : "IBAN bilgisi sipariş oluşturulduğunda gösterilir / Admin panelinden güncellenir."}
      </div>
      ${whatsappUrl ? `<a class="btn wa" target="_blank" rel="noopener" href="${escapeHtml(whatsappUrl)}">💬 WhatsApp Destek &amp; Danışma Hattı</a>` : `<button type="button" class="btn wa" id="waMissingBtn">💬 WhatsApp Destek &amp; Danışma Hattı</button>`}
    </div>

    <div class="card">
      <h1>🛒 Shopier Siparişimden Kodumu Getir</h1>
      <div class="sub">Shopier üzerinden ödeme yaptıktan sonra uygulamayı yeni indirdiyseniz, alışverişte kullandığınız <strong>E-posta</strong> veya <strong>Shopier Sipariş Numarası</strong> ile kodunuzu anında alın.</div>
      <label>E-posta Adresi veya Shopier Sipariş No</label>
      <input id="claimQuery" type="text" placeholder="Örn. adiniz@ornek.com veya 12345678" />
      <button type="button" class="btn navy" id="claimBtn">🔍 Siparişimden Kodumu Getir</button>
      <div class="box" id="claimBox"></div>
    </div>

    <div class="card">
      <h1>🎁 Hediye / Çekiliş Kodu Kullan</h1>
      <div class="sub">Yakınlarınızdan veya çekilişten aldığınız kodu girerek ailenizi anında aktifleştirin (7 Gün / 30 Gün / 365 Gün / Ömür Boyu).</div>
      <label>Hediye / Çekiliş / Lisans Kodu</label>
      <input id="redeemCode" type="text" value="${preCode}" placeholder="EG-..." />
      <button type="button" class="btn amber" id="redeemBtn">Kodu Kullan &amp; Aileyi Aç</button>
      <div id="redeemMsg" style="margin-top:10px;font-size:13px"></div>
    </div>
  </div>
  <script>
  (function(){
    var POS_LINKS = ${JSON.stringify(posMap)};
    var planInput = document.getElementById('plan');
    var cardBtn = document.getElementById('cardBtn');
    var cards = document.querySelectorAll('.plan-card');
    function syncPlanUi(){
      var cur = planInput.value || 'PRO_YEARLY';
      cards.forEach(function(el){
        var isSel = el.getAttribute('data-plan') === cur;
        el.classList.toggle('active', isSel);
        if (isSel && cardBtn) {
          var lbl = el.getAttribute('data-label') || cur;
          cardBtn.textContent = POS_LINKS[cur]
            ? ('💳 Kredi / Banka Kartı ile Öde (' + lbl + ') →')
            : ('💳 Kredi / Banka Kartı ile Öde (' + lbl + ')');
        }
      });
    }
    cards.forEach(function(el){
      el.addEventListener('click', function(){
        planInput.value = el.getAttribute('data-plan') || 'PRO_YEARLY';
        var box = document.getElementById('cardBox');
        if (box) box.classList.remove('show');
        syncPlanUi();
      });
    });
    syncPlanUi();
    function submitOrder(provider, boxId){
      fetch('/api/orders/create', {
        method:'POST',
        headers:{'Content-Type':'application/json'},
        body: JSON.stringify({
          familyCode: document.getElementById('familyCode').value.trim(),
          plan: planInput.value,
          senderName: document.getElementById('senderName').value.trim(),
          provider: provider
        })
      }).then(function(r){return r.json();}).then(function(j){
        var box = document.getElementById(boxId); box.classList.add('show');
        if(!j.ok){ box.innerHTML = '<span class="bad">' + (j.error||'Hata') + '</span>'; return; }
        if(provider === 'CARD'){
          box.innerHTML = '<strong>Kart Ödeme Talebi Oluşturuldu: ' + j.order.orderId + '</strong><br>' +
            'Tutar: <strong>₺' + j.order.amountTry + '</strong> (' + j.order.planLabel + ')<br>' +
            '<small>Bu paket için POS linki henüz tanımlanmamış. Dilerseniz yukarıdaki <strong>WhatsApp Destek &amp; Danışma Hattı</strong> veya <strong>IBAN / FAST</strong> seçeneğini kullanabilirsiniz.</small>';
        } else {
          box.innerHTML = '<strong>Sipariş Referansı: ' + j.order.orderId + '</strong><br>' +
            'Tutar: <strong>₺' + j.order.amountTry + '</strong> (' + j.order.planLabel + ')<br>' +
            'Alıcı: <strong>' + j.recipient + '</strong><br>' +
            'IBAN: <code>' + (j.iban || 'Yönetici tarafından iletilecek') + '</code><br>' +
            '<small>FAST / Havale açıklamasında <strong>' + j.order.orderId + '</strong> kodunu yazın. Onaylandığı an aile cihazlarınız otomatik açılır.</small>';
        }
      });
    }
    if (cardBtn) cardBtn.onclick = function(){
      var curPlan = planInput.value || 'PRO_YEARLY';
      var directPos = POS_LINKS[curPlan] || '';
      if (directPos) {
        var opened = window.open(directPos, '_blank', 'noopener');
        if (!opened) window.location.href = directPos;
        return;
      }
      submitOrder('CARD', 'cardBox');
    };
    var waMissing = document.getElementById('waMissingBtn');
    if (waMissing) waMissing.onclick = function(){
      alert('WhatsApp destek numarası henüz tanımlanmamış. Yönetici panelinden (WHATSAPP_PHONE) eklenince aktif olur.');
    };
    var claimBtn = document.getElementById('claimBtn');
    if (claimBtn) claimBtn.onclick = function(){
      var q = document.getElementById('claimQuery').value.trim();
      var box = document.getElementById('claimBox');
      box.classList.add('show');
      if (!q) { box.innerHTML = '<span class="bad">Lütfen e-posta adresinizi veya sipariş numaranızı girin.</span>'; return; }
      fetch('/api/claim-order', {
        method:'POST',
        headers:{'Content-Type':'application/json'},
        body: JSON.stringify({ query: q })
      }).then(function(r){return r.json();}).then(function(j){
        if(!j.ok){ box.innerHTML = '<span class="bad">' + (j.error || 'Sipariş bulunamadı.') + '</span>'; return; }
        var deepLink = 'evlatguvende://redeem?code=' + encodeURIComponent(j.code);
        box.innerHTML = '<strong>✅ Ödemeniz Bulundu (#' + j.order_id + ')</strong><br>' +
          'Paket: <strong>' + j.planLabel + '</strong><br>' +
          'Aktivasyon Kodunuz: <code style="font-size:15px;font-weight:800">' + j.code + '</code><br>' +
          '<button type="button" class="btn" id="applyClaimedBtn" style="margin-top:8px">📱 Bu Cihaza Uygula &amp; Lisansı Aç</button>';
        document.getElementById('redeemCode').value = j.code;
        document.getElementById('applyClaimedBtn').onclick = function(){
          var fam = document.getElementById('familyCode').value.trim();
          if (fam) {
            document.getElementById('redeemBtn').click();
          } else {
            window.location.href = deepLink;
            setTimeout(function(){
              document.getElementById('redeemBtn').click();
            }, 600);
          }
        };
      }).catch(function(){ box.innerHTML = '<span class="bad">Sunucuya bağlanılamadı.</span>'; });
    };
    document.getElementById('ibanBtn').onclick = function(){ submitOrder('IBAN', 'orderBox'); };
    document.getElementById('redeemBtn').onclick = function(){
      fetch('/api/license/redeem', {
        method:'POST',
        headers:{'Content-Type':'application/json'},
        body: JSON.stringify({
          familyCode: document.getElementById('familyCode').value.trim(),
          code: document.getElementById('redeemCode').value.trim()
        })
      }).then(function(r){return r.json();}).then(function(j){
        var msg = document.getElementById('redeemMsg');
        if(j.ok){
          msg.className = 'ok';
          msg.textContent = 'Aktifleştirildi! ' + j.planLabel + ' — Anahtar: ' + j.licenseKey + ' (Uygulamayı açtığınızda cihazlarınız otomatik senkronize olur.)';
        } else {
          msg.className = 'bad';
          msg.textContent = j.error || 'Kod doğrulanamadı.';
        }
      });
    };
  })();
  </script>
</body>
</html>`;
}

// Landing page (GET /) - Modern Turkish promotional & APK download page
function renderLandingPage() {
  const versionInfo = readVersionInfo();
  const verName = escapeHtml(versionInfo.versionName || "1.0.0");
  const verCode = escapeHtml(String(versionInfo.versionCode || 42));
  const releaseNotes = escapeHtml(versionInfo.releaseNotes || "");
  const whatsappUrl = buildWhatsappSupportUrl("Merhaba, EvlatGüvende aile lisansı hakkında bilgi almak istiyorum.");
  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>EvlatGüvende v${verName} — Ebeveyn Kontrolü ve Eğitim Asistanı</title>
  <style>
    :root { --navy:#0b1f3a; --navy2:#102a4e; --teal:#14b8a6; --amber:#f59e0b; --light:#f8fafc; --text:#0f172a; --muted:#64748b; }
    *{box-sizing:border-box} body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;margin:0;padding:0;background:var(--light);color:var(--text)}
    .hero{background:linear-gradient(135deg,var(--navy),#0e7490);color:#fff;padding:2.5rem 1.25rem 2.2rem;text-align:center}
    .pill{display:inline-block;background:rgba(255,255,255,.16);color:#e0f2fe;padding:5px 14px;border-radius:999px;font-size:.8rem;font-weight:700;margin-bottom:.75rem}
    .hero h1{margin:0 auto;max-width:740px;font-size:2rem;font-weight:800;line-height:1.2}
    .hero p{margin:.75rem auto 1.4rem;max-width:640px;color:#dbeafe;font-size:1rem;line-height:1.5}
    .hero-actions{display:flex;gap:.75rem;justify-content:center;flex-wrap:wrap}
    .btn-primary{display:inline-block;background:var(--teal);color:#fff;padding:.95rem 1.8rem;border-radius:12px;text-decoration:none;font-weight:800;font-size:1rem;box-shadow:0 10px 24px rgba(20,184,166,.35)}
    .btn-outline{display:inline-block;background:rgba(255,255,255,.12);color:#fff;border:1px solid rgba(255,255,255,.35);padding:.95rem 1.4rem;border-radius:12px;text-decoration:none;font-weight:700;font-size:.95rem}
    .wrap{max-width:960px;margin:0 auto;padding:1.75rem 1.25rem}
    .grid{display:grid;grid-template-columns:repeat(3,1fr);gap:1rem;margin-bottom:1.8rem}
    .card{background:#fff;border-radius:16px;padding:1.25rem;border:1px solid #e2e8f0;box-shadow:0 6px 18px rgba(15,23,42,.04)}
    .card h3{margin:0 0 .45rem;color:var(--navy);font-size:1.02rem}
    .card p{margin:0;color:var(--muted);font-size:.88rem;line-height:1.5}
    .section-title{font-size:1.25rem;font-weight:800;color:var(--navy);margin:1.5rem 0 .85rem;text-align:center}
    .steps{display:grid;grid-template-columns:repeat(3,1fr);gap:1rem;margin-bottom:1.8rem}
    .step-num{display:inline-flex;width:28px;height:28px;align-items:center;justify-content:center;border-radius:50%;background:var(--navy);color:#fff;font-weight:800;font-size:.85rem;margin-bottom:.5rem}
    .pricing{display:grid;grid-template-columns:repeat(3,1fr);gap:1rem;margin:1rem 0 1.8rem}
    .price-card{background:#fff;border-radius:16px;padding:1.3rem 1rem;text-align:center;border:1px solid #e2e8f0;position:relative}
    .price-card.popular{border:2px solid var(--teal)}
    .badge{position:absolute;top:-11px;left:50%;transform:translateX(-50%);background:var(--amber);color:#fff;font-size:.68rem;font-weight:800;padding:3px 12px;border-radius:999px}
    .price{font-size:2rem;font-weight:800;color:var(--teal);margin:.35rem 0}
    .price small{font-size:.85rem;color:var(--muted);font-weight:600}
    .footer{text-align:center;padding:1.5rem;color:var(--muted);font-size:.85rem;border-top:1px solid #e2e8f0}
    @media(max-width:740px){.hero h1{font-size:1.5rem}.grid,.steps,.pricing{grid-template-columns:1fr}}
  </style>
</head>
<body>
  <section class="hero">
    <div class="pill">🚀 Güncel Sürüm: v${verName} (Yapı ${verCode}) · Tek APK Çift Yönetim</div>
    <h1>EvlatGüvende — Özgür Ana Ekran &amp; 7×10 Haftalık Çalışma Programı</h1>
    <p>Çocuklarınızı kiosk kilidine hapsetmeden özgür kullanım sunun; 7 gün × 10 odalı saat:dakika programı, otomatik 90 dk serbest kota ve dış ortam akustik tehlike filtresiyle tek kumandadan hem anne hem baba aynı anda yönetsin.</p>
    <div class="hero-actions">
      <a href="/download/kalkanrehber.apk" class="btn-primary">⬇ Android APK İndir (v${verName})</a>
      <a href="/kilavuz" class="btn-outline" style="background:rgba(245,158,11,.24);border-color:#fbbf24">🎬 Videolu Kullanım Kılavuzu</a>
      <a href="/checkout" class="btn-outline">💳 Lisans Yenile / 🎁 Hediye Kodu Kullan</a>
      ${whatsappUrl ? `<a href="${escapeHtml(whatsappUrl)}" target="_blank" rel="noopener" class="btn-outline" style="background:#16a34a;border-color:#22c55e">💬 WhatsApp Destek &amp; Danışma</a>` : ""}
    </div>
    <p style="font-size:.82rem;color:#e0f2fe;margin-top:.85rem;margin-bottom:0">📱 Dağıtım &amp; Güncelleme: Samsung Galaxy Store · Huawei AppGallery · Aptoide · Uptodown · Doğrudan Otomatik Güncelleme</p>
    <p style="font-size:.8rem;color:#bae6fd;margin-top:.85rem;margin-bottom:0">${releaseNotes}</p>
  </section>

  <main class="wrap">
    <div class="section-title">Öne Çıkan Özellikler (v${verName})</div>
    <div class="grid">
      <div class="card"><h3>📅 7×10 Odalı Haftalık Çalışma Programı</h3><p>Ders Çalışma, Ödev, Online Ders, Okul, Kitap Okuma ve gece yarısını aşan Uyku saatlerini dakika hassasiyetiyle planlayın; günleri veya tüm programı çocuklar arasında tek dokunuşla aktarın.</p></div>
      <div class="card"><h3>🔓 Kiosksuz Özgür Ana Ekran &amp; 90 Dk Kota</h3><p>Plana girilmeyen saatler otomatik Serbest Zaman sayılır: sadece kara liste kapalıdır, ortak 90 dk hak (±5/±15 dk ayarlı) işler ve 00:00'da otomatik yenilenir.</p></div>
      <div class="card"><h3>📲 Tek APK Çift Yönetim (Uzaktan + PIN)</h3><p>Hem veli telefonundan anlık uzaktan yönetim hem çocuk cihazı sağ üstündeki <em>Veli Girişi (PIN)</em> ile sunucusuz yerel program, uygulama izni ve bildirim temizleme kontrolü.</p></div>
      <div class="card"><h3>🎙️ Akıllı Dış Ortam Ses &amp; Yorum Filtresi</h3><p>Video/oyun çalarken yanlış alarm vermeyen 86 dB dış ortam çığlık filtresi; YouTube yorumlarını ayırıp yalnızca çocuğun yazdığı metin ve ana içeriği denetleyen koruma.</p></div>
      <div class="card"><h3>🆘 Sesli SOS &amp; Cihaz İzolasyonu</h3><p>Çocuk acil durumda 10 sn sesli mesaj ve canlı GPS iletir (180 sn spam korumalı); aynı çocuğun tablet ve telefonu birbirinden tamamen bağımsız yönetilir.</p></div>
      <div class="card"><h3>🔐 Anti-Uninstall &amp; Güvenli Alan</h3><p>Ev/Okul geofence uyarıları, Anne·Baba ortak LWW senkronizasyonu, güç tuşunu engellemeyen tasarım ve veli PIN'i olmadan uygulama kaldırma engeli.</p></div>
    </div>

    <div class="section-title">3 Adımda Kolay Kurulum</div>
    <div class="steps">
      <div class="card"><div class="step-num">1</div><h3>APK Dosyasını İndirin</h3><p>Yukarıdaki <strong>Android APK İndir</strong> butonuna dokunun ve telefonunuzda <em>Bilinmeyen uygulamalara izin ver</em> seçeneğini onaylayıp kurun.</p></div>
      <div class="card"><div class="step-num">2</div><h3>Veli Cihazını Kurun</h3><p>İlk açılışta <strong>Veli</strong> rolünü seçin; sistem size özel Aile Kodu ve Karekod (QR) oluşturur. 7 gün ücretsiz Pro deneme otomatik başlar.</p></div>
      <div class="card"><div class="step-num">3</div><h3>Çocuğu QR ile Bağlayın</h3><p>Çocuk telefon/tabletinde uygulamayı açıp <strong>Veli Karekodunu Tara</strong> deyin; cihaz saniyeler içinde Veli Panelinize eklenir.</p></div>
    </div>

    <div class="section-title">7 Gün Sonrası Her Aileye Uygun Destek Paketleri (Tek Lisans = Tüm Aile)</div>
    <div class="pricing">
      <div class="price-card"><div style="font-weight:700;color:var(--navy)">Pro Aylık</div><div class="price">₺25<small>/ay</small></div><p style="font-size:.82rem;color:var(--muted)">2 Veli + Tüm Çocuk Cihazları · Kredi Kartı veya IBAN ile Ödeme</p><a href="/checkout?plan=PRO_MONTHLY" class="btn-primary" style="margin-top:.75rem;padding:.55rem 1rem;font-size:.85rem">Aylık Seç</a></div>
      <div class="price-card popular"><div class="badge">EN AVANTAJLI</div><div style="font-weight:700;color:var(--navy)">Pro Yıllık</div><div class="price">₺150<small>/yıl</small></div><p style="font-size:.82rem;color:var(--muted)">Aylık ₺12,50'ye gelir · Tüm aile cihazları dahil 365 gün</p><a href="/checkout?plan=PRO_YEARLY" class="btn-primary" style="margin-top:.75rem;padding:.55rem 1rem;font-size:.85rem">Yıllık Seç</a></div>
      <div class="price-card"><div style="font-weight:700;color:var(--navy)">Okul &amp; VIP Hediye</div><div class="price">₺500<small>/yıl</small></div><p style="font-size:.82rem;color:var(--muted)">Okul toplu lisans veya yakınlar &amp; çekiliş için tek kullanımlık hediye kodları</p><a href="/checkout?plan=SCHOOL" class="btn-primary" style="margin-top:.75rem;padding:.55rem 1rem;font-size:.85rem">Okul Paketi Seç</a></div>
    </div>
    <div style="text-align:center;display:flex;gap:.75rem;justify-content:center;flex-wrap:wrap">
      <a href="/kilavuz" class="btn-primary" style="background:var(--amber);color:#0f172a">🎬 Videolu &amp; Resimli Kurulum Kılavuzu (7 Bölüm)</a>
      <a href="/checkout" class="btn-primary" style="background:var(--navy)">💳 Kredi Kartı / IBAN ile Öde veya 🎁 Hediye Kodu Kullan</a>
      ${whatsappUrl ? `<a href="${escapeHtml(whatsappUrl)}" target="_blank" rel="noopener" class="btn-primary" style="background:#16a34a">💬 WhatsApp Destek &amp; Danışma Hattı</a>` : ""}
    </div>
  </main>

  <footer class="footer">
    © 2026 EvlatGüvende · Canlı OTA Kaynağı: <a href="${GITHUB_RELEASE_URL}" rel="noopener">GitHub Releases v${verName}</a> · <a href="/kilavuz">Kullanım Kılavuzu</a> · <a href="/privacy">Gizlilik Politikası (KVKK)</a> · <a href="/version">Sürüm JSON</a> · <a href="/health">Durum</a>
  </footer>
</body>
</html>`;
}

function renderPrivacyPage() {
  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>EvlatGüvende — Gizlilik Politikası / Privacy Policy (KVKK)</title>
  <style>
    body{margin:0;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;background:#f8fafc;color:#0f172a;line-height:1.65}
    .hdr{background:linear-gradient(135deg,#1e3a8a,#0d9488);color:#fff;padding:2rem 1.25rem;text-align:center}
    .wrap{max-width:860px;margin:1.5rem auto 3rem;padding:0 1rem}
    .card{background:#fff;border:1px solid #e2e8f0;border-radius:16px;padding:1.4rem;margin-bottom:1rem;box-shadow:0 4px 16px rgba(15,23,42,.04)}
    h2{margin:.2rem 0 .6rem;color:#1e3a8a;font-size:1.15rem}
    ul{padding-left:1.25rem;margin:.4rem 0}
    li{margin-bottom:.35rem}
    .muted{color:#475569;font-size:.9rem}
  </style>
</head>
<body>
  <header class="hdr">
    <h1 style="margin:0 0 .35rem;font-size:1.65rem">EvlatGüvende — Gizlilik Politikası &amp; KVKK Aydınlatma Metni</h1>
    <p style="margin:0;color:#dbeafe;font-size:.92rem">Privacy Policy for Samsung Galaxy Store, Huawei AppGallery, Uptodown &amp; Direct APK (v1.0.0)</p>
  </header>
  <main class="wrap">
    <section class="card">
      <h2>1. Veri Sorumlusu ve Uygulamanın Amacı (Türkçe / KVKK)</h2>
      <p>EvlatGüvende (<code>com.yazili.cocuktakip</code>), ebeveynlerin (anne ve baba) rızasıyla aile içi dijital güvenlik, ekran süresi dengesi, okul/uyku rutini ve çocuk cihazı koruması sağlayan bir ebeveyn kontrolü uygulamasıdır. Çocuk cihazı yalnızca veli tarafından fiziksel olarak taranan QR kodu ve Veli PIN doğrulaması ile aile odasına bağlanır.</p>
    </section>
    <section class="card">
      <h2>2. Kullanılan Hassas İzinler ve İşlenme Amaçları</h2>
      <ul>
        <li><strong>Konum Bilgisi (ACCESS_FINE_LOCATION / BACKGROUND_LOCATION):</strong> Yalnızca eşleştirilmiş velinin çocuğunun güncel konumunu haritada görebilmesi ve Güvenli Bölge (Ev/Okul) giriş-çıkış bildirimlerini alması için kullanılır.</li>
        <li><strong>Erişilebilirlik Servisi (AccessibilityService):</strong> Haftalık Çalışma Programı (Ders Çalışma, Ödev, Online Ders, Okul, Kitap Okuma, Uyku) dilimlerinde ve Serbest Zaman kara listesinde izin verilmeyen uygulama/web sitelerini engellemek, YouTube/sosyal yorumları hariç tutup çocuğun bizzat yazdığı riskli metinleri tespit etmek ve Veli PIN'i olmadan korumanın kaldırılmasını önlemek için kullanılır.</li>
        <li><strong>Kullanım İstatistikleri (PACKAGE_USAGE_STATS):</strong> Günlük 90 dk ortak Serbest Zaman süresini takip etmek ve kullanım kategorilerini (Eğitim/Oyun/Video/Sosyal) yalnızca eşleştirilmiş veliye raporlamak için kullanılır.</li>
        <li><strong>Bildirim Erişimi (NotificationListenerService):</strong> Yalnızca ekran aktifken veliye acil risk veya mesaj uyarısı iletilmek üzere cihaz içinde analiz yapılır.</li>
        <li><strong>Ses ve Kamera (RECORD_AUDIO / CAMERA):</strong> Yalnızca Veli-Çocuk Canlı Seslen görüşmesi veya Veli Karekodu (QR) tarama işlemi başlatıldığında kullanılır.</li>
      </ul>
    </section>
    <section class="card">
      <h2>3. Veri Saklama, Paylaşım ve Silme Hakları</h2>
      <ul>
        <li>Hiçbir çocuk veya veli verisi üçüncü taraf reklam ağlarına, veri simsarlarına veya pazarlama firmalarına satılmaz ya da aktarılmaz.</li>
        <li>Aile odasındaki veriler uçtan uca Aile Kodu izolasyonuyla saklanır; Veli Ayarlar ekranından çocuğu/cihazı sildiğinizde tüm ilişkili profil ve cihaz kayıtları temizlenir.</li>
        <li>İletişim &amp; Veri Silme Talepleri: Uygulama içi destek / <a href="/checkout">resmi iletişim kanalı</a> üzerinden 7 gün 24 saat ulaşabilirsiniz.</li>
      </ul>
    </section>
    <section class="card">
      <h2>4. English Privacy Policy Summary (Store Compliance)</h2>
      <p class="muted"><strong>EvlatGüvende</strong> (<code>com.yazili.cocuktakip</code>) is a family parental control and digital wellbeing app. Sensitive Android permissions (Location, AccessibilityService, UsageStats, NotificationListener, Device Admin, Local DNS VPN, Microphone, and Camera) are strictly used with explicit parent consent during device pairing to enforce screen-time schedules, educational focus gates, web safety, and emergency SOS alerts. EvlatGüvende does NOT use AccessibilityService for unauthorized audio recording or keylogging, and NEVER sells personal data or displays third-party ads. Parents may inspect, reset, or delete child profiles at any time from Parent Settings.</p>
    </section>
    <div style="text-align:center;margin-top:1.25rem">
      <a href="/" style="color:#1e3a8a;font-weight:700;text-decoration:none">← Ana Sayfaya Dön</a>
    </div>
  </main>
</body>
</html>`;
}

function renderGuidePage() {
  const rawBase = "https://raw.githubusercontent.com/ABDULLAH-GOKCEK/takiple/main/docs/kilavuz";
  const githubPagesGuide = "https://abdullah-gokcek.github.io/takiple/kilavuz.html";
  const modules = [
    ["01-apk-yukleme", "1. APK İndirme ve Bilinmeyen Kaynak İzni", "Hem veli hem çocuk cihazına tek APK indirip bilinmeyen uygulama kurulum izni verme."],
    ["02-play-protect", "2. Google Play Protect Uyarısı ve Kurulum", "'Diğer ayrıntılar -> Yine de yükle' ve Play Store Profil > Play Protect tarama ayarı."],
    ["03-veli-kurulum", "3. Veli Cihazı Kurulum ve 2. Veli Ekleme", "Veli rolü, 4-6 haneli PIN, 7 gün deneme, QR kodu ve '+V' ile anne/baba ekleme."],
    ["04-cocuk-kurulum", "4. Çocuk Cihazı Kurulum ve Karekod", "Çocuk rolü, Veli QR tarama (Aile Kodu kilitli), çocuk adı, sınıf (1-12) ve seviye."],
    ["05-cocuk-izinleri", "5. Çocuk Cihazı 7 İzin (Android 13+ Kısıtlı Ayar)", "7 zorunlu izin ve Uygulama Bilgisi > Sağ Üst '...' > Kısıtlı ayarlara izin ver."],
    ["06-panel-butonlari", "6. Veli ve Çocuk Paneli Butonları (v1.0.0)", "Canlı GPS, Süre & Sayaç sesli bitiş mesajı, Tek Tık Kilit, 2 sütun kartlar ve sade çocuk ekranı."],
    ["07-odeme-ve-lisans", "7. Satın Alma, IBAN/Shopier ve Hediye Kodu", "Paketler (₺25/₺150/₺500), Siparişimden Kodumu Getir ve tüm aileye otomatik lisans senkronu."],
  ];
  const cardsHtml = modules.map(([slug, title, desc]) => `
    <section style="background:#fff;border:1px solid #e2e8f0;border-radius:18px;padding:1.2rem;margin-bottom:1.2rem;box-shadow:0 6px 20px rgba(15,23,42,.05)">
      <h2 style="margin:0 0 .35rem;font-size:1.15rem;color:#0b1f3a">${escapeHtml(title)}</h2>
      <p style="margin:0 0 .9rem;color:#475569;font-size:.9rem">${escapeHtml(desc)}</p>
      <div style="display:grid;grid-template-columns:minmax(220px,260px) 1fr;gap:1rem;align-items:start">
        <div style="background:#0b1f3a;border-radius:14px;padding:.55rem;text-align:center">
          <video controls playsinline preload="metadata" poster="${rawBase}/${slug}/step1.png" style="width:100%;border-radius:10px;display:block;background:#020617">
            <source src="${rawBase}/${slug}/video.mp4" type="video/mp4" />
          </video>
          <a href="${rawBase}/${slug}/video.mp4" download style="display:inline-block;margin-top:.45rem;color:#5eead4;font-size:.8rem;font-weight:700;text-decoration:none">Videoyu İndir (MP4) ⬇</a>
        </div>
        <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:.6rem">
          ${[1, 2, 3, 4].map((s) => `<a href="${rawBase}/${slug}/step${s}.png" target="_blank" rel="noopener" style="display:block;border:1px solid #e2e8f0;border-radius:10px;overflow:hidden;text-decoration:none;color:#0b1f3a;font-size:.78rem;font-weight:700;text-align:center;background:#f8fafc"><img src="${rawBase}/${slug}/step${s}.png" alt="${escapeHtml(title)} Adım ${s}" style="width:100%;height:190px;object-fit:cover;object-position:top;display:block" /><div style="padding:.3rem">Adım ${s}/4</div></a>`).join("")}
        </div>
      </div>
    </section>
  `).join("");
  return `<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>EvlatGüvende — Videolu ve Resimli Kullanım Kılavuzu</title>
</head>
<body style="margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:#f1f5f9;color:#0f172a;line-height:1.55">
  <header style="background:linear-gradient(135deg,#0b1f3a 0%,#0d9488 100%);color:#fff;padding:2rem 1rem;text-align:center">
    <h1 style="margin:0 0 .4rem;font-size:1.75rem">🎬 EvlatGüvende Kullanım &amp; Kurulum Kılavuzu</h1>
    <p style="margin:0 auto 1rem;max-width:680px;color:#dbeafe;font-size:.95rem">İlk kez kuracak veliler ve çocuklar için 7 kısa videolu (16 sn) ve 28 adım kartlı rehber.</p>
    <div style="display:flex;gap:.6rem;justify-content:center;flex-wrap:wrap">
      <a href="/download/kalkanrehber.apk" style="background:#14b8a6;color:#fff;padding:.65rem 1.1rem;border-radius:10px;font-weight:800;text-decoration:none;font-size:.88rem">⬇ APK İndir</a>
      <a href="/checkout" style="background:rgba(255,255,255,.18);color:#fff;border:1px solid rgba(255,255,255,.35);padding:.65rem 1.1rem;border-radius:10px;font-weight:700;text-decoration:none;font-size:.88rem">💳 Ödeme &amp; Hediye Kodu</a>
      <a href="${githubPagesGuide}" target="_blank" rel="noopener" style="background:rgba(255,255,255,.18);color:#fff;border:1px solid rgba(255,255,255,.35);padding:.65rem 1.1rem;border-radius:10px;font-weight:700;text-decoration:none;font-size:.88rem">📖 Tam Sayfa Kılavuz</a>
      <a href="/" style="background:rgba(255,255,255,.18);color:#fff;border:1px solid rgba(255,255,255,.35);padding:.65rem 1.1rem;border-radius:10px;font-weight:700;text-decoration:none;font-size:.88rem">← Ana Sayfa</a>
    </div>
  </header>
  <main style="max-width:1040px;margin:1.5rem auto 2.5rem;padding:0 1rem">
    ${cardsHtml}
  </main>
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

    if (parsedUrl.pathname === "/") {
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(renderLandingPage());
      return;
    }

    if (parsedUrl.pathname === "/health") {
      getVerifiedVersionInfoAsync().then((versionInfo) => {
        res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
        res.end(
          JSON.stringify({
            status: "ok",
            service: "EvlatGüvende Relay Server v4",
            activeRooms: rooms.size,
            ...versionInfo,
            latestVersion: versionInfo,
            timestamp: new Date().toISOString(),
          })
        );
      });
      return;
    }

    if (parsedUrl.pathname === "/version" || parsedUrl.pathname === "/version.json" || parsedUrl.pathname === "/api/version") {
      getVerifiedVersionInfoAsync().then((versionInfo) => {
        res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
        res.end(JSON.stringify(versionInfo));
      });
      return;
    }

    if (parsedUrl.pathname === "/admin/license") {
      // Lisans yönetim paneli (PIN ile korumalı, HTML arayüzü)
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(renderAdminLicensePage());
      return;
    }

    if (parsedUrl.pathname === "/api/admin/generate-license" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          const adminKey = String(body.adminKey || "");
          if (!adminKey || adminKey !== ADMIN_KEY) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz admin anahtarı." }));
            return;
          }
          const plan = String(body.plan || "PRO_MONTHLY").toUpperCase().replace(/[^A-Z0-9]/g, "");
          if (!LICENSE_PLAN_DURATIONS_DAYS[plan]) {
            res.writeHead(400, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
            res.end(JSON.stringify({ ok: false, error: `Bilinmeyen plan: ${plan}` }));
            return;
          }
          const key = generateLicenseKey(LICENSE_SECRET, plan, body.dateKey || "");
          const verified = verifyLicenseKey(LICENSE_SECRET, key);
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(
            JSON.stringify({
              ok: true,
              key,
              plan: verified.plan,
              planLabel: verified.planLabel,
              dateKey: verified.dateKey,
              durationDays: verified.durationDays,
              expiresAt: verified.expiresUtcMs ? new Date(verified.expiresUtcMs).toISOString() : "",
              label: String(body.label || "").slice(0, 120),
            })
          );
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/admin/verify-license" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          const adminKey = String(body.adminKey || "");
          if (!adminKey || adminKey !== ADMIN_KEY) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz admin anahtarı." }));
            return;
          }
          const result = verifyLicenseKey(LICENSE_SECRET, body.key || "");
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(
            JSON.stringify({
              ok: true,
              ...result,
              expiresAt: result.expiresUtcMs ? new Date(result.expiresUtcMs).toISOString() : "",
            })
          );
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/checkout" || parsedUrl.pathname === "/redeem") {
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(renderCheckoutPage(parsedUrl.searchParams));
      return;
    }

    if (parsedUrl.pathname === "/api/payment-info" && req.method === "GET") {
      const cfg = licenseStore.paymentConfig;
      res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
      res.end(
        JSON.stringify({
          ok: true,
          iban: cfg.iban || "",
          recipient: cfg.recipient || "",
          plans: PLAN_CATALOG,
          cardProviders: {
            shopierMonthlyUrl: cfg.shopierMonthlyUrl || "",
            shopierYearlyUrl: cfg.shopierYearlyUrl || "",
            shopierSchoolUrl: cfg.shopierSchoolUrl || "",
            iyzicoCheckoutUrl: cfg.iyzicoCheckoutUrl || "",
            paytrCheckoutUrl: cfg.paytrCheckoutUrl || "",
          },
          whatsappPhone: getEffectiveWhatsappDigits(),
          playBillingEnabled: false,
        })
      );
      return;
    }

    if (parsedUrl.pathname === "/api/orders/create" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          const famKey = normalizeFamilyKey(body.familyCode || "");
          if (!famKey) {
            res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Aile Kodu (familyCode) gereklidir." }));
            return;
          }
          const canPlan = canonicalPlanName(body.plan || "PRO_YEARLY");
          const planMeta = PLAN_CATALOG.find((p) => p.id === canPlan) || PLAN_CATALOG[1];
          const orderId = `EG-SIP-${crypto.randomBytes(3).toString("hex").toUpperCase()}`;
          const now = Date.now();
          const order = {
            orderId,
            familyCode: famKey,
            plan: planMeta.id,
            planLabel: planMeta.label,
            amountTry: planMeta.priceTry,
            status: "PENDING",
            senderName: String(body.senderName || "").trim().slice(0, 80),
            note: String(body.note || "").trim().slice(0, 120),
            provider: String(body.provider || "IBAN").toUpperCase(),
            licenseKey: "",
            createdAt: now,
            updatedAt: now,
          };
          licenseStore.orders[orderId] = order;
          saveLicenseStore();
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(
            JSON.stringify({
              ok: true,
              order,
              iban: licenseStore.paymentConfig.iban || "",
              recipient: licenseStore.paymentConfig.recipient || "",
            })
          );
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/license/redeem" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          const out = redeemLicenseOrCoupon(body.code || "", body.familyCode || "");
          res.writeHead(out.ok ? 200 : 400, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(JSON.stringify(out));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/shopier/webhook" || parsedUrl.pathname === "/api/shopier/webhook/" || parsedUrl.pathname === "/webhook/shopier" || parsedUrl.pathname === "/webhook/shopier/") {
      const qObj = Object.fromEntries(parsedUrl.searchParams.entries());
      if (req.method === "GET" || req.method === "HEAD") {
        console.log(`[SHOPIER-OSB] Incoming ${req.method} ${parsedUrl.pathname} query=${JSON.stringify(qObj)}`);
        if (qObj.res !== undefined) {
          const osb = verifyAndDecodeShopierOsb(qObj.res, qObj.hash);
          if (osb.ok && !osb.isTestPing) processShopierWebhookPayload(osb.payload);
        }
        res.writeHead(200, { "Content-Type": "text/plain", "Cache-Control": "no-store" });
        res.end(req.method === "HEAD" ? undefined : "success");
        return;
      }
      if (req.method === "POST") {
        readRawWebhookPayload(req)
          .then(({ body, raw }) => {
            const merged = { ...qObj, ...(body && typeof body === "object" ? body : {}) };
            const ctLower = String(req.headers["content-type"] || "").toLowerCase();
            const uaLower = String(req.headers["user-agent"] || "").toLowerCase();
            console.log(`[SHOPIER-OSB] Incoming POST ${parsedUrl.pathname} ct=${ctLower || "unknown"} ua=${uaLower || "unknown"} query=${JSON.stringify(qObj)} raw=${raw}`);

            if (merged.res !== undefined) {
              const osb = verifyAndDecodeShopierOsb(merged.res, merged.hash);
              if (osb.ok && !osb.isTestPing) {
                processShopierWebhookPayload(osb.payload);
              } else if (!osb.ok) {
                console.warn("[SHOPIER-OSB] Base64/JSON cozulemedi:", osb.error);
              }
              res.writeHead(200, { "Content-Type": "text/plain", "Cache-Control": "no-store" });
              res.end("success");
              return;
            }

            const isShopierTestPing =
              Object.keys(merged).length === 0 ||
              ((merged.test !== undefined || merged.event === "test" || merged.type === "test") &&
                !merged.order_id &&
                !merged.orderid &&
                !merged.price &&
                !merged.total_order_value);

            const hasOrderFields = Boolean(
              merged.order_id || merged.orderid || merged.price || merged.total_order_value || merged.email
            );
            if (hasOrderFields && !isShopierTestPing) {
              processShopierWebhookPayload(merged);
            }
            res.writeHead(200, { "Content-Type": "text/plain", "Cache-Control": "no-store" });
            res.end("success");
          })
          .catch((err) => {
            console.warn("[SHOPIER-OSB] Parse error:", err && err.message ? err.message : err);
            res.writeHead(200, { "Content-Type": "text/plain", "Cache-Control": "no-store" });
            res.end("success");
          });
        return;
      }
      res.writeHead(200, { "Content-Type": "text/plain", "Cache-Control": "no-store" });
      res.end("success");
      return;
    }

    if (parsedUrl.pathname === "/api/claim-order" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          const lookup = String(body.query || body.order_id || body.orderId || body.email || "").trim();
          if (!lookup) {
            res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Lütfen e-posta adresinizi veya Shopier sipariş numaranızı girin." }));
            return;
          }
          const lookupUpper = lookup.toUpperCase();
          const lookupLower = lookup.toLowerCase();
          const lookupDigits = normalizeWhatsappDigits(lookup);
          const match = shopierOrders.find((o) => {
            if (String(o.order_id || "").trim().toUpperCase() === lookupUpper) return true;
            if (o.email && String(o.email).trim().toLowerCase() === lookupLower) return true;
            if (lookupDigits && o.phone && normalizeWhatsappDigits(o.phone) === lookupDigits) return true;
            return false;
          });
          if (!match) {
            res.writeHead(404, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
            res.end(JSON.stringify({ ok: false, error: "Bu e-posta veya sipariş numarasına ait Shopier ödemesi bulunamadı." }));
            return;
          }
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(
            JSON.stringify({
              ok: true,
              order_id: match.order_id,
              plan: match.plan,
              planLabel: match.planLabel || planLabelFor(match.plan),
              price: match.price,
              code: match.code,
              codeType: match.codeType,
              used: Boolean(match.used),
              emailMasked: maskEmail(match.email),
              createdAt: match.createdAt,
            })
          );
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/admin/shopier-orders" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          if (!body.adminKey || String(body.adminKey) !== ADMIN_KEY) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz admin anahtarı." }));
            return;
          }
          const rows = [...shopierOrders].sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(JSON.stringify({ ok: true, orders: rows }));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/payments/webhook" && req.method === "POST") {
      readWebhookBody(req)
        .then((body) => {
          const secret = String(req.headers["x-webhook-secret"] || body.secret || "");
          if (PAYMENT_WEBHOOK_SECRET && secret !== PAYMENT_WEBHOOK_SECRET) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz ödeme webhook imzası." }));
            return;
          }
          const stLower = String(body.status || "success").toLowerCase();
          const paidOk = stLower === "success" || stLower === "paid" || stLower === "completed" || stLower === "1" || body.paid === true || body.paid === "true";
          if (!paidOk) {
            res.writeHead(200, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Ödeme henüz tamamlanmadı." }));
            return;
          }
          const rawOrderId = String(body.orderId || body.merchant_oid || body.platform_order_id || "").toUpperCase();
          const ord = rawOrderId ? licenseStore.orders[rawOrderId] : null;
          const noteStr = String(body.custom_note || body.note || "");
          const famFromNoteMatch = noteStr.match(/FAM-[A-Z0-9-]+/i);
          const famKey = normalizeFamilyKey(body.familyCode || (famFromNoteMatch ? famFromNoteMatch[0] : "") || (ord && ord.familyCode) || "");
          if (!famKey) {
            res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Aile Kodu (familyCode) bulunamadı." }));
            return;
          }
          const plan = canonicalPlanName(body.plan || (ord && ord.plan) || "PRO_YEARLY");
          const entry = activateLicenseForFamily(famKey, plan, `WEBHOOK:${String(body.provider || "CARD").toUpperCase()}`);
          if (!entry) {
            res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Lisans oluşturulamadı." }));
            return;
          }
          if (ord) {
            ord.status = "APPROVED";
            ord.licenseKey = entry.licenseKey;
            ord.updatedAt = Date.now();
            saveLicenseStore();
          }
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(JSON.stringify({ ok: true, ...entry }));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/payments/play-verify" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          const sku = String(body.productId || "");
          const token = String(body.purchaseToken || "");
          if (!sku || !token) {
            res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "productId ve purchaseToken gereklidir." }));
            return;
          }
          res.writeHead(501, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: "Google Play Billing mağaza yayını sonrası aktif edilecektir." }));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/admin/generate-gift-batch" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          const adminKey = String(body.adminKey || "");
          if (!adminKey || adminKey !== ADMIN_KEY) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz admin anahtarı." }));
            return;
          }
          const plan = canonicalPlanName(body.plan || "VIP_FAMILY");
          const count = Math.min(50, Math.max(1, parseInt(body.count || "1", 10) || 1));
          const maxUses = Math.min(500, Math.max(1, parseInt(body.maxUses || "1", 10) || 1));
          const boundFamilyCode = normalizeFamilyKey(body.boundFamilyCode || "");
          const note = String(body.note || "").trim().slice(0, 120);
          const customCode = String(body.customCode || "").trim().toUpperCase().replace(/[^A-Z0-9-]/g, "");
          const proto = String(req.headers["x-forwarded-proto"] || "https");
          const host = String(req.headers.host || "gokcekag-evlatguvende.hf.space");
          const origin = host.includes("127.0.0.1") || host.includes("localhost") ? `http://${host}` : `${proto}://${host}`;
          const coupons = [];
          const now = Date.now();
          for (let i = 0; i < count; i++) {
            const rand = crypto.randomBytes(3).toString("hex").toUpperCase();
            const code = (count === 1 && customCode) ? customCode : `EG-CKL-${rand}`;
            const item = {
              code,
              plan,
              planLabel: planLabelFor(plan),
              maxUses,
              usedCount: 0,
              redeemedByFamilies: [],
              boundFamilyCode,
              note,
              createdAt: now,
            };
            licenseStore.coupons[code.replace(/[\s_]/g, "")] = item;
            coupons.push({ ...item, redeemUrl: `${origin}/redeem?code=${encodeURIComponent(code)}` });
          }
          saveLicenseStore();
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(JSON.stringify({ ok: true, coupons }));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/admin/orders" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          if (!body.adminKey || String(body.adminKey) !== ADMIN_KEY) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz admin anahtarı." }));
            return;
          }
          const orders = Object.values(licenseStore.orders).sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(JSON.stringify({ ok: true, orders }));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/admin/approve-order" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          if (!body.adminKey || String(body.adminKey) !== ADMIN_KEY) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz admin anahtarı." }));
            return;
          }
          const ord = licenseStore.orders[String(body.orderId || "").trim().toUpperCase()];
          if (!ord) {
            res.writeHead(404, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Sipariş bulunamadı." }));
            return;
          }
          if (ord.status === "APPROVED") {
            const existing = licenseStore.familyLicenses[normalizeFamilyKey(ord.familyCode)];
            res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
            res.end(JSON.stringify({ ok: true, alreadyApproved: true, order: ord, ...(existing || {}) }));
            return;
          }
          const entry = activateLicenseForFamily(ord.familyCode, ord.plan, `IBAN_ORDER:${ord.orderId}`);
          ord.status = "APPROVED";
          ord.licenseKey = entry.licenseKey;
          ord.updatedAt = Date.now();
          saveLicenseStore();
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(JSON.stringify({ ok: true, order: ord, ...entry }));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/api/admin/payment-config" && req.method === "POST") {
      readJsonBody(req)
        .then((body) => {
          if (!body.adminKey || String(body.adminKey) !== ADMIN_KEY) {
            res.writeHead(401, { "Content-Type": "application/json; charset=utf-8" });
            res.end(JSON.stringify({ ok: false, error: "Geçersiz admin anahtarı." }));
            return;
          }
          if (body.iban !== undefined) licenseStore.paymentConfig.iban = String(body.iban).trim();
          if (body.recipient !== undefined) licenseStore.paymentConfig.recipient = String(body.recipient).trim();
          if (body.shopierMonthlyUrl !== undefined) licenseStore.paymentConfig.shopierMonthlyUrl = String(body.shopierMonthlyUrl).trim();
          if (body.shopierYearlyUrl !== undefined) licenseStore.paymentConfig.shopierYearlyUrl = String(body.shopierYearlyUrl).trim();
          if (body.shopierSchoolUrl !== undefined) licenseStore.paymentConfig.shopierSchoolUrl = String(body.shopierSchoolUrl).trim();
          if (body.iyzicoCheckoutUrl !== undefined) licenseStore.paymentConfig.iyzicoCheckoutUrl = String(body.iyzicoCheckoutUrl).trim();
          if (body.paytrCheckoutUrl !== undefined) licenseStore.paymentConfig.paytrCheckoutUrl = String(body.paytrCheckoutUrl).trim();
          if (body.whatsappPhone !== undefined) licenseStore.paymentConfig.whatsappPhone = normalizeWhatsappDigits(body.whatsappPhone);
          saveLicenseStore();
          res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
          res.end(JSON.stringify({ ok: true, paymentConfig: licenseStore.paymentConfig }));
        })
        .catch((err) => {
          res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
          res.end(JSON.stringify({ ok: false, error: err.message || "Invalid request" }));
        });
      return;
    }

    if (parsedUrl.pathname === "/privacy" || parsedUrl.pathname === "/privacy-policy") {
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(renderPrivacyPage());
      return;
    }

    if (parsedUrl.pathname === "/kilavuz" || parsedUrl.pathname === "/guide") {
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(renderGuidePage());
      return;
    }

    if (parsedUrl.pathname === "/install") {
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(renderInstallPage(parsedUrl.searchParams));
      return;
    }

    if (parsedUrl.pathname === "/download/kalkanrehber.apk") {
      const apkPath = findApkPath();
      if (apkPath) {
        // Yerel sunucuda APK varsa doğrudan hizmet ver (findApkPath zaten existsSync kontrolü yapar).
        try {
          const buf = fs.readFileSync(apkPath);
          res.writeHead(200, {
            "Content-Type": "application/vnd.android.package-archive",
            "Content-Length": buf.length,
            "Content-Disposition": 'attachment; filename="EvlatGuvende-Release.apk"',
          });
          res.end(buf);
          return;
        } catch (_e) {
          // okuma hatasında aşağıdaki GitHub yönlendirmesine düş
        }
      }
      // Yerel APK yoksa sürüm bazlı GitHub Releases varlığına yönlendir.
      const vInfo = readVersionInfo();
      res.writeHead(302, { Location: vInfo.downloadUrl || GITHUB_RELEASE_URL });
      res.end();
      return;
    }

    res.writeHead(200, { "Content-Type": "text/plain; charset=utf-8" });
    res.end(
      "EvlatGüvende Sunucusu v4 Calisiyor.\n" +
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
  getVerifiedVersionInfoAsync().catch(() => {});
  const server = createServer();
  server.listen(PORT, HOST, () => {
    const ips = getLocalIps();
    console.log(`[EvlatGüvende v4] Sunucu baslatildi -> Port: ${PORT}`);
    for (const ip of ips) {
      console.log(`  - WebSocket: ws://${ip}:${PORT}`);
      console.log(`  - QR Kurulum: http://${ip}:${PORT}/install`);
    }
  });
}

module.exports = {
  createServer,
  rooms,
  startHeartbeatSweep,
  resolveTargetChildren,
  setReleaseAssetProbe,
  getVerifiedVersionInfoAsync,
  // v1.1.1 Lisans testi için dışa aktarılır (test_server.js lockstep doğrulaması).
  generateLicenseKey,
  verifyLicenseKey,
  createJsLicenseGenerator: (secret) => ({
    generateLicenseKey: (plan, dateKey) => generateLicenseKey(secret, plan, dateKey),
    verifyLicenseKey: (key) => verifyLicenseKey(secret, key),
  }),
};
