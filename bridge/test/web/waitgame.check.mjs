// A game against the AI while my table is open (common/waitgame.js): what the line says, and when the table's game starts by itself.
import fs from 'node:fs';
export default async ({ eq, page, root }) => {
  const { step, waits, askers, memory } = await page('common/waitgame.js'), line = (v, F, o) => step(v, F, memory(), o);
  const seat = (kind, more) => ({ kind, ...more }), room = (seats, more) => ({ hosting: true, open: true, started: false, format: 'commander', bracket: 2, free: seats.filter(s => s.kind === 'open').length, door: [], seats: [seat('host'), ...seats], ...more });
  const free = seat('open'), ai = seat('ai'), kim = { id: 'K', name: 'Kim', deck: { bracket: 4, commander: ['Tymna'] } }, bob = { id: 'B', name: 'Bob', deck: { bracket: 2, commander: ['Krenko, Mob Boss'] } }, says = (...a) => { const l = line(...a); return l && l.b + l.text; };
  // ---- when there is a line at all
  eq('no table, a game with friends on, only AIs: no line', [line(null), line({ hosting: false }), line(room([free], { started: true }), { knocks: [bob] }), line(room([ai, ai]))], [null, null, null, null]);
  eq('waits', [waits(room([free])), waits(room([ai])), waits(undefined)], [true, false, false]);
  eq('nobody yet: quiet, no button', [says(room([free, free])), line(room([free])).acts, line(room([free])).b, line(room([free])).n], ['Your table is open. Nobody has asked yet.', [], '', 0]);
  eq('a table with only a link', says(room([free], { open: false })), 'Your table is open. Nobody is here yet.');
  // ---- who asks
  eq('who asks, with what, and what it costs', says(room([free]), { knocks: [bob] }).startsWith('Bob wants to join with Krenko, Mob Boss, Bracket 2.'), true);
  eq('above the table; one more', /Bracket 4, above your table\. 1 more asks\./.test(says(room([free]), { knocks: [kim, bob] })), true);
  eq('three', /2 more ask\./.test(says(room([free]), { knocks: [kim, bob, bob] })), true);
  eq('nothing known of the deck; only the bracket; Constructed', [says(room([free]), { knocks: [{ id: 'x', name: 'Zoe' }] }), says(room([free]), { knocks: [{ id: 'x', name: 'Zoe', deck: { bracket: 3 } }] }), says(room([free], { format: 'constructed' }), { knocks: [bob] })].map(t => t.split('.')[0]), ['Zoe wants to join', 'Zoe wants to join with Bracket 3, above your table', 'Bob wants to join']);
  eq('with the link too', askers(room([free], { door: [{ id: 'd', name: 'Dan' }] }), { knocks: [bob] }).map(p => p.id), ['B', 'd']);
  eq('every seat is taken: nobody asks; who wants an old seat back does', [askers(room([ai], { free: 0 }), { knocks: [bob] }).length, askers(room([ai], { free: 0, door: [{ id: 'd', name: 'Dan', seat: 's1' }] }), {}).length], [0, 1]);
  eq('what it costs, and the button; not on the result screen', [says(room([free]), { knocks: [bob] }), line(room([free]), { knocks: [bob] }).acts[0][1], says(room([free]), { knocks: [bob] }, { over: true })], ['Bob wants to join with Krenko, Mob Boss, Bracket 2. Starting ends this AI game.', 'Start with Bob', 'Bob wants to join with Krenko, Mob Boss, Bracket 2.']);
  eq('a long name does not blow up the button', line(room([free]), { knocks: [{ id: 'x', name: 'Bartholomew the Great' }] }).acts[0][1], 'Start with Bartholomew the…');
  // ---- Start with Bob
  const T = 1e6, B = more => seat('friend', { id: 'b1', name: 'Bob', deck: 'Goblins', ready: true, ...more }), K = more => seat('friend', { id: 'k1', name: 'Kim', deck: 'Elves', ready: true, ...more });
  const let_ = (...names) => { const m = memory(); step(room([free, free, free]), {}, m, { now: T }); m.go = true; for (const n of names) m.coming.set(n, T); return m; }, S = (m, seats, s, more = {}, F = {}) => step(room(seats), F, m, { now: T + s * 1000, ...more }), key = l => l && [l.key, l.left || 0, !!l.start];
  let m = let_('Bob');
  eq('let in, on the way, choosing, ready: five, four ... now', [S(m, [free, free, free], 1), S(m, [B({ deck: null, ready: false }), free, free], 3), S(m, [B({ ready: false }), free, free], 6), S(m, [B(), free, free], 10), S(m, [B(), free, free], 11), S(m, [B(), free, free], 14.5), S(m, [B(), free, free], 15)].map(key),
    [['coming', 0, false], ['coming', 0, false], ['coming', 0, false], ['count', 5, false], ['count', 4, false], ['count', 1, false], ['count', 1, true]]);
  m = let_('Bob'); S(m, [B(), free, free], 1); S(m, [B(), free, free], 3); eq('not ready after all: the count begins anew', [S(m, [B({ ready: false }), free, free], 4), S(m, [B(), free, free], 5)].map(key), [['coming', 0, false], ['count', 5, false]]);
  eq('... away for a moment: no start', S(m, [B({ away: 5 }), free, free], 12).key, 'coming');
  m = let_('Bob'); S(m, [B(), free, free], 1); m.held = true; eq('Wait: it stays, with Start now', [key(S(m, [B(), free, free], 99)), S(m, [B(), free, free], 99).acts[0][1]], [['ready', 0, false], 'Start now']);
  m = let_('Bob'); eq('nobody sees the window: no count; back within a minute: from five', [S(m, [B(), free, free], 1, { hidden: true }), S(m, [B(), free, free], 40, { hidden: true }), S(m, [B(), free, free], 41)].map(key), [['ready', 0, false], ['ready', 0, false], ['count', 5, false]]);
  m = let_('Bob'); S(m, [B(), free, free], 1); S(m, [B(), free, free], 3, { hidden: true }); S(m, [B(), free, free], 63, { hidden: true }); eq('a minute unseen: never by itself any more', [key(S(m, [B(), free, free], 64)), m.held], [['ready', 0, false], true]);
  m = let_('Bob'); eq('never came: open again after a minute', [S(m, [free, free, free], 61).key, S(m, [free, free, free], 63).key, m.go], ['coming', 'open', false]);
  m = let_('Bob'); S(m, [B(), free, free], 1); eq('Bob left again', [S(m, [free, free, free], 2).key, m.go], ['open', false]);
  m = let_('Bob'); S(m, [B({ ready: false }), free, free], 1); eq('two minutes and not ready: said', [S(m, [B({ ready: false }), free, free], 122).key, S(m, [B(), free, free], 123).key], ['slow', 'count']);
  // ---- two of them
  m = let_('Bob'); S(m, [B(), free, free], 1); let l = S(m, [B(), free, free], 3, {}, { knocks: [kim] });
  eq('Kim asks while it counts: she comes first', [l.b + l.text, l.acts.map(a => a[1]), S(m, [B(), free, free], 9, {}, {}).left], ['Kim wants to join with Tymna, Bracket 4, above your table. Bob is ready.', ['Add Kim', 'Not now'], 5]);
  m.coming.set('Kim', T + 9000); eq('Kim is let in: Bob waits for her', [S(m, [B(), free, free], 10), S(m, [B(), K({ id: 'k9', name: 'Kim (2)', ready: false }), free], 12), S(m, [B(), K({ id: 'k9', name: 'Kim (2)' }), free], 13)].map(key), [['coming', 0, false], ['coming', 0, false], ['count', 5, false]]);
  // ---- people who came with a link or an invite: nobody pressed Start with
  m = memory(); S(m, [free, free], 0); eq('one is ready, seats are free: the host decides', [S(m, [B(), free], 1), S(m, [B(), free], 60)].map(key), [['ready', 0, false], ['ready', 0, false]]);
  eq('every seat taken and ready: by itself', key(S(m, [B(), K()], 70)), ['count', 5, false]); m = memory(); eq('a seat is kept for an invited friend: not yet', step(room([B(), free], { free: 0, kept: ['Ben'] }), {}, m, { now: T }).key, 'ready');
  m = let_('Bob'); step(room([B()], { started: true }), {}, m); eq('the table\'s game runs: all forgotten', [m.go, m.coming.size], [false, 0]);
  // ---- the page
  const css = fs.readFileSync(root + '/bridge/web/app/table/table.css', 'utf8'), stage = css.match(/^\.tw-stage \{[^}]*grid-template-rows: 46px ([^;]+);/m)[1];
  eq('the board under the line is divided as ever', css.includes(`.tw-table.tw-waits .tw-stage { grid-template-rows: 46px 30px ${stage}; }`), true);
};
