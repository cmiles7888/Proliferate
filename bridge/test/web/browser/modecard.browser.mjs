// The modes of a trigger say which creature they are about (fb-0578, Jin Sakai): no Java.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/modecard.browser.mjs      WEB=<another copy's bridge/web>   SHOTS=<folder> keeps the pictures
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, root, ORIGIN } from './fake.mjs';
const WEB = process.env.WEB || path.join(root, 'bridge/web'), SHOTS = process.env.SHOTS;
let passed = 0, failed = 0;
const ok = (name, yes, got) => { if (yes) passed++; else { failed++; console.log(`FAIL ${name}: ${JSON.stringify(got)}`); } };
const base = JSON.parse(fs.readFileSync(path.join(root, 'bridge/web/app/table/fixtures/choose-modes.json'), 'utf8'));
const jin = { id: 901, name: 'Jin Sakai, Ghost of Tsushima', types: ['Creature'], text: 'Whenever a creature you control attacks a player, if no other creatures are attacking that player, choose one —\n• Standoff — It gains double strike until end of turn.\n• Ghost — It can\'t be blocked this turn.' };
const ask = { ...structuredClone(base), kind: 'choose', min: 1, max: 1, prompt: 'Jin Sakai, Ghost of Tsushima - Choose a mode (for Grizzly Bears)', source: jin, card: { id: 902, name: 'Grizzly Bears', types: ['Creature'], power: 2, toughness: 2 },
  options: [{ id: 0, label: 'Standoff — It gains double strike until end of turn.' }, { id: 1, label: "Ghost — It can't be blocked this turn." }] };
const plain = structuredClone(ask); delete plain.card; plain.prompt = 'Jin Sakai, Ghost of Tsushima - Choose a mode';
const b = await browser();
await Promise.all([[1366, 768], [390, 844]].flatMap(([w, h]) => [['about', ask], ['plain', plain]].map(async ([name, fixture]) => {
  const { page: p, errors = [], close } = await b.open(fakeServer(), { web: WEB, ...(Math.min(w, h) < 500 ? { phone: true } : {}) });
  await p.setViewportSize({ width: w, height: h });
  await p.route('**/fixtures/choose-modes.json*', r => r.fulfill({ contentType: 'application/json', body: JSON.stringify(fixture) }));
  await p.goto(`${ORIGIN}/app/table/standalone.html?fixture=choose-modes`); await p.waitForSelector('.tw-dlg-body', { timeout: 30000 }).catch(() => {}); await sleep(1500);
  const guide = await p.evaluate(() => [...document.querySelectorAll('.tw-dlg-body .tw-guide')].filter(e => { const r = e.getBoundingClientRect(); return r.width > 0 && r.left >= 0 && r.right <= innerWidth && r.top >= 0 && r.bottom <= innerHeight; }).map(e => e.textContent.trim()).join(' | '));
  if (SHOTS) await p.screenshot({ path: path.join(SHOTS, `mode-${name}-${w}.png`) });
  ok(`${w} ${name}: ${name === 'about' ? 'the creature is named' : 'as before'}`, name === 'about' ? /^Choose one for Grizzly Bears\b/.test(guide) : /^Choose one$/.test(guide), guide);
  ok(`${w} ${name}: no page errors`, !errors.length, errors);
  await close();
})));
console.log(`${failed ? 'FAILED' : 'ALL PASSED'}: ${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
