// fb-0587: a friend at the table, and the room is gone: the page learns it from the relay (4004), says so, and doesn't ask for ever. No Java.
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.      node bridge/test/web/browser/deadroom.browser.mjs
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, root, ORIGIN } from './fake.mjs';
let failed = 0, passed = 0;
const eq = (n, a, b) => { if (JSON.stringify(a) === JSON.stringify(b)) passed++; else { failed++; console.log(`FAIL ${n}\n  got  ${JSON.stringify(a)}\n  want ${JSON.stringify(b)}`); } };
const PLAY = [].concat(JSON.parse(fs.readFileSync(path.join(root, 'bridge/web/app/table/fixtures/bigboard.json'), 'utf8'))).filter(m => m.type === 'decision').pop();
const b = await browser();
for (const why of ['over', 'gone', 'none']) {
  const { page: p, close } = await b.open(fakeServer(), { web: path.join(root, 'bridge/web') }); let tries = 0, dead = '', live = null; const urls = [];
  await p.routeWebSocket(/\/g\/K7QP4M/, ws => { tries++; urls.push(ws.url()); if (dead) { ws.close({ code: 4004, reason: dead }); return; } live = ws;
    ws.onMessage(x => { if (JSON.parse(x).type === 'join') { ws.send(JSON.stringify({ type: 'welcome', name: 'You', seat: 1, token: 'T', people: [{ seat: 1, name: 'You' }, { seat: 2, name: 'Ben' }] })); setTimeout(() => ws.send(JSON.stringify(PLAY)), 50); } }); });
  await p.goto(`${ORIGIN}/app/table/standalone.html?ws=${encodeURIComponent(ORIGIN.replace('http', 'ws') + '/g/K7QP4M')}`); await p.waitForSelector('.tw-hand > .tw-card'); await sleep(800);
  eq('asked why', urls[0].endsWith('/g/K7QP4M?why'), true);
  dead = why; tries = 0; await live.close({ code: 1001, reason: 'room closed by its host' }); await sleep(8000);
  const s = await p.evaluate(() => ({ end: document.querySelector('.tw-ended p')?.textContent || '', away: document.querySelector('.tw-hostaway')?.textContent.slice(0, 30) || '' }));
  eq(why, { ...s, tries }, why === 'over' ? { end: 'Your host has closed this game room. If you want to play on, ask your host to open a new room and send you its link.', away: '', tries: 1 } : { end: '', away: "Your host's PC doesn't answer.", tries: 1 });
  if (why === 'gone') { dead = ''; await sleep(9500); eq('the host came back: at the table again by itself', [tries, await p.evaluate(() => !document.querySelector('.tw-hostaway') && !document.querySelector('.tw-offline'))], [2, true]); }
  await close();
}
await b.close?.(); console.log(`deadroom ${passed} passed, ${failed} failed`); process.exit(failed ? 1 : 0);
