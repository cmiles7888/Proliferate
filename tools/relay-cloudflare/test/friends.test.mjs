// Friends and open tables (src/friends.js): two and four apps on one relay, and people who try what they may not.
// Run: npm test. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { person, question } from '../src/friends.js';
import { cleanName } from '../src/names.js';
import { KEY, Link, host, open, sleep } from './client.mjs';
import { ready, start } from './serve.mjs';

const PORT = 27901, HOST = '127.0.0.1:' + PORT, HTTP = 'http://' + HOST, WS = 'ws://' + HOST;
let mf, ip = 0;
const state = async () => (await fetch(HTTP + '/test/state')).json();
before(async () => { mf = start({ port: PORT, header: 'X-Forwarded-For', probe: true }); await ready(mf, PORT); });
after(() => mf.dispose());

const b64 = b => Buffer.from(b).toString('base64url'), EC = { name: 'ECDSA', namedCurve: 'P-256' };
/** One installed Proliferate: its key, its lists, and a line to the relay. */
class App {
  constructor(name) { Object.assign(this, { name, friends: [], wants: [], blocked: [], ip: '10.1.' + (ip >> 8) + '.' + (ip++ & 255) }); }
  async keys() {
    if (!this.pair) { this.pair = await crypto.subtle.generateKey(EC, true, ['sign', 'verify']); this.pub = new Uint8Array(await crypto.subtle.exportKey('raw', this.pair.publicKey)); Object.assign(this, await person(this.pub)); }
    return this;
  }
  get lists() { return { friends: this.friends, wants: this.wants, blocked: this.blocked }; }
  async line() { await this.keys(); this.link = await open(WS, '/friends', this.ip); return this.link && JSON.parse(await this.link.next()).n; }
  async sign(nonce, at = HOST) { return b64(await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, this.pair.privateKey, new TextEncoder().encode(question(at, nonce)))); }
  async on(more = {}) {
    const n = await this.line();
    this.say({ t: 'hi', v: 1, key: b64(this.pub), sig: await this.sign(n), name: this.name, ...this.lists, ...more });
    const r = await this.get('ready');
    assert.equal(r.id, this.id); assert.equal(r.code, this.code);
    return this;
  }
  say(m) { this.link.send(JSON.stringify(m)); }
  list(more) { Object.assign(this, more); this.say({ t: 'list', ...this.lists }); }
  /** The next message; it must be of this kind. */
  async get(t, ms) { const m = await this.link.next(ms); assert.ok(m, `${this.name} waits for "${t}"`); const j = JSON.parse(m); assert.equal(j.t, t, m); return j; }
  async nothing(ms = 400) { await sleep(ms); assert.deepEqual(this.link.in, [], this.name + ' hears nothing'); }
  off() { this.link.ws.close(1000, 'closed'); }
}
/** Two who have each other, both there. */
async function friends(a = 'Ann', b = 'Ben') {
  const x = await new App(a).keys(), y = await new App(b).keys();
  x.friends = [y.id]; y.friends = [x.id];
  await x.on(); await y.on();
  assert.equal((await x.get('on')).name, y.name); assert.equal((await y.get('on')).name, x.name);
  return [x, y];
}
const rows = async a => (await a.get('tables')).list;
async function table(a, code, more = {}) {
  const h = await host(WS, code, a.ip);
  a.say({ t: 'table', open: true, code, key: KEY, format: 'commander', power: 2, people: 2, free: 1, ...more });
  assert.equal((await a.get('table')).ok, true);
  return h;
}

test('a request by friend code: asked, accepted, both see each other; who comes and goes, who plays', async () => {
  const a = await new App('Ann').on(), b = await new App('Ben').on();
  a.list({ wants: [b.code] });
  assert.deepEqual(await b.get('ask'), { t: 'ask', id: a.id, code: a.code, name: 'Ann' });
  await a.nothing();                                       // (whether that code is there is not told)
  a.list({}); await b.nothing();                           // (said once)
  b.list({ friends: [a.id] });
  assert.deepEqual(await a.get('on'), { t: 'on', id: b.id, code: b.code, name: 'Ben', s: 'online' });
  assert.equal((await b.get('on')).id, a.id);
  a.list({ wants: [], friends: [b.id] }); await a.nothing(); await b.nothing();
  a.say({ t: 'state', s: 'game' }); assert.equal((await b.get('on')).s, 'game');
  a.off(); assert.deepEqual(await b.get('off'), { t: 'off', id: a.id });
  await a.on({ name: 'Anna' }); assert.equal((await a.get('on')).name, 'Ben'); assert.equal((await b.get('on')).name, 'Anna');
});

test('a request waits in the app that made it until the other one is there; accepted while that one is away', async () => {
  const a = await new App('Ann').keys(), b = await new App('Ben').keys();
  a.wants = [b.code]; await a.on(); await a.nothing(200);
  await b.on(); assert.equal((await b.get('ask')).name, 'Ann');
  b.off(); await sleep(100); await b.on(); assert.equal((await b.get('ask')).name, 'Ann', 'told again: Ben had closed the app without an answer');
  a.off(); await sleep(200);
  b.list({ friends: [a.id] }); await b.nothing();
  await a.on(); assert.equal((await a.get('on')).id, b.id); assert.equal((await b.get('on')).id, a.id);
});

test('no thanks, remove, block', async () => {
  const a = await new App('Ann').keys(), b = await new App('Ben').on();
  a.wants = [b.code]; await a.on(); await b.get('ask');
  b.say({ t: 'refuse', to: a.id }); assert.deepEqual(await a.get('no'), { t: 'no', code: b.code });
  const [c, d] = await friends('Cat', 'Dan');
  c.list({ friends: [] });
  assert.equal((await d.get('off')).id, c.id); assert.equal((await d.get('gone')).id, c.id); assert.equal((await c.get('off')).id, d.id);
  d.list({ friends: [] }); await c.nothing(200);
  const [e, f] = await friends('Eve', 'Fay');
  e.list({ friends: [], blocked: [f.code] });
  assert.equal((await f.get('off')).id, e.id); await e.get('off');
  f.list({ friends: [], wants: [e.code] }); await f.nothing(); await e.nothing(100);   // (no "gone", no request: it looks as if Eve were away)
  f.say({ t: 'invite', to: e.id, code: 'AAAAAA', free: 1 }); assert.equal((await f.get('sent')).ok, false); await e.nothing(100);
});

test('nobody can pretend to be somebody else', async () => {
  const [a, b] = await friends('Ann', 'Ben'), thief = await new App('Thief').keys();
  const tries = {
    'the public key with a made-up signature': async n => ({ key: b64(a.pub), sig: await thief.sign(n) }),
    'a signature from another line': async () => ({ key: b64(a.pub), sig: await a.sign('an-old-question') }),
    'a signature for another relay': async n => ({ key: b64(a.pub), sig: await a.sign(n, 'evil.example') }),
    'only the code': async () => ({ code: a.code, id: a.id }),
    'a key of the wrong size': async n => ({ key: b64(a.pub.slice(0, 40)), sig: await a.sign(n) }),
  };
  for (const [what, make] of Object.entries(tries)) {
    const n = await thief.line();
    thief.say({ t: 'hi', name: 'Ann', friends: [b.id], ...await make(n) });
    assert.equal(await thief.link.closed(), 4003, what);
  }
  await thief.on({ name: 'Ann', friends: [b.id] });        // his own key: he is himself, whatever he calls himself
  await thief.nothing(); await b.nothing(100);             // (nor does he hear whether Ben is there)
  assert.equal(a.link.code, 0, 'the real one was never disturbed');
  const first = await thief.line(); assert.notEqual(first, await thief.line(), 'every line has its own question');
  const early = await open(WS, '/friends', '10.9.9.9'); await early.next(); early.send('{"t":"find","on":true}'); assert.equal(await early.closed(), 1002, 'first who you are');
});

test('invite: only to a friend, only into a room that is open here; answer; called back; the host leaves', async () => {
  const [a, b] = await friends(), c = await new App('Cat').on();
  a.say({ t: 'invite', to: b.id, code: 'NVTA23', free: 1, format: 'commander' }); assert.deepEqual(await a.get('sent'), { t: 'sent', to: b.id, ok: false, why: 'room' });
  const h = await host(WS, 'NVTA23', a.ip);
  a.say({ t: 'invite', to: b.id, code: 'NVTA23', free: 1, format: 'commander', text: 'free words', name: 'Somebody else' });
  assert.deepEqual(await b.get('invite'), { t: 'invite', from: a.id, name: 'Ann', code: 'NVTA23', free: 1, format: 'commander' });
  assert.equal((await a.get('sent')).ok, true);
  b.say({ t: 'answer', to: a.id, ok: false }); assert.deepEqual(await a.get('answer'), { t: 'answer', from: b.id, ok: false });
  a.say({ t: 'uninvite', to: b.id }); await b.get('uninvite');
  a.say({ t: 'invite', to: c.id, code: 'NVTA23', free: 1 }); assert.equal((await a.get('sent')).why, 'away'); await c.nothing(100);
  const g = await open(WS, '/g/NVTA23', b.ip); assert.ok(g, 'the invited friend joins with the code'); assert.equal(await h.next(), 'O1');
  h.ws.close(1000, 'closed'); await sleep(200);
  a.say({ t: 'invite', to: b.id, code: 'NVTA23', free: 1 }); assert.equal((await a.get('sent')).why, 'room');
  a.off(); await b.get('off');
});

test('ten invites a minute', async () => {
  const [a, b] = await friends(), h = await host(WS, 'NVTB23', a.ip);
  for (let i = 0; i < 12; i++) a.say({ t: 'invite', to: b.id, code: 'NVTB23', free: 1 });
  const got = []; for (let i = 0; i < 12; i++) got.push((await a.get('sent')).why || 'ok');
  assert.deepEqual(got, [...Array(10).fill('ok'), 'slow', 'slow']);
  await sleep(100); assert.equal(b.link.in.length, 10);
  h.ws.close(1000, 'closed');
});

test('find a game: four apps; the list, a knock, let in, full, started, the host leaves', async () => {
  const [a, b, c, d] = await Promise.all(['Ann', 'Ben', 'Cat', 'Dan'].map(n => new App(n).on()));
  b.say({ t: 'find', on: true }); assert.deepEqual(await rows(b), [], 'nobody plays: an empty list');
  const h = await table(a, 'PENA23', { people: 3, free: 2, power: 1 }), [t] = await rows(b);
  assert.deepEqual({ ...t, id: 0 }, { id: 0, name: 'Ann', format: 'commander', power: 1, people: 3, free: 2 });
  assert.ok(!JSON.stringify(t).includes('PENA23') && !JSON.stringify(t).includes(a.ip) && !JSON.stringify(t).includes(a.id), 'no code, no address, not who it is');
  c.say({ t: 'find', on: true }); assert.equal((await rows(c)).length, 1);
  b.say({ t: 'knock', table: t.id }); assert.deepEqual(await a.get('knock'), { t: 'knock', from: b.id, code: b.code, name: 'Ben' });
  a.say({ t: 'let', to: c.id, ok: true }); await c.nothing(200);                // (Cat never knocked: nobody is dragged in)
  a.say({ t: 'let', to: b.id, ok: true, pass: 'p'.repeat(20) }); assert.deepEqual(await b.get('let'), { t: 'let', ok: true, code: 'PENA23', pass: 'p'.repeat(20) });
  assert.ok(await open(WS, '/g/PENA23', b.ip));
  a.say({ t: 'table', open: true, code: 'PENA23', key: KEY, format: 'commander', power: 1, people: 3, free: 1 }); await a.get('table');
  assert.equal((await rows(c))[0].free, 1); await rows(b);
  c.say({ t: 'knock', table: t.id }); await a.get('knock'); a.say({ t: 'let', to: c.id, ok: false }); assert.deepEqual(await c.get('let'), { t: 'let', ok: false, why: 'no' });
  d.say({ t: 'knock', table: t.id }); await a.get('knock');
  a.say({ t: 'table', open: true, code: 'PENA23', key: KEY, format: 'commander', power: 1, people: 3, free: 0 }); await a.get('table');
  assert.deepEqual(await rows(c), [], 'full: off the list'); assert.deepEqual(await d.get('let'), { t: 'let', ok: false, why: 'full' });
  d.say({ t: 'knock', table: t.id }); assert.equal((await d.get('let')).why, 'gone');
  await rows(b);
  a.say({ t: 'table', open: true, code: 'PENA23', key: KEY, format: 'constructed', power: 9, people: 3, free: 1 }); await a.get('table');
  const [again] = await rows(c); assert.deepEqual([again.id, again.format, again.power], [t.id, 'constructed', 0]); await rows(b);
  a.say({ t: 'table', open: false }); assert.deepEqual(await rows(c), [], 'started: off the list'); await rows(b);
  a.say({ t: 'table', open: true, code: 'PENA23', key: KEY, people: 3, free: 1 }); await a.get('table'); const [next] = await rows(c); await rows(b);
  c.say({ t: 'knock', table: next.id }); await a.get('knock'); c.say({ t: 'unknock' }); assert.equal((await a.get('unknock')).from, c.id);
  c.say({ t: 'knock', table: next.id }); await a.get('knock');
  const left = Date.now(); h.ws.terminate();               // (the PC is gone without a word)
  const end = [await c.get('tables'), await c.get('let')]; assert.deepEqual([end[0].list, end[1].why], [[], 'gone']);
  assert.ok(Date.now() - left < 1500, 'at once');
  b.say({ t: 'find', on: false }); await sleep(100); b.link.in.length = 0;
  const h2 = await host(WS, 'PENA23', a.ip); assert.equal((await rows(c)).length, 1, 'the host is back: so is the table'); await b.nothing(100);
  a.link.ws.terminate(); assert.deepEqual(await rows(c), [], 'or the app itself is gone'); h2.ws.close(1000, 'closed');
});

test('a table is only on the list with the key of its room, never for somebody blocked, three for each address', async () => {
  const a = await new App('Ann').on(), b = await new App('Ben').on(), h = await host(WS, 'PENB23', a.ip);
  for (const bad of [{ code: 'PENB23', key: 'x'.repeat(24) }, { code: 'NPEB23', key: KEY }, { code: 'PENB23' }]) { b.say({ t: 'table', open: true, people: 2, free: 1, ...bad }); assert.equal((await b.get('table')).ok, false); }
  a.list({ blocked: [b.code] }); a.say({ t: 'table', open: true, code: 'PENB23', key: KEY, people: 2, free: 1 }); await a.get('table');
  b.say({ t: 'find', on: true }); assert.deepEqual(await rows(b), []);
  const c = await new App('Cat').on(); c.say({ t: 'find', on: true }); const [t] = await rows(c);
  b.say({ t: 'knock', table: t.id }); assert.equal((await b.get('let')).why, 'gone'); await a.nothing(100);
  c.list({ blocked: [a.code] }); assert.deepEqual(await rows(c), [], 'blocked by the one who looks: gone too');
  h.ws.close(1000, 'closed');
  const many = []; for (let i = 0; i < 4; i++) { const x = new App('X' + i); x.ip = '10.7.7.7'; many.push(await x.on()); }
  const r = await host(WS, 'PENC23', '10.7.7.8'), said = [];
  for (const x of many) { x.say({ t: 'table', open: true, code: 'PENC23', key: KEY, people: 2, free: 1 }); said.push((await x.get('table')).ok); }
  assert.deepEqual(said, [true, true, true, false]); for (const x of many) x.off(); r.ws.close(1000, 'closed');
});

test('ten knocks a minute; names strangers read are clean', async () => {
  const a = await new App('visit evil.example.com').on(), b = await new App('F.u.c.k you').on(), h = await table(a, 'PEND23');
  b.say({ t: 'find', on: true }); const [t] = await rows(b); assert.equal(t.name, 'Player');
  for (let i = 0; i < 11; i++) b.say({ t: 'knock', table: t.id });
  assert.equal((await b.get('let')).why, 'slow'); assert.equal((await a.get('knock')).name, 'Player');
  h.ws.close(1000, 'closed');
  assert.deepEqual(['Smiles', '  Jo   Ann ', 'Scunthorpe Joe', 'Dr. Dick', 'You', 'n1gg3r', 'me@mail.com', '555-123-4567', 'Zoë 🐉', '<b>x</b>', 'a‮b', 'Cockatrice', 'x'.repeat(40)].map(cleanName),
    ['Smiles', 'Jo Ann', 'Player', 'Player', 'Player', 'Player', 'Player', 'Player', 'Zoë 🐉', 'bx/b', 'a b', 'Cockatrice', 'x'.repeat(24)]);
});

test('flooding, junk and too many lines', async () => {
  const [a, b] = await friends();
  for (let i = 0; i < 200; i++) a.say({ t: 'state', s: i % 2 ? 'game' : 'online' });
  assert.equal(await a.link.closed(), 1008); await sleep(200); assert.ok(b.link.in.length < 70, 'and the friend got no more than that');
  for (const junk of ['nonsense', '[]', '{"t":5}', 'null']) { const x = await new App('X').on(); x.link.send(junk); assert.equal(await x.link.closed(), 1002, junk); }
  const y = await new App('Y').on(); for (const odd of ['constructor', '__proto__', 'nothing']) y.say({ t: odd }); y.say({ t: 'list', friends: 7, wants: [1, {}], blocked: 'x' }); y.say({ t: 'let', to: {} }); y.say({ t: 'invite', to: [], code: 5 }); assert.equal((await y.get('sent')).ok, false);
  const big = await new App('Big').on(); big.link.send(JSON.stringify({ t: 'list', friends: Array(2000).fill('A'.repeat(22)) })); assert.equal(await big.link.closed(), 1009);
  const all = []; for (let i = 0; i < 17; i++) all.push(await open(WS, '/friends', '10.8.8.8'));
  assert.deepEqual(all.map(x => !!x), [...Array(16).fill(true), false]);
  assert.ok(await open(WS, '/host', '10.8.8.8'), 'a game still opens from there');
  let n = 0; for (let i = 0; i < 40; i++) { const x = await open(WS, '/friends', '10.8.8.9'); if (x) { n++; x.ws.terminate(); await sleep(5); } }
  assert.equal(n, 30, 'new lines a minute');
  assert.equal((await fetch(HTTP + '/friends')).status, 400, 'so an app can tell this relay from an older one (404)');
});

test('full lists sleep and wake: 200 friends, 200 blocked; nobody is told anything twice', async () => {
  const [a, b] = await friends(), id = i => ('F' + i).padEnd(22, 'x'), code = i => 'B' + String(i).padStart(3, '2').replace(/[01]/g, 'Q').padEnd(11, 'Z');
  a.list({ friends: [b.id, ...Array.from({ length: 220 }, (_, i) => id(i))], blocked: Array.from({ length: 220 }, (_, i) => code(i)), wants: [] });
  const h = await table(a, 'SLPF23'), c = await new App('Cat').on(); c.say({ t: 'find', on: true }); const [t] = await rows(c);
  await sleep(500); const was = (await state()).born; await sleep(14000); const now = await state();
  assert.notEqual(was, now.born, 'taken out of memory and built again'); assert.ok(now.people >= 3);
  await a.nothing(0); await b.nothing(0); await c.nothing(0);
  a.link.send('P'); assert.equal(await a.link.next(), 'P');
  a.say({ t: 'state', s: 'game' }); assert.equal((await b.get('on')).s, 'game');
  c.say({ t: 'knock', table: t.id }); assert.equal((await a.get('knock')).name, 'Cat');
  a.off(); assert.equal((await b.get('off')).id, a.id); assert.equal((await c.get('tables')).list.length, 0);
  h.ws.close(1000, 'closed');
});

test('the same person twice: the newer line counts', async () => {
  const [a, b] = await friends(), old = a.link;
  await a.on(); assert.equal(await old.closed(), 4000); assert.equal((await a.get('on')).id, b.id); assert.equal((await b.get('on')).id, a.id); await b.nothing(200);
  await fetch(HTTP + '/test/abort').catch(() => {}); assert.ok(await a.link.closed());
  await a.on(); await b.on(); assert.equal((await a.get('on')).id, b.id, 'after a restart the apps say it all again');
});
