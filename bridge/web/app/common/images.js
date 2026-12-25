// Proliferate: card image loader for the app shell. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// Same rules as the table (table/images.js, QA #36):
//   1. the local Forge/NeoForge cache (/pic?set=&name=&art=) on this server only, tried once per card;
//   2. Scryfall's API for that exact printing (set + collector number), used only when the printing is English;
//   3. Scryfall's default printing for the exact name (always English).
// Scryfall calls are throttled to at most 8 a second. Every answer, a working URL or "none", is cached (memory +
// sessionStorage), so nothing that failed is asked again this session. Card images are never altered or cropped;
// deck banners use Scryfall's own art_crop image of the card.
// While an image loads (or if none exists) a styled text frame shows the card name.
import { url as apiUrl } from './api.js';
import { peekCard, lookupCard } from './cards.js';
import { scrySet, foreignPicked, tokenNames } from './printfacts.js';

const SS_KEY = 'stackwise.img.v2';
const cache = new Map();          // key -> url | 'none'
const waiting = new Map();        // key -> Promise<url|null>
// R9c: kept between launches (localStorage; it was sessionStorage, so every start looked every picture up again and
// the Home deck tiles took seconds). 'none' answers are not kept across launches: a picture may exist next time.
try { for (const [k, v] of JSON.parse(localStorage.getItem(SS_KEY) || sessionStorage.getItem(SS_KEY) || '[]')) if (v !== 'none') cache.set(k, v); } catch { /* none */ }
try { localStorage.removeItem('stackwise.img.v1'); } catch { /* old cache: it kept non-English printings */ }

let saveTimer = 0;
function persist() {
  if (saveTimer) return;
  saveTimer = setTimeout(() => {
    saveTimer = 0;
    const keep = [...cache].filter(([, v]) => v !== 'none' && /^https:/.test(v)).slice(-2000);
    try { localStorage.setItem(SS_KEY, JSON.stringify(keep)); } catch { try { sessionStorage.setItem(SS_KEY, JSON.stringify(keep)); } catch { /* full */ } }
  }, 1500);
}

let picDead = 0, picOk = 0;       // stop asking /pic if it never answers (old server or no local cache)

// ------------------------------------------------------------------ Scryfall throttle (<= 8/s)
let nextSlot = 0;
function scryfallSlot() {
  const now = performance.now();
  const at = Math.max(now, nextSlot);
  nextSlot = at + 125;
  return new Promise(res => setTimeout(res, at - now));
}

// t = {transient}: set when the answer was no answer (network error, Scryfall busy 429 or failing 5xx), not "not found"
export async function scryJson(path, t) {
  await scryfallSlot();
  try {
    const r = await fetch('https://api.scryfall.com' + path, { headers: { Accept: 'application/json' } });
    if (!r.ok) { if (t && (r.status === 429 || r.status >= 500)) t.transient = true; return null; }
    return await r.json();
  } catch { if (t) t.transient = true; return null; }
}

function imageOf(j, name, version) {
  if (!j) return null;
  if (j.image_uris && j.image_uris[version]) return j.image_uris[version];
  const faces = j.card_faces || [];
  const f = faces.find(x => tokenNames(String(name)).includes(x.name) && x.image_uris) || faces.find(x => x.image_uris);
  return (f && f.image_uris && f.image_uris[version]) || null;
}

// #36: the server answers 204 No Content for a card it has no local picture of (a 404 used to put an error in the
// console for every miss). fetch() sees the status: 204 (or any non-image answer) is a miss, 200 is a hit (and the
// browser keeps the bytes, max-age=86400, so the <img> that follows loads from its cache).
async function probeLocal(src) {
  try {
    const r = await fetch(src);
    if (r.status !== 200) return false;
    const type = r.headers.get('Content-Type') || '';
    if (!type.startsWith('image/')) return false;
    const b = await r.blob();
    return b.size > 0;
  } catch { return false; }
}

// Round 8: a token made from a token script ("tokenSet"/"imageKey" from the server, no set/collectorNumber) is never
// looked up by name or number: only token art that matches it (same rules as table/images.js), else the text frame.
const isScriptToken = c => !!c && !!c.token && (c.tokenSet != null || !c.set && /^t:/.test(c.imageKey || ''));
const tokenName = n => String(n || '').replace(/\s+Token$/i, '').trim();
const normText = t => String(t || '').toLowerCase().replace(/\([^)]*\)/g, ' ').replace(/^[^.\n]* is legendary\.?$/gm, ' ')
  .replace(/\b(this (creature|token|artifact|enchantment|permanent)|cardname)\b/g, '~').replace(/[^a-z0-9{}~+\/-]+/g, ' ').trim();
function sameRulesText(a, b) {
  const x = normText(a), y = normText(b);
  if (!x || !y) return !x && !y;
  if (x === y) return true;
  const A = new Set(x.split(' ')), B = new Set(y.split(' '));
  let both = 0;
  for (const w of A) if (B.has(w)) both++;
  return both / (A.size + B.size - both) >= 0.6;
}
function tokenPT(c) {
  const pt = (c.tokenPT || '').split('/');
  return pt.length === 2 ? pt : [c.basePower ?? c.power, c.baseToughness ?? c.toughness];
}
function tokenMatches(j, c) {
  if (!j || (j.lang || 'en') !== 'en') return false;
  const want = tokenNames(tokenName(c.name));
  const face = (j.card_faces || []).find(f => want.includes(f.name)) || j;
  const type = face.type_line || j.type_line || '';
  if (!/\bToken\b/.test(type) && !/token/.test(j.layout || '')) return false;
  if (!want.includes(face.name || '')) return false;
  const cols = x => (x || []).slice().sort().join('');
  if (cols(face.colors || j.colors) !== cols(c.colors)) return false;
  const [pw, th] = tokenPT(c);
  if (pw != null && String(face.power ?? '') !== String(pw)) return false;
  if (th != null && String(face.toughness ?? '') !== String(th)) return false;
  return sameRulesText(c.tokenText ?? c.text ?? '', face.oracle_text ?? j.oracle_text ?? '');
}
async function resolveToken(c, version, t) {
  const name = tokenName(c.name);
  if (version === 'normal' && c.imageKey && (picDead < 6 || picOk)) {   // Forge's own token picture, by its image key
    const u = apiUrl(`/pic?token=${encodeURIComponent(c.imageKey)}`);
    if (await probeLocal(u)) { picOk++; picDead = 0; return u; }
    picDead++;
  }
  if (c.tokenSet && c.tokenNumber) {   // Scryfall's token printing ("t" + set), only if it really is this token
    const j = await scryJson(`/cards/t${encodeURIComponent(String(c.tokenSet).toLowerCase())}/${encodeURIComponent(c.tokenNumber)}`, t);
    if (tokenMatches(j, c)) { const u = imageOf(j, name, version); if (u) return u; }
  }
  const [pw, th] = tokenPT(c);
  const names = tokenNames(name).map(n => `!"${n.replace(/"/g, '')}"`);
  let q = `t:token ${names.length > 1 ? `(${names.join(' or ')})` : names[0]} c=${(c.colors && c.colors.length ? c.colors.join('') : 'c').toLowerCase()}`;
  if (pw != null && /^\d+$/.test(String(pw))) q += ` pow=${pw}`;
  if (th != null && /^\d+$/.test(String(th))) q += ` tou=${th}`;
  const res = await scryJson(`/cards/search?include_extras=true&q=${encodeURIComponent(q)}`, t);
  for (const j of (res && res.data) || []) if (tokenMatches(j, c)) { const u = imageOf(j, name, version); if (u) return u; }
  return null;
}

function printing(card) {
  if (isScriptToken(card)) {
    return { name: card.name, set: '', collectorNumber: '', art: '', token: true, scriptToken: true, imageKey: card.imageKey || '',
      tokenSet: card.tokenSet || '', tokenNumber: card.tokenNumber || '', tokenText: card.tokenText, tokenPT: card.tokenPT,
      text: card.text, colors: card.colors || [], basePower: card.basePower, baseToughness: card.baseToughness,
      power: card.power, toughness: card.toughness };
  }
  const known = !card.set || !card.collectorNumber ? peekCard(card.name) : null;
  return {
    name: card.name,
    set: card.set || (known && known.set) || '',
    collectorNumber: card.collectorNumber || (known && known.collectorNumber) || '',
    art: card.art ?? (known && known.art) ?? '',
    token: !!card.token && !card.set,   // (fb-0123: with a card's own printing it is a copy of that card, found by name too)
  };
}

/** fb-0099: the paper card an Alchemy version ("A-Moon-Circuit Hacker", number "A-67") was made from, or null (as in table/images.js). */
const paperCard = c => /^A-\S/.test(c.name || '') && !c.scriptToken ? { ...c, name: c.name.slice(2), collectorNumber: String(c.collectorNumber || '').replace(/^A-?/i, '') } : null;

async function resolve(c, version, t) {
  const u = await resolveExact(c, version, t);
  if (u || t.transient) return u;
  const paper = paperCard(c);   // only when the name as it stands has none
  return paper ? resolveExact(paper, version, t) : null;
}

async function resolveExact(c, version, t) {
  if (c.scriptToken) return resolveToken(c, version, t);
  // 1. the local image cache (full card images only), one origin, one try
  if (version === 'normal' && c.set && (picDead < 6 || picOk)) {
    const u = apiUrl(`/pic?set=${encodeURIComponent(c.set)}&name=${encodeURIComponent(c.name)}&art=${c.art || ''}`);
    if (await probeLocal(u)) { picOk++; picDead = 0; return u; }
    picDead++;
  }
  // 2. this exact printing, if it is English
  if (c.set && c.collectorNumber) {
    const j = await scryJson(`/cards/${encodeURIComponent(scrySet(c.set))}/${encodeURIComponent(c.collectorNumber)}`, t);
    if (j && ((j.lang || 'en') === 'en' || foreignPicked(c.set, c.collectorNumber))) { const u = imageOf(j, c.name, version); if (u) return u; }
  }
  if (c.token) return null;
  // 3. Scryfall's default printing for the name (English)
  const u = imageOf(await scryJson(`/cards/named?exact=${encodeURIComponent(c.name)}`, t), c.name, version);
  if (u || t.transient) return u;
  // 4. a card Scryfall calls by another name ("Eleven, the Mage" is "Cecily, Haunted Mage" there): the game knows the set and number
  //    of the printing with this name on it, and that is the same card
  const own = await lookupCard(c.name).catch(() => null);
  if (!own || !own.set || !own.collectorNumber || own.set === c.set && String(own.collectorNumber) === String(c.collectorNumber)) return null;
  const j = await scryJson(`/cards/${encodeURIComponent(scrySet(own.set))}/${encodeURIComponent(own.collectorNumber)}`, t);
  return j && (j.lang || 'en') === 'en' ? imageOf(j, c.name, version) : null;
}

// 2026-12-18: a lookup that got no answer (network error, Scryfall busy or failing) is tried again a little later, a few
// times; only a real "not found" is remembered as 'none' (any failure used to leave the card without art all session)
const RETRY_MS = [2000, 6000, 15000];
async function resolveRetry(c, version) {
  for (let i = 0; ; i++) {
    const t = { transient: false };
    const u = await resolve(c, version, t);
    if (u || !t.transient || i >= RETRY_MS.length) return { u, transient: !u && t.transient };
    await new Promise(r => setTimeout(r, RETRY_MS[i]));
  }
}

const keyOf = (c, version) => c.scriptToken ? `${version}|tok2|${c.name}|${c.imageKey}|${c.tokenSet}|${c.tokenNumber}|${c.colors.join('')}|${c.tokenPT || ''}`
  : `${version}|${c.name}|${c.set}|${c.collectorNumber}|${c.art}`;

/**
 * 0.3.6 (Deck Builder): the pictures of a whole deck at once. One question to Scryfall holds up to 75 cards; one by one, a
 * hundred cards took over twelve seconds. The same places in the same order as imageUrl(); what isn't found goes there.
 * each(card, url | null) is called as soon as a picture is known.
 */
export async function imageUrls(list, each = () => {}, version = 'normal') {
  const jobs = [];
  for (const card of list) {
    const c = printing(card), key = keyOf(c, version);
    if (c.scriptToken || c.token || cache.has(key) || waiting.has(key) || jobs.some(j => j.key === key)) continue;
    let done;
    waiting.set(key, new Promise(r => { done = r; }));
    jobs.push({ c, key, card, done });
  }
  const said = Promise.all(list.map(card => {
    const c = printing(card), key = keyOf(c, version), job = jobs.find(j => j.key === key);
    return (job ? waiting.get(key) : imageUrl(card, version)).then(u => u || !job || job.offline ? u : imageUrl(card, version)).then(u => { each(card, u || null); return u; });
  }));
  const finish = (j, u) => { if (u) { cache.set(j.key, u); persist(); } waiting.delete(j.key); j.done(u || null); };
  let left = jobs;
  if (version === 'normal') {   // the pictures on this PC first; six tries tell whether there are any
    const own = jobs.filter(j => j.c.set);
    const ask = async j => {
      if (picDead >= 6 && !picOk) return;
      const u = apiUrl(`/pic?set=${encodeURIComponent(j.c.set)}&name=${encodeURIComponent(j.c.name)}&art=${j.c.art || ''}`);
      if (await probeLocal(u)) { picOk++; picDead = 0; finish(j, u); j.found = true; } else picDead++;
    };
    await Promise.all(own.slice(0, 6).map(ask));
    if (picOk) await Promise.all(own.slice(6).map(ask));
    left = jobs.filter(j => !j.found);
  }
  for (let i = 0; i < left.length; i += 75) {
    const part = left.slice(i, i + 75);
    await scryfallSlot();
    let data = null;
    try {
      const r = await fetch('https://api.scryfall.com/cards/collection', { method: 'POST', headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
        body: JSON.stringify({ identifiers: part.map(({ c }) => c.set && c.collectorNumber ? { set: scrySet(c.set), collector_number: String(c.collectorNumber) } : { name: c.name }) }) });
      if (r.ok) data = (await r.json()).data || [];
    } catch { /* offline */ }
    for (const j of part) {
      const { c } = j, exact = c.set && c.collectorNumber;
      const hit = (data || []).find(d => exact ? d.set === scrySet(c.set) && d.collector_number === String(c.collectorNumber)
        : d.name === c.name || (d.card_faces || []).some(f => f.name === c.name) || d.name.split(' // ')[0] === c.name.split(' // ')[0]);
      j.offline = !data;
      finish(j, hit && (!exact || (hit.lang || 'en') === 'en' || foreignPicked(c.set, c.collectorNumber)) ? imageOf(hit, c.name, version) : null);
    }
  }
  return said;
}

/**
 * What Scryfall says about certain printings: list = [{set, number}] -> Map "set|number" -> {pid (TCGplayer), usd, foil, borderless}.
 * Asked once per printing and session. Offline: an empty map.
 */
const facts = new Map();
export async function printingFacts(list) {
  const key = p => `${scrySet(p.set)}|${p.number}`, out = new Map(), want = [...new Map(list.map(p => [key(p), p])).values()].filter(p => !facts.has(key(p)));
  for (let i = 0; i < want.length; i += 75) {
    await scryfallSlot();
    try {
      const r = await fetch('https://api.scryfall.com/cards/collection', { method: 'POST', headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
        body: JSON.stringify({ identifiers: want.slice(i, i + 75).map(p => ({ set: scrySet(p.set), collector_number: String(p.number) })) }) });
      if (r.ok) for (const c of (await r.json()).data || []) facts.set(`${c.set}|${c.collector_number}`, { pid: c.tcgplayer_id || 0, usd: +c.prices?.usd || null, foil: +(c.prices?.usd_foil || c.prices?.usd_etched) || null, borderless: c.border_color === 'borderless' });
    } catch { /* offline */ }
  }
  for (const p of list) if (facts.has(key(p))) out.set(`${p.set}|${p.number}`, facts.get(key(p)));
  return out;
}

/** Resolve the image URL for a card ({name, set?, collectorNumber?, art?}); null if none. version: normal | art_crop. */
export function imageUrl(card, version = 'normal') {
  // R15 live-owner: a hidden card has no picture (it asked Scryfall for "(hidden)": a 404 in the console)
  if (!card || !card.name || /^\(hidden( card)?\)$/i.test(card.name)) return Promise.resolve(null);
  const c = printing(card);
  const key = keyOf(c, version);
  const known = cache.get(key);
  if (known) return Promise.resolve(known === 'none' ? null : known);
  if (waiting.has(key)) return waiting.get(key);
  const p = resolveRetry(c, version).then(({ u, transient }) => { if (u || !transient) { cache.set(key, u || 'none'); persist(); } return u || null; },
    () => { cache.set(key, 'none'); persist(); return null; });
  waiting.set(key, p);
  p.finally(() => waiting.delete(key));
  return p;
}

/** The picture of exactly this printing, in whatever language it has, or null: never another printing's (the "Change printing" window). */
export async function exactUrl({ name, set, collectorNumber, art }) {
  if ((art || 0) < 99) {
    const u = apiUrl(`/pic?set=${encodeURIComponent(set)}&name=${encodeURIComponent(name)}&art=${art || ''}`);
    if ((picDead < 6 || picOk) && await probeLocal(u)) return u;
  }
  return imageOf(await scryJson(`/cards/${encodeURIComponent(scrySet(set))}/${encodeURIComponent(collectorNumber)}`), name, 'normal');
}

/**
 * A card picture element: a text frame at once, the image fades in when it arrives.
 * opts.width (px) sets --w; opts.version (normal | art_crop).
 */
export function cardImage(card, opts = {}) {
  const box = document.createElement('div');
  box.className = 'card-img';
  if (opts.width) box.style.setProperty('--w', opts.width + 'px');
  box.dataset.card = card.name;
  if (opts.noPreview) box.dataset.nopreview = '';
  const frame = document.createElement('div');
  frame.className = 'frame';
  frame.innerHTML = `<div class="t"></div><div class="art-ph skeleton"></div><div class="ty"></div>`;
  frame.querySelector('.t').textContent = card.name;
  frame.querySelector('.ty').textContent = card.typeLine || '';
  box.appendChild(frame);
  box.setAttribute('role', 'img');
  box.setAttribute('aria-label', card.name);
  imageUrl(card, opts.version || 'normal').then(src => {
    const ph = frame.querySelector('.art-ph');
    if (!src) { ph.classList.remove('skeleton'); ph.style.background = 'rgba(255,255,255,.04)'; return; }
    const img = document.createElement('img');
    img.alt = card.name;
    img.decoding = 'async';
    img.onload = () => { img.classList.add('loaded'); box.classList.add('has-img'); };
    img.src = src;
    box.appendChild(img);
  });
  return box;
}

/** Fill an <img> with Scryfall's art crop of a card (deck banners). */
export function artInto(img, name) {
  imageUrl({ name }, 'art_crop').then(src => {
    if (!src) return;
    img.alt = img.alt || '';
    img.onload = () => img.classList.add('loaded');
    img.src = src;
  });
}
