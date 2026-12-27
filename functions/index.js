// Link previews for shared word lists (app thread item 20, 12-23).
// A shared list link (?l=<name b64url>.<2-char word codes>[.<b64url JSON of extra words>] or the older
// ?lista=<b64url JSON {n, w}>) gets og:title "<name>, N sanaa – Viittomat", which WhatsApp and similar apps show
// as the preview title. Every other request is passed through unchanged.
const b64 = t => { const s = atob(t.replace(/-/g, '+').replace(/_/g, '/')); return new TextDecoder().decode(Uint8Array.from(s, c => c.charCodeAt(0))); };

const THEMES = {"talvi-1": "Talvi: sää ja vaatteet", "talvi-2": "Talvi: leikit", "peseytyminen": "Kylpyhuone ja peseytyminen", "leikit": "Leikit ja lelut", "musiikki": "Musiikki", "ruoka": "Ruoka", "ruokalajit": "Ruokalajit", "hedelmat": "Hedelmät, marjat ja vihannekset", "syominen": "Syöminen ja juominen", "elaimet-koti": "Eläimet: koti ja maatila", "elaimet-luonto": "Eläimet: metsä ja luonto", "elaimet-otokat": "Eläimet: ötökät", "elaimet-tarha": "Eläimet: eläintarha", "tunteet": "Tunteet", "ajoneuvot": "Ajoneuvot", "luonto": "Luonto ja sää", "metsaretki": "Luontoretki", "paiva": "Päivän kulku", "aamutoimet": "Aamutoimet", "iltatoimet": "Iltatoimet", "linnut": "Linnut", "koti": "Koti ja ulkona", "paikat": "Paikat kaupungissa", "varit": "Värit", "kirjaimet": "Kirjaimet", "numerot": "Numerot", "verbit-liike": "Verbit: liikkuminen", "verbit-teko": "Verbit: tekeminen", "verbit-ajattelu": "Verbit: puhuminen ja ajattelu", "kysymykset": "Kysymyssanat", "pikkusanat": "Tärkeät pikkusanat", "ohjeet": "Ohjeet ja avun pyytäminen", "vaatteet": "Vaatteet", "keho": "Kehonosat", "huonekalut": "Huonekalut ja tavarat", "vastakohdat": "Muodot ja vastakohdat", "ihmiset": "Ihmiset", "elaimet-vesi": "Eläimet: meri ja vesi", "aika": "Aika", "aistit": "Aistit", "adjektiivit": "Adjektiivit", "sairas": "Sairas olo", "suunnat": "Paikat ja suunnat", "kotityot": "Kotityöt", "pk-ruokailu": "Päiväkoti: ruokailu", "pk-ulkoilu": "Päiväkoti: ulkoilu", "pk-lepo": "Päiväkoti: lepo", "koulu": "Koulu", "tunnetaidot": "Tunnetaidot", "ak-asuminen": "Aikuiset: asuminen", "ak-tyo": "Aikuiset: työ", "ak-asiointi": "Aikuiset: asiointi", "tervehdykset": "Tervehdykset", "kalenteri": "Viikonpäivät ja kuukaudet", "joulu": "Joulu", "kesa": "Kesä", "juhlat": "Juhlat", "vapaa-aika": "Vapaa-aika ja harrastukset", "muumit": "Muumit", "maat": "Maat ja kaupungit", "yhteiskunta": "Yhteiskunta", "sadut": "Sadut ja hahmot"}; // {id: title}, filled by build_family.py

function listInfo(url){
  const th = url.searchParams.get('teema');
  if (th) return Object.hasOwn(THEMES, th) ? {name: THEMES[th]} : null;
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
  const title = info.count === undefined ? `${name} – Viittomat` : `${name}, ${info.count} ${info.count === 1 ? 'sana' : 'sanaa'} – Viittomat`;
  const out = new HTMLRewriter()
    .on('meta[property="og:title"]', {element(e){ e.setAttribute('content', title); }})
    .transform(res);
  const h = new Headers(out.headers); h.set('Cache-Control', 'no-store');
  return new Response(out.body, {status: out.status, headers: h});
}
