// 0.3.6: joining a friend's room: one join is one seat however often it is tried, and a plain word for every way it can fail.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
export default async function ({ eq, page }) {
  const store = () => { const m = new Map(); return { getItem: k => m.has(k) ? m.get(k) : null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k) }; };
  const had = { s: globalThis.sessionStorage, w: globalThis.WebSocket, t: globalThis.setTimeout, i: globalThis.setInterval };
  globalThis.sessionStorage = store();
  const sockets = [], waits = [];
  globalThis.WebSocket = class { constructor(u) { this.url = u; this.readyState = 1; this.sent = []; sockets.push(this); } send(t) { this.sent.push(JSON.parse(t)); } close() { this.readyState = 3; } };
  globalThis.setTimeout = (f, ms, ...a) => { waits.push(() => f(...a)); return waits.length; };
  globalThis.setInterval = () => 0;
  try {
    const l = await page('common/lobby.js'), url = 'ws://x/r/K7QP4M', o = { room: 'K7QP4M', name: 'Ben' };
    const hello = () => { const s = sockets.at(-1); s.onopen(); return s.sent[0]; }, again = () => { sockets.at(-1).onclose({ code: 1006 }); waits.pop()(); };
    const c = l.connectLobby(url, o), first = hello();
    eq('a new join carries a number nobody can guess, and no key', [first.ask?.length >= 32, first.key], [true, '']);
    again();
    eq('the answer got lost: the same number', hello().ask, first.ask);
    c.close();
    l.connectLobby(url, o); eq('Join pressed again: still the same', hello().ask, first.ask);
    sockets.at(-1).onmessage({ data: JSON.stringify({ type: 'lobby', key: 'KEY', protocol: 1, seats: [] }) });
    again();
    const later = hello(); eq('with the key it is no longer sent', [later.key, 'ask' in later], ['KEY', false]);
    l.connectLobby(url, o); eq('the next join has another one', hello().ask === first.ask, false);

    // 0.3.6: the browser link pasted into the app ("Copy this link" on the friend's page) is the online room, not a home address
    const R = 'wss://relay.example.org', to = (t, r = R) => { try { return l.guestTarget(t, r).url; } catch { return 'no'; } }, online = R + '/g/K7QP4M';
    eq('the link, however it comes', ['https://relay.example.org/K7QP4M', 'relay.example.org/k7qp4m', 'K7QP4M', 'Join my Proliferate game: room K7QP4M\nOpen this: https://relay.example.org/K7QP4M\nHave the app?'].map(t => to(t)), [online, online, online, online]);
    eq('home games as before', ['http://192.168.1.20:7780/r/K7QP4M', '192.168.1.20:7780/K7QP4M', '192.168.1.20 K7QP4M'].map(t => to(t)), Array(3).fill('ws://192.168.1.20:7780/r/K7QP4M'));
    eq('no room code: no', to('https://relay.example.org/K7QP4M/more'), 'no');

    // 0.3.6: a deck picked before the line is there, or while it is broken, is not lost
    const room = () => sockets.at(-1).onmessage({ data: JSON.stringify({ type: 'lobby', key: 'KEY', protocol: 1, seats: [] }) }), decks = () => sockets.at(-1).sent.filter(m => m.type === 'deck');
    const c3 = l.connectLobby(url, o); c3.deck({ random: true }); hello(); eq('a deck picked at once waits', decks().length, 0);
    room(); room(); eq('and goes when the room answers, once', decks(), [{ type: 'deck', random: true }]);
    sockets.at(-1).readyState = 3; c3.deck({ precon: 'A' }); c3.deck({ precon: 'B' }); again(); hello(); room(); eq('picked while the line was broken: the last one', decks(), [{ type: 'deck', precon: 'B' }]);
    c3.close();

    // fb-0587: the relay says that the room is gone: no page asks for it for ever
    {
      const on = 'wss://r/g/K7QP4M', end = [], dead = why => { const n = sockets.length; end.length = 0; sockets.at(-1).onclose({ code: 4004, reason: why }); return [end[0]?.[1] || '', end[0]?.[0].slice(0, 26) || '', sockets.length - n]; }, w = { ...o, onGone: (...a) => end.push(a) };
      l.connectLobby(on, w); eq('only the relay is asked why', [sockets.at(-1).url, l.asksWhy(url)], [on + '?why', url]);
      eq('a wrong or old code: said at once', dead('none'), ['unreachable', 'There is no open room with', 0]);
      l.connectLobby(on, w); eq('a host away too long, and no seat there', dead('gone')[0], 'unreachable');
      l.connectLobby(on, { ...w, key: 'KEY' }); eq('with a seat there: the host may come back', dead('gone')[0], ''); waits.pop()(); eq('but not after half an hour', dead('none')[0], 'unreachable');
      l.connectLobby(on, { ...w, key: 'KEY' }); eq('closed by the host: the seat goes', dead('over').slice(0, 2), ['closed', 'Your host has closed this ']);
      eq('other ends mean nothing', [l.deadRoom({ code: 1006, reason: 'none' }), l.deadRoom({ code: 4004, reason: 'x' })], ['', '']);
    }

    // Dec 29, 2026: a try that hangs (the Wi-Fi swallows it) is given up, with a seat also one that nobody answers
    {
      const real = Date.now, every = globalThis.setInterval; let clock = real(), tick = null; Date.now = () => clock; globalThis.setInterval = f => { tick = f; return 0; };
      try {
        const n = () => sockets.length, h = l.connectLobby(url, { ...o, key: 'KEY' }); let a = n(); sockets.at(-1).readyState = 0;
        clock += 14000; tick(); eq('a slow line has its 15 seconds', sockets.at(-1).readyState, 0);
        clock += 2000; tick(); eq('then it is given up', sockets.at(-1).readyState, 3); waits.pop()(); eq('and tried again', n() - a, 1);
        a = n(); hello(); clock += 24000; tick(); eq('the host may take a moment', sockets.at(-1).readyState, 1);
        sockets.at(-1).onmessage({ data: '{"type":"alive"}' }); clock += 2000; tick(); eq('only the relay is heard: given up', sockets.at(-1).readyState, 3); waits.pop()(); eq('and again', n() - a, 1);
        hello(); sockets.at(-1).onmessage({ data: JSON.stringify({ type: 'lobby', key: 'KEY', protocol: 1, seats: [] }) }); clock += 60000; tick(); eq('a quiet room is no dead one', sockets.at(-1).readyState, 1); h.close();
        l.connectLobby(url, o); hello(); clock += 60000; tick(); eq('without a seat nobody is asked twice', sockets.at(-1).readyState, 1);
      } finally { Date.now = real; globalThis.setInterval = every; }
      const { createPulse } = await page('common/pulse.js'); let t = 0, lost = 0; const p = createPulse({ answer() {}, now: () => t }), run = s => { for (let i = 0; i < s; i += 2) { t += 2000; p.check(); } };
      p.start(() => lost++); p.heard('{"type":"hb"}'); run(4); p.hurry(); run(6); eq('the network was gone: a little patience', lost, 0); run(4); eq('then the old line is dropped, not after 25 s', lost, 1);
      p.start(() => lost++); p.heard('{"type":"hb"}'); p.hurry(); run(4); p.heard('{"type":"hb"}'); run(20); eq('a line that lives stays', lost, 1);
    }

    // 0.3.6: the host's line broke for a moment
    const said = [], real = Date.now; let clock = real(); Date.now = () => clock;
    try {
      const c2 = l.connectLobby(url, { ...o, onStatus: s => said.push(s) }); hello(); sockets.at(-1).onmessage({ data: JSON.stringify({ type: 'lobby', key: 'KEY', protocol: 1, seats: [] }) });
      const back = () => { said.length = 0; const n = sockets.length; sockets.at(-1).onclose({ code: 1012, reason: 'host is back' }); waits.pop()(); return [sockets.length - n, ...said]; };
      clock += 6000; eq('the host is back already: connected again without a word', back(), [1]);
      eq('with the key', hello().key, 'KEY'); eq('a line that broke at once is no blip', back(), [1, 'reconnecting', 'reconnecting']);
      c2.close();
    } finally { Date.now = real; }

    const gone = (type, text) => { let t; l.connectLobby(url, { ...o, onGone: x => t = x }); hello(); sockets.at(-1).onmessage({ data: JSON.stringify({ type, text }) }); return t; };
    eq('the host closed it: why, and what now', gone('closed', 'The host closed Proliferate.'), 'The host closed Proliferate. If you want to play on, ask them to open a new room and send you its link.');
    eq('removed', gone('kicked', 'The host removed you from the room.'), 'The host removed you from the room. If that was a mistake, ask them.');
    eq('the host\'s words say it already', gone('closed', 'No seat. Ask them.'), 'No seat. Ask them.');

    globalThis.setTimeout = had.t;
    const asked = [], ok = async u => { asked.push(u); return {}; }, dead = async () => { throw new TypeError('no'); };
    const why = [await l.whyNoRoom(url, 'K7QP4M', ok), await l.whyNoRoom(url, 'K7QP4M', dead), await l.whyNoRoom('wss://r.example/g/K7QP4M', 'K7QP4M', dead), await l.whyNoRoom('wss://r.example/g/K7QP4M', 'K7QP4M', ok)];
    eq('wrong code / the PC is off / no internet: three different reasons', [/no open room with the code K7QP4M/.test(why[0]), /host's PC doesn't answer/.test(why[1]), /Check your internet/.test(why[2]), why[3] === why[0]], [true, true, true, true]);
    eq('each says what to do', why.map(w => /\b(ask|check)\b/i.test(w)), [true, true, true, true]);
    eq('asked at the host, asked at the relay', asked, ['http://x/app/version.json', 'https://r.example/health?rooms']);
    const there = 'wss://r.example/g/K7QP4M', full = await l.whyNoRoom(there, 'K7QP4M', async () => ({ ok: false, status: 503 })), maybe = await l.whyNoRoom(there, 'K7QP4M', async (u, o) => { if (o.mode === 'cors') throw new TypeError('no'); return { ok: false, type: 'opaque' }; });
    eq('the rooms are full: never "no such room"', [/too busy/.test(full), /no open room/.test(full), /no open room.*too busy/.test(maybe)], [true, false, true]);

    // 0.3.8: the host's program was started again and has no such room: said only when it says so itself
    const says = (status, t) => async u => { asked.push(u); return { status, text: async () => t }; }, HOME = 'ws://192.168.1.20:7780/r/K7QP4M';
    asked.length = 0;
    eq('the host answers and the room is gone', [await l.roomOver(HOME, says(404, '<h1>No room here</h1>')), asked], ["Your host's Proliferate is running, but this game is no longer there.", ['http://192.168.1.20:7780/r/K7QP4M']]);
    eq('the room is there / nobody answers / somebody else answers / online: not said', [await l.roomOver(HOME, says(200, 'join')), await l.roomOver(HOME, dead), await l.roomOver(HOME, says(404, 'Not found')), await l.roomOver('wss://r.example/g/K7QP4M', says(404, 'No room here'))], ['', '', '', '']);

    l.muted.set('Gus', true); l.muted.set('Olga', true); l.muted.set('Olga', false);
    eq('muted: one person, by name', [l.muted.has('Gus'), l.muted.has('Olga'), l.muted.list()], [true, false, ['Gus']]);
    eq('the button is safe with any name', /<b>/.test(l.muteButton('<b>"x')), false);
  } finally { Object.assign(globalThis, { sessionStorage: had.s, WebSocket: had.w, setTimeout: had.t, setInterval: had.i }); }
}
