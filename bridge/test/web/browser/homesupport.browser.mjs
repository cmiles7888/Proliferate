// The Support Proliferate button on Home. Copyright (C) 2026 Smiles; see NOTICE.md
// "Smiles is looking for 2 more players" on the real pages with a made-up server: the card, its buttons, the number in the menu, the result screen, Settings.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/opentable.browser.mjs      WEB=<another copy's bridge/web>   SHOTS=<folder> keeps the pictures
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, go, root, ORIGIN } from './fake.mjs';
const WEB = process.env.WEB || path.join(root, 'bridge/web'), SHOTS = process.env.SHOTS, DECK = 'Goblins at home.txt';
const VERSION = JSON.parse(fs.readFileSync(path.join(WEB, 'app/version.json'), 'utf8')).version;
let passed = 0, failed = 0;
const eq = (name, got, want) => { if (JSON.stringify(got) === JSON.stringify(want)) passed++; else { failed++; console.log(`FAIL ${name}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`); } };
const b = await browser(), shot = (p, n) => SHOTS && p.screenshot({ path: path.join(SHOTS, n + '.png') });
const T = { id: 'table-aaaa', name: 'Smiles', format: 'commander', power: 2, bracket: 4, people: 4, free: 2, v: 1, ms: 60000 };
async function app({ w = 1280, h = 800, phone = false, bracket = 4, state = {}, hash = '#/home', more = {} } = {}) {
  const LIST = 'Commander\n1 Krenko, Mob Boss\n\nDeck\n99 Mountain', s = fakeServer({ decks: { [DECK]: LIST } }), old = s.answer; let carded = false;
  Object.assign(s, { tables: [T], sent: [], F: { ok: true, status: 'ready', looked: true, code: 'K7QP4MXAW2TB', name: 'Hana', friends: [], asks: [], wants: [], blocked: [], invites: [], tables: [T], knocks: [] } });
  s.answer = r => { const u = new URL(r.request().url()).pathname, body = () => JSON.parse(r.request().postData() || '{}'), f = /^\/api\/online\/friends(?:\/(\w+))?$/.exec(u);
    if (f?.[1] === 'listen') { const x = body(); s.sent.push(['listen', x]); const card = x.show && !carded; if (card) carded = true; return r.fulfill({ json: { ok: true, v: 1, busy: false, tables: s.tables, ...(x.show ? { card } : {}), ...more } }); }
    if (f) { if (f[1]) { s.sent.push([f[1], body()]); if (f[1] === 'knock') s.F.knock = { ...T, table: T.id, state: 'waiting', deck: body().deck }; } return r.fulfill({ json: s.F }); }
    if (u === '/api/bracket/decks') return r.fulfill({ json: { ok: true, ready: true, decks: { [DECK]: { bracket, name: 'x', gc: 0, applies: true } } } });
    if (u === '/api/bracket') return r.fulfill({ json: { ok: true, bracket, name: 'x', gc: 0, applies: true, reasons: [] } });
    if (u === '/api/online/info') return r.fulfill({ json: { ok: true, ready: true, hosting: false, protocol: 1, relayDefault: ORIGIN.replace('http', 'ws'), lan: {} } });
    if (u === '/api/online/lobby') return r.fulfill({ json: { ok: true, hosting: false } });
    if (u === '/api/update/status') return r.fulfill({ json: { ok: true, version: VERSION, channel: 'stable', configured: true, app: { state: 'upToDate' }, cards: {} } });
    return old(r); };
  s.again = () => { carded = false; };
  const x = await b.open(s, { web: WEB, phone, hash, view: { width: w, height: h }, state: { 'app.online': JSON.stringify({ name: 'Hana', deck: 'file:' + DECK }), 'app.backHint': '9', ...state } });
  return { s, p: x.page, add: x.add, close: x.close };
}
// Home: the three links are one row, lie on nothing, and the tiles are no lower than with two
for (const [w, h, phone, state] of [[1280, 800], [1366, 768], [1920, 1080], [1024, 640], [900, 700], [800, 600], [390, 844, true], [844, 390, true], [360, 740, true], [1366, 768, false, { 'app.settings': '{"textSize":"130"}' }]]) {
  const { p, close } = await app({ w, h, phone, state: { 'app.settings': '{"openGames":false}', ...state } }), n = `${w}x${h}${state ? ' big text' : ''}: `;
  if (SHOTS) await p.screenshot({ path: path.join(SHOTS, `with-${w}x${h}${state ? '-big' : ''}.png`) });
  const r = await p.evaluate(() => { const R = e => e.getBoundingClientRect(), b = [...document.querySelectorAll('.hero-videos .btn')].filter(x => x.getClientRects().length), q = b.map(R), hero = R(document.querySelector('.hero')), top = () => Math.round(R(document.querySelector('#modes')).top), three = top(), over = (a, c) => a.left < c.right && a.right > c.left && a.top < c.bottom && a.bottom > c.top;
    const art = document.querySelector('.hero-art'), o = { words: b.map(x => x.innerText.trim()), row: new Set(q.map(x => Math.round(x.top))).size, apart: q.every((x, i) => !i || x.left >= q[i - 1].right + 5), cut: b.some(x => x.scrollWidth > x.clientWidth + 1), corner: q.some(x => [[hero.left, hero.top], [hero.right - 14, hero.top], [hero.left, hero.bottom - 14], [hero.right - 14, hero.bottom - 14]].some(([l, t]) => over(x, { left: l, top: t, right: l + 14, bottom: t + 14 }))), art: !!art && q.some(x => over(x, R(art))), out: q.some(x => x.right > hero.right || x.bottom > hero.bottom) };
    b[b.length - 1].remove(); o.lower = Math.max(0, three - top()); return o; });
  eq(n + 'the links, one row, on nothing, tiles not lower', { ...r, words: r.words.length }, { words: phone ? 3 : 4, row: 1, apart: true, cut: false, corner: false, art: false, out: false, lower: 0 }); if (SHOTS) await p.screenshot({ path: path.join(SHOTS, `home-${w}x${h}${state ? '-big' : ''}.png`) }); console.log('      ' + r.words.join(' | ')); await close();
}
{ const { p, close } = await app(); await p.locator('.home-support').click(); await sleep(500); eq('it opens the Support page', await p.evaluate(() => location.hash), '#/support'); await close(); }
{ const { p, close } = await app({ state: { 'app.supportNudge': '{"v":2,"supported":true}', 'stackwise.supportNudge': '{"v":2,"supported":true}' } }); eq('a supporter has no button', await p.locator('.home-support').count(), 0); await close(); }
eq('no page error', b.errors, []);
await b.close();
console.log(`${passed} passed, ${failed} failed`);
process.exit(failed || !passed ? 1 : 0);
