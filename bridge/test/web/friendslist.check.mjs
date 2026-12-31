// The rules both sides must have the same: the names' lists (relay and app), the ready phrases (app and page), the names of names.json; and what common/lobby.js says in its hello.
import fs from 'node:fs'; import path from 'node:path'; import { pathToFileURL } from 'node:url';
export default async ({ eq, page, root }) => {
  const java = f => fs.readFileSync(path.join(root, 'bridge/src/mtgar/bridge', f), 'utf8'), relay = path.join(root, 'tools/relay-cloudflare');
  const names = java('CleanNames.java'), js = fs.readFileSync(path.join(relay, 'src/names.js'), 'utf8');
  for (const l of ['ANYWHERE', 'ALONE', 'FINE']) eq(`names: ${l} is the same in the app and the relay`, new RegExp(l + ' = List\\.of\\("([^"]+)"').exec(names)?.[1], new RegExp(l + " = '([^']+)'").exec(js)?.[1]);
  eq('names: the same web endings', /\\\.\((com\|[^)]+)\)/.exec(names)?.[1], /\\\.\((com\|[^)]+)\)/.exec(js)?.[1]);
  const { cleanName } = await import(pathToFileURL(path.join(relay, 'src/names.js')).href);
  for (const [n, want] of Object.entries(JSON.parse(fs.readFileSync(path.join(relay, 'test/names.json'), 'utf8')))) eq('the name ' + JSON.stringify(n), cleanName(n), want);
  const { QUICK_CHAT, connectLobby, talk, typed, readable, chatNote, muted } = await page('common/lobby.js');
  eq('the ready phrases of the page are the ones the host lets through', [.../READY_WORDS = java\.util\.Set\.of\((.+?)\);/.exec(java('OnlineHost.java'))[1].matchAll(/"([^"]+)"/g)].map(m => m[1]).sort(), [...QUICK_CHAT].sort());

  // typed chat at a table with strangers: the host says "typing"; one from before 0.3.9 says only "quick"
  const kept = [globalThis.localStorage, globalThis.sessionStorage], store = () => { const m = new Map(); return { getItem: k => m.get(k) ?? null, setItem: (k, v) => { m.set(k, String(v)); }, removeItem: k => { m.delete(k); } }; };
  globalThis.localStorage = store(); globalThis.sessionStorage = store();
  try {
    const words = { from: 'Ben', text: 'hello there' }, ready = { from: 'Ben', text: 'Good game' };
    eq('typed lines are read, also among strangers', [readable(words, true), readable(words, false)], [true, true]);
    typed.hidden = true; eq('Hide chat: only the ready phrases among strangers; friends are not touched', [readable(words, true), readable(ready, true), readable(words, false), typed.hidden], [false, true, true, true]);
    typed.hidden = false; muted.set('Ben', true); eq('Mute counts everywhere, for every line', [readable(words, true), readable(ready, true), readable(ready, false)], [false, false, false]); muted.set('Ben', false);
    eq('the quiet line', [{ typing: true }, { typing: false, phrases: true }, { typing: false }, {}].map(chatNote), ['Keep it friendly. You can mute anyone.', 'At this table there are only the ready phrases.', 'You have the ready phrases at this table.', 'Anybody can join this table, so there are only the ready phrases.']);
  } finally { [globalThis.localStorage, globalThis.sessionStorage] = kept; }
  eq('one switch for typed chat, and it is on', /static final String DEFAULT = "(\w+)"/.exec(java('TableChat.java'))[1], 'on');

  // the hello: signed for this room and this join; without an answer it still goes out
  const real = globalThis.WebSocket, sent = []; let sock;
  globalThis.WebSocket = class { constructor() { sock = this; this.readyState = 0; setTimeout(() => { this.readyState = 1; this.onopen(); }, 5); } send(t) { sent.push(JSON.parse(t)); } close() { this.readyState = 3; } };
  try {
    const asked = [], on = (o = {}) => connectLobby('wss://relay.example/g/K7QP4M', { room: 'K7QP4M', name: 'Gus', ...o }), wait = ms => new Promise(r => setTimeout(r, ms));
    let l = on({ pass: 'P'.repeat(24), prove: async (room, ask) => { asked.push([room, ask]); return 'SIGNED'; } }), text = ''; await wait(40);
    eq('proof, pass and number are in the hello, for this room', [sent[0].friend, sent[0].pass, asked[0][0], asked[0][1] === sent[0].ask], ['SIGNED', 'P'.repeat(24), 'K7QP4M', true]); l.close();
    l = on({ prove: async () => { throw new Error('busy'); } }); await wait(40); eq('no proof: in as anybody', [sent[1].type, 'friend' in sent[1], 'pass' in sent[1]], ['hello', false, false]); l.close();
    l = on({ key: 'KEY', prove: async () => 'SIGNED' }); await wait(40); eq('back to a seat: the key is enough', [sent[2].key, 'friend' in sent[2], 'ask' in sent[2]], ['KEY', false, false]); l.close();
    const had = globalThis.sessionStorage; globalThis.sessionStorage = store(); l = on(); await wait(40);
    const may = more => { sock.onmessage({ data: JSON.stringify({ type: 'lobby', protocol: 1, seats: [], ...more }) }); return talk.free; };
    eq('may people type: friends yes; strangers only if the host reads the lines', [may({}), may({ quick: true }), may({ quick: true, typing: true }), may({ quick: true, typing: false })], [true, false, true, false]); l.close(); globalThis.sessionStorage = had;
    l = on({ onWaiting: t => { text = t; } }); await wait(40); sock.onmessage({ data: '{"type":"waiting","text":"The host is asked."}' }); eq('the host is asked: the page hears it', text, 'The host is asked.'); l.close();
  } finally { globalThis.WebSocket = real; }
};
