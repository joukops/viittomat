/* Viittomat service worker, release 381 */
const SHELL = 'vk-shell-381', MEDIA = 'vk-media', FONTS = 'vk-fonts';
const SHELL_FILES = ['./', './index.html', './manifest.json', './icon-192.png', './icon-512.png'];
self.addEventListener('install', e => { e.waitUntil(caches.open(SHELL).then(c => c.addAll(SHELL_FILES)).then(() => self.skipWaiting())); });
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('vk-shell-') && k !== SHELL).map(k => caches.delete(k)))).then(() => self.clients.claim())); });
const isMedia = u => /\/(img|video)\/[^/]+$/.test(u.pathname);
/*nohtml*/ const goodMedia = r => r.ok && r.status === 200 && !/text\/html/i.test(r.headers.get('Content-Type') || '');  // a host that answers a missing file with the main page (200, HTML) must never be saved as a picture or video
async function fromCacheRange(req, res){
  const range = req.headers.get('range'); if (!range) return res;
  const buf = await res.arrayBuffer(), m = /bytes=(\d*)-(\d*)/.exec(range), size = buf.byteLength;
  let a = m && m[1] ? +m[1] : 0, b = m && m[2] ? +m[2] : size - 1; if (!m || a >= size) return new Response(null, {status: 416, headers: {'Content-Range': 'bytes */' + size}});
  b = Math.min(b, size - 1);
  return new Response(buf.slice(a, b + 1), {status: 206, headers: {'Content-Type': res.headers.get('Content-Type') || 'video/mp4', 'Content-Range': `bytes ${a}-${b}/${size}`, 'Content-Length': String(b - a + 1), 'Accept-Ranges': 'bytes'}});
}
async function media(e){
  const req = e.request, url = req.url.split('#')[0], c = await caches.open(MEDIA);
  let hit = await c.match(url);
  if (hit && /text\/html/i.test(hit.headers.get('Content-Type') || '')){ await c.delete(url); hit = null; }  /*nohtml*/ // heal: an HTML page saved earlier as media is dropped and fetched again
  if (hit) return fromCacheRange(req, hit);
  if (req.headers.get('x-vk-dl')) return fetch(req);  /*dlonce*/ // the download in Asetukset saves this file itself
  if (req.headers.get('range')){  // video: answer from the network now, keep the whole file for next time
    e.waitUntil(fetch(url).then(r => goodMedia(r) ? c.put(url, r) : null).catch(() => {}));
    return fetch(req);
  }
  const r = await fetch(req); if (goodMedia(r)) e.waitUntil(c.put(url, r.clone())); return r;
}
async function page(req){
  const pv = /\/esikatselu\/|\/tallennustesti(\.html)?$/.test(new URL(req.url).pathname);  // the preview page is never cached as the main page
  try { const r = await fetch(req, {cache: 'no-cache'}); if (r.ok && !pv) { const c = await caches.open(SHELL); c.put('./index.html', r.clone()); } return r; }
  catch(err) { if (pv) return Response.error(); return (await caches.match('./index.html')) || (await caches.match('./')) || Response.error(); }
}
async function quick(e){  // Puhehaku shortcut: cached page at once, refresh it in the background
  const h = (await caches.match('./index.html')) || (await caches.match('./'));
  if (!h) return page(e.request); e.waitUntil(page(e.request).catch(() => {})); return h;
}
self.addEventListener('message', e => { if (e.data === 'skipWaiting') self.skipWaiting(); });
self.addEventListener('fetch', e => {
  const req = e.request; if (req.method !== 'GET') return;
  const u = new URL(req.url);
  if (u.origin === location.origin){
    if (req.mode === 'navigate') return e.respondWith(/[?&]puhe=1(&|$)/.test(u.search) ? quick(e) : page(req));
    if (isMedia(u)) return e.respondWith(media(e));
    return e.respondWith(caches.match(req).then(h => h || fetch(req)));
  }
  if (/fonts\.(googleapis|gstatic)\.com$/.test(u.hostname)){
    e.respondWith(caches.open(FONTS).then(async c => { const h = await c.match(req); const n = fetch(req).then(r => { if (r.ok || r.type === 'opaque') c.put(req, r.clone()); return r; }).catch(() => h); return h || n; }));
  }
});
