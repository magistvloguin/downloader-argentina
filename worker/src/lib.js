export const bad = (error) => ({ ok: false, error });

export const SEC = {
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
  `CREATE TABLE IF NOT EXISTS admins (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     username TEXT NOT NULL UNIQUE,
     salt TEXT NOT NULL,
     hash TEXT NOT NULL,
     created_at INTEGER NOT NULL
   )`,
  `CREATE TABLE IF NOT EXISTS activity (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     at INTEGER NOT NULL,
     user TEXT NOT NULL,
     action TEXT NOT NULL,
     detail TEXT NOT NULL DEFAULT ''
   )`,
  `CREATE TABLE IF NOT EXISTS ad_spaces (
     key TEXT PRIMARY KEY,
     name TEXT NOT NULL,
     enabled INTEGER NOT NULL DEFAULT 1,
     fallback INTEGER NOT NULL DEFAULT 0,
     fb_title TEXT NOT NULL DEFAULT 'Espacio publicitario',
     fb_text TEXT NOT NULL DEFAULT 'Tu publicidad acá',
     interval_s INTEGER NOT NULL DEFAULT 10
   )`,
  `CREATE TABLE IF NOT EXISTS ad_images (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     mime TEXT NOT NULL,
     data TEXT NOT NULL,
     created_at INTEGER NOT NULL
   )`,
  `CREATE TABLE IF NOT EXISTS ads (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     space TEXT NOT NULL,
     title TEXT NOT NULL DEFAULT '',
     description TEXT NOT NULL DEFAULT '',
     url TEXT NOT NULL DEFAULT '',
     image_id INTEGER,
     starts_at INTEGER,
     ends_at INTEGER,
     priority INTEGER NOT NULL DEFAULT 5,
     devices TEXT NOT NULL DEFAULT 'all',
     active INTEGER NOT NULL DEFAULT 1,
     impressions INTEGER NOT NULL DEFAULT 0,
     clicks INTEGER NOT NULL DEFAULT 0,
     created_at INTEGER NOT NULL,
     updated_at INTEGER NOT NULL
   )`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('home_banner', 'ADS HOME BANNER', 1, 0)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('home_block', 'ADS HOME BLOCK', 1, 0)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('mobile_banner', 'ADS MOBILE BANNER', 1, 1)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('tv_banner', 'ADS TV BANNER', 1, 1)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('categorias', 'ADS CATEGORÍAS', 1, 0)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('destacado', 'ADS CONTENIDO DESTACADO', 1, 0)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('web_top', 'ADS WEB BANNER SUPERIOR', 1, 0)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('web_result', 'ADS WEB RESULTADO', 1, 0)`,
  `INSERT OR IGNORE INTO ad_spaces (key, name, enabled, fallback) VALUES ('web_bottom', 'ADS WEB BANNER INFERIOR', 1, 0)`,
  `CREATE TABLE IF NOT EXISTS reports (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     code TEXT NOT NULL,
     reason TEXT NOT NULL DEFAULT '',
     created_at INTEGER NOT NULL
   )`,
];

let schemaReady = false;
export async function ensureSchema(env) {
  if (schemaReady) return;
  await env.DB.batch(SCHEMA.map((s) => env.DB.prepare(s)));
  schemaReady = true;
}

export function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...SEC },
  });
}

export function html(body, status = 200) {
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

export async function hashIp(ip, env) {
  const data = new TextEncoder().encode(ip + (env.IP_SALT || "downloader-argentina"));
  const buf = await crypto.subtle.digest("SHA-256", data);
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 16);
}

// Suma 1 al contador "k" (se reinicia cuando pasa su ventana) y devuelve el total.
export async function bump(env, k, windowMs) {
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

export async function verifyTurnstile(secret, token, ip) {
  if (!token) return false;
  const form = new FormData();
  form.append("secret", secret);
  form.append("response", token);
  form.append("remoteip", ip);
  const r = await fetch("https://challenges.cloudflare.com/turnstile/v0/siteverify", { method: "POST", body: form });
  const j = await r.json();
  return j.success === true;
}


export async function validateUrl(raw, env, request) {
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

export function randomCode(len) {
  const a = new Uint32Array(1);
  crypto.getRandomValues(a);
  const min = Math.pow(10, len - 1);
  const span = 9 * min;
  return String(min + (a[0] % span));
}


export async function log(env, user, action, detail = "") {
  await env.DB.prepare("INSERT INTO activity (at, user, action, detail) VALUES (?, ?, ?, ?)")
    .bind(Date.now(), user, action, String(detail).slice(0, 300))
    .run();
}
