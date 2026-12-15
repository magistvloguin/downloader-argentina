import { SEC, bad, json, html, hashIp, bump, validateUrl, randomCode } from "./lib.js";
import PANEL from "./panel.html";

const enc = new TextEncoder();
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const unhex = (s) => Uint8Array.from(s.match(/../g).map((h) => parseInt(h, 16)));
const b64u = (bytes) =>
  btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const fromB64u = (s) => {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  return atob(s);
};
const USER_RE = /^[a-zA-Z0-9_.-]{3,32}$/;
const SESSION_MS = 12 * 3600 * 1000;

function safeEqual(a, b) {
  if (a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

async function hashPassword(password, saltHex) {
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt: unhex(saltHex), iterations: 100000 },
    key,
    256
  );
  return hex(bits);
}

function newSalt() {
  return hex(crypto.getRandomValues(new Uint8Array(16)));
}

async function hmacKey(env) {
  const secret = env.SESSION_SECRET || env.ADMIN_PASSWORD;
  if (!secret) return null;
  return crypto.subtle.importKey("raw", enc.encode("da|" + secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]);
}

async function makeSession(env, username) {
  const key = await hmacKey(env);
  if (!key) return null;
  const payload = b64u(enc.encode(JSON.stringify({ u: username, e: Date.now() + SESSION_MS })));
  const sig = b64u(await crypto.subtle.sign("HMAC", key, enc.encode(payload)));
  return payload + "." + sig;
}

async function readSession(env, request) {
  const key = await hmacKey(env);
  if (!key) return null;
  const m = (request.headers.get("cookie") || "").match(/(?:^|;\s*)da_session=([^;]+)/);
  if (!m) return null;
  const [payload, sig] = m[1].split(".");
  if (!payload || !sig) return null;
  try {
    const sigBytes = Uint8Array.from(fromB64u(sig), (c) => c.charCodeAt(0));
    const ok = await crypto.subtle.verify("HMAC", key, sigBytes, enc.encode(payload));
    if (!ok) return null;
    const data = JSON.parse(fromB64u(payload));
    if (!data.u || data.e < Date.now()) return null;
    const row = await env.DB.prepare("SELECT username FROM admins WHERE username = ?").bind(data.u).first();
    return row ? row.username : null;
  } catch (e) {
    return null;
  }
}

function cookie(value, maxAge, url) {
  return "da_session=" + value + "; Path=/admin; HttpOnly; SameSite=Strict; Max-Age=" + maxAge + (url.protocol === "https:" ? "; Secure" : "");
}

async function log(env, user, action, detail = "") {
  await env.DB.prepare("INSERT INTO activity (at, user, action, detail) VALUES (?, ?, ?, ?)")
    .bind(Date.now(), user, action, String(detail).slice(0, 300))
    .run();
}

function parseExpiry(v) {
  if (v === undefined || v === null || v === "") return { ok: true, value: null };
  if (!/^\d{4}-\d{2}-\d{2}$/.test(String(v))) return bad("La fecha de vencimiento no es válida.");
  const t = Date.parse(v + "T23:59:59-03:00");
  if (Number.isNaN(t)) return bad("La fecha de vencimiento no es válida.");
  return { ok: true, value: t };
}

function parseSha(v) {
  const s = String(v || "").trim().toLowerCase();
  if (!s) return { ok: true, value: "" };
  if (!/^[0-9a-f]{64}$/.test(s)) return bad("El SHA-256 tiene que tener 64 letras y números (0-9, a-f).");
  return { ok: true, value: s };
}

async function login(request, env, url) {
  let body;
  try {
    body = await request.json();
  } catch (e) {
    return json(bad("Pedido inválido."), 400);
  }
  const user = String(body.user || "").trim();
  const pass = String(body.pass || "");
  const who = await hashIp(request.headers.get("cf-connecting-ip") || "0", env);
  if ((await bump(env, "login:" + who, 900000)) > 8) {
    return json(bad("Demasiados intentos. Esperá 15 minutos."), 429);
  }
  if (!(await hmacKey(env))) {
    return json(bad("El panel todavía no está configurado: falta SESSION_SECRET o ADMIN_PASSWORD."), 503);
  }
  const count = await env.DB.prepare("SELECT COUNT(*) AS n FROM admins").first("n");
  if (count === 0) {
    if (!env.ADMIN_USER || !env.ADMIN_PASSWORD) {
      return json(bad("El panel todavía no está configurado: faltan ADMIN_USER y ADMIN_PASSWORD."), 503);
    }
    if (USER_RE.test(env.ADMIN_USER) && safeEqual(user, env.ADMIN_USER) && safeEqual(pass, env.ADMIN_PASSWORD)) {
      const salt = newSalt();
      await env.DB.prepare("INSERT INTO admins (username, salt, hash, created_at) VALUES (?, ?, ?, ?)")
        .bind(user, salt, await hashPassword(pass, salt), Date.now())
        .run();
      await log(env, user, "Primer ingreso", "Se creó el primer administrador");
    }
  }
  const row = await env.DB.prepare("SELECT * FROM admins WHERE username = ?").bind(user).first();
  let ok = false;
  if (row) {
    ok = safeEqual(await hashPassword(pass, row.salt), row.hash);
  } else {
    await hashPassword(pass, "00".repeat(16)); // mismo tiempo de respuesta si el usuario no existe
  }
  if (!ok) {
    await log(env, "-", "Intento fallido de ingreso", user.slice(0, 32));
    return json(bad("Usuario o contraseña incorrectos."), 401);
  }
  await log(env, user, "Ingresó al panel");
  const res = json({ ok: true, user });
  res.headers.append("set-cookie", cookie(await makeSession(env, user), SESSION_MS / 1000, url));
  return res;
}

function row2code(r) {
  return {
    code: r.code,
    url: r.url,
    title: r.title,
    kind: r.kind,
    active: r.active === 1,
    expires_at: r.expires_at,
    sha256: r.sha256,
    hits: r.hits,
    created_at: r.created_at,
    last_hit_at: r.last_hit_at,
  };
}

async function listCodes(env, url) {
  const p = url.searchParams;
  const q = (p.get("q") || "").trim().replace(/[%_]/g, "");
  const kind = p.get("kind") || "";
  const state = p.get("state") || "";
  const now = Date.now();
  const where = [];
  const binds = [];
  if (q) {
    where.push("(code LIKE ? OR url LIKE ? OR title LIKE ?)");
    const like = "%" + q + "%";
    binds.push(like, like, like);
  }
  if (kind === "admin" || kind === "user") {
    where.push("kind = ?");
    binds.push(kind);
  }
  if (state === "active") {
    where.push("active = 1 AND (expires_at IS NULL OR expires_at > ?)");
    binds.push(now);
  } else if (state === "inactive") {
    where.push("active = 0");
  } else if (state === "expired") {
    where.push("expires_at IS NOT NULL AND expires_at <= ?");
    binds.push(now);
  }
  const w = where.length ? "WHERE " + where.join(" AND ") : "";
  const offset = Math.max(0, Number(p.get("offset")) || 0);
  const rows = await env.DB.prepare("SELECT * FROM codes " + w + " ORDER BY created_at DESC LIMIT 100 OFFSET ?")
    .bind(...binds, offset)
    .all();
  const total = await env.DB.prepare("SELECT COUNT(*) AS n FROM codes " + w).bind(...binds).first("n");
  return json({ ok: true, total, codes: rows.results.map(row2code) });
}

async function createCode(env, request, body, user) {
  const check = await validateUrl(body.url, env, request);
  if (!check.ok) return json(check, 400);
  const exp = parseExpiry(body.expires);
  if (!exp.ok) return json(exp, 400);
  const sha = parseSha(body.sha256);
  if (!sha.ok) return json(sha, 400);
  const title = String(body.title || "").trim().slice(0, 120);
  const active = body.active === false ? 0 : 1;
  const now = Date.now();
  let code = String(body.code || "").trim();
  if (code) {
    if (!/^\d{3,9}$/.test(code)) return json(bad("El código tiene que tener entre 3 y 9 números."), 400);
    const dup = await env.DB.prepare("SELECT code FROM codes WHERE code = ?").bind(code).first();
    if (dup) return json(bad("Ese código ya existe."), 409);
  } else {
    for (let i = 0; i < 30 && !code; i++) {
      const c = randomCode(i < 20 ? 5 : 6);
      const dup = await env.DB.prepare("SELECT code FROM codes WHERE code = ?").bind(c).first();
      if (!dup) code = c;
    }
    if (!code) return json(bad("No se pudo generar un código libre. Probá de nuevo."), 500);
  }
  await env.DB.prepare(
    "INSERT INTO codes (code, url, title, kind, active, expires_at, sha256, created_at) VALUES (?, ?, ?, 'admin', ?, ?, ?, ?)"
  )
    .bind(code, check.url, title, active, exp.value, sha.value, now)
    .run();
  await log(env, user, "Creó el código " + code, check.url);
  return json({ ok: true, code });
}

async function updateCode(env, request, code, body, user) {
  const cur = await env.DB.prepare("SELECT * FROM codes WHERE code = ?").bind(code).first();
  if (!cur) return json(bad("El código no existe."), 404);
  const check = await validateUrl(body.url ?? cur.url, env, request);
  if (!check.ok) return json(check, 400);
  const exp = body.expires === undefined ? { ok: true, value: cur.expires_at } : parseExpiry(body.expires);
  if (!exp.ok) return json(exp, 400);
  const sha = body.sha256 === undefined ? { ok: true, value: cur.sha256 } : parseSha(body.sha256);
  if (!sha.ok) return json(sha, 400);
  const title = body.title === undefined ? cur.title : String(body.title).trim().slice(0, 120);
  const active = body.active === undefined ? cur.active : body.active ? 1 : 0;
  await env.DB.prepare("UPDATE codes SET url = ?, title = ?, sha256 = ?, expires_at = ?, active = ? WHERE code = ?")
    .bind(check.url, title, sha.value, exp.value, active, code)
    .run();
  const accion = active !== cur.active ? (active ? "Activó" : "Desactivó") : "Editó";
  await log(env, user, accion + " el código " + code, check.url);
  return json({ ok: true });
}

async function stats(env) {
  const now = Date.now();
  const tot = await env.DB.prepare(
    "SELECT COUNT(*) AS total, COALESCE(SUM(active), 0) AS active, COALESCE(SUM(hits), 0) AS hits, " +
      "COALESCE(SUM(CASE WHEN kind = 'user' THEN 1 ELSE 0 END), 0) AS user_codes FROM codes"
  ).first();
  const top = await env.DB.prepare("SELECT code, url, title, hits FROM codes ORDER BY hits DESC LIMIT 10").all();
  const days = await env.DB.prepare(
    "SELECT created_at / 86400000 AS d, COUNT(*) AS n FROM codes WHERE created_at > ? GROUP BY d ORDER BY d"
  )
    .bind(now - 14 * 86400000)
    .all();
  const rep = await env.DB.prepare("SELECT COUNT(*) AS n FROM reports").first("n");
  return json({ ok: true, totals: tot, top: top.results, days: days.results, reports: rep });
}

async function reportsList(env) {
  const r = await env.DB.prepare(
    "SELECT r.id, r.code, r.reason, r.created_at, c.url, c.active FROM reports r LEFT JOIN codes c ON c.code = r.code ORDER BY r.created_at DESC LIMIT 200"
  ).all();
  return json({ ok: true, reports: r.results });
}

function hostOf(u) {
  try {
    return new URL(u).hostname.toLowerCase();
  } catch (e) {
    return "";
  }
}

async function blockDomain(env, domain, reason) {
  await env.DB.prepare("INSERT OR REPLACE INTO blocked_domains (domain, reason) VALUES (?, ?)").bind(domain, reason).run();
  const r = await env.DB.prepare("UPDATE codes SET active = 0 WHERE active = 1 AND (url LIKE ? OR url LIKE ?)")
    .bind("%://" + domain + "/%", "%://%." + domain + "/%")
    .run();
  return r.meta ? r.meta.changes : 0;
}

async function reportAct(env, id, body, user) {
  const rep = await env.DB.prepare("SELECT r.*, c.url FROM reports r LEFT JOIN codes c ON c.code = r.code WHERE r.id = ?").bind(id).first();
  if (!rep) return json(bad("La denuncia no existe."), 404);
  const action = String(body.action || "");
  let msg = "";
  if (action === "disable") {
    await env.DB.prepare("UPDATE codes SET active = 0 WHERE code = ?").bind(rep.code).run();
    await log(env, user, "Desactivó el código " + rep.code, "por una denuncia");
    msg = "Código desactivado.";
  } else if (action === "block") {
    const host = hostOf(rep.url || "");
    if (!host) return json(bad("No se pudo saber el sitio de ese enlace."), 400);
    const n = await blockDomain(env, host, "Denuncia del código " + rep.code);
    await log(env, user, "Bloqueó el sitio " + host, n + " códigos desactivados");
    msg = "Sitio bloqueado. Códigos desactivados: " + n + ".";
  } else if (action !== "dismiss") {
    return json(bad("Acción desconocida."), 400);
  }
  await env.DB.prepare("DELETE FROM reports WHERE id = ?").bind(id).run();
  if (action === "dismiss") await log(env, user, "Descartó una denuncia", "código " + rep.code);
  return json({ ok: true, message: msg || "Denuncia descartada." });
}

export async function handleAdmin(request, env, url) {
  const path = url.pathname;
  const method = request.method;
  if (path === "/admin" || path === "/admin/") {
    if (method !== "GET" && method !== "HEAD") return json(bad("Método no permitido."), 405);
    return html(PANEL);
  }
  if (!path.startsWith("/admin/api/")) return json(bad("No encontrado."), 404);
  const route = path.slice("/admin/api/".length);

  if (method !== "GET") {
    const origin = request.headers.get("origin");
    if (request.headers.get("x-da") !== "1" || (origin && origin !== url.origin)) {
      return json(bad("Pedido no permitido."), 403);
    }
  }
  if (route === "login" && method === "POST") return await login(request, env, url);

  const user = await readSession(env, request);
  if (!user) return json(bad("Sesión vencida. Volvé a ingresar."), 401);

  if (route === "logout" && method === "POST") {
    await log(env, user, "Salió del panel");
    const res = json({ ok: true });
    res.headers.append("set-cookie", cookie("", 0, url));
    return res;
  }
  if (route === "me" && method === "GET") return json({ ok: true, user });
  if (route === "stats" && method === "GET") return await stats(env);

  if (route === "codes" && method === "GET") return await listCodes(env, url);
  if (route === "codes" && method === "POST") return await createCode(env, request, await request.json().catch(() => ({})), user);
  let m = route.match(/^codes\/(\d{3,9})$/);
  if (m && method === "PUT") return await updateCode(env, request, m[1], await request.json().catch(() => ({})), user);
  if (m && method === "DELETE") {
    const r = await env.DB.prepare("DELETE FROM codes WHERE code = ?").bind(m[1]).run();
    await log(env, user, "Eliminó el código " + m[1]);
    return json({ ok: true, deleted: r.meta ? r.meta.changes : 0 });
  }

  if (route === "reports" && method === "GET") return await reportsList(env);
  m = route.match(/^reports\/(\d+)$/);
  if (m && method === "POST") return await reportAct(env, Number(m[1]), await request.json().catch(() => ({})), user);

  if (route === "blocked" && method === "GET") {
    const r = await env.DB.prepare("SELECT domain, reason FROM blocked_domains ORDER BY domain").all();
    return json({ ok: true, blocked: r.results });
  }
  if (route === "blocked" && method === "POST") {
    const b = await request.json().catch(() => ({}));
    const domain = String(b.domain || "").trim().toLowerCase().replace(/^https?:\/\//, "").replace(/\/.*$/, "");
    if (!/^[a-z0-9-]+(\.[a-z0-9-]+)+$/.test(domain)) return json(bad("Escribí un sitio válido, por ejemplo ejemplo.com"), 400);
    const n = await blockDomain(env, domain, String(b.reason || "").slice(0, 200));
    await log(env, user, "Bloqueó el sitio " + domain, n + " códigos desactivados");
    return json({ ok: true, disabled: n });
  }
  m = route.match(/^blocked\/([a-z0-9.-]+)$/);
  if (m && method === "DELETE") {
    await env.DB.prepare("DELETE FROM blocked_domains WHERE domain = ?").bind(m[1]).run();
    await log(env, user, "Desbloqueó el sitio " + m[1]);
    return json({ ok: true });
  }

  if (route === "users" && method === "GET") {
    const r = await env.DB.prepare("SELECT id, username, created_at FROM admins ORDER BY id").all();
    return json({ ok: true, users: r.results, me: user });
  }
  if (route === "users" && method === "POST") {
    const b = await request.json().catch(() => ({}));
    const name = String(b.user || "").trim();
    const pass = String(b.pass || "");
    if (!USER_RE.test(name)) return json(bad("El usuario tiene que tener entre 3 y 32 letras, números, punto, guion o guion bajo."), 400);
    if (pass.length < 10) return json(bad("La contraseña tiene que tener al menos 10 caracteres."), 400);
    const dup = await env.DB.prepare("SELECT id FROM admins WHERE username = ?").bind(name).first();
    if (dup) return json(bad("Ese usuario ya existe."), 409);
    const salt = newSalt();
    await env.DB.prepare("INSERT INTO admins (username, salt, hash, created_at) VALUES (?, ?, ?, ?)")
      .bind(name, salt, await hashPassword(pass, salt), Date.now())
      .run();
    await log(env, user, "Creó el administrador " + name);
    return json({ ok: true });
  }
  m = route.match(/^users\/(\d+)$/);
  if (m && method === "DELETE") {
    const target = await env.DB.prepare("SELECT username FROM admins WHERE id = ?").bind(Number(m[1])).first();
    if (!target) return json(bad("El usuario no existe."), 404);
    if (target.username === user) return json(bad("No podés eliminar tu propio usuario."), 400);
    await env.DB.prepare("DELETE FROM admins WHERE id = ?").bind(Number(m[1])).run();
    await log(env, user, "Eliminó al administrador " + target.username);
    return json({ ok: true });
  }
  if (route === "password" && method === "POST") {
    const b = await request.json().catch(() => ({}));
    const row = await env.DB.prepare("SELECT * FROM admins WHERE username = ?").bind(user).first();
    if (!row || !safeEqual(await hashPassword(String(b.current || ""), row.salt), row.hash)) {
      return json(bad("La contraseña actual no es correcta."), 400);
    }
    const next = String(b.next || "");
    if (next.length < 10) return json(bad("La contraseña nueva tiene que tener al menos 10 caracteres."), 400);
    const salt = newSalt();
    await env.DB.prepare("UPDATE admins SET salt = ?, hash = ? WHERE username = ?").bind(salt, await hashPassword(next, salt), user).run();
    await log(env, user, "Cambió su contraseña");
    return json({ ok: true });
  }

  if (route === "activity" && method === "GET") {
    const r = await env.DB.prepare("SELECT at, user, action, detail FROM activity ORDER BY id DESC LIMIT 200").all();
    return json({ ok: true, activity: r.results });
  }
  return json(bad("No encontrado."), 404);
}
