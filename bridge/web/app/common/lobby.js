// Proliferate: "Play with friends" guest side (docs/MULTIPLAYER.md). The lobby protocol to a host's room, over the home
// network (ws://<host>:7780/r/<CODE>) or the relay (wss://<relay>/g/<CODE>). Used by views/online.js and join.html
// (a plain browser on the home network). No app server calls here, so a plain browser can use it too. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.

import { createPulse } from './pulse.js';
import { canUnpack, readPacked } from './packed.js';

export const QUICK_CHAT = ['Good game', 'One sec', 'Your turn', 'Good luck, have fun', 'Nice play!', 'Be right back'];
export const CODE_RE = /^[A-HJ-NP-Z2-9]{6}$/;
export const DEFAULT_PORT = 7780;
/**
 * R15 live-friends (M3): the lobby/guest protocol version (OnlineHost.PROTOCOL). Sent in the hello as "v" with the app
 * version as "app"; a host with another protocol is refused here, and the host refuses a friend with another one, each
 * with an "update to play together" message. Raise both together when a lobby or guest message changes.
 */
export const PROTOCOL = 1;

/** R15 live-friends: the message for a host whose protocol differs from ours ('' = they match). */
export function versionProblem(hostProtocol, hostApp) {
  const p = hostProtocol == null || hostProtocol === '' || !Number.isFinite(Number(hostProtocol)) ? 1 : Number(hostProtocol);   // older hosts send none: 1
  if (p === PROTOCOL) return '';
  const v = hostApp ? ` (${hostApp})` : '';
  return p > PROTOCOL
    ? `Your host's Proliferate${v} is newer than yours, so you can't play together. Update Proliferate, then join again.`
    : `Your host's Proliferate${v} is older than yours, so you can't play together. Ask your host to update, then join again.`;
}

/**
 * What a friend typed -> where to connect. A 6-letter code = online (needs a relay address); anything with a host =
 * home network: "192.168.1.20:7780/K7QP4M", "http://192.168.1.20:7780/r/K7QP4M", "192.168.1.20 K7QP4M".
 * Returns {url, code, via:'home'|'online'}; throws an Error with a friendly message.
 */
export function guestTarget(input, relay) {
  const raw = String(input || '').trim();
  if (!raw) throw new Error('Type the room code (or the address) your host gave you.');
  const plain = raw.replace(/[\s-]/g, '').toUpperCase();
  if (CODE_RE.test(plain)) {
    const base = cleanRelay(relay);
    if (!base) throw new Error('Online codes need a relay server, and none is set up. Ask your host for the home-network address (like 192.168.1.20:7780/' + plain + '), or set a relay address below.');
    return { url: `${base}/g/${plain}`, code: plain, via: 'online' };
  }
  let s = raw.replace(/^(https?|wss?):\/\//i, '');
  let code = '';
  const sp = s.split(/\s+/);
  if (sp.length > 1) { code = sp[sp.length - 1]; s = sp[0]; }
  const slash = s.indexOf('/');
  let hostPart = slash < 0 ? s : s.slice(0, slash);
  const path = slash < 0 ? '' : s.slice(slash);
  if (!code) { const m = path.match(/^\/(?:r\/)?([A-Za-z0-9]{6})\/?$/); if (m) code = m[1]; }
  code = code.toUpperCase();
  if (!CODE_RE.test(code)) throw new Error('That address has no room code. It looks like 192.168.1.20:7780/K7QP4M.');
  if (!/^[A-Za-z0-9.\-]+(:\d{1,5})?$|^\[[0-9a-fA-F:]+\](:\d{1,5})?$/.test(hostPart)) throw new Error("That doesn't look like an address. It looks like 192.168.1.20:7780/K7QP4M.");
  if (!/:\d+$/.test(hostPart)) hostPart += ':' + DEFAULT_PORT;
  return { url: `ws://${hostPart}/r/${code}`, code, via: 'home' };
}

/** "wss://relay.example.org" (no trailing slash) or '' when it isn't a ws:// or wss:// address. */
export function cleanRelay(url) {
  const u = String(url || '').trim().replace(/\/+$/, '');
  return /^wss?:\/\/[A-Za-z0-9.\-\[\]:]+(\/[A-Za-z0-9._~\-\/]*)?$/i.test(u) ? u : '';
}

/**
 * Open the lobby: {send(obj), deck(obj), ready(bool), chat(text), leave(), close(), get state()}.
 * handlers: onLobby(m), onStart(m), onDeckOk(m), onDeckError(text), onChat(m), onNotice(text), onStatus('connecting'|
 * 'open'|'reconnecting'|'closed', text), onGone(text) (refused / kicked / room closed: no more reconnects).
 * Reconnects by itself (1, 2, 4 ... 10 s) with the lobby key, so a dropped Wi-Fi or a relay blip keeps the seat.
 * back = the host's return code (0.3.6): your seat from another device. onGone's second word 'back': the host would take one.
 */
export function connectLobby(url, { room, name, key = '', app = '', back = '', ...on }) {
  const began = Date.now();
  let ws = null, closed = false, retry = 0, timer = 0, lobbyKey = key, backCode = back, opened = false, lastOk = 0, warned = false;
  const call = (f, ...a) => { try { if (typeof on[f] === 'function') on[f](...a); } catch (e) { console.warn(e); } };
  const packs = canUnpack();
  const pulse = createPulse({ answer: text => { if (ws && ws.readyState === 1) ws.send(text); }, limit: 90000 });   // (the host asks here every 20 s)
  const watch = setInterval(() => { if (closed) clearInterval(watch); else pulse.check(); }, 2000);
  function open() {
    if (closed) return;
    call('onStatus', opened ? 'reconnecting' : 'connecting');
    try { ws = new WebSocket(url); } catch (e) { schedule(); return; }
    const my = ws;
    pulse.start(() => { my.close(); my.onclose?.({ code: 1006 }); my.onclose = null; });
    my.onopen = () => { send({ type: 'hello', room, name, key: lobbyKey, v: PROTOCOL, hb: 1, ...(packs ? { pack: 1 } : {}), app: app || '', ...(backCode && !lobbyKey ? { back: backCode } : {}) }); };
    const take = text => {
      if (my !== ws || pulse.heard(text)) return;
      let m; try { m = JSON.parse(text); } catch { return; }
      switch (m.type) {
        case 'lobby': {
          // R15 live-friends (M3): a host with another protocol can't play with us: say so plainly, no reconnects
          const problem = versionProblem(m.protocol, m.app);
          if (problem) { closed = true; clearTimeout(timer); try { my.close(); } catch { /* gone */ } call('onGone', problem, 'version'); break; }
          if (app && m.app && m.app !== app && !warned) { warned = true; call('onNotice', `Your host has Proliferate ${m.app}, you have ${app}. You can play together; if anything looks odd, both update.`); }
          opened = true; lastOk = Date.now(); retry = 0; if (m.key) lobbyKey = m.key; call('onStatus', 'open'); call('onLobby', m); break;
        }
        case 'start': call('onStart', m); break;
        case 'deckOk': call('onDeckOk', m); break;
        case 'deckError': call('onDeckError', m.text || m.error || 'The host refused that deck.'); break;
        case 'chat': call('onChat', m); break;
        case 'notice': call('onNotice', m.text || ''); break;
        case 'refused': case 'kicked': case 'closed': closed = true; call('onGone', m.text || m.error || 'The room closed.', m.back ? 'back' : m.type); break;
        case 'error': call('onNotice', m.error || m.text || 'Error'); break;
      }
    };
    my.onmessage = e => take(e.data);
    my.onclose = ev => {
      if (my !== ws) return;
      if (ev && ev.code === 4000) { closed = true; call('onGone', 'You opened this room in another window.', 'replaced'); return; }
      if (ev && ev.code === 4001) { closed = true; call('onGone', 'The host closed the room.', 'closed'); return; }
      if (closed) { call('onStatus', 'closed'); return; }
      // 0.3.6: with a key you have a seat there: the relay or the host's internet may be back in a minute (ten minutes at most)
      if (!opened && retry >= 2 && !(lobbyKey && Date.now() - began < 600000)) { closed = true; call('onGone', "Couldn't reach that room. Check the code or address, and that the host is still hosting.", 'unreachable'); return; }
      schedule();
    };
    if (packs) readPacked(my, { onText: take, onClose: my.onclose, onBad: () => { my.close(); my.onclose?.({ code: 1006 }); my.onclose = null; } });
  }
  function schedule() {
    if (closed) return;
    clearTimeout(timer);
    const delay = Math.min(10000, 1000 * 2 ** retry);
    retry = Math.min(retry + 1, 5);
    call('onStatus', 'reconnecting', `${opened && retry > 2 ? "Your host's PC doesn't answer. It may be asleep, offline or closed. Your seat is kept. " : ''}Reconnecting in ${Math.round(delay / 1000)} s…`);
    timer = setTimeout(open, delay);
  }
  function send(obj) { if (ws && ws.readyState === 1) { ws.send(JSON.stringify(obj)); return true; } return false; }
  open();
  return {
    send,
    deck: obj => send({ type: 'deck', ...obj }),
    ready: on2 => send({ type: 'ready', ready: !!on2 }),
    chat: text => send({ type: 'chat', text: String(text || '').slice(0, 200) }),
    leave() { send({ type: 'leave' }); closed = true; clearTimeout(timer); setTimeout(() => { try { ws && ws.close(); } catch { /* gone */ } }, 150); },
    close() { closed = true; clearTimeout(timer); try { ws && ws.close(); } catch { /* gone */ } },
    get key() { return lobbyKey; },
    get open() { return !!ws && ws.readyState === 1 && Date.now() - lastOk >= 0; },
  };
}

/**
 * 0.3.6: the rooms this browser has a seat in, so a closed tab gets its seat back: {"url#name": {url, code, name, key, at}}, a room lives 12 hours.
 * By name too: two friends may use one browser, each has a seat.
 * Only the key brings the seat back; nobody else has it.
 */
const ROOMS = 'online.rooms', ROOM_MS = 12 * 3600_000;
function rooms() {
  let all; try { all = JSON.parse(localStorage.getItem(ROOMS) || '{}') || {}; } catch { all = {}; }
  return Object.fromEntries(Object.entries(all).filter(([, r]) => r && r.key && Date.now() - r.at < ROOM_MS).sort((a, b) => b[1].at - a[1].at).slice(0, 8));
}
const keepRooms = all => { try { localStorage.setItem(ROOMS, JSON.stringify(all)); } catch { /* private mode: only while the tab is open */ } };
export function saveRoom(url, { code, name, key }) { keepRooms({ ...rooms(), [url + '#' + name]: { url, code, name, key, at: Date.now() } }); }
/** The seats in this room, or in the newest one (no url): [{url, code, name, key}]. */
export function savedSeats(url) { const all = Object.values(rooms()); return all.filter(r => r.url === (url || all[0].url)); }
/** One seat (its key), or all of a room. */
export function forgetRoom(url, key) { keepRooms(Object.fromEntries(Object.entries(rooms()).filter(([, r]) => r.url !== url || key && r.key !== key))); }
/** Is the seat gone for good (not only open in another window, or the room out of reach)? Then the browser forgets it. */
export const seatGone = why => ['kicked', 'closed', 'back'].includes(why);

/** The table joins with the seat token the host gave out (common/game.js mountGame / table.js read it from here). */
export function rememberSeat(url, token) {
  // 0.3.6: this tab's own first (table.js myToken): two friends in one browser took each other's seat at a reconnect
  try { sessionStorage.setItem('play.token.' + url, token); localStorage.setItem('play.token.' + url, token); } catch { /* private mode: the table asks the lobby again */ }
}

/** One seat row's text: "Gus · Elves (Lathril)". */
export function seatLine(s) {
  const who = s.kind === 'open' ? 'Open seat' : s.name || '';
  const deck = s.deck ? `${s.deck}${s.commander ? ` (${s.commander})` : ''}` : '';
  return { who, deck };
}
