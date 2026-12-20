// Cloudflare Pages Function: GET /api/vh?q=word
// Live search for words that are not in the dictionary yet (Jouko 2026-12-20, template /*livesrc*/).
// The Viittomahaku API sends no CORS header, so the page asks this function instead. Returns at most 4
// plain mp4 videos whose keyword list contains the word as a whole keyword: Suomen Signbank (FinSL) and
// Sanoista käsin. No YouTube / Vimeo. Answers are cached for a day at the edge.
const API = 'https://dwxubtuer43ew.cloudfront.net/search?query=';
const SRC = {
  'Signbank': {credit: 'Suomen Signbank, CC BY-NC-SA 4.0', host: /^https:\/\/a3s\.fi\//},
  'Sanoista käsin': {credit: 'Sanoista käsin / Diakonia-ammattikorkeakoulu', host: /^https:\/\/sanoistakasin\.fi\//},
};
const HDR = {'Content-Type': 'application/json; charset=utf-8', 'Access-Control-Allow-Origin': '*', 'X-Robots-Tag': 'noindex, nofollow'};
const out = (data, status = 200, age = 86400) => new Response(JSON.stringify(data), {status, headers: {...HDR, 'Cache-Control': 'public, max-age=' + age}});
const norm = s => String(s || '').toLowerCase().replace(/\s+/g, ' ').trim();
const words = k => norm(k).replace(/\([^)]*\)/g, ' ').split(/[,;]/).map(norm).filter(Boolean);

export function pick(json, q){
  const res = [], seen = new Set();
  for (const it of (json && json.message) || []){
    const s = SRC[it.source]; if (!s) continue;
    if (!words(it.kwds).includes(q)) continue;
    for (const v of it.videos || []){
      if (v.type !== 'mp4' || !s.host.test(v.src || '') || seen.has(v.src)) continue;
      seen.add(v.src);
      res.push({src: v.src, credit: s.credit, kwds: String(it.kwds || '').slice(0, 200), page: /^https:\/\//.test(it.url || '') ? it.url : ''});
      if (res.length >= 4) return res;
      break;  // one video per sign entry, so different signs show up
    }
  }
  return res;
}

export async function onRequestGet({request}){
  const q = norm(new URL(request.url).searchParams.get('q'));
  if (!q || q.length > 40 || !/^[\p{L}\p{M} '-]+$/u.test(q)) return out([], 400, 3600);
  const cache = caches.default, key = new Request('https://viittomat.com/api/vh?q=' + encodeURIComponent(q));
  const hit = await cache.match(key); if (hit) return hit;
  let r;
  try { r = await fetch(API + encodeURIComponent(q), {cf: {cacheTtl: 86400, cacheEverything: true}}); }
  catch (e) { return out([], 502, 60); }
  if (!r.ok) return out([], 502, 60);
  let res = [];
  try { res = pick(await r.json(), q); } catch (e) { return out([], 502, 60); }
  const resp = out(res);
  try { await cache.put(key, resp.clone()); } catch (e) {}
  return resp;
}

export function onRequestOptions(){
  return new Response(null, {status: 204, headers: {...HDR, 'Access-Control-Allow-Methods': 'GET', 'Access-Control-Max-Age': '86400'}});
}
