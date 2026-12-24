// Cloudflare Pages Function: pictures for a word the person adds themselves (Jouko 2026-12-24, template /*ownword*/).
// GET /api/pic?q=word -> {mb, ar, pp, pl, pv}: ids in Papunet's image bank (only the kinds that were found), pc/sc = authors.
// GET /api/pic?id=123 -> the picture itself. Proxied, because the image bank sends no CORS header (sign sheet PDFs need it).
// Only pictures filed under exactly this word. Sclera, Toisto and Kuvako are left out, and AI pictures filed as photos.
const KUHA = 'https://kuha.papunet.net/api/';
const HDR = {'Access-Control-Allow-Origin': '*', 'X-Robots-Tag': 'noindex, nofollow'};
const json = (data, status = 200, age = 86400) => new Response(JSON.stringify(data), {status, headers: {...HDR, 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'public, max-age=' + age}});
const norm = s => String(s || '').toLowerCase().replace(/\s+/g, ' ').trim();

export function pick(images, q){
  // the word alone as the name first, then one of several headwords ("suru, surullinen")
  const own = [...images.filter(i => norm(i.name) === q), ...images.filter(i => norm(i.name) !== q && norm(i.name).split(/\s*[,/]\s*/).includes(q))]
    .filter(i => /^\d+$/.test(String(i.uid)) && !/tekoaly|jehna/i.test(i.author || ''));
  const first = f => own.find(f), sign = i => i.type === 'Viittomakuva', adult = i => /Puistolinna/.test(i.author || '');
  const mb = first(i => i.type === 'Mulberry'), ar = first(i => i.type === 'ARASAAC'), pp = first(i => i.type === 'Piirroskuva') || first(i => i.type === 'Valokuva');
  const pl = first(i => sign(i) && adult(i)), pv = first(i => sign(i) && !adult(i)), r = {};
  for (const [k, i] of Object.entries({mb, ar, pp, pl, pv})) if (i) r[k] = Number(i.uid);
  if (pp && pp.author) r.pc = String(pp.author).slice(0, 80);
  if (pv && pv.author) r.sc = String(pv.author).slice(0, 80);
  return r;
}

export async function onRequestGet({request}){
  const p = new URL(request.url).searchParams, id = p.get('id'), q = norm(p.get('q'));
  if (id !== null){
    if (!/^\d{1,7}$/.test(id)) return json({}, 400, 3600);
    try {
      const r = await fetch(KUHA + 'image/' + id + '?lang=fi', {signal: AbortSignal.timeout(9000), cf: {cacheTtl: 2592000, cacheEverything: true}}), t = r.headers.get('Content-Type') || '';
      if (!r.ok || !/^image\/(png|jpeg|gif|webp)/.test(t)) return json({}, 404, 300);
      return new Response(r.body, {headers: {...HDR, 'Content-Type': t, 'X-Content-Type-Options': 'nosniff', 'Cache-Control': 'public, max-age=2592000'}});
    } catch(e) { return json({}, 502, 60); }
  }
  if (q.length < 2 || q.length > 40 || !/^[\p{L}\p{M} '-]+$/u.test(q)) return json({}, 400, 3600);  // one-letter searches hang there
  try {
    const r = await fetch(KUHA + 'search/all/' + encodeURIComponent(q) + '?lang=fi', {signal: AbortSignal.timeout(7000), cf: {cacheTtl: 86400, cacheEverything: true}});
    if (!r.ok) return json({}, 502, 60);
    return json(pick((await r.json()).images || [], q));
  } catch(e) { return json({}, 502, 60); }
}
