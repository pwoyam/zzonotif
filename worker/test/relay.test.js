import test from "node:test";
import assert from "node:assert/strict";

import worker, {
  hmacHex,
  constantTimeEqual,
  escapeHtml,
  formatTelegramMessage,
} from "../src/index.js";

const SECRET = "test-relay-secret-123";
const ENV = {
  RELAY_SECRET: SECRET,
  TELEGRAM_BOT_TOKEN: "123456:TEST-TOKEN",
  TELEGRAM_CHAT_ID: "987654321",
};

const realFetch = globalThis.fetch;
let telegramCalls = [];

function mockTelegram(handler) {
  telegramCalls = [];
  globalThis.fetch = async (url, init) => {
    telegramCalls.push({ url: String(url), init });
    if (handler) return handler(url, init);
    return new Response(JSON.stringify({ ok: true, result: { message_id: 1 } }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  };
}

function restoreFetch() {
  globalThis.fetch = realFetch;
}

function nowSec() {
  return Math.floor(Date.now() / 1000);
}

async function signedRequest(payload, opts = {}) {
  const raw = typeof payload === "string" ? payload : JSON.stringify(payload);
  const ts = String(opts.timestamp ?? nowSec());
  const secret = opts.secret ?? SECRET;
  const sig = opts.signature ?? (await hmacHex(secret, `${ts}.${raw}`));
  const headers = {
    "content-type": "application/json",
    "x-timestamp": ts,
    ...(opts.omitSignature ? {} : { "x-signature": sig }),
    ...(opts.headers ?? {}),
  };
  return new Request("https://relay.example/relay", { method: "POST", headers, body: raw });
}

const samplePayload = {
  source: "sms",
  appName: "پیامک",
  title: "BankMellat",
  text: "کد تایید شما: 123456",
  otp: "123456",
  timestamp: Date.now(),
};

test("GET /health returns ok", async () => {
  const res = await worker.fetch(new Request("https://relay.example/health"), ENV);
  assert.equal(res.status, 200);
  const body = await res.json();
  assert.deepEqual(body, { ok: true, service: "zzonotif-relay" });
});

test("unknown route returns 404", async () => {
  const res = await worker.fetch(new Request("https://relay.example/nope"), ENV);
  assert.equal(res.status, 404);
});

test("non-POST /relay returns 405", async () => {
  const res = await worker.fetch(new Request("https://relay.example/relay"), ENV);
  assert.equal(res.status, 405);
});

test("valid signed request relays to Telegram with HTML + <code> OTP", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(await signedRequest(samplePayload), ENV);
    assert.equal(res.status, 200);
    assert.deepEqual(await res.json(), { ok: true });

    assert.equal(telegramCalls.length, 1);
    const call = telegramCalls[0];
    assert.equal(
      call.url,
      "https://api.telegram.org/bot123456:TEST-TOKEN/sendMessage"
    );
    const sent = JSON.parse(call.init.body);
    assert.equal(sent.chat_id, "987654321");
    assert.equal(sent.parse_mode, "HTML");
    assert.equal(sent.disable_web_page_preview, true);
    assert.match(sent.text, /<code>123456<\/code>/);
    assert.match(sent.text, /پیامک/);
    assert.match(sent.text, /BankMellat/);
  } finally {
    restoreFetch();
  }
});

test("notification payload escapes HTML special characters", async () => {
  mockTelegram();
  try {
    const payload = {
      source: "notification",
      appName: "App <b>",
      title: "A & B \"quoted\"",
      text: "<script>alert(1)</script> & more",
      otp: null,
      timestamp: Date.now(),
    };
    const res = await worker.fetch(await signedRequest(payload), ENV);
    assert.equal(res.status, 200);
    const sent = JSON.parse(telegramCalls[0].init.body);
    assert.ok(!sent.text.includes("<script>"));
    assert.ok(sent.text.includes("&lt;script&gt;alert(1)&lt;/script&gt; &amp; more"));
    assert.ok(sent.text.includes("App &lt;b&gt;"));
    assert.ok(sent.text.includes("A &amp; B &quot;quoted&quot;"));
    assert.ok(!sent.text.includes("<code>"));
  } finally {
    restoreFetch();
  }
});

test("missing signature is rejected 401", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(
      await signedRequest(samplePayload, { omitSignature: true }),
      ENV
    );
    assert.equal(res.status, 401);
    assert.equal((await res.json()).error, "bad_signature");
    assert.equal(telegramCalls.length, 0);
  } finally {
    restoreFetch();
  }
});

test("bad signature is rejected 401", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(
      await signedRequest(samplePayload, { signature: "0".repeat(64) }),
      ENV
    );
    assert.equal(res.status, 401);
    assert.equal(telegramCalls.length, 0);
  } finally {
    restoreFetch();
  }
});

test("signature made with wrong secret is rejected 401", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(
      await signedRequest(samplePayload, { secret: "wrong-secret" }),
      ENV
    );
    assert.equal(res.status, 401);
    assert.equal(telegramCalls.length, 0);
  } finally {
    restoreFetch();
  }
});

test("expired timestamp (>300s old) is rejected 401", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(
      await signedRequest(samplePayload, { timestamp: nowSec() - 301 }),
      ENV
    );
    assert.equal(res.status, 401);
    assert.equal((await res.json()).error, "stale_timestamp");
    assert.equal(telegramCalls.length, 0);
  } finally {
    restoreFetch();
  }
});

test("future timestamp (>300s ahead) is rejected 401", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(
      await signedRequest(samplePayload, { timestamp: nowSec() + 301 }),
      ENV
    );
    assert.equal(res.status, 401);
    assert.equal(telegramCalls.length, 0);
  } finally {
    restoreFetch();
  }
});

test("tampered body after signing is rejected 401", async () => {
  mockTelegram();
  try {
    const raw = JSON.stringify(samplePayload);
    const ts = String(nowSec());
    const sig = await hmacHex(SECRET, `${ts}.${raw}`);
    const tampered = JSON.stringify({ ...samplePayload, text: "tampered" });
    const req = new Request("https://relay.example/relay", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-timestamp": ts,
        "x-signature": sig,
      },
      body: tampered,
    });
    const res = await worker.fetch(req, ENV);
    assert.equal(res.status, 401);
    assert.equal(telegramCalls.length, 0);
  } finally {
    restoreFetch();
  }
});

test("payload over 16 KB is rejected 413", async () => {
  mockTelegram();
  try {
    const big = { ...samplePayload, text: "x".repeat(17 * 1024) };
    const res = await worker.fetch(await signedRequest(big), ENV);
    assert.equal(res.status, 413);
    assert.equal(telegramCalls.length, 0);
  } finally {
    restoreFetch();
  }
});

test("invalid JSON is rejected 400", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(await signedRequest("{not-json"), ENV);
    assert.equal(res.status, 400);
    assert.equal((await res.json()).error, "bad_json");
  } finally {
    restoreFetch();
  }
});

test("invalid source is rejected 400", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(
      await signedRequest({ ...samplePayload, source: "email" }),
      ENV
    );
    assert.equal(res.status, 400);
    assert.equal((await res.json()).error, "bad_source");
  } finally {
    restoreFetch();
  }
});

test("empty message fields are rejected 400", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(
      await signedRequest({
        source: "sms",
        appName: "",
        title: "",
        text: "",
        otp: null,
        timestamp: Date.now(),
      }),
      ENV
    );
    assert.equal(res.status, 400);
    assert.equal((await res.json()).error, "empty_message");
  } finally {
    restoreFetch();
  }
});

test("missing env secrets returns 500 not_configured", async () => {
  mockTelegram();
  try {
    const res = await worker.fetch(await signedRequest(samplePayload), {});
    assert.equal(res.status, 500);
    assert.equal((await res.json()).error, "not_configured");
  } finally {
    restoreFetch();
  }
});

test("telegram HTTP failure returns 502 without leaking token", async () => {
  mockTelegram(
    () =>
      new Response(JSON.stringify({ ok: false, description: "Bad Request" }), {
        status: 400,
      })
  );
  try {
    const res = await worker.fetch(await signedRequest(samplePayload), ENV);
    assert.equal(res.status, 502);
    const body = await res.json();
    assert.equal(body.error, "telegram_error");
    const raw = JSON.stringify(body);
    assert.ok(!raw.includes("TEST-TOKEN"));
    assert.ok(!raw.includes(SECRET));
  } finally {
    restoreFetch();
  }
});

test("telegram ok:false returns 502", async () => {
  mockTelegram(
    () =>
      new Response(JSON.stringify({ ok: false, description: "chat not found" }), {
        status: 200,
      })
  );
  try {
    const res = await worker.fetch(await signedRequest(samplePayload), ENV);
    assert.equal(res.status, 502);
    assert.equal((await res.json()).error, "telegram_rejected");
  } finally {
    restoreFetch();
  }
});

test("hmacHex matches known vector", async () => {
  // HMAC-SHA256("key", "The quick brown fox jumps over the lazy dog")
  const digest = await hmacHex("key", "The quick brown fox jumps over the lazy dog");
  assert.equal(
    digest,
    "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8"
  );
});

test("constantTimeEqual works", () => {
  assert.equal(constantTimeEqual("abc", "abc"), true);
  assert.equal(constantTimeEqual("abc", "abd"), false);
  assert.equal(constantTimeEqual("abc", "abcd"), false);
  assert.equal(constantTimeEqual("", ""), true);
});

test("escapeHtml escapes &, <, >, \"", () => {
  assert.equal(escapeHtml(`a & <b> "c"`), "a &amp; &lt;b&gt; &quot;c&quot;");
  assert.equal(escapeHtml(null), "");
});

test("formatTelegramMessage puts OTP in <code> on its own line", () => {
  const msg = formatTelegramMessage({
    source: "sms",
    appName: "پیامک",
    title: "Bale",
    text: "رمز ورود: 4321",
    otp: "4321",
    timestamp: Date.now(),
  });
  const lines = msg.split("\n");
  assert.ok(lines.some((l) => l.includes("🔐 کد: <code>4321</code>")));
  assert.match(msg, /📩 <b>پیامک<\/b> — Bale/);
});

test("formatTelegramMessage handles notification title same as appName", () => {
  const msg = formatTelegramMessage({
    source: "notification",
    appName: "Telegram",
    title: "Telegram",
    text: "hello",
    otp: null,
    timestamp: Date.now(),
  });
  assert.ok(msg.startsWith("🔔 <b>Telegram</b>\n"));
});
