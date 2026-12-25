// A friend's page (join.html) and Play with friends in the app, against a made-up host: it fits every screen, and every way it can go wrong has words.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/friends.browser.mjs [case ...]      WEB=<another copy's bridge/web> runs it on that copy; SHOTS=<folder> keeps pictures
// exit code 0 = every case passed. Not part of run.mjs: it needs Playwright and an Edge or Chrome.
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, go, root, ORIGIN } from './fake.mjs';
const WEB = process.env.WEB || path.join(root, 'bridge/web'), only = process.argv.slice(2), SHOTS = process.env.SHOTS;
let passed = 0, failed = 0;
const eq = (name, got, want) => { if (JSON.stringify(got) === JSON.stringify(want)) { passed++; return; } failed++; console.log(`FAIL ${name}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`); };
const CODE = 'K7QP4M', URL_ = `${ORIGIN.replace('http', 'ws')}/r/${CODE}`;

/** The host: answers the lobby messages of one friend. h.say(m) sends, h.lobby({...}) sends the room. */
function hostOf(ctx, { room = CODE, onHello } = {}) {
  const h = { got: [], ready: false, deck: null, started: false, open: true, muted: null, sockets: [], room };
  h.lobby = more => h.say({ type: 'lobby', room: h.room, format: 'commander', host: 'Hana', you: 'g1', name: 'Gus', key: 'KEY', started: h.started, protocol: 1, app: '0.3.6', chat: [{ type: 'chat', from: 'Olga', text: 'Good luck, have fun', at: 1 }],
    seats: [{ seat: 1, kind: 'host', name: 'Hana', deck: 'Mutant Menace', commander: 'The Wise Mothman', ready: true }, { seat: 2, kind: 'friend', name: 'Gus', you: true, connected: true, via: 'home', ready: h.ready, ...(h.deck ? { deck: h.deck, commander: 'Lathril, Blade of the Elves' } : {}) },
      { seat: 3, kind: 'friend', name: 'Bartholomew the Great', deck: 'A deck with a rather long name', commander: 'Asmoranomardicadaistinaculdacar', ready: true, connected: true, via: 'online' }, { seat: 4, kind: 'open' }], ...more });
  h.say = m => h.sockets.at(-1)?.send(JSON.stringify(m));
  return ctx.routeWebSocket(/\/(r|g)\/[A-Z0-9]{6}$/, ws => {
    if (!h.open) { ws.close({ code: 1011 }); return; }
    h.sockets.push(ws);
    ws.onMessage(t => {
      const m = JSON.parse(t); h.got.push(m);
      if (m.type === 'hello') { if (onHello) onHello(h, m); else h.lobby(); }
      if (m.type === 'deck') { h.deck = m.random ? 'Elven Empire' : m.name; h.say({ type: 'deckOk', name: h.deck, commander: 'Lathril, Blade of the Elves', cards: 100 }); h.lobby(); }
      if (m.type === 'ready') { h.ready = m.ready; h.lobby(); }
    });
  }).then(() => h);
}
/** What is wider than the screen, cut off or too small for a finger. */
const misfits = (p, touch) => p.evaluate(touch => {
  const bad = [], W = innerWidth, wide = document.scrollingElement.scrollWidth;
  if (wide > W) bad.push(`scrolls sideways: ${wide} > ${W}`);
  for (const e of document.querySelectorAll('button, a.btn, input, textarea, h1, h2, h3, p, .ol-row, .ol-who, .ol-badges, .notice')) {
    const r = e.getBoundingClientRect(); if (!r.width || !r.height) continue;
    const n = (e.textContent || e.placeholder || '').trim().slice(0, 30);
    if (r.right > W + 1 || r.left < -1) bad.push('outside: ' + n);
    if (e.scrollWidth > e.clientWidth + 1 && !/TEXTAREA|INPUT/.test(e.tagName)) bad.push('cut off: ' + n);
    if (touch && /BUTTON|^A$|INPUT/.test(e.tagName) && r.height < 40) bad.push(`small: ${n} ${Math.round(r.height)}`);
  }
  return [...new Set(bad)];
}, touch);
async function joinPage(b, { phone = false, w = 1440, h = 900 } = {}, o) {
  const { ctx, page: p, close } = await b.open(fakeServer(), { web: WEB, phone });
  await ctx.route(/\/r\/[A-Z0-9]{6}$/, r => r.fulfill({ body: fs.readFileSync(path.join(WEB, 'app/join.html')), contentType: 'text/html' }));
  const host = await hostOf(ctx, o);
  await p.setViewportSize({ width: w, height: h });
  const open = async () => { await p.goto(`${ORIGIN}/r/${CODE}`); await sleep(300); };
  await open();
  return { p, host, open, ctx, close };
}
const join = async p => { await p.fill('#name', 'Gus'); await p.click('#go'); };
const err = p => p.waitForFunction(() => document.querySelector('#err').textContent.trim() && document.querySelector('#lobby').hidden && document.querySelector('#err').textContent.trim(), null, { timeout: 15000 }).then(x => x.jsonValue(), () => '');

const cases = {};
for (const [name, w, h, phone] of [['360x740', 360, 740, true], ['390x844', 390, 844, true], ['768x1024', 768, 1024, true], ['1440x900', 1440, 900, false]]) cases[name] = async b => {
  const { p, host, close } = await joinPage(b, { phone, w, h }), at = async what => { eq(`${name}, ${what}: everything fits and can be tapped`, await misfits(p, phone), []); if (SHOTS) await p.screenshot({ path: path.join(SHOTS, `${name} ${what}.png`) }); };
  await at('join');
  await join(p); await p.waitForSelector('#seats .ol-row'); await at('room');
  eq(`${name}: no deck, not ready`, await p.locator('#ready').isDisabled(), true);
  await p.click('#ownDeck'); await at('own list'); await p.click('#ownDeck');
  await p.click('#randomDeck'); await p.waitForSelector('#deckNote .notice.good'); await p.click('#ready'); await sleep(200); await at('ready');
  if (h < 1000) eq(`${name}: "I'm ready" is on the screen without scrolling`, await p.evaluate(() => { scrollTo(0, 0); const r = document.querySelector('#ready').getBoundingClientRect(); return r.bottom <= innerHeight; }), true);
  const mute = p.locator('[data-mute="Bartholomew the Great"]'); await mute.click(); eq(`${name}: muted`, await mute.textContent(), 'Muted');
  host.say({ type: 'chat', from: 'Bartholomew the Great', text: 'hey', at: 2 }); host.say({ type: 'chat', from: 'Hana', text: 'One sec', at: 3 }); await sleep(150);
  eq(`${name}: his words stay away, hers come`, await p.locator('#chat').textContent(), 'Olga Good luck, have funHana One sec');
  await close();
};
/* fb-0322: with a pasted list the page is taller than a laptop's window, and it couldn't be scrolled: "I'm ready" was out of reach (Playwright's own click hides that, so this one turns the wheel). */
for (const [w, h] of [[1280, 600], [1440, 900], [390, 844]]) cases[`scroll ${w}x${h}`] = async b => {
  const { p, close } = await joinPage(b, { w, h, phone: w < 500 }), seen = sel => p.evaluate(sel => { const r = document.querySelector(sel).getBoundingClientRect(); return r.top >= 0 && r.bottom <= innerHeight; }, sel);
  await join(p); await p.waitForSelector('#seats .ol-row'); await p.click('#ownDeck');
  await p.evaluate(() => { document.querySelector('#deckText').value = 'Commander\n1 Lathril, Blade of the Elves\n\nDeck\n' + '1 Llanowar Elves\n'.repeat(99); scrollTo(0, 0); });
  await p.mouse.move(w / 2, 40);
  for (let i = 0; i < 12; i++) { await p.mouse.wheel(0, 300); await sleep(30); }
  await sleep(200); eq(`${w}x${h}: the wheel reaches the end of the page`, await seen('#quick'), true);
  for (let i = 0; i < 40 && !await seen('#ready'); i++) { await p.mouse.wheel(0, -60); await sleep(30); }
  eq(`${w}x${h}: the wheel brings "I'm ready" on the screen`, await seen('#ready'), true);
  await close();
};
cases['voice'] = async b => {
  const { p, host, ctx, close } = await joinPage(b, { phone: true, w: 360, h: 740 }), opened = [];
  await ctx.route(/\/talk\/[A-Z0-9]{6}$/, r => { opened.push(r.request().url()); r.fulfill({ body: 'voice', contentType: 'text/plain' }); });
  await join(p); await p.waitForSelector('#seats .ol-row');
  eq('a home game has no Discord button', await p.locator('#talk').isVisible(), false);
  host.lobby({ talk: `${ORIGIN}/talk/${CODE}` }); await p.waitForSelector('#talk:not([hidden])');
  eq('voice, 360x740: everything fits and can be tapped', await misfits(p, true), []);
  await p.click('#talk'); await sleep(400);
  eq('Talk on Discord opens the room of this table, in a new tab', [opened, ctx.pages().length], [[`${ORIGIN}/talk/${CODE}`], 2]);
  await close();
};
cases['lost answer'] = async b => {
  let n = 0;
  const { p, host, close } = await joinPage(b, {}, { onHello: (h, m) => { if (++n === 1) h.sockets.at(-1).close({ code: 1011 }); else h.lobby(); } });
  await join(p); await p.waitForSelector('#seats .ol-row');
  const hellos = host.got.filter(m => m.type === 'hello');
  eq('the second try is the same join', [hellos.length, hellos[0].ask === hellos[1].ask, hellos[0].ask?.length >= 32], [2, true, true]);
  await close();
};
cases['what went wrong'] = async b => {
  const said = async (o, first = () => {}) => { const x = await joinPage(b, { phone: true, w: 390, h: 844 }, o); await first(x); await join(x.p); const t = await err(x.p); const fits = await misfits(x.p, true); await x.close(); return [t, fits]; };
  const t = {
    'room full': await said({ onHello: h => h.say({ type: 'refused', text: 'Every seat for a friend is taken. Ask your host to add one, then press Join again.' }) }),
    'wrong code': await said({}, x => { x.host.open = false; }),
    'host closed': await said({ onHello: h => h.say({ type: 'closed', text: 'The host closed Proliferate.' }) }),
    offline: await said({}, async x => { x.host.open = false; await x.p.evaluate(() => Object.defineProperty(navigator, 'onLine', { get: () => false })); }),
    'other version': await said({ onHello: h => h.lobby({ protocol: 2, app: '0.9' }) }),
  };
  for (const [k, [text, fits]] of Object.entries(t)) eq(`${k}: words that say what to do, and they fit`, [/\b(ask|check|update)\b/i.test(text) ? '' : text, fits], ['', []]);
  eq('no two are the same', new Set(Object.values(t).map(x => x[0])).size, 5);
  const x = await joinPage(b, {}, { onHello: h => h.say({ type: 'refused', back: true, text: 'The game is already running.' }) });
  await join(x.p); await err(x.p); eq('the game is running: a place for the return code', await x.p.locator('#codeRow').isVisible(), true); await x.close();
};
cases['new code'] = async b => {
  const { p, host, open, close } = await joinPage(b);
  await join(p); await p.waitForSelector('#seats .ol-row');
  host.room = 'W3XZ9T'; host.lobby(); await sleep(150);
  eq('the page shows the new code', await p.locator('#code').textContent(), 'W3XZ9T');
  await open(); await p.waitForSelector('#seats .ol-row');
  eq('a reload goes back with the key, by the address it has', [host.got.at(-1).key, host.got.at(-1).room], ['KEY', CODE]);
  await close();
};
/** In the app: the table of a friend closes when the host goes back to the room (it stayed at the result, and the next game never opened). */
cases['app: back to the room'] = async b => {
  const s = fakeServer(), orig = s.answer;
  s.answer = r => { const at = new URL(r.request().url()).pathname, j = { '/api/status': { ready: true, status: 'idle', done: 0, total: 0, platform: 'desktop', os: 'windows', online: true }, '/api/online/info': { ok: true, relayDefault: '', lanPort: 7780, addresses: [], ready: true, hosting: false, appVersion: '0.3.6' }, '/api/online/discover': { ok: true, games: [] } }[at]; return j ? r.fulfill({ json: j }) : orig(r); };
  const { ctx, page: p, close } = await b.open(s, { web: WEB }), host = await hostOf(ctx);
  await go(p, '#/online'); await p.click('[data-tab="join"]'); await p.fill('#olJName', 'Gus'); await p.fill('#olJCode', URL_.replace('ws://', '').replace('/r/', '/')); await p.click('#olJoin');
  await p.waitForSelector('#olGList .ol-row');
  const lobby = host.sockets.at(-1), tell = m => lobby.send(JSON.stringify(m)), play = async () => { host.sockets.push(lobby); host.started = true; host.lobby(); tell({ type: 'start', seat: 2, name: 'Gus', token: 'T1' }); await p.waitForSelector('.tw-table', { timeout: 10000 }); await sleep(400); };
  await play();
  eq('the table is up', await p.locator('#tableLayer').isVisible(), true);
  // 0.3.6: the host's line broke for a moment and is back: the table goes on there at once, without a word
  const seat = host.sockets.find(x => x !== lobby && host.sockets.indexOf(x) > 0), hi = { type: 'welcome', name: 'Gus', seat: 2, token: 'T1' }, words = () => p.evaluate(() => [document.querySelector('.tw-table').classList.contains('tw-offline'), /Connection lost|Reconnected/.test(document.body.innerText)]);
  seat.send(JSON.stringify(hi)); await sleep(5600);
  let n = host.sockets.length; const joins = () => host.got.filter(m => m.type === 'join').length, had = joins();
  await seat.close({ code: 1012, reason: 'host is back' }); await sleep(100); const during = await words(); await sleep(700);
  eq('the host is back: joined again at once, nothing said', [host.sockets.length - n, joins() - had, during, await words()], [1, 1, [false, false], [false, false]]);
  host.sockets.at(-1).send(JSON.stringify({ ...hi, rejoined: true })); await sleep(300); eq('nor when it is through', await words(), [false, false]);
  await host.sockets.at(-1).close({ code: 1012, reason: 'host reconnecting' }); await sleep(300); eq('a host that stays away: the table says so', await words(), [true, true]);
  host.sockets.push(lobby); host.started = false; host.lobby(); await sleep(500);
  eq('the host went back: so does this window, with the deck choice', [await p.locator('#tableLayer').isVisible(), await p.locator('#olGDeck').isVisible(), await p.evaluate(() => location.hash)], [false, true, '#/online']);
  await play(); eq('and the next game opens', await p.locator('#tableLayer').isVisible(), true);
  await close();
};

const b = await browser();
for (const [name, run] of Object.entries(cases)) if (!only.length || only.includes(name)) try { await run(b); } catch (e) { failed++; console.log(`FAIL ${name} stopped: ${String(e.message || e).slice(0, 400)}`); }
eq('no page error', b.errors, []);
await b.close();
console.log(`${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
