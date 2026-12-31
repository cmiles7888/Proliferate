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
  const x = await b.open(s, { web: WEB, phone, hash, view: { width: w, height: h }, state: { 'app.settings': '{"openGames":true}', 'app.online': JSON.stringify({ name: 'Hana', deck: 'file:' + DECK }), 'app.backHint': '9', ...state } });
  return { s, p: x.page, add: x.add, close: x.close };
}
const card = p => p.locator('.ot-card:not(.out)'), text = async p => (await card(p).allInnerTexts()).map(t => t.replace(/\s+/g, ' ').trim());
const num = p => p.locator('.nav-item[data-route="online"] .ot-num').allInnerTexts();

{ // a menu, 1280x800
  const { s, p, add, close } = await app(); await card(p).waitFor({ timeout: 9000 });
  eq('the card', await text(p), ['Smiles is looking for 2 more players Bracket 4 Join Not now']);
  eq('it takes no focus, and a screen reader hears it once, politely', await p.evaluate(() => [document.activeElement.closest('.ot-card'), document.querySelector('#live').textContent, document.querySelector('#live').getAttribute('aria-live')]), [null, 'Smiles is looking for 2 more players. Bracket 4. Join and Not now are in the notice.', 'polite']);
  eq('inside the window, on no button and no corner ornament', await p.evaluate(() => { const r = document.querySelector('.ot-card').getBoundingClientRect(), hit = [];
    for (const e of document.querySelectorAll('#main a, #main button, .nav a, #serverDot')) { const q = e.getBoundingClientRect(); if (q.width && q.right > r.left && q.left < r.right && q.bottom > r.top && q.top < r.bottom) hit.push(e.textContent.trim().slice(0, 30)); }
    for (const e of document.querySelectorAll('#main .panel')) { const q = e.getBoundingClientRect(); for (const [x, y] of [[q.right - 14, q.bottom - 14], [q.right - 14, q.top + 14]]) if (x > r.left && x < r.right && y > r.top && y < r.bottom) hit.push('corner of a panel'); }
    return [r.left >= 0 && r.right <= innerWidth && r.bottom <= innerHeight, hit]; }), [true, []]);
  eq('the number in the menu', await num(p), ['1']);
  await sleep(500); await shot(p, '1-home-card');
  const other = await add(); await sleep(1500); eq('a second window has none', await card(other).count(), 0); await other.close();
  await p.bringToFront(); s.tables = [{ ...T, free: 1 }]; await sleep(6000); eq('a seat less: the card says so', (await text(p)).map(t => t.slice(0, 35)), ['Smiles is looking for 1 more player']);
  await p.locator('[data-ot="no"]').focus(); await p.keyboard.press('Escape'); await sleep(400); eq('Esc on the card closes it; the number stays', [await card(p).count(), await num(p)], [0, ['1']]);
  await close();
}
{ // ignored
  const { s, p, close } = await app(); await card(p).waitFor({ timeout: 9000 }); await p.mouse.move(5, 5); await sleep(13000); eq('there for a while', await card(p).count(), 1); await sleep(3500); eq('and gone by itself', await p.locator('.ot-card').count(), 0);
  eq('the number stays', await num(p), ['1']); s.tables = []; await sleep(16000); eq('until no table is open', await num(p), []); await close();
}
{ // Join: one click
  const { s, p, close } = await app(); await card(p).waitFor({ timeout: 9000 }); await p.locator('[data-ot="join"]').click(); await p.locator('text=Asking Smiles').first().waitFor({ timeout: 8000 });
  eq('one click asks at that table, with the deck of the last time', s.sent.filter(x => x[0] === 'knock'), [['knock', { table: T.id, deck: { file: DECK } }]]); eq('the address is clean', await p.evaluate(() => location.hash), '#/online'); await close();
}
{ // a deck above the table: the question there always was; Not now
  const { s, p, close } = await app({ bracket: 5 }); await card(p).waitFor({ timeout: 9000 }); await p.locator('[data-ot="join"]').click(); await p.locator('.fr-warn').waitFor({ timeout: 8000 });
  eq('a stronger deck: the known question first', [s.sent.filter(x => x[0] === 'knock').length, (await p.locator('.fr-warn').innerText()).trim()], [0, 'This table is Bracket 4. Your deck looks like a 5.']); await close();
  const y = await app(); await card(y.p).waitFor({ timeout: 9000 }); await y.p.locator('[data-ot="no"]').click(); await sleep(500); y.s.again(); y.s.tables = [{ ...T, id: 'table-bbbb', name: 'Pia' }]; await go(y.p, '#/decks'); await sleep(15000);
  eq('Not now: no other card, no number', [await y.p.locator('.ot-card').count(), await num(y.p)], [0, []]); await y.close();
  const z = await app({ bracket: 2 }); await sleep(3000); eq('two brackets away: nothing', [await card(z.p).count(), await num(z.p)], [0, []]); await z.close();
}
/** What the card or the number lies on: a control, a corner ornament, words, the edge of the window. */
const covers = p => p.evaluate(() => { const hit = [], vis = e => { const r = e.getBoundingClientRect(); return r.width && r.height && r.bottom > 0 && r.top < innerHeight && getComputedStyle(e).visibility !== 'hidden' ? r : null; }, over = (r, q) => q.right > r.left + .5 && q.left < r.right - .5 && q.bottom > r.top + .5 && q.top < r.bottom - .5;
  for (const me of document.querySelectorAll('.ot-card, .ot-num')) { const r = vis(me), num = me.matches('.ot-num'); if (!r) continue; const name = num ? 'number' : 'card';
    if (r.left < 0 || r.top < 0 || r.right > innerWidth || r.bottom > innerHeight) hit.push(name + ' outside the window');
    if (me.scrollWidth > me.clientWidth + 1 || [...me.querySelectorAll('*')].some(e => e.clientWidth && e.scrollWidth > e.clientWidth + 1)) hit.push(name + ' cut off');
    for (const e of document.querySelectorAll('a, button, input, select, .server-dot, .nav-foot > *, .nav .label, .nav .label-short, .nav .ico, .brand')) { if (me.contains(e) || num && e.contains(me)) continue; if (num && !e.closest('.nav')) continue;   /* (the page goes by under a phone's bar) */ const q = vis(e); if (q && over(r, q)) hit.push(name + ' on ' + (e.className.baseVal ?? e.className) + ' ' + e.textContent.trim().slice(0, 20)); }
    if (!num) for (const e of document.querySelectorAll('.panel, .mode, .tile, .hero, .card, [class*="tile"]')) { const q = vis(e); if (q) for (const x of [q.left, q.right - 25]) for (const y of [q.top, q.bottom - 25]) if (over(r, { left: x, right: x + 25, top: y, bottom: y + 25 })) hit.push(name + ' on a corner ornament'); } }
  return [...new Set(hit)]; });
for (const [name, on, o] of [['1024x640', 0, {}], ['900x700', 0, {}], ['1366x768', 1, {}], ['1280x800', 1, {}], ['1920x1080', 1, {}], ['800x600', 0, {}], ['390x844', 0, { phone: true }], ['844x390', 0, { phone: true }], ['1920x1080 big text', 1, { state: { 'app.settings': '{"openGames":true,"textSize":"130"}' } }], ['1366x768 big text', 0, { state: { 'app.settings': '{"openGames":true,"textSize":"130"}' } }]]) {
  const [w, h] = name.split(' ')[0].split('x').map(Number), { s, p, close } = await app({ w, h, ...o }); await sleep(3500);
  eq(`${name}: the card where it covers nothing, else the number alone`, [await card(p).count(), await num(p), await covers(p)], [on, ['1'], []]);
  eq(`${name}: without a card none is used up`, s.sent.some(x => x[1].show), !!on);
  if (SHOTS) await p.screenshot({ path: path.join(SHOTS, 'small', name.replace(/ /g, '-') + '.png') });
  eq(`${name}: the menu does not move for the number`, await p.evaluate(() => { const at = () => [...document.querySelectorAll('.nav .nav-item')].map(e => e.getBoundingClientRect().top).join(), was = at(); document.querySelector('.ot-num').remove(); return at() === was; }), true);
  if (name === '1366x768') { await p.setViewportSize({ width: 1024, height: 640 }); await sleep(500); eq('the window gets smaller: the card goes', [await p.locator('.ot-card').count(), await covers(p)], [0, []]); }
  if (name === '1280x800') { await p.evaluate(() => document.documentElement.classList.add('store-copy')); await p.evaluate(() => dispatchEvent(new Event('resize'))); await sleep(300); eq('the Store copy has one line more in the menu', [await card(p).count(), await covers(p)], [1, []]); await p.waitForTimeout(0); if (SHOTS) await p.screenshot({ path: path.join(SHOTS, 'small', 'store-1280x800.png') }); }
  await close();
}
// Nobody needs players: one line about Discord on the result screen
{ const over = async (o = {}, q = '') => { const x = await app({ ...o, state: { 'app.settings': '{"openGames":true}', ...o.state } }); x.s.tables = []; await x.p.goto(`${ORIGIN}/app/table/standalone.html?fixture=r10-gameover${q}`); await x.p.addStyleTag({ url: '/app/app.css' }); await x.p.waitForSelector('.tw-over:not([hidden]) .tw-over-box', { timeout: 20000 }); await sleep(1500); return x; }, lines = p => p.locator('.tw-over-open').allInnerTexts(), LINE = 'Want to play this deck against people? Find players on Discord.';
  const { p, close } = await over(); eq('nobody needs players: one line about Discord', await lines(p), [LINE]); eq('it goes to our Discord', await p.locator('.tw-over-open a').getAttribute('href'), 'https://discord.gg/Yka6ZMcmhU');
  if (SHOTS) await p.screenshot({ path: path.join(SHOTS, 'home', 'result-screen.png') });
  await p.reload(); await p.waitForSelector('.tw-over:not([hidden]) .tw-over-box'); await sleep(1500); eq('the next game that day: no line', await lines(p), []);
  await p.evaluate(() => localStorage.setItem('app.discordLine', JSON.stringify({ at: Date.now() - 25 * 3600e3 }))); await p.reload(); await p.waitForSelector('.tw-over-open'); await p.evaluate(() => { const a = document.querySelector('.tw-over-open a'); a.addEventListener('click', e => e.preventDefault()); a.click(); });
  eq('pressed: written down', await p.evaluate(() => JSON.parse(localStorage.getItem('app.discordLine')).been), true); await close();
  for (const [name, state] of [['been there once', { 'app.discordLine': '{"been":true}' }], ['"Tell me when a game opens" was never switched on', { 'app.settings': '{}' }], ['it was switched off', { 'app.settings': '{"openGames":false}' }], ['Not now an hour ago', { 'app.tableCard': JSON.stringify({ no: Date.now() - 3600e3 }) }]]) { const x = await over({ state }); eq(name + ': no line', await lines(x.p), []); await x.close(); }
  const x = await over({ phone: true, w: 390, h: 844 }); eq('phone: the line, inside the box', [await lines(x.p), await x.p.evaluate(() => { const r = document.querySelector('.tw-over-open').getBoundingClientRect(); return r.left >= 0 && r.right <= innerWidth; })], [[LINE], true]); if (SHOTS) await x.p.screenshot({ path: path.join(SHOTS, 'home', 'result-screen-phone.png') }); await x.close(); }
// Home: the row of links is in homesupport.browser.mjs
{ // Settings
  const { s, p, close } = await app({ hash: '#/settings', state: { 'app.settings': '{}', 'app.tableCard': JSON.stringify({ at: Date.now() }) } });
  await p.evaluate(() => document.querySelector('[data-group="data"][role="tab"], #tab-data')?.click()); await sleep(500); const box = p.locator('#openGames'); await box.scrollIntoViewIfNeeded(); await sleep(300); await shot(p, '3-settings-switch');
  eq('off by default, and nothing was asked', [await box.isChecked(), s.sent.length], [false, 0]); const sw = p.locator('label.switch:has(#openGames)'); await sw.click(); await sleep(6000); eq('on: asked, the number is there', [s.sent.at(-1), await num(p)], [['listen', { on: true, relay: '' }], ['1']]); await sw.click(); await sleep(5500);
  eq('off: kept, the line is told, no number', [await p.evaluate(() => JSON.parse(localStorage.getItem('app.settings')).openGames), s.sent.at(-1), await num(p)], [false, ['listen', { on: false }], []]); await close();
}
// The switch at "Join a game", in every window size; off until pressed, and then the browser's own question
const HOSTS = [T, { ...T, id: 'table-bbbb', name: 'Oskar', bracket: 3, people: 3 }, { ...T, id: 'table-cccc', name: 'Mira', bracket: 5, free: 1 }];
const misfit = p => p.evaluate(() => { const box = document.querySelector('.fr-tell'), c = box.closest('.panel').getBoundingClientRect(), hit = [];
  for (const e of box.querySelectorAll('b, .track, p, a')) { const r = e.getBoundingClientRect(); const tap = e.tagName === 'A' ? 8 : 0;   /* (on a phone a link's place for the finger is larger than its words) */ if (r.left < c.left + 14 - tap || r.right > c.right - 14 || r.bottom > c.bottom - (e.tagName === 'A' ? 2 : 14)) hit.push(`${e.className || e.tagName} ${Math.round(r.left - c.left)} ${Math.round(c.right - r.right)} ${Math.round(c.bottom - r.bottom)}`); if (e.scrollWidth > e.clientWidth + 1 && e.clientWidth) hit.push('cut off'); }
  for (const e of document.querySelectorAll('.fr-join :is(.fr-t, .fr-t .btn, .fr-cmd, .fr-now)')) { const r = e.getBoundingClientRect(); if (r.left < c.left + 10 || r.right > c.right - 10) hit.push('outside the box: ' + e.className); }
  if (document.documentElement.scrollWidth > innerWidth) hit.push('sideways'); return hit; });
for (const [name, o] of [['1366x768'], ['1024x640'], ['900x700'], ['1280x800'], ['1920x1080'], ['800x600'], ['390x844', { phone: true }], ['844x390', { phone: true }], ['1366x768 big text', { set: { textSize: '130' } }]]) {
  const [w, h] = name.split(' ')[0].split('x').map(Number), { s, p, close } = await app({ w, h, hash: '#/online', phone: !!o?.phone, state: { 'app.settings': JSON.stringify(o?.set || {}) } }), pic = n => SHOTS && p.screenshot({ path: path.join(SHOTS, `join-${n}-${name.replace(/ /g, '-')}.png`) });
  await p.evaluate(() => { const q = window.N = { asked: 0 }; Notification.requestPermission = async () => { q.asked++; return 'granted'; }; });
  s.F.tables = []; const sw = p.locator('[data-tellopen]'); await p.locator('text=hosting right now').waitFor({ timeout: 9000 }); await p.locator('.fr-tell').scrollIntoViewIfNeeded(); await sleep(400); const said = () => p.locator('.fr-tell p').innerText();
  eq(`${name}: off, and it fits`, [await sw.isChecked(), await said(), await misfit(p)], [false, "Off. You won't hear a thing unless you want to.", []]); await pic('off');
  await sleep(5200); eq(`${name}: off: nothing was asked, no number`, [s.sent.filter(x => x[0] === 'listen'), await num(p)], [[], []]);
  s.F.tables = HOSTS; await p.locator('.fr-t').nth(2).waitFor({ timeout: 9000 }); await p.locator('.fr-tell .switch').click(); await sleep(400);
  eq(`${name}: on, and it fits`, [await sw.isChecked(), await said(), await misfit(p), await p.evaluate(() => [window.N.asked, JSON.parse(localStorage.getItem('app.settings')).openGames])], [true, 'Games that fit your deck, never while you play. Also when Proliferate is closed', [], [1, true]]); await p.mouse.move(2, 2); await sleep(300); await pic('on');
  if (name === '1366x768') { await sleep(6000); eq('on: the number at Play with friends', await num(p), ['1']);
    eq('to the message in find-a-game', await p.locator('[data-tag]').getAttribute('href').then(x => x.startsWith('https://discord.com/channels/1584682120440324228/1586214793654837328')), true);
    await p.evaluate(() => { const a = document.querySelector('[data-tag]'); a.addEventListener('click', e => e.preventDefault()); a.click(); }); await sleep(600); eq('and then the way in for whoever is new there', [await said(), await misfit(p)], ['Games that fit your deck, never while you play. Also when Proliferate is closed. New on our Discord? Join it first', []]);
    await sw.focus(); await p.keyboard.press('Space'); await sleep(5500); eq('off by the keyboard, which keeps the switch', [await sw.isChecked(), await p.evaluate(() => document.activeElement.dataset.tellopen !== undefined), s.sent.at(-1), await num(p)], [false, true, ['listen', { on: false }], []]); }
  await close();
}
// Who is played at a table, how many games run; my own table: who is told, off Discord, and the AI game that starts by itself
for (const [w, h] of [[1366, 768], [1024, 640], [390, 844]]) {
  const n = `${w}x${h}: `, { s, p, close } = await app({ w, h, phone: w < 500, hash: '#/online' }), pic = x => SHOTS && p.screenshot({ path: path.join(SHOTS, `${x}-${w}x${h}.png`) }), see = q => p.locator(q).first().scrollIntoViewIfNeeded().then(() => sleep(300));
  const was = s.answer; let room = null, games = 0; Object.assign(s.F, { seek: { where: 'find-a-game' }, games: 3, tables: [] });
  s.answer = r => { const u = new URL(r.request().url()).pathname;
    if (u === '/api/online/host') { const b = JSON.parse(r.request().postData()); s.hosted = b; room = { ok: true, hosting: true, open: true, online: true, code: 'ABC234', format: 'commander', bracket: 4, free: 3, kept: [], door: [], seats: [{ kind: 'host', name: 'Hana' }, ...Array(3).fill({ kind: 'friend_open' })] }; s.F.tableSays = 'listed'; if (b.seek) s.F.seek = { where: 'find-a-game', on: true, up: true, left: 9 * 60000 }; return r.fulfill({ json: room }); }
    if (u === '/api/online/lobby') return r.fulfill({ json: room || { ok: true, hosting: false } });
    if (u === '/api/online/friends/seek') s.F.seek = { where: 'find-a-game', why: 'stopped' };
    if (u === '/api/game/start') { games++; s.game = JSON.parse(r.request().postData()); return r.fulfill({ json: { ok: false, error: 'only a test' } }); }
    return was(r); };
  await p.locator('.fr-now').waitFor({ timeout: 9000 }); eq(n + 'nobody hosts, but people play', await p.locator('.fr-now').innerText(), '3 games are being played right now.'); await see('.fr-now'); await pic('games-now');
  s.F.games = 1; s.F.tables = [{ ...T, commander: ['Krenko, Mob Boss', "Atraxa, Praetors' Voice"] }, { ...HOSTS[1], commander: ['Tymna the Weaver', 'Thrasios, Triton Hero', 'Urza, Lord High Artificer', 'Yuriko, the Tiger\'s Shadow'] }, HOSTS[2]]; await p.locator('.fr-cmd').first().waitFor();
  eq(n + 'who is played there; an older app says nothing', [await p.locator('.fr-cmd').allInnerTexts(), await p.locator('.fr-now').innerText()], [["Playing: Krenko, Mob Boss · Atraxa, Praetors' Voice", 'Playing: Tymna the Weaver · Thrasios, Triton Hero and 2 more'], 'One game is being played right now.']);
  await see('.fr-tell'); eq(n + 'it fits', await misfit(p), []); await pic('commanders');
  const fill = p.locator('[data-aifill]'); eq(n + 'the AI does not start by itself unless ticked', await fill.isChecked(), false); await fill.check(); await see('.fr-host'); await pic('host'); await p.clock.install(); await p.locator('[data-act="hostIt"]').click(); await p.locator('[data-act="aiNot"]').waitFor({ timeout: 9000 });
  const lines = async () => (await p.locator('.fr-search .fr-posted').allInnerTexts()).slice(0, 2);
  eq(n + 'my table: what comes, and who is told', await lines(), ['If nobody comes, the AI starts in 3 minutes; you still see who asks. Just wait', 'People who want to know are told here and on Discord (9 minutes more). Keep it off Discord']); eq(n + 'three lines at most', await p.locator('.fr-search > p:not(:has([data-act="ownRoom"]))').count(), 3); await see('.fr-search'); await pic('my-table');
  await p.locator('[data-act="seekStop"]').click(); await p.locator('text=here in Proliferate').waitFor({ timeout: 5000 }); eq(n + 'kept off Discord: the table stays', (await lines())[1], 'People who want to know are told here in Proliferate.');
  if (w === 1366) { s.F.knocks = [{ id: 'k1', name: 'Pia' }]; await p.clock.runFor(190_000); await sleep(500); eq('somebody asks: the AI game waits', games, 0); s.F.knocks = []; }
  if (w === 1024) { await p.locator('[data-act="aiNot"]').click(); await p.clock.runFor(200_000); await sleep(500); eq('Just wait: no game by itself', [games, await p.locator('[data-act="aiNot"]').count()], [0, 0]); }
  else { await p.clock.runFor(w === 1366 ? 10_000 : 170_000); await sleep(300); if (w < 1366) eq(n + 'not before three minutes', games, 0); await p.clock.runFor(w === 1366 ? 3000 : 20_000); await sleep(800); await p.clock.runFor(60_000); await sleep(500); eq(n + 'then once, with three AI opponents', [games, s.game?.opponents.length], [1, 3]); }
  await close();
}
for (const [name, more, want] of [['a table is open', {}, ['Smiles is looking for 2 more players, Bracket 4. Join']], ['my own table is open', { busy: true }, []]]) { // the result screen
  const { p, close } = await app({ more }); await p.goto(`${ORIGIN}/app/table/standalone.html?fixture=r10-gameover`); await p.addStyleTag({ url: '/app/app.css' }); await p.waitForSelector('.tw-over:not([hidden]) .tw-over-box', { timeout: 20000 }); await sleep(1500);
  eq('the result screen: ' + name, await p.locator('.tw-over-open').allInnerTexts(), want); if (want.length) await shot(p, '2-result-line'); await close();
}
eq('no page error', b.errors, []);
await b.close();
console.log(`${passed} passed, ${failed} failed`);
process.exit(failed || !passed ? 1 : 0);
