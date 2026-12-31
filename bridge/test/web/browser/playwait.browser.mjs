// A game against the AI while my own table is open (common/waitgame.js), on the real app pages with a made-up server and a made-up game: no Java.
//   node bridge/test/web/browser/playwait.browser.mjs      SHOTS=<folder> saves pictures        Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, root } from './fake.mjs';
const SHOTS = process.env.SHOTS, ONLY = process.argv.slice(2), WS = 'ws://127.0.0.1:41/', WS2 = 'ws://127.0.0.1:42/', DECK = 'Goblins at home.txt';
let passed = 0, failed = 0;
const eq = (name, got, want) => { if (JSON.stringify(got) === JSON.stringify(want)) { passed++; return; } failed++; console.log(`FAIL ${name}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`); };
const fix = n => [].concat(JSON.parse(fs.readFileSync(path.join(root, `bridge/web/app/table/fixtures/${n}.json`), 'utf8')));
const KIM = { id: 'K', name: 'Kim', deck: { bracket: 4, commander: ['Tymna the Weaver', 'Thrasios, Triton Hero'] } }, BOB = { id: 'B', name: 'Bob', deck: { bracket: 2, commander: ['Krenko, Mob Boss'] } };
const until = async (f, ms = 9000) => { for (const end = Date.now() + ms; Date.now() < end; await sleep(80)) { const x = await f().catch(() => false); if (x) return x; } return false; };

/** The app in a game. s.room = my table (null = none), s.F = the friends list's view, s.sent = every request that changes something, game = the sockets of the games. */
async function app(b, { w = 1280, h = 800, phone = false, room = {}, waiting = false, hash = '#/home', board = 'qa6-board4' } = {}) {
  const s = fakeServer({ decks: { [DECK]: 'Commander\n1 Krenko, Mob Boss\n\nDeck\n99 Mountain' } }), orig = s.answer;
  Object.assign(s, { room, guests: [], people: 4, sent: [], status: 'idle', startFails: null, running: true, F: { ok: true, status: 'ready', code: 'AAAABBBBCCCC', name: 'Hana', friends: [], asks: [], wants: [], invites: [], knocks: [], blocked: [], tables: [], looked: true, tableSays: 'listed' } });
  const seats = () => [{ seat: 1, kind: 'host', name: 'Hana', deck: 'Goblins at home', ready: true }, ...Array.from({ length: s.people - 1 }, (_, i) => s.guests[i] ? { seat: i + 2, sid: 's' + i, kind: 'friend', connected: true, id: 'g' + s.guests[i].name, ...s.guests[i] } : { seat: i + 2, sid: 's' + i, kind: 'open' })];
  const view = () => !s.room ? { ok: true, hosting: false } : { ok: true, hosting: true, code: 'K7Q2MX', format: 'commander', open: true, quick: true, bracket: 2, free: s.people - 1 - s.guests.length, started: false, chat: [], door: [], seats: seats(), lan: { enabled: false }, internet: { enabled: false }, online: { enabled: true, status: 'ready', relay: 'wss://relay.example' }, ...s.room };
  s.answer = r => {
    const u = new URL(r.request().url()).pathname, body = () => JSON.parse(r.request().postData() || '{}'), f = /^\/api\/online\/friends(?:\/(\w+))?$/.exec(u), json = j => r.fulfill({ json: j }).catch(() => {});
    if (f) {
      if (f[1] === 'listen') return json({ ok: true, v: 1, busy: true, tables: [] });
      if (f[1] === 'let') { const q = body(); s.sent.push(['let', q]); const k = s.F.knocks.find(k => k.id === q.id); s.F.knocks = s.F.knocks.filter(k => k.id !== q.id); if (q.ok && k) s.onLet?.(k); }
      return json(s.F);
    }
    if (u === '/api/online/host') { s.room = {}; s.sent.push(['host', body()]); return json(view()); }
    if (u === '/api/online/lobby') return json(view());
    if (u === '/api/online/stop') { s.room = null; return json({ ok: true }); }
    if (u === '/api/online/start') { s.sent.push(['start', body()]); if (s.startFails) return json({ ok: false, error: s.startFails }); s.onStart?.(); s.room.started = true; return json({ ...view(), ws: WS2 }); }
    if (u === '/api/game/start') { s.sent.push(['game', body()]); return json({ ok: true, ws: WS }); }
    if (u === '/api/game/status') return json({ ready: true, running: s.running, over: false, status: s.running ? 'running' : 'none', ws: s.room?.started ? WS2 : WS });
    if (u === '/api/online/info') return json({ ok: true, ready: true, hosting: !!s.room, relayDefault: 'wss://relay.example', lanPort: 7780, addresses: [], graceSeconds: 180, protocol: 1, appVersion: '0.3.8' });
    if (u === '/api/status') return json({ ready: true, status: s.status, done: 0, total: 0, platform: 'desktop', os: 'windows', online: true, people: { invites: [], asks: [], knocks: s.F.knocks, playing: true } });
    return orig(r);
  };
  const o = await b.open(s, { phone, view: { width: w, height: h }, hash, state: { 'app.online': JSON.stringify({ name: 'Hana', deck: 'file:' + DECK }), 'app.backHint': '9' } }), p = o.page, socks = []; if (process.env.DEBUG) p.on('console', m => console.log('page:', m.text().slice(0, 300)));
  await o.ctx.routeWebSocket(/^ws:\/\/127\.0\.0\.1:4[12]\/$/, ws => { socks.push(ws); ws.got = []; ws.onMessage(t => { const m = JSON.parse(t); ws.got.push(m); if (m.type === 'join') { ws.send(JSON.stringify({ type: 'welcome', name: 'You', seat: 1, token: 't' + socks.length, people: [{ name: 'You' }] })); for (const x of fix(board)) ws.send(JSON.stringify(x)); } }); });
  const x = { s, p, socks, ctx: o.ctx, close: o.close, mount: async () => { await p.evaluate(async ws => (await import('/app/common/game.js')).mountGame(ws), WS); await p.waitForSelector('.tw-hand', { timeout: 15000 }); await sleep(1200); },
    line: () => p.evaluate(() => { const e = document.querySelector('.tw-wait'); return e && e.offsetParent !== null ? e.innerText.replace(/\s+/g, ' ').trim() : ''; }), says: re => until(async () => re.test(await x.line())),
    chip: () => p.evaluate(() => { const e = document.querySelector('.tw-wchip'); return e ? e.querySelector('b')?.textContent || 'quiet' : ''; }), press: t => p.locator('.tw-wait button', { hasText: t }).click(), did: w => s.sent.filter(y => y[0] === w).map(y => y[1]),
    shot: async n => { if (SHOTS) await p.screenshot({ path: path.join(SHOTS, n + '.png') }); } };
  return x;
}
/** Lies the line (or the button) on anything, is it cut off, does it stand on a corner ornament? */
const faults = p => p.evaluate(() => {
  const bad = [], R = e => e.getBoundingClientRect(), hit = (a, b) => a.left < b.right - 1 && a.right > b.left + 1 && a.top < b.bottom - 1 && a.bottom > b.top + 1;
  for (const e of document.querySelectorAll('.tw-wait:not(.tw-wait-pop), .tw-wait button, .tw-wchip')) {
    if (e.offsetParent === null) continue;
    const r = R(e), n = e.className; if (r.left < 0 || r.right > innerWidth + 1 || r.top < 0) bad.push('outside: ' + n);
    if (!e.closest('.tw-wait-pop, .tw-over')) for (const q of ['.tw-opps', '.tw-mid', '.tw-hand', '.tw-actions', '.tw-turn', '.tw-topbtns', '.tw-rail', '.tw-playgrp', '.tw-viewsel']) for (const o of document.querySelectorAll(q)) if (o.offsetParent !== null && !o.contains(e) && !e.closest('.tw-moremenu') && hit(r, R(o))) bad.push(`${n} lies on ${q}`);
    if (e.closest('.tw-wait') && e.tagName === 'BUTTON' && e.scrollWidth > e.clientWidth + 1) bad.push('cut: ' + n);
  }
  const t = document.querySelector('.tw-wait-t'); if (t && t.offsetParent !== null && t.scrollWidth > t.clientWidth + 1) bad.push('text cut');
  const top = document.querySelector('.tw-topbtns'); if (top && R(top).right > innerWidth + 1) bad.push('the top bar runs out');
  return bad;
});
const SIZES = [['1280x800', 1280, 800], ['1366x768', 1366, 768], ['1920x1080', 1920, 1080], ['1024x640', 1024, 640], ['844x390', 844, 390, true]];
const cases = {};

cases['the line at every size'] = async b => {
  for (const [n, w, h, phone] of SIZES) {
    const x = await app(b, { w, h, phone }), { p, s } = x, small = h < 700; await x.mount();
    eq(n + ': open, quiet', small ? await until(async () => await x.chip() === 'quiet') : await x.says(/^Your table is open\. Nobody has asked yet\.$/), true); await sleep(500);
    eq(n + ': on nothing', await faults(p), []); await x.shot(`line open ${n}`);
    s.F.knocks = [KIM, BOB]; eq(n + ': who asks', small ? await until(async () => await x.chip() === '2') : await x.says(/^Kim wants to join with Tymna the Weaver and Thrasios, Triton Hero, Bracket 4, above your table\. 1 more asks\./), true);
    if (small) { await sleep(300); eq(n + ': the small button', [await faults(p), await p.locator('.tw-waits').count()], [[], 0]); await x.shot(`button asks ${n}`); if (phone) { await p.locator('.tw-b-more').click(); await sleep(400); await x.shot(`menu asks ${n}`); } await p.locator('.tw-wchip').click(); eq(n + ': pressed: the line, and no menu behind it', [await x.says(/^Kim wants to join/), await until(async () => await p.locator('.tw-moremenu:not([hidden])').count() === 0)], [true, true]); }
    await sleep(500); eq(n + ': who asks lies on nothing', await faults(p), []); await x.shot(`line asks ${n}`);
    await x.close();
  }
};
cases['asking, not now, gone again'] = async b => {
  const x = await app(b), { p, s } = x; await x.mount(); await x.says(/Nobody has asked/); s.F.knocks = [KIM, BOB]; await x.says(/Kim wants/);
  await x.press('Not now'); eq('no to the first: the next one', [await x.says(/^Bob wants to join with Krenko, Mob Boss, Bracket 2\./), x.did('let')], [true, [{ id: 'K', ok: false }]]);
  s.F.knocks = []; eq('gave up: quiet again', await x.says(/^Your table is open\. Nobody has asked yet\.$/), true);
  await p.keyboard.press('Space'); await sleep(200); eq('the keyboard stays with the game', x.did('let').length, 1);
  s.guests = Array(3).fill(0).map((_, i) => ({ name: 'P' + i, deck: 'x', ready: false })); s.F.knocks = [KIM]; await sleep(2500); eq('every seat is taken: nobody asks', /Kim/.test(await x.line()), false); await x.close();
};
cases['where it does not belong'] = async b => {
  let x = await app(b, { room: null }); await x.mount(); await sleep(2500); eq('no table: no line, no room for it', [await x.line(), await x.p.locator('.tw-waits').count()], ['', 0]); await x.close();
  x = await app(b, { room: { started: true } }); x.s.F.knocks = [KIM]; await x.mount(); await sleep(2500); eq('a game with friends', await x.line(), ''); await x.close();
  x = await app(b); x.s.status = 'running'; await x.mount(); await sleep(2500); eq('a deck test runs', await x.line(), ''); x.s.status = 'idle'; await x.says(/Your table is open/);
  x.s.room = null; eq('the table was closed: gone', await until(async () => await x.line() === '' && await x.p.locator('.tw-waits').count() === 0), true); await x.close();
};
cases['the result screen'] = async b => {
  const x = await app(b), { s, socks } = x; await x.mount(); s.F.knocks = [BOB]; await x.says(/Bob wants/); socks.at(-1).send(JSON.stringify(fix('gameOver').find(m => m.type === 'gameOver')));
  eq('the line is on the card, and nothing ends any more', await until(async () => await x.p.locator('.tw-over .tw-wait').count() === 1 && !/ends this/.test(await x.line())), true); await sleep(500); eq('it fits', await faults(x.p), []); await x.shot('line on the result'); await x.close();
};
cases['another window is in front'] = async b => {
  const x = await app(b), { p, s } = x; await x.mount(); await x.says(/Nobody has asked/);
  await p.evaluate(() => { Object.defineProperty(document, 'hasFocus', { value: () => window.__front !== false, configurable: true }); window.__front = false; }); s.F.knocks = [BOB];
  eq('the title says it', await until(async () => /Someone wants to join/.test(await p.title())), true); await x.close();
};

const SEATED = more => ({ name: 'Bob', deck: 'Own deck', commander: 'Krenko, Mob Boss', ready: false, bracket: 2, ...more });
cases['the waiting page'] = async b => {
  for (const [n, w, h, phone] of SIZES) {
    const x = await app(b, { w, h, phone, room: null, hash: '#/online' }), { p, s } = x; s.running = false; await p.locator('[data-act="hostIt"]').first().click(); await p.waitForSelector('[data-act="ownPlay"]'); await sleep(600);
    eq(n + ': one button for it, nothing cut', [await p.locator('.fr-search .btn').allInnerTexts().then(l => l.filter(t => /AI|Close/.test(t))), await p.evaluate(() => { const m = document.querySelector('#main'); return m.scrollWidth <= m.clientWidth + 1; })], [['Play the AI while you wait', 'Close the table'], true]);
    if (phone) await p.locator('[data-act="ownPlay"]').scrollIntoViewIfNeeded(); await x.shot(`waiting page ${n}`);
    if (n === '1280x800') {
      await p.locator('[data-act="ownPlay"]').click(); await p.waitForSelector('.tw-hand'); s.running = true;
      const g = x.did('game')[0]; eq('a normal game with the table\'s deck, players and bracket', [g.format, g.you.deck, g.opponents.length, g.opponents[0].deck.random, [2, undefined].includes(g.opponents[0].deck.bracket)], ['commander', { file: DECK }, 3, true, true]);
      eq('the table is open', [await x.says(/^Your table is open/), !!s.room], [true, true]); await sleep(800);
      await p.locator('.tw-b-exit').click(); await sleep(900); if (await p.locator('.tw-b-exit').isVisible().catch(() => false)) await p.locator('.tw-b-exit').click();
      eq('left: back where I wait, and back to the game', [await until(async () => await p.locator('[data-act="ownPlay"]').innerText() === 'Back to your game'), await p.evaluate(() => location.hash)], [true, '#/online']);
      await p.locator('[data-act="ownPlay"]').click(); eq('no second game', [await until(async () => await p.locator('.tw-hand').isVisible()), x.did('game').length], [true, 1]);
    }
    await x.close();
  }
};
cases['Start with Bob'] = async b => {
  const x = await app(b), { p, s, socks } = x; await x.mount(); s.F.knocks = [BOB]; await x.says(/Starting ends this AI game\. Start with Bob Not now$/); await x.shot('1 Bob asks'); s.onLet = () => {}; const g = socks.at(-1);
  await x.press('Start with Bob'); eq('the AI game goes on', [await x.says(/^Bob has a seat\. Play on: your game with Bob starts when they are ready\.$/), x.did('start').length], [true, 0]); await x.shot('2 Bob has a seat');
  s.guests = [SEATED()]; await sleep(2500); eq('he picks a deck', await x.says(/^Bob has a seat/), true);
  await p.evaluate(() => { window.__texts = new Set(); new MutationObserver(() => { for (const q of ['.tw-over:not([hidden])', '.tw-turn-who']) window.__texts.add(document.querySelector(q)?.innerText.slice(0, 80)); }).observe(document.body, { subtree: true, childList: true, characterData: true, attributes: true }); });
  s.onStart = () => { g.send('{"type":"ended","reason":"A new game was started."}'); g.close({ code: 4001, reason: 'ended' }); };   // (as AppServer does it, before the answer)
  s.guests = [SEATED({ ready: true })]; eq('ready: it counts', await x.says(/^Bob is ready\. Your game starts in [1-5] Wait$/), true); await x.shot('3 it counts');
  eq('and starts by itself, once, nobody forced', [await until(async () => socks.length === 2 && await p.locator('.tw-hand').isVisible()), x.did('start')], [true, [{ force: false }]]);
  await sleep(2500); eq('the old game\'s end is not seen; no line in the new game', [await p.evaluate(() => [...window.__texts].filter(t => /ended|Game over/i.test(t || ''))), await x.line(), await p.locator('.tw-table').count()], [[], '', 1]); await x.close();
};
cases['Wait, and a start that fails'] = async b => {
  const x = await app(b), { p, s } = x; await x.mount(); s.F.knocks = [BOB]; await x.says(/Bob wants/); s.onLet = () => { s.guests = [SEATED({ ready: true })]; }; await x.press('Start with Bob'); await x.says(/starts in/); await x.press('Wait');
  eq('Wait stops it', await x.says(/^Bob is ready\. Starting ends this AI game\. Start now$/), true); await sleep(6000); eq('for good', x.did('start').length, 0); await x.shot('4 Wait');
  s.startFails = 'Bob is not ready yet.'; await x.press('Start now'); eq('not started: said, and this game is still there', [await x.says(/Bob is not ready yet\./), await p.locator('.tw-hand').isVisible()], [true, true]); await x.close();
};
cases['a question over the board'] = async b => {
  for (const [n, w, h] of SIZES.filter(z => z[2] >= 700)) {
    const x = await app(b, { w, h }), { p, s, socks } = x; await x.mount(); s.F.knocks = [BOB]; await x.says(/Bob wants/);
    socks.at(-1).send(JSON.stringify(fix('mulligan')[0])); eq(n + ': it is asked', await until(async () => await p.locator('.tw-modal:not([hidden]) .tw-dlg').count() === 1), true); await sleep(500);
    eq(n + ': under the line', await p.evaluate(() => document.querySelector('.tw-dlg').getBoundingClientRect().top >= document.querySelector('.tw-wait').getBoundingClientRect().bottom), true); await x.shot(`a question ${n}`);
    await p.locator('.tw-wait [data-wait="no"]').click({ timeout: 3000 }); eq(n + ': and the line can be pressed', await x.says(/^Your table is open/), true); await x.close();
  }
};
cases['two of them'] = async b => {
  const x = await app(b), { s } = x; await x.mount(); s.F.knocks = [BOB]; await x.says(/Bob wants/); s.onLet = k => { s.guests.push(SEATED({ name: k.name, ready: k.name === 'Bob' })); }; await x.press('Start with Bob'); await x.says(/starts in/);
  s.F.knocks = [KIM]; eq('Kim asks: the count stops for her', await x.says(/^Kim wants to join .* Bob is ready\. Add Kim Not now$/), true); await x.shot('5 two of them'); await sleep(5000); eq('nothing starts', x.did('start').length, 0);
  await x.press('Add Kim'); eq('both have seats', await x.says(/^Bob and Kim have seats\./), true); s.guests[1].ready = true; eq('both ready: it starts', [await x.says(/^Bob and Kim are ready\. Your game starts in/), await until(async () => x.did('start').length === 1, 12000)], [true, true]); await x.close();
};
cases['the start: small windows, the result screen, nobody there, another window'] = async b => {
  for (const [n, w, h, phone] of SIZES.filter(z => z[2] < 700)) { const x = await app(b, { w, h, phone }), { p, s } = x; await x.mount(); s.F.knocks = [BOB]; await until(async () => await x.chip() === '1'); if (phone) await p.locator('.tw-b-more').click(); await p.locator('.tw-wchip').click(); await x.says(/Bob wants/); s.onLet = () => { s.guests = [SEATED({ ready: true })]; }; await x.press('Start with Bob');
    eq(n + ': the seconds come by themselves, with Wait', await x.says(/^Bob is ready\. Your game starts in [1-5] Wait$/), true); await x.shot(`button counts ${n}`); eq(n + ': starts', await until(async () => x.did('start').length === 1, 12000), true); await x.close(); }
  let x = await app(b); await x.mount(); x.s.F.knocks = [BOB]; await x.says(/Bob wants/); x.socks.at(-1).send(JSON.stringify(fix('gameOver').find(m => m.type === 'gameOver'))); await until(async () => await x.p.locator('.tw-over .tw-wait').count() === 1);
  x.s.onLet = () => { x.s.guests = [SEATED({ ready: true })]; }; await x.press('Start with Bob'); eq('from the result screen too', await until(async () => x.socks.length === 2, 12000), true); await x.close();
  x = await app(b); await x.mount(); x.s.F.knocks = [BOB]; await x.says(/Bob wants/); await x.press('Start with Bob'); await x.p.evaluate(() => { Object.defineProperty(document, 'hidden', { value: true, configurable: true }); }); x.s.guests = [SEATED({ ready: true })];
  await sleep(9000); eq('nobody sees the window: nothing starts', [x.did('start').length, /^Bob is ready\./.test(await x.line())], [0, true]); await x.p.evaluate(() => { delete document.hidden; }); eq('back: it counts', await x.says(/starts in/), true); await x.close();
  x = await app(b); await x.mount(); x.s.F.knocks = [BOB]; await x.says(/Bob wants/); await x.press('Start with Bob'); x.socks.at(-1).send('{"type":"replaced"}'); x.s.guests = [SEATED({ ready: true })]; await sleep(8500); eq('another window has the game: this one starts nothing', [x.did('start').length, await x.line()], [0, '']); await x.close();
};

const b = await browser();
for (const [n, f] of Object.entries(cases)) { if (ONLY.length && !ONLY.some(o => n.includes(o))) continue; const f0 = failed; try { await f(b); } catch (e) { failed++; console.log(`FAIL ${n} stopped: ${e.stack}`); } console.log(`${failed === f0 ? 'ok  ' : '    '} ${n}`); }
eq('no error on any page', b.errors || [], []);
await (b.close ? b.close() : b.end?.());
console.log(`${passed} passed, ${failed} failed`); process.exit(failed ? 1 : 0);
