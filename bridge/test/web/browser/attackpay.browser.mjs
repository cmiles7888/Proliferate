// fb-0533: paying for an attack says which card asks and what not paying means, desktop and phone: no Java.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/attackpay.browser.mjs      WEB=<another copy's bridge/web>   SHOTS=<folder> keeps the pictures
import fs from 'node:fs'; import path from 'node:path';
import { browser, fakeServer, sleep, root, ORIGIN } from './fake.mjs';
const WEB = process.env.WEB || path.join(root, 'bridge/web'), SHOTS = process.env.SHOTS;
let passed = 0, failed = 0;
const ok = (name, yes, got) => { if (yes) passed++; else { failed++; console.log(`FAIL ${name}: ${JSON.stringify(got)}`); } };
const fixture = f => [].concat(JSON.parse(fs.readFileSync(path.join(root, 'bridge/web/app/table/fixtures', f + '.json'), 'utf8')));
const pay = fixture('r10-autopay'), q = pay.find(m => m.kind === 'payMana');
Object.assign(q, { optional: true, attackPay: { creature: 'Tactical Cube', defender: 'Corvina', cards: ['Nils, Discipline Enforcer'] },
  prompt: "Pay {8}, or Tactical Cube doesn't attack Corvina (Nils, Discipline Enforcer).\nPay additional cost to declare Tactical Cube an attacker\nTactical Cube - \n\nPay Mana Cost: {8}" });
q.options.find(o => o.button === 'cancel').label = "Don't pay";
const atk = fixture('r18a-goad'), a = atk.find(m => m.kind === 'attack'), who = a.options[0];
for (const o of a.options) if (o.card.id === who.card.id && o.defender === who.defender) o.attackTax = '{8}';
const b = await browser();
await Promise.all([[1366, 768], [400, 860]].flatMap(([w, h]) => [['pay', pay], ['attack', atk]].map(async ([name, messages]) => {
  const { page: p, errors = [], close } = await b.open(fakeServer(), { web: WEB, ...(w < 500 ? { phone: true } : {}) });
  p.on('pageerror', e => errors.push(String(e))); await p.setViewportSize({ width: w, height: h });
  await p.route('**/fixtures/made-up.json*', r => r.fulfill({ contentType: 'application/json', body: JSON.stringify(messages) }));
  await p.goto(`${ORIGIN}/app/table/standalone.html?fixture=made-up&steps=reply`); await sleep(2500);
  const at = `${name} ${w}: `, says = s => p.evaluate(s => [...document.querySelectorAll(s)].filter(e => e.offsetHeight).map(e => e.innerText.replace(/\s+/g, ' ').trim()).join(' | '), s);
  if (name === 'pay') {
    const t = await says('.tw-modal');
    ok(at + 'who asks', /Nils, Discipline Enforcer asks for it/.test(t), t);
    ok(at + 'what paying and not paying mean', /If you pay: Tactical Cube attacks Corvina/.test(t) && /If you don't pay: Tactical Cube doesn't attack/.test(t) && !/Nothing happens/.test(t), t);
    const fits = await p.evaluate(() => { const r = [...document.querySelectorAll('.tw-modal *')].filter(e => e.offsetHeight && e.children.length === 0).map(e => e.getBoundingClientRect()); return Math.max(...r.map(x => x.right)) <= innerWidth + 1; });
    ok(at + 'nothing runs off the side', fits, fits);
  } else {
    const t = await says('.tw-chip-warn');
    ok(at + 'the price names the creature', t.includes(`for ${who.card.name}`) && !/each creature/.test(t), t);
  }
  ok(at + 'no page errors', !errors.length, errors);
  if (SHOTS) await p.screenshot({ path: path.join(SHOTS, `${name}-${w}.png`) });
  await close();
})));
await b.close?.();
console.log(failed ? `${failed} FAILED, ${passed} passed` : `ALL ${passed} PASSED`); process.exit(failed ? 1 : 0);
