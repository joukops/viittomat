// Cloudflare Pages Function: GET /api/vh?q=word
// Live search for words that are not in the dictionary yet (Jouko 2026-12-20, template /*livesrc*/).
// 2026-12-24: reads the sources directly (Suomen Signbank, Sanoista käsin, Suvi), because the page itself can't (no CORS headers).
// Viittomahaku is asked only for a source that didn't answer. Returns at most 4 plain mp4 videos whose keywords contain the
// whole word, one per sign, the sources taking turns. No YouTube / Vimeo. Full answers are cached for a day at the edge.
const SB = 'https://signbank.csc.fi/', SK = 'https://sanoistakasin.fi/', SU = 'https://suvi.viittomat.net/';
const VH = 'https://dwxubtuer43ew.cloudfront.net/search?query=';
const CREDIT = {sb: 'Suomen Signbank, CC BY-NC-SA 4.0', sk: 'Sanoista käsin / Diakonia-ammattikorkeakoulu', suvi: 'Suvi, Kuurojen Liitto, CC BY-NC-SA 4.0'};
const HDR = {'Content-Type': 'application/json; charset=utf-8', 'Access-Control-Allow-Origin': '*', 'X-Robots-Tag': 'noindex, nofollow'};
const out = (data, status = 200, age = 86400) => new Response(JSON.stringify(data), {status, headers: {...HDR, 'Cache-Control': 'public, max-age=' + age}});
const norm = s => String(s || '').toLowerCase().replace(/\s+/g, ' ').trim();
const ENT = {amp: '&', lt: '<', gt: '>', quot: '"', nbsp: ' ', auml: 'ä', ouml: 'ö', aring: 'å', Auml: 'Ä', Ouml: 'Ö', Aring: 'Å', eacute: 'é', scaron: 'š', zcaron: 'ž', ndash: '–'};
const plain = s => String(s || '').replace(/<br\s*\/?>/gi, ' ').replace(/<[^>]+>/g, '')
  .replace(/&(#x?[0-9a-f]+|\w+);/gi, (m, e) => e[0] === '#' ? String.fromCodePoint(/^#x/i.test(e) ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10)) : (ENT[e] ?? m)).replace(/\s+/g, ' ').trim();
// whole keywords: sense numbers and "(slangissa:)" notes dropped, "(kylpy)pyyhe" gives both forms
export function words(k){
  const r = new Set();
  for (let p of (' ' + norm(k)).split(/[,;]|\s\d+\.\s/)){
    p = p.replace(/^\s*\([^)]*:\)\s*/, '').trim();
    for (const x of [p.replace(/[()]/g, ''), p.replace(/\([^)]*\)/g, '')]) if (norm(x)) r.add(norm(x));
  }
  return r;
}
async function text(url, ttl, headers = {}){
  const r = await fetch(url, {headers, signal: AbortSignal.timeout(7000), cf: {cacheTtl: ttl, cacheEverything: true}});
  if (!r.ok) throw new Error(url + ' ' + r.status);
  return r.text();
}

async function signbank(q){  // Signbank finds keywords by their beginning, so "olla väsynyt" needs its own search
  const [a, b] = await Promise.all([signbankPage(q, q), signbankPage('olla ' + q, q).catch(() => [])]);
  return [...a, ...b.filter(x => !a.some(y => y.page === x.page))];
}
async function signbankPage(term, q){
  const h = await text(SB + 'dictionary/?keyword=' + encodeURIComponent(term), 86400);
  if (!h.includes('id_keyword')) throw new Error('Signbank page changed');
  const res = [];
  for (const b of h.split('<div class="panel-heading">').slice(1)){
    const id = /href="\/dictionary\/gloss\/(\d+)"/.exec(b), v = /<source src="(https:\/\/a3s\.fi\/[^"]+\.mp4)"/.exec(b);
    if (!id || !v || /dataset-\d+-color[^>]*>[^<]*FinSSL/.test(b)) continue;  // Finland-Swedish signs are not for a Finnish word
    const k = [...b.matchAll(/gloss-keywords">([\s\S]*?)<\/span>/g)].map(m => plain(m[1])).find(x => words(x).has(q));
    const name = norm(plain((/gloss-idgloss"[^>]*>([\s\S]*?)<\/h3>/.exec(b) || [])[1]).split(/[(_.]/)[0]);
    if (k) res.push({src: v[1], credit: CREDIT.sb, kwds: k, page: SB + 'dictionary/gloss/' + id[1], n: name === q ? 0 : 1});
  }
  return res.sort((a, b) => a.n - b.n);
}

async function sanoista(q){
  const t = await text(SK + 'api/1.0/app/videos/get/', 86400);  // 1.2 MB: searched as text, parsing all of it would cost too much CPU
  if (!t.includes('"filename"')) throw new Error('Sanoista käsin catalogue changed');
  const esc = JSON.stringify(q.toUpperCase()).slice(1, -1).replace(/[\u0080-\uffff]/g, c => '\\u' + c.charCodeAt(0).toString(16).padStart(4, '0'));
  const res = [];
  for (let i = t.indexOf(esc); i >= 0 && res.length < 8; i = t.indexOf(esc, i + esc.length)){
    const a = t.lastIndexOf('{', i), z = t.indexOf('}', i); let o;
    try { o = JSON.parse(t.slice(a, z + 1)); } catch(e) { continue; }
    if (o.url && /^\/play\/[\w-]+\.mp4$/.test(o.url) && words(o.name).has(q) && !res.some(x => x.src.endsWith(o.url))) res.push({src: SK.slice(0, -1) + o.url, credit: CREDIT.sk, kwds: norm(o.name), page: ''});
  }
  return res;
}

async function suvi(q){
  const C = {Cookie: 'scr=1200; suvimode=1'};
  if (q.split(/[ '-]/).every(w => w.length < 4)) return [];  // Suvi's own search skips words under 4 letters
  // Suvi's search takes one word: the longest one is asked, and the whole phrase is matched below
  const s = q.split(/[ '-]/).sort((a, b) => b.length - a.length)[0], t = await text(SU + 'ajax.php?action=wordSearch&searchstr=' + encodeURIComponent(s) + '&offset=0&limit=60&search_id=1&debug=' + encodeURIComponent(s), 86400, C);
  const hits = JSON.parse(t.slice(t.indexOf('{'))).resultset;
  if (!Array.isArray(hits)) throw new Error('Suvi search changed');
  const own = hits.filter(r => r.where && r.where[0] === 'keyword.name' && words(plain(r.where[1])).has(q)).slice(0, 2);
  return (await Promise.all(own.map(async r => {
    const page = SU + 'wordsearch.php?a_id=' + Number(r.a_id), ids = [...(await text(page, 86400, C)).matchAll(/id="variationvideo_(\d+)_(\d+)"/g)];
    const v = ids.find(m => m[1] === String(r.a_id)) || ids[0];
    return v && {src: SU + 'media/variation/' + v[2].padStart(9, '0') + '.mp4', credit: CREDIT.suvi, kwds: plain(r.where[1]), page};
  }))).filter(Boolean);
}

async function viittomahaku(q){  // backup for a source that didn't answer
  const S = {'Signbank': ['sb', /^https:\/\/a3s\.fi\//], 'Sanoista käsin': ['sk', /^https:\/\/sanoistakasin\.fi\//]}, r = {sb: [], sk: [], suvi: []};
  for (const it of JSON.parse(await text(VH + encodeURIComponent(q), 86400)).message || []){
    const s = S[it.source], v = s && words(it.kwds).has(q) && (it.videos || []).find(v => v.type === 'mp4' && s[1].test(v.src || ''));
    if (v) r[s[0]].push({src: v.src, credit: CREDIT[s[0]], kwds: it.kwds, page: s[0] === 'sb' && /^https:\/\//.test(it.url || '') ? it.url : ''});
  }
  return r;
}

export async function search(q){
  const keys = ['sb', 'sk', 'suvi'], got = await Promise.allSettled([signbank(q), sanoista(q), suvi(q)]);
  const lists = got.map(g => g.status === 'fulfilled' ? g.value : null), down = keys.filter((k, i) => !lists[i]);
  if (down.length){
    let b = null; try { b = await viittomahaku(q); } catch(e) {}
    if (!b && down.length === keys.length) return {down, res: null};
    keys.forEach((k, i) => { if (!lists[i]) lists[i] = b ? b[k] : []; });
  }
  const res = [];
  for (let i = 0; res.length < 4 && lists.some(l => l.length > i); i++) for (const l of lists) if (l[i] && res.length < 4) res.push({src: l[i].src, credit: l[i].credit, kwds: String(l[i].kwds).slice(0, 200), page: l[i].page});
  return {down, res};
}

export async function onRequestGet({request}){
  const q = norm(new URL(request.url).searchParams.get('q'));
  if (!q || q.length > 40 || !/^[\p{L}\p{M} '-]+$/u.test(q)) return out([], 400, 3600);
  const cache = caches.default, key = new Request('https://viittomat.com/api/vh?v=2&q=' + encodeURIComponent(q));
  const hit = await cache.match(key); if (hit) return hit;
  const {res, down} = await search(q);
  if (!res) return out([], 502, 60);
  const resp = out(res, 200, down.length ? 300 : 86400);
  if (down.length) resp.headers.set('X-Sources-Down', down.join(','));
  try { await cache.put(key, resp.clone()); } catch (e) {}
  return resp;
}

export function onRequestOptions(){
  return new Response(null, {status: 204, headers: {...HDR, 'Access-Control-Allow-Methods': 'GET', 'Access-Control-Max-Age': '86400'}});
}
