// a rule for the small notes ("i") of a list must not reach the mana symbols in it: they are "i" too (util.js manaPips)
import fs from 'node:fs';
import path from 'node:path';
export default async ({ eq, page, root }) => {
  const { manaPips } = await page('table/util.js');
  eq('a mana symbol is an <i class="tw-pip">', /^<span[^>]*><i class="tw-pip /.test(manaPips('{G}')), true);
  const hit = [];
  for (const f of ['table.css', 'phone.css', 'mlayout.css']) {
    const css = fs.readFileSync(path.join(root, 'bridge/web/app/table', f), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
    for (const m of css.matchAll(/([^{}]+)\{/g)) for (const s of m[1].split(',')) if (/\.tw-(pin-opts|menu|lift-act)\b[^,]* i\s*$/.test(s)) hit.push(`${f}: ${s.trim()}`);
  }
  // a check box line in Settings: a least height in px without flex-shrink: 0 is squeezed to it, and long text runs into the next line
  const phone = fs.readFileSync(path.join(root, 'bridge/web/app/table/phone.css'), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
  eq('phone: a line of Settings is as high as its text', [/label\.tw-check \{[^}]*min-height: 44px/.test(phone), /\.tw-drawer-body > label\.tw-check \{[^}]*flex-shrink: 0/.test(phone)], [true, true]);
  eq('phone: a long choice in Settings never makes the list wider than the screen', [/\.tw-drawer-body > \.tw-field-l \{[^}]*flex-wrap: wrap; flex-shrink: 0/.test(phone), /\.tw-drawer-body :is\(select, \.sw-line > label\) \{[^}]*min-width: 0; max-width: 100%/.test(phone)], [true, true]);
  // fb-0096: with High contrast on, the dimmed layer behind a question was solid black: the whole board was gone, also after "View battlefield"
  const a11y = fs.readFileSync(path.join(root, 'bridge/web/app/common/a11y.css'), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
  eq('High contrast: the layers over the whole board stay see-through', [...a11y.matchAll(/([^{}]+)\{[^}]*background[^}]*\}/g)].map(m => m[1].trim()).filter(s => /\.tw-(modal|dock)\b/.test(s)), []);
  // fb-0565: Safari 17 doesn't look again at :has(... :empty) when something comes in later: the answer buttons of every question stayed hidden on an iPad
  const late = [], dir = path.join(root, 'bridge/web/app/table');
  for (const f of fs.readdirSync(dir).filter(f => f.endsWith('.css'))) {
    const css = fs.readFileSync(path.join(dir, f), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
    for (const m of css.matchAll(/([^{}]+)\{([^}]*)\}/g)) if (/:has\([^)]*:empty/.test(m[1]) && /display:|visibility:|grid-template|height: 0/.test(m[2])) late.push(`${f}: ${m[1].trim()}`);
  }
  eq('nothing is hidden or shown by a :has(:empty) rule', late, []);
  eq('nohand and nofoot are set by the code', ['table.js', 'dialogs.js'].map(f => /toggle\('tw-no(hand|foot)'/.test(fs.readFileSync(path.join(dir, f), 'utf8'))), [true, true]);
  eq('card panel, play menu, lifted card: the notes\' colour and size leave the mana symbols alone', hit, []);
};
