// "Smiles is looking for 2 more players" (common/opentable.js): every rule that keeps the card gentle, on a made-up page.
import fs from 'node:fs';
export default async ({ eq, page }) => {
  const saved = Object.fromEntries(['document', 'location', 'localStorage', 'sessionStorage', 'fetch', 'setTimeout', 'clearTimeout', 'addEventListener', 'removeEventListener', 'innerHeight', 'Notification', 'isSecureContext', 'window'].map(k => [k, Object.getOwnPropertyDescriptor(globalThis, k)]));
  const set = (k, v) => Object.defineProperty(globalThis, k, { value: v, configurable: true, writable: true });
  const store = () => { const m = new Map(); return { getItem: k => m.has(k) ? m.get(k) : null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k) }; };
  const MIN = 60000, NOW = 1.8e12, T = (id, more) => ({ id, name: 'Host ' + id, format: 'commander', power: 2, bracket: 4, people: 4, free: 2, v: 1, ms: 60000, ...more });
  try {
    set('localStorage', store()); set('sessionStorage', store()); set('location', { hash: '#/home', hostname: '127.0.0.1', origin: 'http://127.0.0.1:1', href: 'http://127.0.0.1:1/' });
    const m = await page('common/opentable.js'), { choose, fits, shown, needs, kind, hushed, openTables, discordDue } = m, me = { format: 'commander', bracket: 4, v: 1 };
    // ---- which tables
    eq('one bracket up or down, no more', [1, 2, 3, 4, 5].map(b => fits(T('a', { bracket: b }), { ...me, bracket: 3 })), [false, true, true, true, false]);
    eq('my bracket is not known, or the table takes any: fits', [fits(T('a', { bracket: 1 }), { ...me, bracket: 0 }), fits(T('a', { bracket: 0, power: 0 }), me)], [true, true]);
    eq('an older app\'s table goes by its word', [1, 2, 3].map(p => fits(T('a', { bracket: 0, power: p }), { ...me, bracket: 2 })), [true, false, false]);
    eq('open for thirty seconds, a seat free, my format, my version', [{ ms: 29999 }, { ms: 30000 }, { free: 0 }, { format: 'constructed' }, { v: 2 }].map(x => fits(T('a', x), me)), [false, true, false, false, false]);
    // ---- how often
    const c = (mem, l = [T('a')], now = NOW) => choose(l, me, mem, now)?.id || '';
    eq('one card in half an hour', [c({}), c({ at: NOW - 29 * MIN }), c({ at: NOW - 30 * MIN })], ['a', '', 'a']);
    eq('Not now: none for two hours', [c({ no: NOW - 119 * MIN }), c({ no: NOW - 120 * MIN }), hushed({ no: NOW - MIN }, NOW)], ['', 'a', true]);
    eq('a clock that was set back holds nothing for ever', c({ no: NOW + 999 * MIN, at: NOW + 999 * MIN }), 'a');
    const mem = shown({}, T('a'), NOW);
    eq('the same table never twice', [c(mem, [T('a')], NOW + 45 * MIN), c(mem, [T('a')], NOW + 300 * MIN)], ['', '']);
    eq('a host who opens one table after the other: one card in two hours', [c(mem, [T('x', { name: 'Host a' })], NOW + 45 * MIN), c(mem, [T('b')], NOW + 45 * MIN), c(mem, [T('x', { name: 'Host a' })], NOW + 121 * MIN)], ['', 'b', 'x']);
    eq('the one that fits best', c({}, [T('b3', { bracket: 3 }), T('b4')]), 'b4');
    eq('the words', [needs(T('a', { name: 'Smiles' })), needs(T('a', { name: 'Smiles', free: 1 })), kind(T('a')), kind(T('a', { bracket: 0, power: 0 })), kind(T('a', { format: 'constructed' }))],
      ['Smiles is looking for 2 more players', 'Smiles is looking for 1 more player', 'Bracket 4', 'Any deck', 'Constructed']);

    eq('the line about Discord: new, an hour ago, a day ago, the clock was set back, been there', [{}, { at: NOW - 60 * MIN }, { at: NOW - 1441 * MIN }, { at: NOW + 9 * MIN }, { been: true }].map(m => discordDue(m, NOW)), [true, false, true, true, false]);
    // ---- when: a page that only knows what the card asks of it
    const root = new Set(), el = () => { const kids = {}; return { style: {}, offsetHeight: 118, classList: { add() {}, remove() {}, toggle() {} }, setAttribute() {}, addEventListener() {}, querySelector: q => kids[q] ||= { textContent: '' }, contains: () => false, remove() {} }; };
    let cards = [], active = null, over = false, front = true, sent = [], answer = {}, first = null;
    let foot = 742; const at0 = r => ({ getBoundingClientRect: () => r }); set('innerHeight', 800);
    set('document', { hidden: false, hasFocus: () => front, documentElement: { classList: { contains: k => root.has(k), toggle() {} }, dataset: {} }, get activeElement() { return active; }, createElement: el,
      getElementById: id => id === 'toasts' ? { append: x => { if (x.style.visibility !== 'hidden') cards.push(x); } } : id === 'serverDot' ? at0({ top: foot, height: 18 }) : null, querySelectorAll: q => q === '.nav .nav-item' ? [at0({ height: 42, bottom: 576 })] : [], querySelector: q => q === '.nav' ? at0({ left: 0, width: 208 }) : over && q.includes('dialog[open]') ? {} : null, addEventListener() {} });
    set('addEventListener', () => {}); set('removeEventListener', () => {}); set('setTimeout', () => 0); set('clearTimeout', () => {});
    set('fetch', async (u, o) => { const b = JSON.parse(o.body); sent.push(b); if (b.show && first) first(); const j = { ok: true, v: 1, busy: false, tables: [T('t' + clock)], ...(b.show ? { card: true } : {}), ...answer }; return { ok: true, status: 200, json: async () => j, text: async () => JSON.stringify(j), headers: { get: () => 'application/json' } }; });
    let clock = NOW; const S = { online: true, status: 'idle' };
    /** A fresh look, far from the last: how many cards came. */
    const look = async (s = S) => { clock += 200 * MIN; cards = []; sent = []; await openTables(s, clock); const n = cards.length; for (const x of cards) x.querySelector('.ot-x').onclick(); return n; };
    eq('new here: off, so nothing at all is asked and nothing shown', [await look(), sent.length, m.wanted(), m.tellSays()], [0, 0, false, "Off. You won't hear a thing unless you want to."]);
    for (const old of ['{"tableCards":true}', '{"tableCards":false}']) { localStorage.setItem('app.settings', old); eq('the switch before this one, ' + old + ': off too', [await look(), sent.length], [0, 0]); }
    localStorage.setItem('app.tableCard', JSON.stringify({ no: Date.now() })); await m.switchTell(true); eq('switched on: kept, an old "Not now" is over', [localStorage.getItem('app.settings').includes('"openGames":true'), localStorage.getItem('app.settings').includes('tableCards'), JSON.parse(localStorage.getItem('app.tableCard')).no, m.tellSays()], [true, false, 0, 'Games that fit your deck, never while you play.']);
    eq('in a menu: a card', await look(), 1);
    const never = {};
    for (const h of ['#/game', '#/online', '#/lab', '#/tournament']) { location.hash = h; never[h] = await look(); } location.hash = '#/decks'; never.decks = await look(); location.hash = '#/home';
    root.add('in-game'); never.game = await look(); root.clear();
    over = true; never.dialog = await look(); over = false;
    active = { tagName: 'INPUT' }; never.typing = await look(); active = null;
    front = false; never.away = await look(); front = true;
    sessionStorage.setItem('online.guest', '{"url":"x"}'); never.seated = await look(); sessionStorage.removeItem('online.guest');
    localStorage.setItem('online.seated', String(Date.now())); never.otherTab = await look(); localStorage.removeItem('online.seated');
    answer = { busy: true }; never.hosting = await look(); answer = {};
    never.testing = await look({ ...S, status: 'running' });
    eq('never in a game, at Play with friends, in the deck tests, over a dialog, while typing, in a window behind, at a table, while hosting', never,
      { '#/game': 0, '#/online': 0, '#/lab': 0, '#/tournament': 0, decks: 1, game: 0, dialog: 0, typing: 0, away: 0, seated: 0, otherTab: 0, hosting: 0, testing: 0 });
    foot = 640; localStorage.setItem('app.tableCard', '{}'); eq('no place that covers nothing: no card, and none is used up', [await look(), sent.some(x => x.show), localStorage.getItem('app.tableCard')], [0, false, '{}']); foot = 742;
    answer = { card: false }; eq('another window has it', await look(), 0); answer = {};
    first = () => { answer = { tables: [] }; }; eq('the seat went at the last moment', await look(), 0); first = null; answer = {};
    first = () => { active = { tagName: 'INPUT' }; }; eq('they began to type at the last moment', await look(), 0); first = null; active = null;
    const q = clock += 200 * MIN; cards = []; await openTables(S, q); eq('one', cards.length, 1); cards[0].querySelector('[data-ot="no"]').onclick(); eq('Not now is kept', JSON.parse(localStorage.getItem('app.tableCard')).no > 0, true);
    localStorage.setItem('app.tableCard', '{}'); clock += 200 * MIN; cards = []; await openTables(S, clock); cards[0].querySelector('[data-ot="join"]').onclick(); eq('Join asks at that very table', location.hash, '#/online?ask=t' + clock); location.hash = '#/home';
    eq('nothing about me goes out', [...new Set(sent.flatMap(Object.keys))].sort(), ['on', 'relay', 'show']);
    await m.switchTell(false); eq('switched off: no card, and the line is told once', [await look(), sent.map(b => b.on), await look(), sent.length], [0, [false], 0, 0]); localStorage.removeItem('app.settings');
    eq('a build without online play, the light phone app: nothing is asked', [await look({ ...S, online: false }), sent.length, (root.add('lite'), await look()), sent.length], [0, 0, 0, 0]); root.clear();
    // ---- a window behind others: a message of the computer, for whoever allowed it with that click
    const says = [], put = v => localStorage.setItem('app.front', v); let asks = 0, will = 'denied';
    class N { static permission = 'default'; static requestPermission() { asks++; N.permission = will; return Promise.resolve(will); } constructor(t, o) { Object.assign(this, { t, ...o }); says.push(this); } close() { this.closed = true; } }
    set('Notification', N); set('isSecureContext', true); set('window', { focus() {} });
    const behind = async (s = S) => { put('0'); says.length = 0; const n = await look(s); return [n, says.length]; };
    await m.switchTell(true); eq('no: said in one line, and only the card is left', [asks, m.tellSays()], [1, 'Games that fit your deck, never while you play. Your browser blocks messages, so you see them in the menus only.']);
    front = false; eq('refused: nothing from a window behind', await behind(), [0, 0]); document.hidden = true; await behind(); eq('... and one that is not in sight asks nothing', sent.length, 0); document.hidden = false;
    await m.switchTell(false); N.permission = 'default'; will = 'granted'; await m.switchTell(true); await m.switchTell(true); eq('asked by the click only, and once', asks, 2);
    localStorage.setItem('app.tableCard', '{}'); document.hidden = true; answer = { tables: [T('n', { name: 'www.evil.example' })] }; eq('behind: one message, no card', await behind(), [0, 1]);
    eq('its words, without a sound; a name that reads as a link is not said', [says[0].t, says[0].body, says[0].silent, says[0].tag], ['Somebody is looking for 2 more players', 'Bracket 4. Click to see the table.', true, 'proliferate-open']);
    const note = says[0]; says.length = 0; cards = []; await openTables(S, clock + 10 * MIN); eq('one in half an hour, message or card; the same table never again', [says.length, note.closed], [0, undefined]);
    answer = { tables: [] }; await openTables(S, clock + 11 * MIN); eq('the table is gone: so is the message', note.closed, true); answer = {};
    location.hash = '#/home'; await behind(); says[0].onclick(); eq('a click shows the tables; nobody is asked by it', location.hash, '#/online');
    const quietly = {}; location.hash = '#/home';
    localStorage.setItem('app.plays', String(Date.now())); quietly.gameInAnotherWindow = await behind(); localStorage.removeItem('app.plays');
    localStorage.setItem('online.seated', String(Date.now())); quietly.seated = await behind(); localStorage.removeItem('online.seated');
    root.add('in-game'); quietly.game = await behind(); root.clear(); answer = { busy: true }; quietly.hosting = await behind(); answer = {}; quietly.deckTest = await behind({ ...S, status: 'running' });
    says.length = 0; put(String(Date.now())); quietly.anotherInFront = [await look(), says.length]; answer = { card: false }; quietly.anotherHadIt = await behind(); answer = {};
    first = () => { front = true; document.hidden = false; }; quietly.cameBack = await behind(); first = null; front = false; document.hidden = true;
    eq('never while playing in any window, hosting, testing, or while another window has the card', quietly, Object.fromEntries(['gameInAnotherWindow', 'seated', 'game', 'hosting', 'deckTest', 'anotherInFront', 'anotherHadIt', 'cameBack'].map(k => [k, [0, 0]])));
    await behind(); await m.switchTell(false); eq('switched off: the message goes too', says[0].closed, true); eq('... and nothing is asked', [await behind(), sent.map(b => b.on), await behind(), sent.length], [[0, 0], [false], [0, 0], 0]); front = true; document.hidden = false;
    // ---- the same numbers and words elsewhere
    const at = new URL('../../../', import.meta.url), text = p => fs.readFileSync(new URL(p, at), 'utf8');
    eq('no sound and no focus in it', /audio|playAway|\.focus\(|awayNote/.test(text('bridge/web/app/common/opentable.js')), false);
    eq('half an hour in the app too', /CARD_MS = 30 \* 60_000/.test(text('bridge/src/mtgar/bridge/OpenTables.java')), true);
    eq('off by default, one plain line', [/openGames: false/.test(text('bridge/web/app/common/store.js')), text('bridge/web/app/views/settings.js').split("'Tell me when a game opens'").length], [true, 2]);
  } finally { for (const [k, d] of Object.entries(saved)) if (d) Object.defineProperty(globalThis, k, d); else delete globalThis[k]; }
};
