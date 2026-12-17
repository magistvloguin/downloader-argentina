const esc = (s) =>
  String(s ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");

const SUN =
  '<svg width="48" height="48" viewBox="0 0 200 200" aria-hidden="true"><circle cx="100" cy="100" r="80" fill="none" stroke="#F6B40E" stroke-width="22" stroke-dasharray="1 1" pathLength="48"/><circle cx="100" cy="100" r="58" fill="#F6B40E"/><path d="M100 72v36M84 94l16 16 16-16M82 128h36" fill="none" stroke="#0B3C6E" stroke-width="9" stroke-linecap="round" stroke-linejoin="round"/></svg>';

function adHtml(space, extra) {
  if (!space || !space.enabled) return "";
  const top = space.ads.length ? Math.max(...space.ads.map((a) => a.priority)) : 0;
  const tier = space.ads.filter((a) => a.priority === top);
  if (tier.length) {
    const a = tier[Math.floor(Math.random() * tier.length)];
    const body = a.image
      ? `<img src="${esc(a.image)}" alt="${esc(a.title || "Publicidad")}">`
      : `<span class="adt"><b>${esc(a.title)}</b>${a.description ? "<br>" + esc(a.description) : ""}</span>`;
    const inner = a.url
      ? `<a class="ad" href="/ads/go/${a.id}" target="_blank" rel="sponsored nofollow noopener">${body}</a>`
      : `<div class="ad">${body}</div>`;
    return `<div class="adslot ${extra || ""}" data-ad="${a.id}"><span class="adl">Publicidad</span>${inner}</div>`;
  }
  if (space.fallback) {
    return `<div class="adslot ${extra || ""}"><span class="adl">Publicidad</span><div class="ad fb"><b>${esc(space.fbTitle || "Espacio publicitario")}</b><br>${esc(space.fbText || "Tu publicidad acá")}</div></div>`;
  }
  return "";
}

const CSS = `
.adslot{display:flex;flex-direction:column;gap:4px}
.adl{font-size:12px;color:var(--muted);letter-spacing:.06em;text-transform:uppercase}
.ad{display:block;border-radius:16px;overflow:hidden;background:var(--panel);color:#fff;text-decoration:none;text-align:center}
.ad img{display:block;width:100%;max-height:170px;object-fit:cover}
.ad .adt,.ad.fb{display:block;padding:16px}
.ad.fb{border:2px dashed var(--line);color:var(--muted)}
:root{--navy:#0A2540;--panel:#12355C;--field:#0F2D4D;--line:#3D6A99;--cel:#74ACDF;--gold:#F6B40E;--ink:#0B3C6E;--muted:#C9DCEE}
*{box-sizing:border-box}
body{margin:0;background:var(--navy);color:#fff;font-family:Montserrat,"Segoe UI",Arial,sans-serif;line-height:1.5}
[hidden]{display:none!important}
.wrap{max-width:760px;margin:0 auto;padding:28px 20px 56px;display:flex;flex-direction:column;gap:22px}
.brand{display:flex;align-items:center;gap:14px;font-weight:800;font-size:22px}
.brand span{color:var(--cel)}
.brand small{font-weight:500;color:var(--muted);font-size:16px}
h1{margin:0;font-size:34px;line-height:1.15;font-weight:800}
p{margin:0;color:var(--muted);font-size:18px}
.card{background:var(--panel);border-radius:22px;padding:24px;display:flex;flex-direction:column;gap:12px}
label{font-weight:800;font-size:17px}
input[type=text]{height:56px;border:2px solid var(--line);border-radius:14px;background:var(--field);color:#fff;font-size:18px;padding:0 16px;width:100%}
input[type=text]:focus{outline:3px solid var(--gold);border-color:var(--gold)}
button{height:52px;padding:0 28px;border:0;border-radius:14px;background:var(--gold);color:var(--ink);font-size:19px;font-weight:800;cursor:pointer;font-family:inherit}
button:focus{outline:3px solid #fff;outline-offset:2px}
button:disabled{opacity:.6;cursor:wait}
button.alt{background:var(--cel);color:#0A2540;height:44px;font-size:16px;padding:0 18px}
.row{display:flex;gap:16px;align-items:center;flex-wrap:wrap}
.msg{font-size:17px;color:var(--muted);min-height:24px}
.msg.bad{color:var(--gold)}
.res{display:flex;flex-direction:column;gap:12px}
.box{background:var(--panel);border-radius:18px;padding:16px 20px;display:flex;gap:14px;align-items:center;justify-content:space-between}
.box div{min-width:0}
.box .l{display:block;font-size:14px;color:var(--muted)}
.box .v{display:block;font-weight:800;font-size:20px;overflow-wrap:anywhere}
.box.big .v{font-size:44px}
.small{font-size:15px}
a{color:var(--cel)}
details{background:var(--panel);border-radius:18px;padding:14px 20px}
summary{cursor:pointer;font-weight:800}
details .card{padding:14px 0 0;background:none}
`;

function shell(title, inner, extraHead = "", adTop = "", adBottom = "") {
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><meta name="color-scheme" content="dark"><title>${esc(title)}</title><style>${CSS}</style>${extraHead}</head><body><div class="wrap"><div class="brand">${SUN}<div>DOWNLOADER <span>ARGENTINA</span> <small>· Acortador de enlaces</small></div></div>${adTop}${inner}${adBottom}<p class="small"><a href="/">Inicio</a> · <a href="/terminos">Términos de uso</a> · <a href="/#denunciar">Denunciar un enlace</a></p></div></body></html>`;
}

export function homePage(env, ads = {}) {
  const key = env.TURNSTILE_SITEKEY || "";
  const head = key ? '<script src="https://challenges.cloudflare.com/turnstile/v0/api.js" async defer></script>' : "";
  const widget = key ? `<div class="cf-turnstile" data-sitekey="${esc(key)}" data-theme="dark"></div>` : "";
  const adTop = adHtml(ads.web_top, "");
  const adBottom = adHtml(ads.web_bottom, "");
  const adRes = adHtml(ads.web_result, "");
  const inner = `
<h1>Acortá cualquier enlace para Downloader Argentina</h1>
<p>Pegá una dirección larga y recibí un código numérico corto. Escribilo en el campo de la app Downloader Argentina y se abre el enlace en tu TV, sin tipear direcciones largas con el control remoto.</p>
<form id="f" class="card" autocomplete="off">
  <label for="u">Dirección a acortar</label>
  <input id="u" type="text" inputmode="url" placeholder="https://ejemplo.com/archivo.apk" required>
  ${widget}
  <div class="row"><button id="go" type="submit">Acortar</button></div>
  <div id="msg" class="msg" role="status"></div>
</form>
<div id="res" class="res" hidden>
  <div id="c1" class="box big"><div><span class="l">Código para la app</span><span class="v"></span></div><button type="button" class="alt">Copiar</button></div>
  <div id="c2" class="box"><div><span class="l">Dirección corta</span><span class="v"></span></div><button type="button" class="alt">Copiar</button></div>
  <div id="c3" class="box"><div><span class="l">Dirección de destino</span><span class="v"></span></div><button type="button" class="alt">Copiar</button></div>
  <p class="small">Escribí el código <b id="how1"></b> en la app Downloader Argentina para abrir el enlace. Escribí <b id="how2"></b> en cualquier navegador para abrirlo.</p>
  ${adRes}
</div>
<p class="small">Todas las direcciones enviadas son públicas. No se permiten enlaces ilegales, engañosos ni peligrosos, y pueden ser desactivados. Al usar este servicio aceptás los <a href="/terminos">términos de uso</a>.</p>
<details id="denunciar">
  <summary>Denunciar un enlace</summary>
  <form id="rf" class="card" autocomplete="off">
    <label for="rc">Código del enlace</label>
    <input id="rc" type="text" inputmode="numeric" placeholder="Por ejemplo 3227923" required>
    <label for="rr">¿Qué problema tiene?</label>
    <input id="rr" type="text" placeholder="Estafa, virus, contenido ilegal…">
    <div class="row"><button type="submit">Enviar denuncia</button></div>
    <div id="rm" class="msg" role="status"></div>
  </form>
</details>
<script>
(function () {
  function beacon(el) {
    if (!el || navigator.webdriver) return;
    var id = Number(el.getAttribute('data-ad'));
    if (!id) return;
    try {
      fetch('/api/ads/events', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ events: [{ id: id, i: 1, c: 0 }] }), keepalive: true });
    } catch (x) {}
  }
  window.addEventListener('load', function () {
    var els = document.querySelectorAll('.adslot[data-ad]');
    for (var i = 0; i < els.length; i++) { if (!els[i].closest('#res')) beacon(els[i]); }
  });
  var f = document.getElementById('f');
  var input = document.getElementById('u');
  var go = document.getElementById('go');
  var msg = document.getElementById('msg');
  var res = document.getElementById('res');
  function say(el, t, isBad) { el.textContent = t; el.className = isBad ? 'msg bad' : 'msg'; }
  function wire(id, text) {
    var box = document.getElementById(id);
    box.querySelector('.v').textContent = text;
    var b = box.querySelector('button');
    b.onclick = function () {
      if (navigator.clipboard) {
        navigator.clipboard.writeText(text).then(function () {
          b.textContent = '¡Copiado!';
          setTimeout(function () { b.textContent = 'Copiar'; }, 1500);
        });
      }
    };
  }
  function token() {
    var t = document.querySelector('input[name="cf-turnstile-response"]');
    return t ? t.value : '';
  }
  f.addEventListener('submit', function (e) {
    e.preventDefault();
    say(msg, 'Creando tu código…', false);
    go.disabled = true;
    res.hidden = true;
    fetch('/api/shorten', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ url: input.value, token: token() })
    })
      .then(function (r) { return r.json(); })
      .then(function (j) {
        go.disabled = false;
        if (window.turnstile) { try { window.turnstile.reset(); } catch (x) {} }
        if (!j.ok) { say(msg, j.error || 'No se pudo crear el enlace.', true); return; }
        say(msg, 'Tu enlace se guardó. Este es tu código y tu dirección corta.', false);
        wire('c1', j.code);
        wire('c2', j.short);
        wire('c3', j.url);
        document.getElementById('how1').textContent = j.code;
        document.getElementById('how2').textContent = j.short;
        res.hidden = false;
        beacon(res.querySelector('[data-ad]'));
      })
      .catch(function () { go.disabled = false; say(msg, 'No hay conexión. Probá de nuevo.', true); });
  });
  var rf = document.getElementById('rf');
  var rm = document.getElementById('rm');
  rf.addEventListener('submit', function (e) {
    e.preventDefault();
    fetch('/api/report', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ code: document.getElementById('rc').value, reason: document.getElementById('rr').value })
    })
      .then(function (r) { return r.json(); })
      .then(function (j) { say(rm, j.ok ? 'Gracias. Revisamos la denuncia.' : (j.error || 'No se pudo enviar.'), !j.ok); })
      .catch(function () { say(rm, 'No hay conexión. Probá de nuevo.', true); });
  });
  if (location.hash === '#denunciar') { document.getElementById('denunciar').open = true; }
})();
</script>`;
  return shell("Downloader Argentina · Acortador de enlaces", inner, head, adTop, adBottom);
}

export function infoPage(row, origin, ads = {}) {
  const inner = `
<h1>Código ${esc(row.code)}</h1>
<div class="box"><div><span class="l">Dirección corta</span><span class="v">${esc(origin + "/" + row.code)}</span></div></div>
<div class="box"><div><span class="l">Dirección de destino</span><span class="v">${esc(row.url)}</span></div></div>
<p class="small">Revisá bien el destino antes de abrirlo. Si algo te parece sospechoso, <a href="/#denunciar">denunciá este enlace</a>.</p>`;
  const beaconJs = '<script>window.addEventListener("load",function(){var e=document.querySelectorAll(".adslot[data-ad]");for(var i=0;i<e.length;i++){var id=Number(e[i].getAttribute("data-ad"));if(id&&!navigator.webdriver){try{fetch("/api/ads/events",{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({events:[{id:id,i:1,c:0}]}),keepalive:true});}catch(x){}}}});</script>';
  return shell("Código " + row.code, inner + beaconJs, "", adHtml(ads.web_top, ""), adHtml(ads.web_bottom, ""));
}

export function messagePage(title, text) {
  return shell(title, `<h1>${esc(title)}</h1><p>${esc(text)}</p>`);
}

export function termsPage() {
  const inner = `
<h1>Términos de uso</h1>
<p>Este acortador solo guarda una dirección y devuelve un código. No aloja archivos ni controla el contenido de los sitios a los que apuntan los enlaces.</p>
<p>Todos los enlaces creados son públicos: cualquier persona puede verlos y abrirlos si conoce el código.</p>
<p>No se permiten enlaces a contenido ilegal, que viole derechos de terceros, estafas, phishing, virus u otro software dañino, ni contenido que dañe a menores. Los enlaces que incumplan estas reglas pueden ser desactivados en cualquier momento y sin aviso.</p>
<p>Quien crea un enlace es responsable de lo que enlaza. Si encontrás un enlace problemático, usá la opción “Denunciar un enlace”.</p>
<p>Datos: se guarda la dirección acortada, la fecha de creación y la cantidad de aperturas. Para limitar abusos se guarda un código cifrado derivado de tu dirección IP (no la dirección real), que se usa solo para contar cuántos enlaces se crean por hora.</p>
<p class="small">Este es un texto base y puede cambiar.</p>`;
  return shell("Términos de uso", inner);
}
