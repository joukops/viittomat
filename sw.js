/* Viittomat service worker, release 436 */
const SHELL = 'vk-shell-436', MEDIA = 'vk-media', FONTS = 'vk-fonts';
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
/*swopen*/ // Opening the app must never end in the browser's own "This site can't be reached" page or in a blank page (30.12.2026).
// Newest page from the network when it arrives whole within OPENMS, otherwise the saved copy; with neither, a small waiting page of our own that retries by itself.
const OPENMS = 3000, wait = ms => new Promise(r => setTimeout(r, ms));
const saved = async () => { for (const f of [async () => (await caches.open(SHELL)).match('./index.html'), () => caches.match('./index.html'), () => caches.match('./')]) { try { const h = await f(); if (h) return h; } catch(e) {} } return null; };  // broken or full storage counts as "no copy", never as an error
const WAITPAGE = `<!DOCTYPE html><html lang="fi"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Viittomat</title><style>body{margin:0;min-height:100vh;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:16px;background:#ffe9a8;color:#222;font:18px/1.4 system-ui,sans-serif;text-align:center;padding:24px;box-sizing:border-box}p{margin:0}button{font:inherit;min-height:48px;padding:0 24px;border:0;border-radius:24px;background:#222;color:#fff}</style></head><body data-swopen><p id="t"></p><button type="button" id="b"></button><script>
let l='fi';try{l=localStorage.getItem('vk-lang')||'fi'}catch(e){}
const T={fi:['Yhdistetään… Sovellus avautuu, kun verkkoyhteys toimii.','Yritä uudelleen'],sv:['Ansluter… Appen öppnas när nätet fungerar.','Försök igen'],en:['Connecting… The app opens when the network works.','Try again']}[l]||0;
const X=T||['Yhdistetään… Sovellus avautuu, kun verkkoyhteys toimii.','Yritä uudelleen'];t.textContent=X[0];b.textContent=X[1];if(T)document.documentElement.lang=l;
let busy=false;const go=async()=>{if(busy)return;busy=true;const c=new AbortController(),k=setTimeout(()=>c.abort(),8000);try{const r=await fetch('manifest.json?o='+Date.now(),{cache:'no-store',signal:c.signal});if(r.ok)return location.reload()}catch(e){}finally{clearTimeout(k)}busy=false};
b.onclick=()=>location.reload();addEventListener('online',go);document.addEventListener('visibilitychange',()=>{if(!document.hidden)go()});setInterval(go,2000);
</scr`+`ipt></body></html>`;
async function page(req){
  const path = new URL(req.url).pathname, root = new URL('./', self.registration.scope).pathname;
  if (path !== root && path !== root + 'index.html') {  // preview, storage test and other pages: straight from the network, never saved as the main page
    try { return await fetch(req); } catch(err) { return /\/esikatselu\/|\/tallennustesti(\.html)?$/.test(path) ? Response.error() : (await saved()) || Response.error(); } }
  const load = async () => {  // the whole page or an error: a connection that breaks half way must not leave a blank page
    const ac = new AbortController(); setTimeout(() => ac.abort(), 20000);  // a request that hangs must not block the next opening
    const r = await fetch(req, {cache: 'no-cache', signal: ac.signal}); if (r.type === 'opaqueredirect') return r; if (!r.ok) throw new Error('HTTP ' + r.status);
    const b = await r.blob(), hd = new Headers(r.headers); hd.delete('Content-Encoding'); hd.delete('Content-Length'); const mk = () => new Response(b, {status: 200, headers: hd});
    caches.open(SHELL).then(c => c.put('./index.html', mk())).catch(() => {}); return mk(); };
  const net = load().catch(() => null), old = saved();
  const first = await Promise.race([net, wait(OPENMS)]); if (first) return first;
  const h = await old; if (h) return h;
  const late = await Promise.race([net, wait(9000)]); if (late) return late;
  for (const ms of [300, 900]) { await wait(ms); const r = await Promise.race([load().catch(() => null), wait(4000)]); if (r) return r; }
  return new Response(WAITPAGE, {status: 503, headers: {'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store'}});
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
