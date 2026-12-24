// My Collection on the real page files with a made-up server (browser/fake.mjs): the first step, the question of an import, Undo, a deck
// marked as owned, 40,000 cards in the list, a phone's Back.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/collection.browser.mjs [case ...]      exit code 0 = every case passed. Not part of run.mjs: it needs Playwright.
import { browser, fakeServer, sleep, go, dialogs, press, toasts } from './fake.mjs';

const only = process.argv.slice(2), cases = {};
const DECK = { id: 7, name: 'Krenko', file: '', how: 'ask', size: 100, inListCards: 60, ofCards: 80, sameVersion: 40, locked: true, commanders: [], missing: 0, text: 't', question: { likely: 'in' } };
/** fake.mjs plus /api/collection: c = what is owned. */
function server(c = {}) {
  const s = fakeServer({ decks: { 'Krenko.txt': 'Commander\n1 Krenko, Mob Boss\nDeck\n99 Mountain' } }), base = s.answer;
  s.c = { owned: 0, names: 0, decks: [], calls: [], ...c };
  const say = o => ({ ok: true, ...o }), sum = () => ({ owned: s.c.owned, free: s.c.owned, inDecks: 0, names: s.c.names, ownedDecks: s.c.decks.length, notRecognised: 0, tokens: 0, binders: [], imports: [], undoImport: { ok: false }, undoLast: { ok: s.c.owned > 0, what: 'x' } });
  const API = {
    '': sum, decks: () => ({ decks: s.c.decks }), names: () => ({ names: [{ name: 'Sol Ring', owned: 0 }] }),
    preview: b => ({ cards: 100, imported: 100, notRecognised: 0, leftOut: 0, tokens: 0, bulk: 100, before: 0, owned: b.answers.Krenko === 'out' ? 200 : 140, files: [{ name: 'list.csv' }], lists: [], sameDecks: [], folderDecks: [], notes: [], problems: [], decks: b.answers.Krenko ? [] : [DECK] }),
    import: b => { s.c.owned = b.answers.Krenko === 'out' ? 200 : 140; s.c.names = 3; return { owned: s.c.owned }; },
    add: b => { s.c.owned += b.count; s.c.names = s.c.names || 1; return { text: 'You own 1.' }; },
    undo: () => { s.c.owned = 0; s.c.names = 0; return { text: 'Undone: x.' }; },
    'deck/own': b => { const d = { ...DECK, file: b.file }; s.c.decks = [d]; s.c.owned = 100; return d; },
    'deck/answer': b => { s.c.decks[0] = { ...s.c.decks[0], how: b.answer }; return s.c.decks[0]; },
    card: (b, q) => ({ name: q.get('name'), owned: 1, free: 1, places: [{ count: 1, binder: '', set: '' }], missingIn: [] }),
    cards: (b, q) => { const at = +q.get('offset'), n = Math.max(0, Math.min(+q.get('limit'), s.c.names - at)); return { names: s.c.names, copies: s.c.owned, cards: Array.from({ length: n }, (_, i) => ({ name: 'Card ' + (at + i), owned: 1, free: 1, decks: [] })) }; },
  };
  s.answer = async r => {
    const u = new URL(r.request().url()), m = /^\/api\/collection\/?(.*)$/.exec(u.pathname);
    if (!m) return base(r);
    const b = r.request().postData() ? JSON.parse(r.request().postData()) : {};
    s.c.calls.push([m[1], b]);
    return r.fulfill({ json: API[m[1]] ? say(API[m[1]](b, u.searchParams)) : { ok: false, error: 'not found' } }).catch(() => {});
  };
  return s;
}
const last = (s, route) => (s.c.calls.filter(c => c[0] === route).pop() || [])[1];
const h1 = p => p.evaluate(() => document.querySelector('.view h1').textContent);

cases.first = async (b, eq) => {
  const s = server(), { page: p, close } = await b.open(s, { hash: '#/home' });
  await p.locator('.nav [data-route="collection"]').click(); await sleep(700);
  eq('one gold button on an empty page', await p.locator('.view .btn.primary').allInnerTexts(), ['Choose a file']);
  await p.locator('.view input[type=file]').setInputFiles({ name: 'list.csv', mimeType: 'text/csv', buffer: Buffer.from('Quantity,Name\n1,Sol Ring') }); await sleep(900);
  eq('the likely answer is chosen and in the numbers', [await p.locator('.col-opt[aria-pressed="true"]').allInnerTexts(), last(s, 'preview').answers, /\b140\b/.test(await p.locator('.col-facts').innerText())], [['Yes, count them once'], { Krenko: 'in' }, true]);
  await p.locator('.col-opt').nth(1).click(); await sleep(500);
  eq('the other answer changes the numbers, the question stays', [/\b200\b/.test(await p.locator('.col-facts').innerText()), await p.locator('.col-q').count()], [true, 1]);
  await p.locator('[data-go]').click(); await sleep(900);
  eq('the file went out as it is, with the answer', [Buffer.from(last(s, 'import').files[0].base64, 'base64').toString(), last(s, 'import').answers, await h1(p)], ['Quantity,Name\n1,Sol Ring', { Krenko: 'out' }, '200 cards']);
  await p.locator('.toast-action').click(); await sleep(900);
  eq('Undo in the notice', [last(s, 'undo'), await p.locator('.col-first').count()], [{ confirm: true, last: true }, 1]);
  await close();
};
cases.staleundo = async (b, eq) => {
  const s = server({ owned: 5, names: 5 }), { page: p, close } = await b.open(s, { hash: '#/collection' });
  await p.locator('[data-plus]').click(); await sleep(600);
  await p.locator('[data-add]').click(); await p.keyboard.type('sol'); await sleep(400); await p.keyboard.press('Enter'); await sleep(900);
  eq('a notice whose Undo would take back something else is gone', [(await toasts(p)).length, last(s, 'add').name], [0, 'Sol Ring']);
  await close();
};
cases.tile = async (b, eq) => {
  const s = server(), { page: p, close } = await b.open(s, { hash: '#/decks' });
  await p.locator('.dtile').first().click({ button: 'right' }); await p.locator('[data-m="own"]').click(); await sleep(500);
  eq('the one question', await dialogs(p), ['Are the cards of “Krenko” already in your list?']);
  await press(p, 'Yes, count them once'); await sleep(700);
  eq('answered, and in words on the tile', [last(s, 'deck/answer'), await p.locator('.dbadge.own').allInnerTexts()], [{ deck: 7, answer: 'in' }, ['Owned']]);
  await p.locator('.dtile').first().click({ button: 'right' });
  eq('its menu', (await p.locator('.dmenu button').allInnerTexts()).filter(x => /Lock|Unlock|own|paper/.test(x)).map(x => x.trim()), ['Unlock: may be taken apart', 'Not a paper deck any more…']);
  await close();
};
cases.big = async (b, eq) => {
  const s = server({ owned: 40000, names: 40000 }), { page: p, close } = await b.open(s, { hash: '#/collection' });
  await p.evaluate(() => { document.querySelector('.col-scroll').scrollTop = 46 * 25000; }); await sleep(600);
  const r = await p.evaluate(() => ({ rows: document.querySelectorAll('.col-row').length, has: !!document.querySelector('[data-name="Card 25003"]') }));
  eq('40,000 cards: the place asked for, few rows on the page', [r.has, r.rows < 60, s.c.calls.filter(c => c[0] === 'cards').length < 6], [true, true, true]);
  eq('nothing beside the list scrolls', await p.evaluate(() => { const m = document.querySelector('#main'); return [m.scrollHeight - m.clientHeight, m.scrollWidth - m.clientWidth]; }), [0, 0]);
  await close();
};
cases.phoneback = async (b, eq) => {
  const s = server({ owned: 5, names: 5 }), { page: p, close } = await b.open(s, { phone: true, hash: '#/collection' });
  await p.locator('.col-row').nth(1).tap(); await sleep(500);
  eq('a card covers the screen', await p.locator('.col-detail h2').innerText(), 'Card 1');
  await p.evaluate(() => window.proliferateBack()); await sleep(400);
  eq('Back closes it and stays here', [await p.locator('.col-detail').isVisible(), await p.evaluate(() => location.hash)], [false, '#/collection']);
  await p.locator('#navMore').tap(); await sleep(400);
  eq('it is in the More sheet', await p.locator('.more-links [data-route="collection"]').isVisible(), true);
  await close();
};

let passed = 0, failed = 0;
const b = await browser();
for (const [name, run] of Object.entries(cases)) {
  if (only.length && !only.includes(name)) continue;
  const p0 = passed, f0 = failed;
  const eq = (what, got, want) => { if (JSON.stringify(got) === JSON.stringify(want)) { passed++; return; } failed++; console.log(`FAIL ${name}: ${what}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`); };
  try { await run(b, eq); } catch (e) { failed++; console.log(`FAIL ${name} stopped: ${String(e && e.stack || e).slice(0, 700)}`); }
  console.log(`${name.padEnd(16)} ${passed - p0} passed, ${failed - f0} failed`);
}
if (b.errors.length) { failed++; console.log('FAIL errors on the page:\n' + b.errors.join('\n')); }
await b.close();
console.log(failed ? `${failed} BROWSER CHECKS FAILED` : `ALL ${passed} BROWSER CHECKS PASSED`);
process.exit(failed || !passed ? 1 : 0);
