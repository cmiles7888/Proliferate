// A room that is gone: who asks "?why" is told so, and a page left open that asks for it again and again keeps nobody out (fb-0587).
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { host, open, sleep } from './client.mjs';
import { ready, start } from './serve.mjs';

const PORT = 27930, WS = 'ws://127.0.0.1:' + PORT;
let mf;
before(async () => { mf = start({ port: PORT, header: 'X-Forwarded-For', probe: true, more: { START_MS: '1' } }); await ready(mf, PORT); });
after(() => mf.dispose());

test('?why: over, gone or none; without it as before', async () => {
  const why = async (code, ip) => { const l = await open(WS, `/g/${code}?why`, ip); await l.closed(2000); return [l.code, l.reason]; };
  const h = await host(WS, 'DED234', '10.1.0.1'), g = await open(WS, '/g/DED234?why', '10.1.0.2');
  assert.equal(await h.next(), 'O1', 'an open room: in as ever'); g.send('x'); assert.equal(await h.next(), 'M1:x');
  h.ws.close(1000, 'closed'); await g.closed(1000); await sleep(150);
  assert.deepEqual(await why('DED234', '10.1.0.2'), [4004, 'over']);
  assert.deepEqual(await why('NOPE23', '10.1.0.2'), [4004, 'none']);
  assert.equal(await open(WS, '/g/DED234', '10.1.0.2'), null, 'an older page: refused');
  const lost = await host(WS, 'DED235', '10.1.0.1'); lost.ws.terminate(); await sleep(200);
  assert.equal(await open(WS, '/g/DED235?why', '10.1.0.2'), null, 'its host may be back in a moment: only not now');
  await fetch(`http://127.0.0.1:${PORT}/test/age?code=DED235&ms=999999`); await fetch(`http://127.0.0.1:${PORT}/test/alarm`);
  assert.deepEqual(await why('DED235', '10.1.0.2'), [4004, 'gone']);
  assert.ok(await host(WS, 'DED235', '10.1.0.1'), 'and the host can still come back with it');
  assert.ok(await open(WS, '/g/DED235?why', '10.1.0.2'));
});

test('one old code again and again is no guessing: the same home still gets into a new room; twenty different ones are', async () => {
  for (let i = 0; i < 40; i++) assert.equal(await open(WS, '/g/OLD234', '10.1.1.1'), null);
  const h = await host(WS, 'NEW234', '10.1.1.1'); assert.ok(await open(WS, '/g/NEW234', '10.1.1.1'), 'in');
  for (let i = 0; i < 25; i++) await open(WS, '/g/GS' + String(1000 + i), '10.1.1.2');
  assert.equal(await open(WS, '/g/NEW234', '10.1.1.2'), null, 'who tries codes waits');
  h.ws.close();
});
