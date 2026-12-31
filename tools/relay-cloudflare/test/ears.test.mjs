// Who only listens for open tables (src/ears.js). Run: npm test. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { after, before, test } from 'node:test';
import { KEY, host, open, sleep } from './client.mjs';
import { apps } from './app.mjs';
import { ready, start } from './serve.mjs';

const PORT = 27931, HOST = '127.0.0.1:' + PORT, HTTP = 'http://' + HOST, WS = 'ws://' + HOST;
let mf;
const state = async () => (await fetch(HTTP + '/test/state')).json();
before(async () => { mf = start({ port: PORT, header: 'X-Forwarded-For', probe: true }); await ready(mf, PORT); });
after(() => mf.dispose());
const App = apps(HOST, '10.7.');
const ear = ip => open(WS, '/opentables', ip);
const list = async (l, ms = 7000) => { const m = await l.next(ms); assert.ok(m, 'hears the tables'); const j = JSON.parse(m); assert.equal(j.t, 'tables'); return j.list; };
const silent = async (l, ms) => { await sleep(ms); assert.deepEqual(l.in, []); };
async function table(a, code, more = {}) {
  const h = await host(WS, code, a.ip);
  a.say({ t: 'table', open: true, code, key: KEY, format: 'commander', power: 2, bracket: 4, people: 4, free: 2, v: 1, ...more });
  assert.equal((await a.get('table')).ok, true);
  return h;
}

test('hears open tables without saying who it is; no code of a room or a person in it; the relay keeps nothing about it', async () => {
  const stored = await (await fetch(HTTP + '/test/storage')).text(), before = await state(), l = await ear('10.8.0.1');
  await silent(l, 300);
  const now = await state(); assert.deepEqual([now.conns, now.people], [before.conns, before.people], 'no line, no person');
  assert.equal(await (await fetch(HTTP + '/test/storage')).text(), stored, 'nothing is stored');
  const a = await new App('Smiles').on(), h = await table(a, 'EARAAA');
  const [t, ...rest] = await list(l); assert.equal(rest.length, 0);
  const by = createHash('sha256').update(t.id + '\n' + a.code).digest('hex').slice(0, 8);
  assert.deepEqual(t, { id: t.id, name: 'Smiles', format: 'commander', power: 2, bracket: 4, people: 4, free: 2, v: 1, by });
  assert.ok(!JSON.stringify(t).includes(a.code) && !JSON.stringify(t).includes(a.id) && !JSON.stringify(t).includes('EARAAA'));
  // who comes later gets the list at once; a seat less is told; full = gone
  const l2 = await ear('10.8.0.2'); assert.equal((await list(l2, 1000)).length, 1);
  a.say({ t: 'table', open: true, code: 'EARAAA', key: KEY, format: 'commander', power: 2, bracket: 4, people: 4, free: 1, v: 1 }); await a.get('table');
  assert.equal((await list(l))[0].free, 1); await list(l2);
  a.say({ t: 'table', open: true, code: 'EARAAA', key: KEY, format: 'commander', power: 2, bracket: 4, people: 4, free: 0, v: 1 });
  assert.deepEqual(await list(l), []);
  l.ws.close(); l2.ws.close(); h.ws.close(1000, 'closed'); a.off();
});

test('a host who opens and closes a table all the time: listeners hear it once in five seconds at most', async () => {
  const l = await ear('10.8.1.1'), a = await new App('Flip').on(), h = await table(a, 'EARBBB');
  for (let i = 0; i < 10; i++) { a.say({ t: 'table', open: false }); a.say({ t: 'table', open: true, code: 'EARBBB', key: KEY, format: 'commander', bracket: 2, people: 4, free: 3 }); await sleep(350); }
  await sleep(6000);
  assert.ok(l.in.length >= 1 && l.in.length <= 2, 'messages: ' + l.in.length);
  l.ws.close(); h.ws.close(1000, 'closed'); a.off();
});

test('it survives sleep, "P" is answered, anything else ends it, and one address has sixteen', async () => {
  const l = await ear('10.8.2.1'); l.send('P'); assert.equal(await l.next(2000), 'P');
  l.send('{"t":"find","on":true}'); for (let i = 0; i < 20 && l.ws.readyState < 2; i++) await sleep(100); assert.ok(l.ws.readyState >= 2, 'closed');
  const all = []; for (let i = 0; i < 16; i++) all.push(await ear('10.8.2.2'));
  assert.ok(all.every(Boolean)); assert.equal(await ear('10.8.2.2'), null); const other = await ear('10.8.2.3'); assert.ok(other);
  assert.equal((await fetch(HTTP + '/opentables')).status, 400, 'no WebSocket: refused at the door, no request to the object');
  const born = (await state()).born; await sleep(32000);   // (the other tests' rooms are waited for first)
  other.in.length = 0;
  const a = await new App('Late').on(), h = await table(a, 'EARCCC');
  assert.notEqual((await state()).born, born, 'the object slept although seventeen were listening');
  assert.equal((await list(other)).length, 1);
  for (const x of [...all, other]) x.ws.close(); h.ws.close(1000, 'closed'); a.off();
});

test('switched off, or full: refused, and friends and rooms go on', async () => {
  const m = start({ port: PORT + 1, header: 'X-Forwarded-For', probe: true, more: { LISTENERS: '1' } }); await ready(m, PORT + 1);
  const at = 'ws://127.0.0.1:' + (PORT + 1), one = await open(at, '/opentables', '10.9.0.1');
  assert.ok(one); assert.equal(await open(at, '/opentables', '10.9.0.2'), null); assert.ok(await open(at, '/friends', '10.9.0.2'));
  await m.dispose();
});
