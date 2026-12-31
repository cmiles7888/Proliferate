// Dec 29, 2026: every way a friend loses the line and gets back: the real pages, the real relay (Miniflare), a made-up host, a wire that can be cut. No Java.
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.      CHANNEL=chrome node bridge/test/web/browser/reconnect.browser.mjs [short | app | silent]
// RELAY_DIR = another tools/relay-cloudflare (its public/ are the pages that are served: npm run pages first). About 12 minutes; "short" about 3.
import fs from 'node:fs'; import net from 'node:net'; import path from 'node:path'; import { createRequire } from 'node:module'; import { pathToFileURL } from 'node:url';
import { browser, fakeServer, sleep, root, ORIGIN } from './fake.mjs';
const DIR = process.env.RELAY_DIR || path.join(root, 'tools/relay-cloudflare'), SHORT = process.argv.includes('short'), PORT = +(process.env.PORT || 27981);
const { start, ready } = await import(pathToFileURL(path.join(DIR, 'test/serve.mjs')).href), { WebSocket } = createRequire(path.join(DIR, 'package.json'))('ws');
const PLAY = [].concat(JSON.parse(fs.readFileSync(path.join(root, 'bridge/web/app/table/fixtures/bigboard.json'), 'utf8'))).filter(m => m.type === 'decision').pop();
let failed = 0, passed = 0; const ok = (n, good, more = '') => { if (good) passed++; else failed++; console.log(`${good ? 'ok  ' : 'FAIL'} ${n}${more ? '  | ' + more : ''}`); };

/** The host's app, as the relay and the pages see it. */
class Host {
  constructor(code) { this.code = code; this.key = 'host-key-of-' + code + '-0123456789'; this.on = new Map(); this.go(); this.beat = setInterval(() => { for (const [id, s] of this.on) { if (Date.now() - s.heard > 18000) { this.ws.send(`C${id}:1001:no answer`); this.on.delete(id); } else this.say(id, { type: 'hb' }); } }, 5000); }
  go() { return new Promise(done => { const w = this.ws = new WebSocket(`ws://127.0.0.1:${PORT}/host`); this.on.clear(); w.on('error', () => {}); w.on('open', () => w.send(`H${this.code}:${this.key}`)); w.on('message', d => { const t = d.toString(); if (t[0] === 'K') done(); else this.hear(t); }); }); }
  say(id, m) { if (this.ws.readyState === 1) this.ws.send(`M${id}:${JSON.stringify(m)}`); }
  hear(t) {
    const i = t.indexOf(':'), id = +t.slice(1, i < 0 ? undefined : i);
    if (t[0] === 'O') this.on.set(id, { heard: Date.now() }); if (t[0] === 'C') this.on.delete(id); if (t[0] !== 'M') return;
    const s = this.on.get(id); if (!s) return; s.heard = Date.now(); const m = JSON.parse(t.slice(i + 1));
    if (m.type === 'hello') { s.kind = 'lobby'; s.name = m.key.replace('KEY-', ''); this.say(id, { type: 'lobby', key: m.key, name: s.name, host: 'Hana', protocol: 1, room: this.code, started: true, chat: [], seats: [{ seat: 1, kind: 'host', name: 'Hana', inGame: true }, { seat: 2, kind: 'friend', name: s.name, you: true, inGame: true, ready: true, deck: 'Elves' }] }); this.say(id, { type: 'start', token: 'T-' + s.name, seat: 2 }); }
    if (m.type === 'join') { s.kind = 'game'; s.name = String(m.token).replace('T-', ''); s.at = Date.now(); this.say(id, { type: 'welcome', name: s.name, seat: 1, token: m.token, people: [{ seat: 1, name: s.name }, { seat: 2, name: 'Hana' }] }); setTimeout(() => this.say(id, PLAY), 60); }
  }
  has(name) { return [...this.on.values()].some(s => s.kind === 'game' && s.name === name && Date.now() - s.heard < 8000); }
  end() { clearInterval(this.beat); this.ws.close(1000, 'closed'); }
}
/** One person's way to the relay. cut(): nothing goes through and nobody is told; whole(alive): it works again; the old lines too, or they stay dead (another network). */
class Wire {
  constructor(port) { this.port = port; this.all = new Set(); this.cutNow = false; this.s = net.createServer(a => { a.on('error', () => {}); a.once('data', d => { a.web = /upgrade: websocket/i.test(d.toString('latin1')); }); if (this.cutNow) { this.dead.add(a); return; } const b = net.connect(PORT, '127.0.0.1'); b.on('error', () => {}); const x = { a, b }; this.all.add(x); a.pipe(b); b.pipe(a); a.on('close', () => { b.destroy(); this.all.delete(x); }); b.on('close', () => { if (!x.dead) a.destroy(); }); }).listen(port, '127.0.0.1'); this.dead = new Set(); }
  cut() { this.cutNow = true; for (const x of this.all) { x.dead = true; x.a.unpipe(x.b); x.b.unpipe(x.a); x.a.pause(); x.b.pause(); } }
  whole(alive) {   // (old lines for files are gone at once, as a browser does it when the network changes; a game's line that nobody tells stays as it was: dead)
    this.cutNow = false; for (const a of [...this.dead, ...[...this.all].filter(x => x.dead && !alive).map(x => x.a)]) if (!a.web) a.destroy();
    for (const x of this.all) if (x.dead && alive) { x.dead = false; x.a.pipe(x.b); x.b.pipe(x.a); }
  }
  end() { this.s.close(); for (const x of this.all) { x.a.destroy(); x.b.destroy(); } for (const a of this.dead) a.destroy(); }
}

// (the app's page here is made up, not loaded from this PC: Chrome would ask before such a page may talk to this PC)
process.env.CHROME_ARGS = (process.env.CHROME_ARGS || '') + ' --disable-features=LocalNetworkAccessChecks,LocalNetworkAccessChecksWebSockets';
const ONLY = process.argv.includes('app');   // only the ways back in the app
const mf = start({ port: PORT, probe: true, more: { START_MS: '1' } }); await ready(mf, PORT);
const b = await browser(), wires = []; let port = PORT + 9;
const words = p => p.evaluate(() => (['.tw-hostaway', '.tw-ended p', '#err', '#findingWhat'].map(q => document.querySelector(q)).find(e => e?.textContent && e.getClientRects().length)?.textContent || '').trim().slice(0, 150)).catch(() => '(no page)');
const sits = async (host, name, p) => host.has(name) && await p.evaluate(() => !!document.querySelector('.tw-hand > .tw-card') && !document.querySelector('.tw-offline, .tw-hostaway, .tw-ended')).catch(() => false);
/** Until this person is at the table again: seconds, or -1. */
const back = async (host, name, p, max = 40) => { const t = Date.now(); while (Date.now() - t < max * 1000) { if (await sits(host, name, p)) return Math.round((Date.now() - t) / 100) / 10; await sleep(100); } return -1; };
/** A friend in a web browser, at the table. */
async function guest(host, name, phone) {
  const wire = new Wire(++port), at = `http://127.0.0.1:${port}`; wires.push(wire);
  const { ctx, page: first } = await (async () => { const o = await b.open(fakeServer(), { phone, hash: '#/home' }); return o; })(); await first.close(); await ctx.unroute('**/*'); await ctx.route(/scryfall|fonts/, r => r.abort());
  const p = await ctx.newPage(); await p.goto(at + '/health');
  await p.evaluate(([c, n]) => { sessionStorage.setItem('join.key.' + c, 'KEY-' + n); localStorage.setItem('join.name', n); }, [host.code, name]);
  await p.goto(`${at}/${host.code}`); const s = await back(host, name, p); ok(`${name}: at the table`, s >= 0, s < 0 ? await words(p) : '');
  await sleep(6000);   // (a line that was fine for a while)
  return { ctx, p, wire, at, name, host };
}
/** A friend in the app. */
async function appGuest(host, name) {
  const wire = new Wire(++port); wires.push(wire); const url = `ws://127.0.0.1:${port}/g/${host.code}`, s = fakeServer(), was = s.answer;
  s.answer = r => /\/api\/online\/info/.test(r.request().url()) ? r.fulfill({ json: { ok: true, ready: true, hosting: false, protocol: 1, relayDefault: `ws://127.0.0.1:${port}`, lan: {} } }) : was(r);
  const o = await b.open(s, { state:  { 'online.rooms': JSON.stringify({ [url + '#' + name]: { url, code: host.code, name, key: 'KEY-' + name, at: Date.now() } }) } });
  return { ...o, wire, name, host, url };
}
async function lost(g, seconds, { alive = false, offline = true, frozen = false } = {}, max) {
  const cdp = frozen ? await g.ctx.newCDPSession(g.p) : null;
  g.wire.cut(); if (offline) await g.ctx.setOffline(true); if (frozen) await cdp.send('Page.setWebLifecycleState', { state: 'frozen' });
  await sleep(Math.max(0, seconds * 1000 - 1000)); const read = frozen ? '(asleep)' : await words(g.p); await sleep(1000);
  const t = Date.now(); g.wire.whole(alive); if (frozen) await cdp.send('Page.setWebLifecycleState', { state: 'active' }); if (offline) await g.ctx.setOffline(false);
  const s = await back(g.host, g.name, g.p, max) < 0 ? -1 : Math.round((Date.now() - t) / 100) / 10; return [s, read, s < 0 ? await words(g.p) : ''];
}
const tell = async (n, g, seconds, o, limit, max = 60) => { const [s, read, now] = await lost(g, seconds, o, max); ok(`${n}: back by itself`, s >= 0 && s <= limit, `after ${s} s (at most ${limit}); read: "${read}"${now ? ' now: ' + now : ''}`); };

try {
  const H = new Host('WAYS23'); await sleep(500);
  // --- short ones, one after the other
  let g, t;
  if (process.argv.includes('silent')) {   // the router is there and the internet isn't: nobody tells the browser
    g = await guest(H, 'Sil'); await tell('PC browser, 150 s without internet, nobody says so', g, 150, { offline: false }, 45, 300); H.end(); throw null;
  }
  if (!ONLY) {
  g = await guest(H, 'Ann');
  await tell('PC browser, 10 s without internet, the line lives on', g, 10, { alive: true, offline: false }, 5);
  await sleep(6000); await tell('PC browser, another Wi-Fi after 10 s', g, 10, {}, 20);
  await g.p.reload(); t = await back(H, 'Ann', g.p); ok('PC browser, page loaded again: back by itself', t >= 0, t + ' s');
  await g.p.close(); await sleep(1500); g.p = await g.ctx.newPage(); await g.p.goto(`${g.at}/${H.code}`); t = await back(H, 'Ann', g.p); ok('PC browser, tab closed and the link opened again: back without a click', t >= 0, t < 0 ? await words(g.p) : t + ' s');
  await sleep(6000); H.ws.terminate(); await sleep(1500); await H.go(); t = await back(H, 'Ann', g.p); ok("the host's line breaks for a moment", t >= 0 && t < 8, t + ' s');
  await sleep(6000); H.ws.terminate(); await sleep(20000); const r20 = await words(g.p); await H.go(); t = await back(H, 'Ann', g.p); ok('the host is away for 20 s', t >= 0, `${t} s; read: "${r20}"`); await g.ctx.close();
  g = await guest(H, 'Pia', true); await tell('phone browser, locked for 30 s', g, 30, { frozen: true }, 20);
  await g.p.reload(); t = await back(H, 'Pia', g.p); ok('phone browser, page loaded again', t >= 0, t + ' s'); await g.ctx.close(); }
  // the app was closed and started again
  if (!process.env.NO_APP) {
    const a = await appGuest(H, 'Bob'); const btn = a.page.locator('.toast button', { hasText: 'Go back' }); await btn.waitFor({ timeout: 12000 }).then(() => ok('the app is started again: the notice is there', true), () => ok('the app is started again: the notice is there', false));
    await btn.click().catch(() => {}); t = await back(H, 'Bob', a.page); ok('one click, and at the table', t >= 0, t + ' s'); await a.close();
    // ... with no network yet
    const c = await appGuest(H, 'Cid'); c.wire.cut(); await c.page.evaluate(() => sessionStorage.clear()); await c.page.reload(); await sleep(12000); c.wire.whole(false);
    await c.page.locator('.toast button', { hasText: 'Go back' }).waitFor({ timeout: 40000 }).then(() => ok('the PC starts before its network does: the notice comes all the same', true), () => ok('the PC starts before its network does: the notice comes all the same', false)); await c.close();
  }
  // --- the long ones at the same time
  if (!SHORT && !ONLY) {
    const L = new Host('LANG23'), M = new Host('WEGG23'); await sleep(500);
    const two = await guest(L, 'Two'), ten = await guest(L, 'Ten'), pho = await guest(L, 'Pho', true), wai = await guest(M, 'Wai');
    await Promise.all([tell('PC browser, Wi-Fi gone for 2 minutes', two, 120, {}, 20), tell('PC browser, 10 minutes without internet, nobody says so', ten, 600, { offline: false }, 35), tell('phone browser, locked for 10 minutes', pho, 600, { frozen: true }, 20),
      (async () => { M.ws.terminate(); await sleep(200_000); const w = await words(wai.p); await M.go(); const s = await back(M, 'Wai', wai.p, 40); ok('the host is away for over 3 minutes, the relay has given the room up', s >= 0, `${s} s; read: "${w}"`);
        await sleep(3000); M.end(); await sleep(20000);   // (a line that broke soon after it was made is not tried again at once)
        ok('the host closes the room: said, and not asked for ever', /closed/.test(await words(wai.p)), await words(wai.p)); })()]);
    L.end();
  }
  H.end();
} catch (e) { if (e) failed++; if (e) console.log('FAIL stopped: ' + (e && e.stack || e)); }
for (const w of wires) w.end();
for (const e of b.errors) { failed++; console.log('PAGE ERROR ' + e.slice(0, 200)); }
await b.close(); await mf.dispose(); console.log(`reconnect ${passed} passed, ${failed} failed`); process.exit(failed ? 1 : 0);
