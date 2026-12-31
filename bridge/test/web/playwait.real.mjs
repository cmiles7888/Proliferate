// A game against the AI while my table is open, with two real apps (Hana hosts, Ben asks) and a relay on this computer.
//   node bridge/test/web/playwait.real.mjs [round|over]      needs OUT, RUN (a folder with Forge's res), CP (classes), DECKS (hana.dck, ben.dck), about 6 GB of free memory
// round = Ben asks and gives up, is told not now, asks again, "Start with Ben".   over = he asks when the AI game is over already.
// It ends only the programs it started. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { createRequire } from 'node:module'; import fs from 'node:fs'; import path from 'node:path'; import os from 'node:os'; import { spawn } from 'node:child_process'; import { fileURLToPath } from 'node:url';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const { chromium } = createRequire(process.env.PLAYWRIGHT || 'E:/Proliferate/site/package.json')('playwright');
const { OUT, RUN, CP, DECKS, JAVA = 'java' } = process.env, HP = 28841, BP = 28851, RELAY = 27890, sleep = ms => new Promise(r => setTimeout(r, ms));
const T0 = Date.now(), say = (...a) => console.log(String(Math.round((Date.now() - T0) / 1000)).padStart(4) + 's', ...a.map(x => typeof x === 'string' ? x : JSON.stringify(x)));
let ok = 0, bad = 0; const is = (n, y, got) => { y ? ok++ : bad++; say(y ? 'ok  ' : 'FAIL', n, got === undefined ? '' : got); return y; };
const until = async (f, ms = 30000, step = 250) => { for (const t = Date.now(); Date.now() - t < ms;) { const x = await Promise.resolve().then(f).catch(() => null); if (x) return x; await sleep(step); } return null; };
const get = (p, at) => fetch(`http://127.0.0.1:${p}${at}`).then(r => r.json()), free = () => Math.round(os.freemem() / 1048576), errs = [], mine = new Set();
for (const d of ['shots', 'logs']) fs.mkdirSync(path.join(OUT, d), { recursive: true });
const mb = +(process.env.MINFREE || 6000); if (free() < mb) { say('only', free(), 'MB free'); process.exit(3); }
for (const p of [HP, BP, RELAY]) if (await fetch(`http://127.0.0.1:${p}/`).then(() => 1, () => 0)) { say('port', p, 'is somebody else\'s'); process.exit(3); }
function run(cmd, args, o, log) { const f = fs.openSync(path.join(OUT, 'logs', log), 'a'), p = spawn(cmd, args, { ...o, stdio: ['ignore', f, f], windowsHide: true }); mine.add(p); p.on('exit', () => mine.delete(p)); return p; }
const gone = p => new Promise(r => { if (p.exitCode !== null || p.signalCode) return r(); p.on('exit', r); setTimeout(r, 30000); });
async function app(who, port) {
  const D = path.join(OUT, who); for (const d of ['tmp', 'docs', 'profile', 'local', 'roaming', 'decks', 'results']) fs.mkdirSync(path.join(D, d), { recursive: true });
  fs.copyFileSync(path.join(DECKS, who + '.dck'), path.join(D, 'decks', who + '.dck'));
  const env = { ...process.env, PROLIFERATE_DATA_DIR: D, PROLIFERATE_DOCS_DIR: D + '/docs', PROLIFERATE_PROFILE_DIR: D + '/profile', LOCALAPPDATA: D + '/local', APPDATA: D + '/roaming', PROLIFERATE_NO_AUTO_UPDATE: '1', PROLIFERATE_QUIET: '1', PROLIFERATE_NO_WINDOW: '1', TMP: D + '/tmp', TEMP: D + '/tmp' };
  run(JAVA, ['-Xmx900m', '-Dproliferate.online=on', '-Dio.netty.tryReflectionSetAccessible=true', '-Djava.awt.headless=true', '-Dfile.encoding=UTF-8', '-Djava.io.tmpdir=' + D + '/tmp', '-Dproliferate.data=' + D, '-Dproliferate.root=' + D, '-cp', CP, 'mtgar.bridge.TesterServer', '--port', port, '--ws-port', port + 1, '--online-port', port + 2, '--online-bind', '127.0.0.1',
    '--relay', 'ws://127.0.0.1:' + RELAY, '--page', path.join(root, 'bridge/web/tester.html'), '--app', 'true', '--my-decks', D + '/decks', '--results', D + '/results', '--prefs', D + '/prefs.json', '--records', D + '/records.json', '--idle-exit-seconds', '900', '--quiet', 'true'].map(String), { cwd: RUN, env }, who + '.log');
  if (!await until(async () => (await get(port, '/api/game/status')).ready, 150000, 500)) throw new Error(who + "'s app didn't start"); say(who, 'is there, free MB', free());
}
let b;
async function page(name, port) {
  const c = await b.newContext({ viewport: { width: 1366, height: 768 } }), low = name.toLowerCase();
  await c.addInitScript(o => { const k = { 'stackwise.sessions': '5', 'app.tourSeen': '1', 'app.whatsNewSeen': '99', 'app.walkthrough': '{"off":true,"watched":true,"shown":9}', 'app.audio': '{"muted":true}', ...o }; for (const x in k) if (!localStorage.getItem(x)) localStorage.setItem(x, k[x]); }, { 'app.online': JSON.stringify({ name, deck: `file:${low}.dck`, findPeople: 2, people: 2, findPost: false }) });
  await c.route(u => !/^(127\.0\.0\.1|localhost)$/.test(u.hostname), r => r.abort());
  const p = await c.newPage(); p.on('pageerror', e => errs.push(name + ': ' + e.message)); await p.goto(`http://127.0.0.1:${port}/app/#/online`); await sleep(1500);
  for (let i = 0; i < 3 && await p.locator('dialog[open]').count(); i++) { await p.keyboard.press('Escape'); await sleep(400); } return p;
}
const text = p => p.evaluate(() => { const e = document.querySelector('.tw-wait'); return e ? e.innerText.replace(/\s+/g, ' ').trim() : ''; }), reads = (p, re, ms = 15000) => until(async () => { const t = await text(p); return re.test(t) && t; }, ms);
const shot = (p, n) => p.screenshot({ path: path.join(OUT, 'shots', n + '.png') }).catch(() => {}), act = (p, a) => p.locator(`[data-act="${a}"]:visible`).first();
const wait = (p, a) => p.locator(`.tw-wait [data-wait="${a}"]`).click(), ask = async p => { await act(p, 'knock').click({ timeout: 20000 }); await sleep(500); const w = act(p, 'askAnyway'); if (await w.count()) await w.click(); };
/** Hana hosts for two and plays the AI meanwhile. */
async function host() {
  const h = await page('Hana', HP), two = h.locator('[data-fpeople="2"]'); if (await two.count()) await two.first().click(); await act(h, 'hostIt').click(); await act(h, 'ownPlay').waitFor({ timeout: 30000 }); await until(async () => (await get(HP, '/api/online/lobby')).online?.status === 'ready'); await sleep(800); await shot(h, 'waiting-page');
  await act(h, 'ownPlay').click(); await h.waitForSelector('.tw-modal:not([hidden]) .tw-dlg, .tw-hand .tw-card', { timeout: 90000 }); is('the AI game is on, the table is open', await reads(h, /^Your table is open\. Nobody has asked yet\.$/)); is('the server has both', (await get(HP, '/api/online/lobby')).open && !(await get(HP, '/api/online/lobby')).started); await shot(h, 'line-open'); return h;
}
async function together(h, g) {
  await h.evaluate(() => { window.__said = new Set(); new MutationObserver(() => { for (const e of document.querySelectorAll('.tw-over:not([hidden]), .tw-gone:not([hidden]), .toast')) window.__said.add(e.innerText.replace(/\s+/g, ' ').slice(0, 120)); }).observe(document.body, { subtree: true, childList: true, attributes: true }); });
  await wait(h, 'let'); is('Ben has a seat', await reads(h, /^Ben has a seat/)); await shot(h, 'line-seat'); const r = g.locator('#olReady:visible, button:has-text("I\'m ready"):visible').first(); await r.waitFor({ timeout: 25000 }).catch(() => {}); await sleep(1500);
  if (await r.count() && /ready/i.test(await r.innerText()) && !(await get(HP, '/api/online/lobby')).seats.find(s => s.kind === 'friend')?.ready) await r.click();
  is('it counts', await reads(h, /^Ben is ready\. Your game starts in [1-5]/)); await shot(h, 'line-counts'); const t = Date.now();
  is('the table\'s game runs', await until(async () => (await get(HP, '/api/online/lobby')).started, 20000)); say('ms after the count was seen', Date.now() - t);
  for (const p of [h, g]) await p.waitForSelector('.tw-table .tw-otab, .tw-table .tw-opp, .tw-table .tw-seat, .tw-hand', { state: 'attached', timeout: 60000 });
  is('each is asked or has a hand', await until(async () => { let n = 0; for (const p of [h, g]) { const d = p.locator('.tw-modal:not([hidden]) button.tw-primary, .tw-modal:not([hidden]) footer button').last(); if (await p.locator('.tw-hand .tw-card').count()) n++; else if (await d.count()) await d.click({ timeout: 2000 }).catch(() => {}); } return n === 2; }, 60000, 700)); await sleep(3000); const cmd = p => p.evaluate(() => [...document.querySelectorAll('.tw-table [aria-label], .tw-table img[alt]')].map(e => e.getAttribute('aria-label') || e.alt).join(' ') + document.querySelector('.tw-table').innerText);
  const [x, y] = [await cmd(h), await cmd(g)], both = (process.env.COMMANDERS || '').split('|'); is('both sit in it with their own decks', both.every(n => x.includes(n) && y.includes(n)), both); is('Hana sees Ben, Ben sees Hana', /Ben/.test(x) && /Hana/.test(y)); is('no line in the friends game', !await text(h) && !await text(g));
  is('no word of the old game\'s end', !(await h.evaluate(() => [...window.__said])).some(s => /ended|new game was started/i.test(s)), await h.evaluate(() => [...window.__said])); await shot(h, 'together-hana'); await shot(g, 'together-ben');
  const rec = fs.existsSync(path.join(OUT, 'hana/records.json')) ? fs.readFileSync(path.join(OUT, 'hana/records.json'), 'utf8') : ''; say('records', rec.length, 'bytes', rec.slice(0, 300));
}
const cases = {
  async round() {
    const h = await host(), g = await page('Ben', BP); await ask(g); is('Ben asks: the line says it', await reads(h, /^Ben wants to join .*Start with Ben Not now$/), await text(h)); await shot(h, 'line-asks');
    await act(g, 'unknock').click(); is('he gives up: nobody asks any more', await reads(h, /^Your table is open/)); await sleep(1500); await ask(g); await reads(h, /^Ben wants/); await wait(h, 'no'); is('Not now', await reads(h, /^Your table is open/)); await sleep(2500); say('Ben reads', (await g.locator('#main').innerText()).replace(/\s+/g, ' ').slice(0, 300)); await shot(g, 'ben-not-now');
    const again = await until(async () => { const k = act(g, 'knock'); return await k.count() && await k.isEnabled(); }, 90000, 1000); if (!is('Ben can ask again', again)) return; await ask(g); if (!is('and does', await reads(h, /^Ben wants/, 90000))) { say('Ben reads', (await g.locator('#main').innerText()).replace(/\s+/g, ' ').slice(0, 300)); return; } await together(h, g);
  },
  async over() {
    const h = await host(), g = await page('Ben', BP); await h.evaluate(() => { document.querySelector('.tw-b-concede')?.click(); document.querySelector('.tw-ask .tw-ask-yes')?.click(); }); is('the AI game is over', await until(async () => await h.locator('.tw-over:not([hidden])').count(), 60000));
    await ask(g); is('on the result screen too', await reads(h, /^Ben wants to join (?!.*Starting ends)/), await text(h)); await shot(h, 'over-asks'); await together(h, g);
  },
};
const names = process.argv.slice(2).filter(n => cases[n]), rel = run(process.execPath, ['test/serve.mjs', '--port', RELAY, '--rooms-per-ip', 20].map(String), { cwd: path.join(root, 'tools/relay-cloudflare') }, 'relay.log'); await until(() => fetch(`http://127.0.0.1:${RELAY}/`).then(() => 1));
for (const n of names.length ? names : ['round', 'over']) { say('==', n); try { await app('hana', HP); await app('ben', BP); b = await chromium.launch({ channel: process.env.CHANNEL || 'chrome', headless: true, args: ['--mute-audio', '--disable-gpu'] }); await cases[n](); } catch (e) { bad++; say('STOPPED', String(e.stack).slice(0, 500)); for (const c of b?.contexts() || []) for (const p of c.pages()) await shot(p, n + '-stop-' + new URL(p.url()).port); }
  await b?.close().catch(() => {}); b = null; for (const p of [...mine]) if (p !== rel) { p.kill('SIGKILL'); await gone(p); } }
if (errs.length) say('page errors', [...new Set(errs)].slice(0, 8)); say(`${ok} ok, ${bad} failed; free MB ${free()}`); for (const p of mine) p.kill('SIGKILL'); process.exit(bad ? 1 : 0);
