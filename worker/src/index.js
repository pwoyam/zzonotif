/**
 * zzoNotif relay — Cloudflare Worker (100% stateless: no KV, no D1, no Durable Objects).
 *
 * Flow: Android → signed POST /relay → Telegram sendMessage.
 * Security: HMAC-SHA256 over `${timestamp}.${rawBody}`, ±300s timestamp window,
 * 16 KB body cap, strict field validation, no secrets or stack traces in responses.
 */

const SERVICE = "zzonotif-relay";
const MAX_BODY_BYTES = 16 * 1024;
const MAX_SKEW_SECONDS = 300;
const encoder = new TextEncoder();

export default {
  async fetch(request, env) {
    try {
      const url = new URL(request.url);
      const path = url.pathname.replace(/\/+$/, "") || "/";

      if (request.method === "GET" && path === "/health") {
        return json({ ok: true, service: SERVICE }, 200);
      }

      if (path === "/relay") {
        if (request.method !== "POST") {
          return json({ ok: false, error: "method_not_allowed" }, 405, { Allow: "POST" });
        }
        return await handleRelay(request, env || {});
      }

      return json({ ok: false, error: "not_found" }, 404);
    } catch (_err) {
      // Never leak tokens, URLs or stack traces.
      return json({ ok: false, error: "internal_error" }, 500);
    }
  },
};

async function handleRelay(request, env) {
  if (!env.RELAY_SECRET || !env.TELEGRAM_BOT_TOKEN || !env.TELEGRAM_CHAT_ID) {
    return json({ ok: false, error: "not_configured" }, 500);
  }

  // Body size limit (header first, then actual bytes).
  const lenHeader = request.headers.get("content-length");
  if (lenHeader && Number(lenHeader) > MAX_BODY_BYTES) {
    return json({ ok: false, error: "payload_too_large" }, 413);
  }
  const rawBody = await request.text();
  if (encoder.encode(rawBody).byteLength > MAX_BODY_BYTES) {
    return json({ ok: false, error: "payload_too_large" }, 413);
  }
  if (!rawBody) {
    return json({ ok: false, error: "empty_body" }, 400);
  }

  // Replay protection: timestamp must be within ±300s.
  const ts = (request.headers.get("x-timestamp") || "").trim();
  if (!/^\d{1,12}$/.test(ts)) {
    return json({ ok: false, error: "bad_timestamp" }, 401);
  }
  const tsNum = Number(ts);
  const now = Math.floor(Date.now() / 1000);
  if (!Number.isFinite(tsNum) || Math.abs(now - tsNum) > MAX_SKEW_SECONDS) {
    return json({ ok: false, error: "stale_timestamp" }, 401);
  }

  // HMAC-SHA256 signature verification (constant-time).
  const sig = (request.headers.get("x-signature") || "").trim().toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(sig)) {
    return json({ ok: false, error: "bad_signature" }, 401);
  }
  const expected = await hmacHex(env.RELAY_SECRET, `${ts}.${rawBody}`);
  if (!constantTimeEqual(sig, expected)) {
    return json({ ok: false, error: "bad_signature" }, 401);
  }

  // Payload validation.
  let data;
  try {
    data = JSON.parse(rawBody);
  } catch (_e) {
    return json({ ok: false, error: "bad_json" }, 400);
  }
  if (!data || typeof data !== "object" || Array.isArray(data)) {
    return json({ ok: false, error: "bad_payload" }, 400);
  }

  const source =
    data.source === "sms" ? "sms" : data.source === "notification" ? "notification" : null;
  if (!source) {
    return json({ ok: false, error: "bad_source" }, 400);
  }

  const appName = cleanString(data.appName, 64);
  const title = cleanString(data.title, 200);
  const text = cleanString(data.text, 3000);
  const otp = data.otp == null || data.otp === "" ? null : cleanString(data.otp, 16);

  if (!appName && !title && !text) {
    return json({ ok: false, error: "empty_message" }, 400);
  }

  const message = formatTelegramMessage({
    source,
    appName,
    title,
    text,
    otp,
    timestamp: data.timestamp,
  });

  let tgResp;
  try {
    tgResp = await fetch(
      `https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/sendMessage`,
      {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          chat_id: env.TELEGRAM_CHAT_ID,
          text: message,
          parse_mode: "HTML",
          disable_web_page_preview: true,
        }),
      }
    );
  } catch (_e) {
    return json({ ok: false, error: "telegram_unreachable" }, 502);
  }

  if (!tgResp.ok) {
    return json({ ok: false, error: "telegram_error" }, 502);
  }
  let tgJson = null;
  try {
    tgJson = await tgResp.json();
  } catch (_e) {
    tgJson = null;
  }
  if (tgJson && tgJson.ok === false) {
    return json({ ok: false, error: "telegram_rejected" }, 502);
  }

  return json({ ok: true }, 200);
}

/* ------------------------------------------------------------------ */
/* Helpers (exported for unit tests)                                   */
/* ------------------------------------------------------------------ */

export async function hmacHex(secret, message) {
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await crypto.subtle.sign("HMAC", key, encoder.encode(message));
  const bytes = new Uint8Array(sig);
  let out = "";
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, "0");
  }
  return out;
}

export function constantTimeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

export function escapeHtml(value) {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

export function formatTelegramMessage({ source, appName, title, text, otp, timestamp }) {
  const lines = [];
  const icon = source === "sms" ? "📩" : "🔔";

  if (source === "sms") {
    let head = `${icon} <b>پیامک</b>`;
    if (title) head += ` — ${escapeHtml(title)}`;
    lines.push(head);
  } else {
    let head = `${icon} <b>${escapeHtml(appName || "اعلان")}</b>`;
    if (title && title !== appName) head += ` — ${escapeHtml(title)}`;
    lines.push(head);
  }

  lines.push(`🕒 ${formatTime(timestamp)}`);

  if (otp) {
    // <code> gives one-tap copy in Telegram.
    lines.push(`🔐 کد: <code>${escapeHtml(otp)}</code>`);
  }

  const body = truncate(text, 3500);
  if (body) {
    lines.push("");
    lines.push(escapeHtml(body));
  }
  return lines.join("\n");
}

function formatTime(ms) {
  const n = Number(ms);
  const d = new Date(Number.isFinite(n) && n > 0 ? n : Date.now());
  try {
    return new Intl.DateTimeFormat("fa-IR", {
      timeZone: "Asia/Tehran",
      hour: "2-digit",
      minute: "2-digit",
      hour12: false,
    }).format(d);
  } catch (_e) {
    return d.toISOString().slice(11, 16);
  }
}

function cleanString(value, maxLen) {
  if (value == null) return "";
  const s = String(value).replace(/\u0000/g, "").trim();
  return s.length > maxLen ? s.slice(0, maxLen - 1) + "…" : s;
}

function truncate(value, maxLen) {
  const s = value == null ? "" : String(value);
  return s.length > maxLen ? s.slice(0, maxLen - 1) + "…" : s;
}

function json(body, status, extraHeaders) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...(extraHeaders || {}),
    },
  });
}
