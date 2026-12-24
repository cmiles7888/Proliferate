// Proliferate: what the picture loaders and the printing window know about printings, apart from the page so it can be
// tested. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.

// The sets Forge files under another code than Scryfall (res/editions: Code / ScryfallCode)
const SCRY = { '6ED_AA': '6ed', CFX: 'con', DRC94: 'pdrc', FVE: 'v09', INV_AA: 'inv', MPS_KLD: 'mps', TD1: 'td0', MB1: 'plst', MPS_GRN: 'med', MPS_RNA: 'med', MPS_WAR: 'med',
  NMS: 'nem', PO2: 'p02', PDS: 'h09', MBP: 'prm', UGF: 'ugin', VAN: 'pvan' };
/** Scryfall's code for a set as the game names it. */
export const scrySet = set => SCRY[String(set).toUpperCase()] || String(set).toLowerCase();

// Printings that exist only in another language (the Japanese planeswalkers): the loaders show the English picture instead,
// unless the player picked that very printing
const KEY = 'app.foreignPrints';
const load = () => { try { return JSON.parse(localStorage.getItem(KEY) || '[]'); } catch { return []; } };
const id = (set, number) => `${scrySet(set)}/${number}`.toLowerCase();
export const foreignPicked = (set, number) => load().includes(id(set, number));
export function rememberForeign(set, number) {
  const all = load(), k = id(set, number);
  if (all.includes(k)) return;
  try { localStorage.setItem(KEY, JSON.stringify([...all, k].slice(-300))); } catch { /* full or private */ }
}

const LANGS = { ja: 'Japanese', de: 'German', fr: 'French', it: 'Italian', es: 'Spanish', pt: 'Portuguese', ru: 'Russian', ko: 'Korean', zhs: 'Chinese', zht: 'Chinese', ph: 'Phyrexian', la: 'Latin', grc: 'Greek', he: 'Hebrew', ar: 'Arabic', sa: 'Sanskrit', qya: 'Quenya' };
/** The words that tell two printings apart, in the order the filter shows them. */
export const TAGS = ['Borderless', 'Showcase', 'Full art', 'Extended art', 'Alternate art', 'Old frame', 'Etched foil', 'Foil only', 'Promo'];

/** A Scryfall card as the window keeps it (short: it is stored): s set, n number, u picture, t words, l language, m set name, d date, a artist, x digital. */
export function slim(j, name) {
  const face = j.image_uris ? j : (j.card_faces || []).find(f => f.name === name && f.image_uris) || (j.card_faces || []).find(f => f.image_uris) || {};
  const fx = j.frame_effects || [], fin = j.finishes || [], t = [];
  if (j.border_color === 'borderless') t.push('Borderless');
  if (fx.includes('showcase')) t.push('Showcase');
  if (j.full_art) t.push('Full art');
  if (fx.includes('extendedart')) t.push('Extended art');
  if (j.frame === '1993' || j.frame === '1997') t.push('Old frame');
  if (fin.length && fin.every(f => f === 'etched')) t.push('Etched foil');
  if (fin.length && fin.every(f => f === 'foil')) t.push('Foil only');
  if (j.promo) t.push('Promo');
  const o = { s: j.set, n: j.collector_number, u: ((face.image_uris || {}).normal || '').replace('https://cards.scryfall.io/normal/', ''), t, m: j.set_name, d: j.released_at || '', a: j.artist || '' };
  if (j.lang && j.lang !== 'en') o.l = LANGS[j.lang] || j.lang;
  if (j.digital || j.oversized) o.x = 1;
  return o;
}
export const pictureUrl = u => !u ? '' : /^https?:/.test(u) ? u : 'https://cards.scryfall.io/normal/' + u;

/**
 * The game's printings (/api/deck/printings) with what Scryfall adds: pictures, words (Borderless ...), and printings newer than the
 * game's own files, of the sets it knows (newer = the server can write them). Returns {prints, unknown}: unknown = left out, their set is too new.
 */
export function mergePrints(own, scry, { sets = [], newer = true } = {}) {
  const out = own.map(p => ({ ...p, tags: p.kind ? [p.kind] : [] })), at = new Map(), known = new Set(sets.map(s => s.toLowerCase()));
  for (const p of out) at.set(`${p.scry}/${p.number}`.toLowerCase(), p);
  let unknown = 0;
  for (const c of scry || []) {
    const p = at.get(`${c.s}/${c.n}`.toLowerCase());
    if (p) { p.url = pictureUrl(c.u); p.lang = c.l; p.tags = TAGS.filter(t => c.t.includes(t) || p.tags.includes(t)); continue; }
    if (c.x) continue;
    if (!newer || !known.has(c.s)) { unknown++; continue; }
    out.push({ set: c.s.toUpperCase(), code: c.s.toUpperCase(), scry: c.s, number: c.n, art: 99, setName: c.m, date: c.d, year: c.d.slice(0, 4), artist: c.a, url: pictureUrl(c.u), lang: c.l, tags: c.t });
  }
  if (out.length > own.length) out.sort((a, b) => b.date.localeCompare(a.date));
  return { prints: out, unknown };
}

const fold = s => String(s || '').normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[’']/g, '');
/** Does a printing fit what is typed? Every word must: a set's name or code, a year, "#472", an artist, or one of the words. */
export function printFits(p, q) {
  const words = fold(q).split(/[\s,()]+/).filter(Boolean);
  if (!words.length) return true;
  const codes = [fold(p.code), fold(p.scry), fold(p.set), p.year, fold(p.number)], text = ' ' + fold([p.setName, ...(p.tags || []), p.lang, p.artist].join(' '));
  return words.every(w => w[0] === '#' ? fold(p.number) === w.slice(1) : codes.includes(w) || text.includes((w.length < 3 ? ' ' : '') + w));
}
/** Those that fit; a set's exact code or name comes first ("commander legends" before Commander Legends: Battle for Baldur's Gate). */
export function searchPrints(prints, q, tag = '') {
  const w = fold(q).trim(), code = p => [fold(p.code), fold(p.scry), fold(p.setName)].includes(w);
  const got = prints.filter(p => (!tag || (p.tags || []).includes(tag)) && printFits(p, q));
  return w ? [...got.filter(code), ...got.filter(p => !code(p))] : got;
}
/** The same printing? cur = {set, number} as the deck check says it. */
export const samePrint = (p, cur) => !!cur && String(p.number) === String(cur.number) && [p.set, p.code, p.scry].some(s => String(s).toLowerCase() === String(cur.set).toLowerCase());
