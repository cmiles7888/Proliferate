// "Open in Proliferate" on a friend's page, the join screen it opens in the app, and its switch in Settings.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/joinlink.browser.mjs [case ...]      SHOTS=<folder> keeps pictures
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, root, ORIGIN } from './fake.mjs';
const WEB = path.join(root, 'bridge/web'), only = process.argv.slice(2), SHOTS = process.env.SHOTS, CODE = 'K7QP4M';
let passed = 0, failed = 0;
const eq = (name, got, want) => { if (JSON.stringify(got) === JSON.stringify(want)) { passed++; return; } failed++; console.log(`FAIL ${name}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`); };
const shot = (p, n) => SHOTS && p.screenshot({ path: path.join(SHOTS, n + '.png') });
const cases = {};

/** The friend's page: at = '/CODE' (from the relay) or '/r/CODE' (from the host's PC). */
async function page(b, at, { phone = false, w = 1280, h = 860 } = {}) {
  const { ctx, page: p, close } = await b.open(fakeServer(), { web: WEB, phone }), joins = [];
  await ctx.route(/:\d+(\/r)?\/[A-Za-z0-9<>%"']{6,}$/, r => r.fulfill({ body: fs.readFileSync(path.join(WEB, 'app/join.html')), contentType: 'text/html' }));
  await ctx.routeWebSocket(/\/(r|g)\/[A-Z0-9]{6}$/, ws => { joins.push(ws.url()); ws.onMessage(() => ws.send(JSON.stringify({ type: 'lobby', room: CODE, host: 'Hana', you: 'g1', name: 'Gus', key: 'KEY', protocol: 1, app: '', chat: [], seats: [{ seat: 1, kind: 'host', name: 'Hana', ready: true }, { seat: 2, kind: 'friend', name: 'Gus', you: true, connected: true }] }))); });
  await p.setViewportSize({ width: w, height: h });
  await p.goto(ORIGIN + at); await sleep(300);
  return { p, joins, close, sees: s => p.locator(s).isVisible() };
}
const wide = p => p.evaluate(() => document.scrollingElement.scrollWidth > innerWidth);

cases['the button'] = async b => {
  const { p, joins, close, sees } = await page(b, '/' + CODE.toLowerCase());
  eq('it is there, quiet, beside the way in the browser', [await sees('#ownAppOpen'), await sees('#ownAppCopy'), await sees('#go'), await p.locator('#ownAppOpen').getAttribute('class'), await sees('#ownAppNo')], [true, true, true, 'btn sm', false]);
  await shot(p, 'friend page');
  const at = p.url();
  await p.click('#ownAppOpen');
  eq('only the code goes to the app', await p.locator('#ownAppFrame').getAttribute('src'), 'proliferate://join/' + CODE);
  await sleep(2900);
  eq('nobody there: the page stays, and says what now', [p.url(), await sees('#ownAppNo'), await sees('#go'), await wide(p)], [at, true, true, false]);
  await shot(p, 'friend page without the app');
  await p.click('#ownAppOpen'); eq('again: the same frame', await p.locator('iframe').count(), 1);
  eq('nothing joined by itself', joins, []);
  await p.fill('#name', 'Gus'); await p.click('#go'); await p.waitForSelector('#seats .ol-row');
  eq('the browser way goes on; the app is not offered to somebody who sits here', [joins.length, await sees('#ownApp'), await sees('#ownAppNo')], [1, false, false]);
  await close();
};
cases['the app came'] = async b => {
  const { p, close, sees } = await page(b, '/' + CODE);
  await p.click('#ownAppOpen'); await p.evaluate(() => dispatchEvent(new Event('blur'))); await sleep(2900);
  eq('nothing to say then', await sees('#ownAppNo'), false);
  await close();
};
cases['where it is not'] = async b => {
  let x = await page(b, '/r/' + CODE); eq('at home the address is needed: only the copied link', [await x.sees('#ownAppOpen'), await x.sees('#ownAppCopy')], [false, true]); await shot(x.p, 'friend page at home'); await x.close();
  x = await page(b, '/' + CODE, { phone: true, w: 390, h: 800 }); eq('a small window that is a computer: it fits', await wide(x.p), false); await shot(x.p, 'friend page narrow'); await x.close();
  x = await page(b, '/K7QP4M%3Cb%3E'); eq('an address without a code: no button', [await x.sees('#ownAppOpen'), await x.sees('#ownAppCopy')], [false, false]); await x.close();
};

/** A server with online play (settings = what /api/online/link says). */
function appServer(link = { ok: true, state: 'here' }) {
  const s = fakeServer(), orig = s.answer; s.link = link; s.asked = [];
  s.answer = r => {
    const at = new URL(r.request().url()).pathname, body = r.request().postData();
    if (at === '/api/online/link') { if (body) { s.asked.push(JSON.parse(body).on); s.link = s.turn ? s.turn(JSON.parse(body).on) : { ok: true, state: JSON.parse(body).on ? 'here' : 'none' }; } return r.fulfill({ json: s.link }); }
    const j = { '/api/status': { ready: true, status: 'idle', done: 0, total: 0, platform: 'desktop', os: 'windows', online: true }, '/api/online/info': { ok: true, relayDefault: 'wss://relay.example.org', relayConfigured: true, lanPort: 7780, addresses: [], ready: true, hosting: !!s.hosting, appVersion: '0.3.6' }, '/api/online/discover': { ok: true, games: [] } }[at];
    return j ? r.fulfill({ json: j }) : orig(r);
  };
  return s;
}
cases['the app: join screen'] = async b => {
  const { ctx, page: p, close } = await b.open(appServer(), { web: WEB, hash: '#/online?join=' + CODE }), joins = [];
  await ctx.routeWebSocket(/\/g\//, ws => { joins.push(ws.url()); });
  await p.waitForSelector('#olJCode');
  eq('Join is open with the code in it', [await p.locator('[data-tab="join"]').getAttribute('aria-selected'), await p.locator('#olJCode').inputValue()], ['true', CODE]);
  await shot(p, 'app join screen');
  await sleep(1200); eq('and waits for the person', joins, []);
  await p.click('#olJoin'); await sleep(500);
  eq('Join: that room, at our relay', [joins, await p.evaluate(() => location.hash)], [['wss://relay.example.org/g/' + CODE], '#/online']);
  await close();
};
cases['the app: odd codes'] = async b => {
  for (const odd of ['"><img src=x onerror=window.hit=1>', '<script>window.hit=1</script>', 'x'.repeat(5000)]) {
    const { page: p, close } = await b.open(appServer(), { web: WEB, hash: '#/online?join=' + encodeURIComponent(odd) });
    await p.waitForSelector('#olJCode'); eq('text in a box, no more', [await p.locator('#olJCode').inputValue() === odd.slice(0, 200), await p.evaluate(() => !!window.hit)], [true, false]);
    await close();
  }
};
cases['the app: Settings'] = async b => {
  const s = appServer(), { page: p, close } = await b.open(s, { web: WEB, hash: '#/settings' }), on = () => p.locator('#joinLinksOn').isChecked();
  await p.waitForSelector('#joinLinksOn', { state: 'attached' }); await p.locator('#joinLinks').scrollIntoViewIfNeeded(); await shot(p, 'app settings');
  eq('on', await on(), true);
  await p.locator('#joinLinks .switch').click(); await sleep(300); eq('off', [await on(), s.asked], [false, [false]]);
  await p.locator('#joinLinks .switch').click(); await sleep(300); eq('on again', [await on(), s.asked], [true, [false, true]]);
  s.turn = () => ({ ok: true, state: 'here' }); await p.locator('#joinLinks .switch').click(); await sleep(300); eq('Windows refused: it shows what is true', await on(), true);
  await close();
  for (const [state, sees, able] of [['copy', true, true], ['other', true, false], ['', false, false]]) {
    const x = await b.open(appServer({ ok: true, state }), { web: WEB, hash: '#/settings' }); await sleep(300);
    eq(`state "${state}"`, [await x.page.locator('#joinLinks').isVisible(), sees && await x.page.locator('#joinLinksOn').isEnabled()], [sees, able]); await x.close();
  }
};

const b = await browser();
for (const [name, run] of Object.entries(cases)) if (!only.length || only.includes(name)) try { await run(b); } catch (e) { failed++; console.log(`FAIL ${name} stopped: ${String(e.message || e).slice(0, 400)}`); }
eq('no page error', b.errors, []);
await b.close();
console.log(`${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
