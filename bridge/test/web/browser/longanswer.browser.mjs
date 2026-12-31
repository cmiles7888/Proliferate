// The answers of a choice stand there in full, however long (Ensnared by the Mara, a villainous choice): no Java.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/longanswer.browser.mjs      WEB=<another copy's bridge/web>   SHOTS=<folder> keeps the pictures (NAME = their first word)
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, root, ORIGIN } from './fake.mjs';
const WEB = process.env.WEB || path.join(root, 'bridge/web'), SHOTS = process.env.SHOTS, NAME = process.env.NAME || 'answer';
let passed = 0, failed = 0;
const ok = (name, yes, got) => { if (yes) passed++; else { failed++; console.log(`FAIL ${name}: ${JSON.stringify(got)}`); } };
const fixture = f => JSON.parse(fs.readFileSync(path.join(root, `bridge/web/app/table/fixtures/${f}.json`), 'utf8'));
const answers = ['They exile cards from the top of their library until they exile a nonland card, then you may cast that card without paying its mana cost.',
  'That player exiles the top four cards of their library and Ensnared by the Mara deals damage equal to the total mana value of those exiled cards to that player.'];
const mara = { id: 901, name: 'Ensnared by the Mara', types: ['Sorcery'], text: `Each opponent faces a villainous choice \u2014 ${answers[0].slice(0, -1)}, or ${answers[1][0].toLowerCase()}${answers[1].slice(1)}` };
const ask = { ...fixture('choose-modes'), kind: 'choose', min: 1, max: 1, prompt: 'Ensnared by the Mara: choose one', source: mara, options: answers.map((label, id) => ({ id, label })) }; delete ask.card;
const b = await browser();
for (const [w, h] of [[1920, 1080], [1280, 696], [390, 844], [844, 390], [360, 640]]) {
  const phone = Math.min(w, h) < 500, { page: p, errors = [], close } = await b.open(fakeServer(), { web: WEB, ...(phone ? { phone: true } : {}) });
  await p.setViewportSize({ width: w, height: h });
  const show = async (f, json) => { await p.route(`**/fixtures/${f}.json*`, r => r.fulfill({ contentType: 'application/json', body: JSON.stringify(json) })); await p.goto(`${ORIGIN}/app/table/standalone.html?fixture=${f}`); await p.waitForSelector('.tw-dlg-body .tw-opt', { timeout: 30000 }).catch(() => {}); await sleep(1500);
    return p.evaluate(() => [...document.querySelectorAll('.tw-dlg-body .tw-opt')].map(e => { const r = e.getBoundingClientRect(), t = document.createRange(); t.selectNodeContents(e); const x = t.getBoundingClientRect(), at = document.elementFromPoint((r.left + r.right) / 2, r.bottom - 6);
      return { text: e.innerText.trim(), whole: x.left >= r.left && x.right <= r.right && x.top >= r.top && x.bottom <= r.bottom, seen: r.left >= 0 && r.right <= innerWidth && r.top >= 0 && r.bottom <= innerHeight && !!at && e.contains(at) }; })); };
  const got = await show('choose-modes', ask);
  if (SHOTS) await p.screenshot({ path: path.join(SHOTS, `${NAME}-${w}x${h}.png`) });
  ok(`${w}x${h}: both answers in full`, got.length === 2 && got.every((g, i) => g.text === answers[i]), got.map(g => g.text));
  ok(`${w}x${h}: both answers inside their box and the window`, got.length === 2 && got.every(g => g.whole && g.seen), got);
  if (w === 1920) { const r = await show('r15p2-longlabel', fixture('r15p2-longlabel')); ok('the reminder of Suspend stays short', r.some(g => /^Suspend 4/.test(g.text) && g.text.endsWith('\u2026') && g.text.length < 115), r.map(g => g.text)); }
  ok(`${w}x${h}: no page errors`, !errors.length, errors);
  await close();
}
await b.close();
console.log(`${failed ? 'FAILED' : 'ALL PASSED'}: ${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
