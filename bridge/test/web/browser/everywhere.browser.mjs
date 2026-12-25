// The same things look the same on every page: precons by year with their commander, the filters of Play and the Library, choices that
// stand apart, the brackets' words, Settings in columns. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   CHANNEL=chrome node bridge/test/web/browser/everywhere.browser.mjs [case]
import { browser, fakeServer, sleep, go, read } from './fake.mjs';
let passed = 0, failed = 0; const only = process.argv.slice(2);
const eq = (name, got, want) => { if (JSON.stringify(got) === JSON.stringify(want)) { passed++; return; } failed++; console.log(`FAIL ${name}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`); };
const precons = [
  { name: 'Abzan Armor [TDC] [2025]', colors: 'WBG', commanders: ['Felothar the Steadfast'], set: 'Tarkir: Dragonstorm Commander' },
  { name: 'Adaptive Enchantment [C18] [2018]', colors: 'WUG', commanders: ['Estrid, the Masked'], set: 'Commander 2018' },
  { name: 'First Flight [SCD] [2022]', colors: 'WU', commanders: ['Isperia, Supreme Judge'], set: 'Starter Commander Decks' },
  { name: 'Jeskai Striker [TDC] [2025]', colors: 'WUR', commanders: ['Shiko and Narset, Unified'], set: 'Tarkir: Dragonstorm Commander' }];
const cards = (name, n = 99) => `Commander\n1 ${name}\nDeck\n${n} Mountain`;
function server(more = {}) {
  const s = fakeServer({ decks: { 'Krenko.txt': cards('Krenko, Mob Boss'), 'Sixty.txt': '4 Opt\n56 Island' }, ...more }), base = s.answer;
  const brief = { bracket: 2, name: 'Battlecruiser', gc: 0, applies: true, rules: 'x' };
  s.answer = r => {
    const p = new URL(r.request().url()).pathname;
    const o = { '/api/decks': { ready: true, mine: Object.keys(s.decks), precons, mtimes: {} }, '/api/bracket/decks': { ready: true, decks: { 'Krenko.txt': brief } },
      '/api/bracket/precons': { ready: true, precons: Object.fromEntries(precons.map(x => [x.name, brief])) } }[p];
    return o ? r.fulfill({ json: { ok: true, ...o } }).catch(() => {}) : base(r);
  };
  return s;
}
const heads = l => l.locator('.pick-group').evaluateAll(x => x.map(e => [e.querySelector('b').textContent, e.querySelector('span').textContent]));
const names = l => l.locator('.dtile-name').allInnerTexts();
const cases = {
  async friends(b) {
    const s = server(), base = s.answer;
    s.answer = r => { const j = { '/api/status': { ready: true, status: 'idle', platform: 'desktop', os: 'windows', online: true }, '/api/online/info': { ok: true, ready: true, relayDefault: 'wss://relay.example', lanPort: 7780, addresses: [] }, '/api/online/lobby': { ok: true, hosting: false } }[new URL(r.request().url()).pathname]; return j ? r.fulfill({ json: j }) : base(r); };
    const { page: p, close } = await b.open(s, { hash: '#/online' }); await sleep(600);
    await p.evaluate(() => document.querySelector('[data-tab="host"]').click()); await p.waitForSelector('#olDeck');
    eq('Play with friends: precons by year, plain names, the bracket', await p.locator('#olDeck optgroup').evaluateAll(l => l.map(g => g.label + ': ' + [...g.children].map(o => o.text).join(', '))),
      ['My decks: Krenko (B2), Sixty', 'Precons, 2025: Abzan Armor (B2), Jeskai Striker (B2)', 'Precons, 2022: First Flight (B2)', 'Precons, 2018: Adaptive Enchantment (B2)']);
    await p.selectOption('#olDeck', 'precon:First Flight [SCD] [2022]'); await p.evaluate(() => document.querySelector('[data-tab="join"]').click()); await sleep(200); await p.evaluate(() => document.querySelector('[data-tab="host"]').click()); await sleep(400);
    eq('the choice stays, by its full name', await p.locator('#olDeck').inputValue(), 'precon:First Flight [SCD] [2022]');
    await close();
  },
  async precons(b) {
    const s = server(), { page: p, close } = await b.open(s, { hash: '#/play' });
    await p.locator('[data-you="precon"]').click(); await sleep(900);
    const pane = p.locator('[data-pane="precon"]'), q = pane.locator('input[type=search]');
    eq('by year, the newest first', await heads(pane), [['2025', '2'], ['2022', '1'], ['2018', '1']]);
    eq('plain names', await names(pane), ['Abzan Armor', 'Jeskai Striker', 'First Flight', 'Adaptive Enchantment']);
    eq('the commander\'s picture, the set', await pane.locator('.dtile').first().evaluate(t => [JSON.parse(t.querySelector('.dtile-art').dataset.cards), t.querySelector('.dtile-own').textContent]), [['Felothar the Steadfast'], 'Tarkir: Dragonstorm']);
    await q.fill('isperia'); eq('found by its commander', await names(pane), ['First Flight']);
    await q.fill('dragonstorm jeskai'); eq('by its set and a word of the name', await names(pane), ['Jeskai Striker']);
    await q.fill('2018'); eq('by the year', await names(pane), ['Adaptive Enchantment']);
    await q.fill(''); await pane.locator('[data-col="U"]').click();
    eq('blue ones', [await names(pane), await pane.locator('[data-count]').innerText()], [['Jeskai Striker', 'First Flight', 'Adaptive Enchantment'], '3 of 4']);
    await pane.locator('.dtile-main').first().click(); await sleep(300);
    eq('picked: marked, the others stay, the summary says it', [await pane.locator('.dtile.sel .dtile-name').allInnerTexts(), (await names(pane)).length, /You: Jeskai Striker/.test(await p.locator('#summary').innerText())], [['Jeskai Striker'], 3, true]);
    eq('its full name is kept', (await read(p, 'stackwise.lobby')).precon, 'Jeskai Striker [TDC] [2025]');
    await pane.locator('.dtile-main').first().focus(); await p.keyboard.press('ArrowDown');
    eq('arrow down: the next year', await p.evaluate(() => document.activeElement.querySelector('.dtile-name')?.textContent), 'First Flight');
    await p.locator('.opp [data-m="precon"]').first().click(); await sleep(500);
    eq('a rival\'s: by year, with the bracket', [(await heads(p.locator('[data-o="precon"]').first())).length, await p.locator('[data-o="precon"]').first().locator('.list-item').first().evaluate(x => x.innerText.replace(/\s+/g, ' ').trim())], [3, 'W B G Abzan Armor Tarkir: Dragonstorm B2']);
    await go(p, '#/lab?tab=test&pick=1', 1200); await p.locator('[data-src="precon"]').click(); await sleep(400);
    eq('Test vs AI: the same', await names(p.locator('.tchoose [data-pane="precon"]')), ['Abzan Armor', 'Jeskai Striker', 'First Flight', 'Adaptive Enchantment']);
    await p.locator('.tchoose [data-pane="precon"] .dtile-main').first().click(); await sleep(900);
    eq('what is tested: the plain name', await p.locator('.tdeck b').innerText(), 'Abzan Armor');
    eq('its opponents by year', await p.locator('#opps select').first().locator('optgroup').evaluateAll(l => l.map(x => x.label)), ['My decks', 'Precons, 2025', 'Precons, 2022', 'Precons, 2018']);
    await close();
  },
  async phone(b) {
    const { page: p, close } = await b.open(server(), { hash: '#/play', phone: true });
    await p.locator('[data-you="precon"]').click(); await sleep(300); await p.locator('[data-pane="precon"] .m-pick-field').click(); await sleep(400);
    const d = p.locator('dialog.m-picker'); eq('phone: the full-screen list, by year', await heads(d), [['2025', '2'], ['2022', '1'], ['2018', '1']]);
    await d.locator('input').fill('estrid'); await d.locator('.list-item').first().click(); await sleep(300);
    eq('phone: picked', (await p.locator('[data-pane="precon"] .m-pick-field .name').innerText()), 'Adaptive Enchantment');
    await close();
  },
  async library(b) {
    const { page: p, close } = await b.open(server(), { hash: '#/decks' }); await sleep(900);
    const shown = () => p.locator('#grid .dtile[data-file] .dtile-name').allInnerTexts();
    eq('all', await shown(), ['Krenko', 'Sixty']);
    await p.locator('.lib-bar [data-kind="cmd"]').click(); eq('Commander decks', await shown(), ['Krenko']);
    await p.locator('.lib-bar [data-kind="other"]').click(); eq('the others', await shown(), ['Sixty']);
    await p.locator('.lib-bar [data-kind="cmd"]').click(); await p.locator('.lib-bar [data-col="G"]').click();
    eq('none: said', await p.locator('#grid').innerText(), 'No deck matches these filters.');
    eq('the bracket in words', await p.evaluate(async () => { document.querySelector('.lib-bar [data-col="G"]').click(); await new Promise(r => setTimeout(r, 300)); return document.querySelector('#grid .dbadge.br').title; }), 'Bracket 2 · Battlecruiser, like a precon (estimated)');
    await close();
  },
  async look(b) {
    const { page: p, close } = await b.open(server(), { hash: '#/play' }); await sleep(500);
    eq('a line between two choices, none beside the chosen one', await p.locator('.page-head .seg button').evaluateAll(l => l.map(x => { const c = getComputedStyle(x, '::before'); return c.content !== 'none' && c.width === '1px' && c.opacity === '1' ? '|' : ''; })), ['', '', '|', '|', '|']);
    eq('no color is faded', await p.locator('.pip-filter .pip').evaluateAll(l => l.every(x => getComputedStyle(x).opacity === '1')), true);
    const usual = () => p.locator('#lifeSeg [data-life=""]').innerText();
    const a = await usual(); await p.locator('[data-format="constructed"]').click(); await sleep(400);
    eq('the usual life is a number, and follows the format', [a, await usual()], ['Usual: 40', 'Usual: 20']);
    await go(p, '#/settings', 900); await p.setViewportSize({ width: 1366, height: 700 }); await sleep(300);
    eq('Settings, 1366 wide: two columns', await p.evaluate(() => new Set([...document.querySelectorAll('.set-col > .panel')].map(x => Math.round(x.getBoundingClientRect().left))).size), 2);
    await close();
  },
};
const b = await browser();
for (const [name, run] of Object.entries(cases)) if (!only.length || only.includes(name)) { const p0 = passed, f0 = failed; try { await run(b); } catch (e) { failed++; console.log(`FAIL ${name} stopped: ${String(e.message || e).split('\n')[0]}`); } console.log(`${name.padEnd(10)} ${passed - p0} passed, ${failed - f0} failed`); }
eq('no page error', b.errors, []); await b.close();
console.log(failed ? `${failed} BROWSER CHECKS FAILED` : `ALL ${passed} BROWSER CHECKS PASSED`); process.exit(failed || !passed ? 1 : 0);
