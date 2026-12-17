import { homePage, infoPage, messagePage, termsPage } from "./pages.js";
import { handleAdmin } from "./admin.js";
import { publicAds, adImage, adEvents, webAds, adGo } from "./ads.js";
import qrcode from "qrcode-generator";
import {
  SEC, bad, json, html, ensureSchema, hashIp, bump, verifyTurnstile, validateUrl, randomCode,
} from "./lib.js";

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

      if (path === "/" && get) return html(homePage(env, await webAds(env)));
      if (path === "/terminos" && get) return html(termsPage());
      if (path === "/admin" || path.startsWith("/admin/")) return await handleAdmin(request, env, url);

      let q = path.match(/^\/qr\/(\d{3,9})\.svg$/);
      if (q && get) {
        const row = await getValid(env, q[1]);
        if (!row) return html(messagePage("Código no disponible", "Este código no existe, venció o fue desactivado."), 404);
        const qr = qrcode(0, "M");
        qr.addData(url.origin + "/" + row.code);
        qr.make();
        return new Response(qr.createSvgTag({ cellSize: 8, margin: 4, scalable: true }), {
          headers: { "content-type": "image/svg+xml", "cache-control": "public, max-age=300", ...SEC },
        });
      }
      if (path === "/api/shorten" && request.method === "POST") return await shorten(request, env);
      if (path === "/api/report" && request.method === "POST") return await report(request, env);
      if (path === "/api/ads" && get) return await publicAds(env, url);
      if (path === "/api/ads/events" && request.method === "POST") return await adEvents(request, env);
      const im = path.match(/^\/ads\/img\/(\d+)$/);
      if (im && get) return await adImage(env, Number(im[1]));
      const go = path.match(/^\/ads\/go\/(\d+)$/);
      if (go && get) return await adGo(env, ctx, Number(go[1]));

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
        if (m[2]) return html(infoPage(row, url.origin, await webAds(env)));
        countHit(env, ctx, row.code);
        return new Response(null, { status: 302, headers: { location: row.url, "cache-control": "no-store", ...SEC } });
      }

      return html(messagePage("No encontrado", "Esta página no existe."), 404);
    } catch (e) {
      return json(bad("Error interno. Probá de nuevo en un momento."), 500);
    }
  },
};
