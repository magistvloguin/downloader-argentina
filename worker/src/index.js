import { homePage, infoPage, messagePage, termsPage } from "./pages.js";

const SEC = {
  "x-content-type-options": "nosniff",
  "referrer-policy": "no-referrer",
  "x-frame-options": "DENY",
};

const SCHEMA = [
  `CREATE TABLE IF NOT EXISTS codes (
     code TEXT PRIMARY KEY,
     url TEXT NOT NULL,
     title TEXT NOT NULL DEFAULT '',
     kind TEXT NOT NULL DEFAULT 'user',
     active INTEGER NOT NULL DEFAULT 1,
     expires_at INTEGER,
     sha256 TEXT NOT NULL DEFAULT '',
     hits INTEGER NOT NULL DEFAULT 0,
     created_at INTEGER NOT NULL,
     last_hit_at INTEGER
   )`,
  `CREATE TABLE IF NOT EXISTS limits (
     k TEXT PRIMARY KEY,
     n INTEGER NOT NULL,
     reset_at INTEGER NOT NULL
   )`,
  `CREATE TABLE IF NOT EXISTS blocked_domains (
     domain TEXT PRIMARY KEY,
     reason TEXT NOT NULL DEFAULT ''
   )`,
  `CREATE TABLE IF NOT EXISTS reports (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     code TEXT NOT NULL,
     reason TEXT NOT NULL DEFAULT '',
     created_at INTEGER NOT NULL
   )`,
];

let schemaReady = false;
async function ensureSchema(env) {
  if (schemaReady) return;
  await env.DB.batch(SCHEMA.map((s) => env.DB.prepare(s)));
  schemaReady = true;
}

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...SEC },
  });
}

function html(body, status = 200) {
  return new Response(body, {
    status,
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "content-security-policy":
        "default-src 'self'; script-src 'self' 'unsafe-inline' https://challenges.cloudflare.com; " +
        "frame-src https://challenges.cloudflare.com; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'",
      ...SEC,
    },
  });
}

async function hashIp(ip, env) {
  const data = new TextEncoder().encode(ip + (env.IP_SALT || "downloader-argentina"));
  const buf = await crypto.subtle.digest("SHA-256", data);
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 16);
}

// Suma 1 al contador "k" (se reinicia cuando pasa su ventana) y devuelve el total.
async function bump(env, k, windowMs) {
  const now = Date.now();
  const n = await env.DB.prepare(
    `INSERT INTO limits (k, n, reset_at) VALUES (?1, 1, ?2)
     ON CONFLICT(k) DO UPDATE SET
       n = CASE WHEN limits.reset_at < ?3 THEN 1 ELSE limits.n + 1 END,
       reset_at = CASE WHEN limits.reset_at < ?3 THEN ?2 ELSE limits.reset_at END
     RETURNING n`
  )
    .bind(k, now + windowMs, now)
    .first("n");
  return n;
}

async function verifyTurnstile(secret, token, ip) {
  if (!token) return false;
  const form = new FormData();
  form.append("secret", secret);
  form.append("response", token);
  form.append("remoteip", ip);
  const r = await fetch("https://challenges.cloudflare.com/turnstile/v0/siteverify", { method: "POST", body: form });
  const j = await r.json();
  return j.success === true;
}

function bad(error) {
  return { ok: false, error };
}

async function validateUrl(raw, env, request) {
  if (typeof raw !== "string" || !raw.trim()) return bad("Escribí una dirección.");
  let s = raw.trim();
  if (s.length > 2000) return bad("La dirección es demasiado larga.");
  if (!/^https?:\/\//i.test(s)) {
    if (/^[a-z][a-z0-9+.-]*:/i.test(s) && !/^[^/]+\.[^/]+/.test(s)) return bad("Solo se aceptan direcciones http o https.");
    s = "https://" + s;
  }
  let u;
  try {
    u = new URL(s);
  } catch (e) {
    return bad("La dirección no es válida.");
  }
  if (u.protocol !== "http:" && u.protocol !== "https:") return bad("Solo se aceptan direcciones http o https.");
  if (u.username || u.password) return bad("No se permiten direcciones con usuario y contraseña.");
  const host = u.hostname.toLowerCase();
  if (!host.includes(".") || host === "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
    return bad("Esa dirección no es pública.");
  }
  if (/^\d{1,3}(\.\d{1,3}){3}$/.test(host) || host.includes(":") || host.startsWith("[")) {
    return bad("No se aceptan direcciones numéricas (IP). Usá el nombre del sitio.");
  }
  if (host === new URL(request.url).hostname.toLowerCase()) {
    return bad("No se puede acortar un enlace de este mismo servicio.");
  }
  const parts = host.split(".");
  const candidates = [];
  for (let i = 0; i <= parts.length - 2; i++) candidates.push(parts.slice(i).join("."));
  const marks = candidates.map(() => "?").join(",");
  const hit = await env.DB.prepare(`SELECT domain FROM blocked_domains WHERE domain IN (${marks}) LIMIT 1`)
    .bind(...candidates)
    .first();
  if (hit) return bad("Ese sitio está bloqueado en este servicio.");
  return { ok: true, url: u.toString() };
}

function randomCode(len) {
  const a = new Uint32Array(1);
  crypto.getRandomValues(a);
  const min = Math.pow(10, len - 1);
  const span = 9 * min;
  return String(min + (a[0] % span));
}

async function shorten(request, env) {
  let body;
  try {
    body = await request.json();
  } catch (e) {
    return json(bad("Pedido inválido."), 400);
  }
  const ip = request.headers.get("cf-connecting-ip") || "0";
  if (env.TURNSTILE_SECRET) {
    const ok = await verifyTurnstile(env.TURNSTILE_SECRET, body.token, ip);
    if (!ok) return json(bad("No pudimos verificar que sos una persona. Probá de nuevo."), 403);
  }
  const check = await validateUrl(body.url, env, request);
  if (!check.ok) return json(check, 400);
  const perHour = Number(env.LIMIT_PER_HOUR || 10);
  const perDay = Number(env.LIMIT_GLOBAL_DAY || 3000);
  const who = await hashIp(ip, env);
  if ((await bump(env, "ip:" + who, 3600000)) > perHour) {
    return json(bad("Creaste demasiados enlaces en poco tiempo. Probá más tarde."), 429);
  }
  const day = new Date().toISOString().slice(0, 10);
  if ((await bump(env, "day:" + day, 86400000)) > perDay) {
    return json(bad("Hoy se alcanzó el máximo de enlaces nuevos. Probá mañana."), 503);
  }
  const now = Date.now();
  for (let i = 0; i < 8; i++) {
    const code = randomCode(7);
    try {
      await env.DB.prepare("INSERT INTO codes (code, url, kind, active, created_at) VALUES (?, ?, 'user', 1, ?)")
        .bind(code, check.url, now)
        .run();
      return json({ ok: true, code, url: check.url, short: new URL(request.url).origin + "/" + code });
    } catch (e) {
      // Ese código ya existía: se prueba con otro.
    }
  }
  return json(bad("No se pudo crear el código. Probá de nuevo."), 500);
}

async function report(request, env) {
  let body;
  try {
    body = await request.json();
  } catch (e) {
    return json(bad("Pedido inválido."), 400);
  }
  const code = String(body.code || "").trim();
  if (!/^\d{3,9}$/.test(code)) return json(bad("Escribí un código válido (solo números)."), 400);
  const reason = String(body.reason || "").trim().slice(0, 300);
  const who = await hashIp(request.headers.get("cf-connecting-ip") || "0", env);
  if ((await bump(env, "rep:" + who, 3600000)) > 5) return json(bad("Enviaste demasiadas denuncias. Probá más tarde."), 429);
  await env.DB.prepare("INSERT INTO reports (code, reason, created_at) VALUES (?, ?, ?)").bind(code, reason, Date.now()).run();
  return json({ ok: true });
}

async function getValid(env, code) {
  const row = await env.DB.prepare("SELECT * FROM codes WHERE code = ?").bind(code).first();
  if (!row) return null;
  if (row.active !== 1) return null;
  if (row.expires_at && row.expires_at < Date.now()) return null;
  return row;
}

function countHit(env, ctx, code) {
  ctx.waitUntil(
    env.DB.prepare("UPDATE codes SET hits = hits + 1, last_hit_at = ? WHERE code = ?").bind(Date.now(), code).run()
  );
}

export default {
  async fetch(request, env, ctx) {
    try {
      await ensureSchema(env);
      const url = new URL(request.url);
      const path = url.pathname;
      const get = request.method === "GET" || request.method === "HEAD";

      if (path === "/" && get) return html(homePage(env));
      if (path === "/terminos" && get) return html(termsPage());
      if (path === "/api/shorten" && request.method === "POST") return await shorten(request, env);
      if (path === "/api/report" && request.method === "POST") return await report(request, env);

      let m = path.match(/^\/api\/c\/(\d{3,9})$/);
      if (m && get) {
        const row = await getValid(env, m[1]);
        if (!row) return json(bad("Código no encontrado, vencido o desactivado."), 404);
        countHit(env, ctx, row.code);
        return json({ ok: true, url: row.url, title: row.title, sha256: row.sha256 });
      }

      m = path.match(/^\/(\d{3,9})(\+)?$/);
      if (m && get) {
        const row = await getValid(env, m[1]);
        if (!row) return html(messagePage("Código no disponible", "Este código no existe, venció o fue desactivado."), 404);
        if (m[2]) return html(infoPage(row, url.origin));
        countHit(env, ctx, row.code);
        return new Response(null, { status: 302, headers: { location: row.url, "cache-control": "no-store", ...SEC } });
      }

      return html(messagePage("No encontrado", "Esta página no existe."), 404);
    } catch (e) {
      return json(bad("Error interno. Probá de nuevo en un momento."), 500);
    }
  },
};
