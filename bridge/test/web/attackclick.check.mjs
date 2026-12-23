// fb-0234 "I pick a creature, then the player, and it attacks somebody else": a click on a player (planeswalker, battle) sends
// there what was picked before it; what was set with "Attack here too", or picked after a player, stays (table/decide.js aimAttack)
import fs from 'node:fs';
import path from 'node:path';
export default async ({ eq, page, root }) => {
  const split = await page('table/split.js'), src = fs.readFileSync(path.join(root, 'bridge/web/app/table/decide.js'), 'utf8').replace(/\r/g, '');
  const fn = name => new RegExp(`\\n  function ${name}\\([\\s\\S]*?\\n?  ?\\}\\n(?=  [^ ]|\\n)`).exec(src)?.[0] || '';
  const lets = [...src.matchAll(/\n  let (?:loose|filled|aimFirst|tookOut|splitCard|fullCue|lastAtkClick|defender|atk) =[^\n]*/g)].map(m => m[0]).join('');
  const code = `${lets}\n${/\n  const mustCards = [^\n]*/.exec(src)[0]}\n${/\n  const isMinus = [^\n]*/.exec(src)[0]}\n${['defenders', 'bestOpt', 'elsewhereNote', 'settled', 'aimAttack', 'toggleAttacker', 'onPlayerClick'].map(fn).join('')}
    const open = () => { defender = defenders(ctx.decision).find(x => ctx.player(x)); for (const id of mustCards(ctx.decision)) { const o = bestOpt(ctx.decision, id, defender); if (o) atk.set(id, o.id); } if (typeof filled !== 'undefined') filled = new Set(atk.keys()); };
    return { open, card: (id, ev) => { lastAtkClick = { id: null, at: 0 }; toggleAttacker(id, ev); }, player: onPlayerClick, now: () => ctx.decision.options.filter(o => atk.get(o.card.id) === o.id).map(o => o.card.name + '>' + o.defender).join(' ') };`;
  /** cards: name -> what it can attack ("!Bob" = goaded so that it must attack Bob or whoever else has the mark) */
  const table = (cards, piles = {}) => {
    const options = [], ids = new Map(Object.keys(cards).map((n, i) => [n, i + 1])), says = [];
    for (const [name, defs] of Object.entries(cards)) for (const x of defs) {
      const must = x[0] === '!', to = x.replace('!', '');
      options.push({ id: options.length, card: { id: ids.get(name), name, ...(must ? { goadedBy: ['Ann', 'Bob', 'Cas'].filter(p => !defs.includes('!' + p)) } : {}) }, defender: to, ...(to === 'Jace' ? { defenderId: 99 } : {}), ...(must ? { mustAttack: true, mustBest: true } : {}) });
    }
    const ctx = { me: 'Me', decision: { kind: 'attack', options }, player: n => ['Me', 'Ann', 'Bob', 'Cas'].includes(n) ? { name: n } : null, pileMembers: id => (piles[id] || []), findCard: () => null, toast: t => says.push(t) };
    const t = new Function('ctx', 'cardEl', 'render', 'splitOf', 'sendTo', 'setSplit', 'isCreature', 'stackFull', 'queueInput', 'defenderCard', 'performance', 'stackOf', code)(ctx, () => null, () => {}, split.splitOf, split.sendTo, split.setSplit, () => true, () => {}, () => {}, () => null, performance, id => [id, ...(piles[id] || [])]);
    t.open();
    return { says, now: t.now, click: (...what) => { for (const w of what) ids.has(w) ? t.card(ids.get(w)) : w === 'Jace' ? t.card(99) : w[0] === '+' ? t.player(w.slice(1), true) : t.player(w); return t.now(); } };
  };
  const all = ['Ann', 'Bob', 'Cas', 'Jace'], two = { Bear: all, Elf: all }, three = { ...two, Ox: all };
  eq('a creature, then the player', table(two).click('Bear', 'Cas'), 'Bear>Cas');
  eq('several creatures, then the player', table(three).click('Bear', 'Elf', 'Ox', 'Bob'), 'Bear>Bob Elf>Bob Ox>Bob');
  eq('split: creature, player, creature, player', table(two).click('Bear', 'Cas', 'Elf', 'Bob'), 'Bear>Cas Elf>Bob');
  eq('the player first, as before', table(two).click('Cas', 'Bear', 'Bob', 'Elf'), 'Bear>Cas Elf>Bob');
  eq('changed your mind: the last player clicked before the next creature counts', table(two).click('Bear', 'Cas', 'Bob', 'Elf', 'Ann'), 'Bear>Cas Elf>Bob');
  eq('"Attack here too" leaves the others where they are', table(three).click('Bear', '+Bob', 'Elf', '+Cas', 'Ox'), 'Bear>Ann Elf>Bob Ox>Cas');
  eq('and what it set stays when a player is clicked later', table(three).click('Bear', '+Bob', 'Elf', 'Cas', 'Ox'), 'Bear>Ann Elf>Bob Ox>Cas');
  eq('a planeswalker or battle', table(two).click('Bear', 'Jace', 'Elf', 'Bob'), 'Bear>Jace Elf>Bob');
  eq('a creature, then the player it attacks already', table(two).click('Bear', 'Ann', 'Elf', 'Bob'), 'Bear>Ann Elf>Bob');
  const goad = { Toxrill: ['!Bob', '!Ann'], Bear: all };
  eq('goaded, filled in: goes to the player you click', table(goad).click('Bob'), 'Toxrill>Bob');
  eq('goaded, clicked, then the player', table(goad).click('Toxrill', 'Bob'), 'Toxrill>Bob');
  eq('goaded by the player you click: it stays, the other one goes', table(goad).click('Bear', 'Cas'), 'Toxrill>Bob Bear>Cas');
  { const t = table({ Bear: ['Ann', 'Bob'] }); eq('a creature that can\'t attack them stays, and it is said', [t.click('Bear', 'Cas'), t.says], ['Bear>Ann', ['None of your creatures can attack Cas right now.']]); }
  { const t = table({ Bear: ['Ann', 'Bob'], Elf: all }); eq('one of two can', [t.click('Bear', 'Elf', 'Cas'), t.says], ['Bear>Ann Elf>Cas', ["Bear can't attack Cas, so it attacks Ann"]]); }
  { const t = table({ R1: all, R2: all, R3: all }, { 1: [2, 3] }); eq('two of a stack, then the player; the third to another', t.click('R1', 'R1', 'Bob', 'R1', 'Cas').split(' ').sort().join(' '), 'R1>Bob R2>Bob R3>Cas'); }
  eq('the button keeps, a click on the panel or a phone\'s chip sends', [/ctx\.aimAt\(x, true\)/.test(src), /ctx\.aimAt = \(name, keep\) => \{[^\n]*onPlayerClick\(name, keep\)/.test(fs.readFileSync(path.join(root, 'bridge/web/app/table/table.js'), 'utf8'))], [true, true]);
};
