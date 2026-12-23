// Link previews for shared word lists (app thread item 20, 12-23).
// A shared list link (?l=<name b64url>.<2-char word codes>[.<b64url JSON of extra words>] or the older
// ?lista=<b64url JSON {n, w}>) gets og:title "<name>, N sanaa – Viittomat", which WhatsApp and similar apps show
// as the preview title. Every other request is passed through unchanged.
const b64 = t => { const s = atob(t.replace(/-/g, '+').replace(/_/g, '/')); return new TextDecoder().decode(Uint8Array.from(s, c => c.charCodeAt(0))); };

function listInfo(url){
  const l = url.searchParams.get('l'), old = url.searchParams.get('lista');
  try {
    if (l && /^[A-Za-z0-9_.-]{1,4000}$/.test(l)){
      const [n, cs = '', ex] = l.split('.');
      let extra = 0; if (ex){ const x = JSON.parse(b64(ex)); if (Array.isArray(x)) extra = x.length; }
      return {name: b64(n), count: Math.floor(cs.length / 2) + extra};
    }
    if (old && /^[A-Za-z0-9_-]{1,8000}$/.test(old)){
      const o = JSON.parse(b64(old));
      if (o && typeof o === 'object') return {name: String(o.n || ''), count: Array.isArray(o.w) ? o.w.length : 0};
    }
  } catch(e) {}
  return null;
}

export async function onRequestGet(ctx){
  const res = await ctx.next();
  const info = listInfo(new URL(ctx.request.url));
  if (!info || !(res.headers.get('content-type') || '').includes('text/html')) return res;
  const name = info.name.replace(/[\u0000-\u001f<>]/g, '').trim().slice(0, 60) || 'Lista';
  const title = `${name}, ${info.count} ${info.count === 1 ? 'sana' : 'sanaa'} – Viittomat`;
  const out = new HTMLRewriter()
    .on('meta[property="og:title"]', {element(e){ e.setAttribute('content', title); }})
    .transform(res);
  const h = new Headers(out.headers); h.set('Cache-Control', 'no-store');
  return new Response(out.body, {status: out.status, headers: h});
}
