// fb-0548: a low window (13 inch laptop, Windows at 125 or 150 %): with a notice in the side menu the whole page grew taller than the window,
// so the end of every page stayed out of reach. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/lowwindow.browser.mjs      WEB=<another copy's bridge/web>   SHOTS=<folder> keeps the pictures
import path from 'node:path';
import { browser, fakeServer, sleep, go, root } from './fake.mjs';
const WEB = process.env.WEB || path.join(root, 'bridge/web'), SHOTS = process.env.SHOTS;
let passed = 0, failed = 0;
const ok = (name, yes, got) => { if (yes) passed++; else { failed++; console.log(`FAIL ${name}: ${JSON.stringify(got)}`); } };
const DECK = 'Commander\n1 Arna Kennerud, Skycaptain\nDeck\n99 Island';
const b = await browser();
for (const [w, h, text] of [[1279, 650, '100'], [1279, 560, '100'], [1280, 696, '100'], [1536, 740, '100'], [1366, 700, '130'], [1920, 1080, '100'], [400, 860, '100']]) for (const notice of [false, true]) for (const store of [false, true]) {
  const phone = w < 500; if (store && (w !== 1279 || !notice)) continue;
  const srv = fakeServer({ decks: Object.fromEntries(['One', 'Two', 'Three', 'Four', 'Five', 'Six', 'Seven'].map(n => [n + '.txt', DECK])) }), base = srv.answer;
  srv.answer = r => new URL(r.request().url()).pathname === '/api/update/status'
    ? r.fulfill({ json: { ok: true, version: '0.3.6', channel: 'stable', configured: true, app: { state: 'upToDate' }, cards: notice ? { pendingRestart: true, pendingCommit: 'abc', pendingNewCards: 12 } : {} } }).catch(() => {}) : base(r);
  const { page: p, close } = await b.open(srv, { web: WEB, phone, state: { 'app.settings': JSON.stringify({ textSize: text }) } });
  await p.setViewportSize({ width: w, height: h });
  if (store) await p.evaluate(() => document.documentElement.classList.add('store-copy'));
  if (notice && !phone) await p.waitForSelector('.upd-chip', { state: 'attached', timeout: 15000 });
  for (const page of ['home', 'decks', 'about']) {
    await go(p, '#/' + page, 900);
    const at = `${w}x${h}, text ${text} %${notice ? ', notice' : ''}${store ? ', Store copy' : ''}, ${page}: `;
    const got = await p.evaluate(async () => {
      const m = document.querySelector('#main'), nav = document.querySelector('.nav'), wait = ms => new Promise(r => setTimeout(r, ms));
      m.style.scrollBehavior = 'auto'; m.scrollTop = 1e6; await wait(150);
      const v = m.querySelector('.view'), last = Math.max(...[...v.querySelectorAll('*')].filter(e => e.offsetHeight && !e.children.length && e.textContent.trim() && !e.closest('.sr-only')).map(e => e.getBoundingClientRect().bottom));
      const mainEnd = Math.round(m.getBoundingClientRect().bottom), foot = nav.querySelector('.nav-foot'); let menu = 0;
      if (foot && foot.offsetHeight) { nav.style.scrollBehavior = 'auto'; nav.scrollTop = 1e6; await wait(50); menu = Math.round(foot.getBoundingClientRect().bottom); nav.scrollTop = 0; }
      return { mainEnd, last: Math.round(last), menu, window: innerHeight, sideways: nav.scrollWidth > nav.clientWidth };
    });
    ok(at + 'the page ends with the window', got.mainEnd <= got.window + 1, got);
    ok(at + 'its last line can be read', got.last <= got.window + 1, got);
    ok(at + 'the end of the side menu can be reached', got.menu <= got.window + 1 && (phone || !got.sideways), got);
    if (SHOTS && page === 'home' && !store) await p.screenshot({ path: path.join(SHOTS, `low-${w}x${h}-${text}${notice ? '-notice' : ''}.png`) });
  }
  // fb-0620: with a notice in the side menu "Start game" stood under the edge of the window
  if (!phone) {
    await go(p, '#/play', 900);
    const start = await p.evaluate(() => { const e = [...document.querySelectorAll('#main button')].find(x => /^start game/i.test(x.innerText.trim()) && x.offsetParent), r = e?.getBoundingClientRect(); return r && { top: Math.round(r.top), bottom: Math.round(r.bottom), window: innerHeight }; });
    ok(`${w}x${h}, text ${text} %${notice ? ', notice' : ''}${store ? ', Store copy' : ''}: Start game is in the window`, start && start.top >= 0 && start.bottom <= start.window, start);
  }
  await close();
}
ok('no page errors', !b.errors.length, b.errors);
await b.close();
console.log(failed ? `${failed} FAILED, ${passed} passed` : `ALL ${passed} PASSED`); process.exit(failed ? 1 : 0);
