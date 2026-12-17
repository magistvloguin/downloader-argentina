import { SEC, bad, json, bump, hashIp, validateUrl, log } from "./lib.js";

export const SPACES = ["home_banner", "home_block", "mobile_banner", "tv_banner", "categorias", "destacado", "web_top", "web_result", "web_bottom"];
const WEB_SPACES = ["web_top", "web_result", "web_bottom"];
const MAX_IMG = 400 * 1024;
const DEVICES = ["all", "tv", "mobile"];

// ---------- parte pública (la usa la app) ----------

export async function publicAds(env, url) {
  const device = url.searchParams.get("device") === "tv" ? "tv" : "mobile";
  const now = Date.now();
  const spaces = await env.DB.prepare("SELECT * FROM ad_spaces").all();
  const ads = await env.DB.prepare(
    "SELECT id, space, title, description, url, image_id, priority FROM ads " +
      "WHERE active = 1 AND (starts_at IS NULL OR starts_at <= ?) AND (ends_at IS NULL OR ends_at >= ?) " +
      "AND (devices = 'all' OR devices = ?) ORDER BY priority DESC, id DESC"
  )
    .bind(now, now, device)
    .all();
  const out = {};
  for (const s of spaces.results) {
    if (WEB_SPACES.includes(s.key)) continue;
    out[s.key] = {
      enabled: s.enabled === 1,
      fallback: s.fallback === 1,
      fbTitle: s.fb_title,
      fbText: s.fb_text,
      interval: s.interval_s,
      ads: [],
    };
  }
  for (const a of ads.results) {
    const sp = out[a.space];
    if (!sp || !sp.enabled) continue;
    sp.ads.push({
      id: a.id,
      title: a.title,
      description: a.description,
      url: a.url,
      image: a.image_id ? "/ads/img/" + a.image_id : "",
      priority: a.priority,
    });
  }
  return json({ ok: true, spaces: out });
}

export async function adImage(env, id) {
  const row = await env.DB.prepare("SELECT mime, data FROM ad_images WHERE id = ?").bind(id).first();
  if (!row) return new Response("No encontrada", { status: 404, headers: SEC });
  const bin = atob(row.data);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return new Response(bytes, {
    headers: { "content-type": row.mime, "cache-control": "public, max-age=604800, immutable", ...SEC },
  });
}

export async function adEvents(request, env) {
  let body;
  try {
    body = await request.json();
  } catch (e) {
    return json(bad("Pedido inválido."), 400);
  }
  const who = await hashIp(request.headers.get("cf-connecting-ip") || "0", env);
  if ((await bump(env, "adev:" + who, 3600000)) > 120) return json(bad("Demasiados pedidos."), 429);
  const list = Array.isArray(body.events) ? body.events.slice(0, 30) : [];
  const stmts = [];
  for (const e of list) {
    const id = Number(e.id);
    const i = Math.min(50, Math.max(0, Math.floor(Number(e.i) || 0)));
    const c = Math.min(20, Math.max(0, Math.floor(Number(e.c) || 0)));
    if (!Number.isInteger(id) || id < 1 || (!i && !c)) continue;
    stmts.push(env.DB.prepare("UPDATE ads SET impressions = impressions + ?, clicks = clicks + ? WHERE id = ?").bind(i, c, id));
  }
  if (stmts.length) await env.DB.batch(stmts);
  return json({ ok: true });
}

// Anuncios de la página web del acortador (no dependen del tipo de dispositivo).
export async function webAds(env) {
  const now = Date.now();
  try {
    const spaces = await env.DB.prepare("SELECT * FROM ad_spaces WHERE key LIKE 'web_%'").all();
    const ads = await env.DB.prepare(
      "SELECT id, space, title, description, url, image_id, priority FROM ads " +
        "WHERE space LIKE 'web_%' AND active = 1 AND (starts_at IS NULL OR starts_at <= ?) AND (ends_at IS NULL OR ends_at >= ?) " +
        "ORDER BY priority DESC, id DESC"
    )
      .bind(now, now)
      .all();
    const out = {};
    for (const s of spaces.results) {
      out[s.key] = { enabled: s.enabled === 1, fallback: s.fallback === 1, fbTitle: s.fb_title, fbText: s.fb_text, ads: [] };
    }
    for (const a of ads.results) {
      const sp = out[a.space];
      if (!sp || !sp.enabled) continue;
      sp.ads.push({ id: a.id, title: a.title, description: a.description, url: a.url, image: a.image_id ? "/ads/img/" + a.image_id : "", priority: a.priority });
    }
    return out;
  } catch (e) {
    return {};
  }
}

// Clic en un anuncio de la web: se cuenta y se redirige al destino guardado.
export async function adGo(env, ctx, id) {
  const now = Date.now();
  const row = await env.DB.prepare("SELECT url, active, starts_at, ends_at FROM ads WHERE id = ?").bind(id).first();
  const ok = row && row.url && row.active === 1 && (!row.starts_at || row.starts_at <= now) && (!row.ends_at || row.ends_at >= now);
  if (!ok) return new Response("Anuncio no disponible", { status: 404, headers: SEC });
  ctx.waitUntil(env.DB.prepare("UPDATE ads SET clicks = clicks + 1 WHERE id = ?").bind(id).run());
  return new Response(null, { status: 302, headers: { location: row.url, "cache-control": "no-store", "referrer-policy": "no-referrer", ...SEC } });
}

// ---------- parte del panel ----------

function parseDay(v, end) {
  if (v === undefined || v === null || v === "") return { ok: true, value: null };
  if (!/^\d{4}-\d{2}-\d{2}$/.test(String(v))) return bad("Una de las fechas no es válida.");
  const t = Date.parse(v + (end ? "T23:59:59-03:00" : "T00:00:00-03:00"));
  if (Number.isNaN(t)) return bad("Una de las fechas no es válida.");
  return { ok: true, value: t };
}

function parseImage(dataUrl) {
  const m = /^data:(image\/(?:jpeg|png|webp));base64,([A-Za-z0-9+/=]+)$/.exec(String(dataUrl || ""));
  if (!m) return bad("La imagen tiene que ser JPG, PNG o WEBP.");
  const b64 = m[2];
  const size = Math.floor((b64.length * 3) / 4) - (b64.endsWith("==") ? 2 : b64.endsWith("=") ? 1 : 0);
  if (size > MAX_IMG) return bad("La imagen es demasiado pesada (máximo 400 KB).");
  let head;
  try {
    head = atob(b64.slice(0, 16));
  } catch (e) {
    return bad("La imagen está dañada.");
  }
  const jpeg = head.charCodeAt(0) === 0xff && head.charCodeAt(1) === 0xd8;
  const png = head.charCodeAt(0) === 0x89 && head.slice(1, 4) === "PNG";
  const webp = head.slice(0, 4) === "RIFF" && head.slice(8, 12) === "WEBP";
  const okType = (m[1] === "image/jpeg" && jpeg) || (m[1] === "image/png" && png) || (m[1] === "image/webp" && webp);
  if (!okType) return bad("El archivo no es una imagen válida.");
  return { ok: true, mime: m[1], b64 };
}

function adRow(r) {
  return {
    id: r.id,
    space: r.space,
    title: r.title,
    description: r.description,
    url: r.url,
    image_id: r.image_id,
    starts_at: r.starts_at,
    ends_at: r.ends_at,
    priority: r.priority,
    devices: r.devices,
    active: r.active === 1,
    impressions: r.impressions,
    clicks: r.clicks,
    created_at: r.created_at,
  };
}

async function readFields(env, request, body, cur) {
  const space = cur ? cur.space : String(body.space || "");
  if (!SPACES.includes(space)) return bad("Elegí un espacio publicitario.");
  const title = (body.title === undefined ? (cur ? cur.title : "") : String(body.title)).trim().slice(0, 80);
  const description = (body.description === undefined ? (cur ? cur.description : "") : String(body.description)).trim().slice(0, 300);
  let url = body.url === undefined ? (cur ? cur.url : "") : String(body.url).trim();
  if (url) {
    const check = await validateUrl(url, env, request);
    if (!check.ok) return check;
    url = check.url;
  }
  const st = body.starts === undefined ? { ok: true, value: cur ? cur.starts_at : null } : parseDay(body.starts, false);
  if (!st.ok) return st;
  const en = body.ends === undefined ? { ok: true, value: cur ? cur.ends_at : null } : parseDay(body.ends, true);
  if (!en.ok) return en;
  if (st.value && en.value && en.value < st.value) return bad("La fecha de fin es anterior a la de inicio.");
  const priority = Math.min(10, Math.max(1, Math.floor(Number(body.priority === undefined ? (cur ? cur.priority : 5) : body.priority)) || 5));
  const devices = body.devices === undefined ? (cur ? cur.devices : "all") : String(body.devices);
  if (!DEVICES.includes(devices)) return bad("Elegí en qué dispositivos se muestra.");
  const active = body.active === undefined ? (cur ? cur.active : 1) : body.active ? 1 : 0;
  return { ok: true, space, title, description, url, starts: st.value, ends: en.value, priority, devices, active };
}

async function saveImage(env, dataUrl) {
  const img = parseImage(dataUrl);
  if (!img.ok) return img;
  const r = await env.DB.prepare("INSERT INTO ad_images (mime, data, created_at) VALUES (?, ?, ?)").bind(img.mime, img.b64, Date.now()).run();
  return { ok: true, id: r.meta.last_row_id };
}

export async function adsAdmin(route, method, request, env, user) {
  if (route === "ads/spaces" && method === "GET") {
    const r = await env.DB.prepare(
      "SELECT s.*, (SELECT COUNT(*) FROM ads a WHERE a.space = s.key) AS n, " +
        "(SELECT COALESCE(SUM(impressions), 0) FROM ads a WHERE a.space = s.key) AS imp, " +
        "(SELECT COALESCE(SUM(clicks), 0) FROM ads a WHERE a.space = s.key) AS clk FROM ad_spaces s ORDER BY s.rowid"
    ).all();
    return json({
      ok: true,
      spaces: r.results.map((s) => ({
        key: s.key, name: s.name, enabled: s.enabled === 1, fallback: s.fallback === 1,
        fb_title: s.fb_title, fb_text: s.fb_text, interval_s: s.interval_s, ads: s.n, impressions: s.imp, clicks: s.clk,
      })),
    });
  }
  let m = route.match(/^ads\/spaces\/([a-z_]+)$/);
  if (m && method === "PUT") {
    if (!SPACES.includes(m[1])) return json(bad("El espacio no existe."), 404);
    const b = await request.json().catch(() => ({}));
    const iv = Math.min(60, Math.max(3, Math.floor(Number(b.interval_s)) || 10));
    await env.DB.prepare("UPDATE ad_spaces SET enabled = ?, fallback = ?, fb_title = ?, fb_text = ?, interval_s = ? WHERE key = ?")
      .bind(b.enabled ? 1 : 0, b.fallback ? 1 : 0, String(b.fb_title || "").trim().slice(0, 60), String(b.fb_text || "").trim().slice(0, 120), iv, m[1])
      .run();
    await log(env, user, "Cambió la configuración del espacio " + m[1], (b.enabled ? "activo" : "apagado"));
    return json({ ok: true });
  }
  if (route === "ads" && method === "GET") {
    const url = new URL(request.url);
    const space = url.searchParams.get("space") || "";
    const r = space
      ? await env.DB.prepare("SELECT * FROM ads WHERE space = ? ORDER BY created_at DESC LIMIT 300").bind(space).all()
      : await env.DB.prepare("SELECT * FROM ads ORDER BY created_at DESC LIMIT 300").all();
    return json({ ok: true, ads: r.results.map(adRow) });
  }
  if (route === "ads" && method === "POST") {
    const b = await request.json().catch(() => ({}));
    const f = await readFields(env, request, b, null);
    if (!f.ok) return json(f, 400);
    let imageId = null;
    if (b.image) {
      const im = await saveImage(env, b.image);
      if (!im.ok) return json(im, 400);
      imageId = im.id;
    }
    if (!imageId && !f.title) return json(bad("Cargá una imagen o, al menos, un título."), 400);
    const now = Date.now();
    const r = await env.DB.prepare(
      "INSERT INTO ads (space, title, description, url, image_id, starts_at, ends_at, priority, devices, active, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
    )
      .bind(f.space, f.title, f.description, f.url, imageId, f.starts, f.ends, f.priority, f.devices, f.active, now, now)
      .run();
    await log(env, user, "Creó un anuncio en " + f.space, f.title || f.url);
    return json({ ok: true, id: r.meta.last_row_id });
  }
  m = route.match(/^ads\/(\d+)$/);
  if (m && method === "PUT") {
    const id = Number(m[1]);
    const cur = await env.DB.prepare("SELECT * FROM ads WHERE id = ?").bind(id).first();
    if (!cur) return json(bad("El anuncio no existe."), 404);
    const b = await request.json().catch(() => ({}));
    const f = await readFields(env, request, b, cur);
    if (!f.ok) return json(f, 400);
    let imageId = cur.image_id;
    let oldImage = null;
    if (b.image) {
      const im = await saveImage(env, b.image);
      if (!im.ok) return json(im, 400);
      oldImage = cur.image_id;
      imageId = im.id;
    } else if (b.removeImage) {
      oldImage = cur.image_id;
      imageId = null;
    }
    if (!imageId && !f.title) return json(bad("El anuncio necesita una imagen o, al menos, un título."), 400);
    await env.DB.prepare(
      "UPDATE ads SET title = ?, description = ?, url = ?, image_id = ?, starts_at = ?, ends_at = ?, priority = ?, devices = ?, active = ?, updated_at = ? WHERE id = ?"
    )
      .bind(f.title, f.description, f.url, imageId, f.starts, f.ends, f.priority, f.devices, f.active, Date.now(), id)
      .run();
    if (oldImage) await env.DB.prepare("DELETE FROM ad_images WHERE id = ?").bind(oldImage).run();
    await log(env, user, "Editó el anuncio " + id, f.title || f.url);
    return json({ ok: true });
  }
  if (m && method === "DELETE") {
    const id = Number(m[1]);
    const cur = await env.DB.prepare("SELECT image_id FROM ads WHERE id = ?").bind(id).first();
    await env.DB.prepare("DELETE FROM ads WHERE id = ?").bind(id).run();
    if (cur && cur.image_id) await env.DB.prepare("DELETE FROM ad_images WHERE id = ?").bind(cur.image_id).run();
    await log(env, user, "Eliminó el anuncio " + id);
    return json({ ok: true });
  }
  return null;
}
