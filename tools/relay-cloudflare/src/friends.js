// Proliferate relay for Cloudflare Workers: friends and open tables. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
//
// One sleeping line for each open app (GET /friends). It passes on who is there, friend requests, invites, and the list of tables anybody may
// ask to join. Nothing free: every message is made anew here from checked parts, and the only words of a person in it are a cleaned name.
//
//   Who somebody is    The app has a secret key; the public half's fingerprint is the person ("id", 128 bits) and, shorter, the friend code
//                      (12 letters, 60 bits). Each new line gets a fresh question and signs it: a code or an id alone opens nothing.
//   Who hears what     Only two people who both have each other in their list. The lists are the apps' own: an app says its list when it connects.
//                      One-sided: "wants" = a friend request (told once per line), a friend who is removed while both are there = "gone", else only "off"; a blocked one never hears more than "off".
//   Open tables        A table is on the list only while its room is open here with its host (the room's key proves whose it is) and has a free
//                      seat. The list says name, format, strength, seats; never the room's code. Who wants in knocks; the host's yes brings the code.
//   What is kept       Nothing on disk. In memory, and on each line (so that it survives sleep), what its app said. Gone with the line.
//
// Messages (JSON, "t" = kind), app -> relay:  hi list state refuse invite uninvite answer table find knock unknock let
//                              relay -> app:  prove ready on off ask gone no sent invite uninvite answer table tables knock unknock let
import { cleanName } from './names.js';

const MIN = 60_000;
export const FRAME = 16 * 1024, MAX_FRIENDS = 200, MAX_WANTS = 20, MAX_BLOCKED = 200;
const LINES = 6000, LINES_PER_IP = 16, NEW_PER_MIN = 30;   // (a school or a flat is one address)
const BURST = 60, RATE = 1 / 1000;                         // messages: 60 at once, then one a second; over that the line is cut
const INVITES = 10, KNOCKS = 10, PER_IP = 3;               // a minute for each person; an address may do three times that
const ASKS = 30, ASKS_MS = 10 * MIN;                       // friend requests handed over, for each address
const TABLES_PER_IP = 3, SHOWN = 60;
const PROVE_MS = 20_000;
export const SILENT = 150_000;                             // apps say "P" every minute; it is answered without waking us
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const ID = /^[A-Za-z0-9_-]{22}$/, CODE = /^[A-HJ-NP-Z2-9]{12}$/, ROOM = /^[A-HJ-NP-Z2-9]{6}$/;

const text = new TextEncoder();
const b64 = b => btoa(String.fromCharCode(...b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const unb64 = (s, n) => { try { const b = Uint8Array.from(atob(String(s).replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0)); return b.length === n ? b : null; } catch { return null; } };
const pick = (list, re, max) => new Set((Array.isArray(list) ? list : []).filter(x => typeof x === 'string' && re.test(x)).slice(0, max));
const whole = (n, from, to) => Number.isInteger(n) && n >= from && n <= to ? n : 0;

/** What is signed: made for this relay and this one line, so it is worth nothing anywhere else. */
export const question = (host, nonce) => `proliferate-friends/1\n${host}\n${nonce}`;

/** A public key -> the person: {id, code}. */
export async function person(key) {
  const h = new Uint8Array(await crypto.subtle.digest('SHA-256', key));
  let code = '';
  for (let i = 0, bits = 0, have = 0; code.length < 12; i++) { bits = (bits << 8 | h[i]) & 0xffff; have += 8; while (have >= 5 && code.length < 12) { have -= 5; code += ALPHABET[bits >> have & 31]; } }
  return { id: b64(h.subarray(0, 16)), code };
}

export class People {
  /** relay: {ctx, conns, rooms, send(c, text), end(c, code, why), keep(c, now, must)}; tools: {rate(map, who, max, ms, now), same(a, b)} */
  constructor(relay, { rate, same }) {
    Object.assign(this, { relay, rate, same });
    this.by = new Map();                                   // id -> line
    this.codes = new Map();                                // friend code -> line
    this.listed = new Map();                               // id or code -> the lines that have it in their list
    this.news = new Map(); this.invites = new Map(); this.knocks = new Map(); this.asks = new Map();
    this.timer = 0;
  }

  get lines() { let n = 0; for (const c of this.relay.conns.values()) if (c.kind === 'friend') n++; return n; }

  /** May this address have one more line? null = yes. */
  refuses(ip, now) {
    if (!this.rate(this.news, ip, NEW_PER_MIN, MIN, now)) return 'slow down';
    let all = 0, mine = 0;
    for (const c of this.relay.conns.values()) if (c.kind === 'friend') { all++; if (c.ip === ip) mine++; }
    return mine >= LINES_PER_IP || all >= LINES ? 'too many connections' : null;
  }

  opened(c, host) {
    Object.assign(c, this.fresh());
    c.nonce = b64(crypto.getRandomValues(new Uint8Array(24)));
    c.host = host;
    this.say(c, { t: 'prove', n: c.nonce });
  }

  fresh() { return { p: null, links: new Set(), asked: new Set(), told: '', tokens: BURST }; }

  say(c, m) { this.relay.send(c, JSON.stringify(m)); }
  save(c) { this.relay.keep(c, Date.now(), true); }

  // ------------------------------------------------------------------ sleep

  /** Onto the line's attachment (16 KB at most): lists as one string each. */
  pack(c) {
    if (!c.p) return { nonce: c.nonce, host: c.host };
    const p = c.p;
    return { p: { ...p, friends: [...p.friends].join(''), wants: [...p.wants].join(''), blocked: [...p.blocked].join('') } };
  }

  unpack(c, a) {
    Object.assign(c, this.fresh(), { nonce: a.nonce, host: a.host });
    if (!a.p) return;
    const cut = (s, n) => new Set(s.match(new RegExp(`.{${n}}`, 'g')) || []);
    c.p = { ...a.p, friends: cut(a.p.friends, 22), wants: cut(a.p.wants, 12), blocked: cut(a.p.blocked, 12) };
    this.enter(c);
  }

  /** All lines are here again after sleep: who sees whom, without telling anybody anything. */
  relink() {
    for (const c of this.by.values()) for (const id of c.p.friends) { const q = this.by.get(id); if (q && q !== c && this.mutual(c, q)) { c.links.add(q); q.links.add(c); } }
  }

  // ------------------------------------------------------------------ messages

  async message(c, t) {
    const now = Date.now();
    if (t === 'P') return this.relay.send(c, 'P');         // (only if it was not answered on the way)
    c.tokens = Math.min(BURST, c.tokens + (now - c.last) * RATE);
    c.last = now;
    if (c.tokens-- < 1) return this.relay.end(c, 1008, 'too many messages');
    let m;
    try { m = JSON.parse(t); } catch { m = null; }
    if (!m || typeof m !== 'object' || typeof m.t !== 'string') return this.relay.end(c, 1002, 'bad message');
    if (!c.p) return this.prove(c, m);
    const f = DO.get(m.t);
    if (f) f.call(this, c, m, now);                        // (unknown: a newer app; ignored)
  }

  /** The answer to our question: the public key, and our question signed with the secret one. */
  async prove(c, m) {
    if (m.t !== 'hi' || c.proving) return this.relay.end(c, 1002, 'expected hi');
    c.proving = true;
    const key = unb64(m.key, 65), sig = unb64(m.sig, 64);
    let ok = false, who = null;
    if (key && sig) try {
      const k = await crypto.subtle.importKey('raw', key, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify']);
      ok = await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, k, sig, text.encode(question(c.host, c.nonce)));
      who = await person(key);
    } catch { ok = false; }
    if (!this.relay.conns.has(c.ws)) return;               // (gone meanwhile)
    if (!ok) return this.relay.end(c, 4003, 'not proven');
    const before = this.by.get(who.id), were = before ? [...before.links] : [];
    if (before) { this.leave(before, true); this.relay.end(before, 4000, 'replaced'); }
    c.p = { ...who, name: cleanName(m.name), s: m.s === 'game' ? 'game' : 'online', friends: new Set(), wants: new Set(), blocked: new Set(), table: null, look: false, knock: '' };
    this.lists(c, m);
    this.enter(c);
    this.save(c);
    this.say(c, { t: 'ready', v: 1, id: who.id, code: who.code, name: c.p.name });
    this.relate(c);
    for (const q of were) if (!c.links.has(q)) this.say(q, { t: 'off', id: who.id });
  }

  lists(c, m) {
    c.p.friends = pick(m.friends, ID, MAX_FRIENDS); c.p.friends.delete(c.p.id);
    c.p.wants = pick(m.wants, CODE, MAX_WANTS); c.p.wants.delete(c.p.code);
    c.p.blocked = pick(m.blocked, CODE, MAX_BLOCKED);
  }

  enter(c) {
    this.by.set(c.p.id, c); this.codes.set(c.p.code, c);
    for (const x of [...c.p.friends, ...c.p.wants]) { let s = this.listed.get(x); if (!s) this.listed.set(x, s = new Set()); s.add(c); }
  }

  unlist(c) { for (const x of [...c.p.friends, ...c.p.wants]) { const s = this.listed.get(x); if (s && s.delete(c) && !s.size) this.listed.delete(x); } }

  /** The line is over (quiet: the same person has a new one, whose own list decides who hears what). */
  leave(c, quiet) {
    const p = c.p;
    if (!p || this.by.get(p.id) !== c) return;
    this.by.delete(p.id); this.codes.delete(p.code);
    for (const q of this.listed.get(p.code) || []) q.asked.delete(p.id);   // (their requests are told again to the next line)
    this.unlist(c);
    for (const q of c.links) { q.links.delete(c); if (!quiet) this.say(q, { t: 'off', id: p.id }); }
    c.links.clear();
    if (p.knock) { const h = this.by.get(p.knock); if (h) this.say(h, { t: 'unknock', from: p.id }); }
    if (p.table) this.changed();
  }

  // ------------------------------------------------------------------ who has whom

  has(a, b) { return a.p.friends.has(b.p.id) || a.p.wants.has(b.p.code); }
  apart(a, b) { return a.p.blocked.has(b.p.code) || b.p.blocked.has(a.p.code); }
  mutual(a, b) { return this.has(a, b) && this.has(b, a) && !this.apart(a, b); }
  on(to, c) { this.say(to, { t: 'on', id: c.p.id, code: c.p.code, name: c.p.name, s: c.p.s }); }

  /** After a new line or a new list: everybody it concerns. */
  relate(c) {
    const all = new Set(c.links), p = c.p;
    for (const id of p.friends) all.add(this.by.get(id));
    for (const w of p.wants) all.add(this.codes.get(w));
    for (const x of [p.id, p.code]) for (const q of this.listed.get(x) || []) all.add(q);
    all.delete(undefined); all.delete(c);
    for (const q of all) this.pair(c, q);
  }

  pair(a, b) {
    if (this.mutual(a, b)) {
      if (!a.links.has(b)) { a.links.add(b); b.links.add(a); this.on(a, b); this.on(b, a); }
      return;
    }
    const were = a.links.delete(b);
    if (were) { b.links.delete(a); this.say(a, { t: 'off', id: b.p.id }); this.say(b, { t: 'off', id: a.p.id }); }
    if (this.apart(a, b)) return;                          // blocked: the other one only sees "not online"
    for (const [x, y] of [[a, b], [b, a]]) {
      if (!this.has(x, y)) continue;
      // ("gone" only while both are there and had each other until now: else it would tell anybody with an old id who is online)
      if (x.p.friends.has(y.p.id)) { if (were) this.say(x, { t: 'gone', id: y.p.id }); }
      else if (!x.asked.has(y.p.id) && this.rate(this.asks, x.ip, ASKS, ASKS_MS, Date.now())) { x.asked.add(y.p.id); this.say(y, { t: 'ask', id: x.p.id, code: x.p.code, name: x.p.name }); }
    }
  }

  /** The other end, if it is really there: a PC that fell asleep is noticed here at the latest. */
  there(c, id) {
    const q = this.by.get(id);
    if (!q || !c.links.has(q)) return null;
    if (this.silent(q, Date.now())) { this.relay.end(q, 1001, 'no answer'); return null; }
    return q;
  }

  silent(c, now) {
    const p = this.relay.ctx.getWebSocketAutoResponseTimestamp(c.ws);
    return now - Math.max(c.seen, p ? p.getTime() : 0) > SILENT;
  }

  /** Every sweep: lines that never said who they are, and those that went silent. */
  sweep(now) {
    for (const c of [...this.relay.conns.values()]) if (c.kind === 'friend' && (c.p ? this.silent(c, now) : now - c.at > PROVE_MS)) this.relay.end(c, 1001, 'no answer');
    for (const m of [this.news, this.invites, this.knocks, this.asks]) for (const [who, times] of m) if (now - times[times.length - 1] > ASKS_MS) m.delete(who);
  }

  often(map, c, max, now) { return this.rate(map, c.p.id, max, MIN, now) && this.rate(map, 'ip ' + c.ip, max * PER_IP, MIN, now); }

  // ------------------------------------------------------------------ open tables

  /** A table others may see: its room is open here, its host is there, a seat is free. */
  open(c) {
    const t = c.p.table, r = t && this.relay.rooms.get(t.code);
    return !!(r && r.host && t.free > 0);
  }

  rows(c) {
    const list = [];
    for (const q of this.by.values()) if (q !== c && q.p.table && this.open(q) && !this.apart(c, q)) list.push(q);
    return list.sort((a, b) => a.p.table.at - b.p.table.at).slice(0, SHOWN).map(q => {
      const { id, format, power, people, free } = q.p.table;
      return { id, name: q.p.name, format, power, people, free, ...(c.links.has(q) ? { friend: true } : {}) };
    });
  }

  tables(c) {
    const now = JSON.stringify({ t: 'tables', list: this.rows(c) });
    if (now !== c.told) { c.told = now; this.relay.send(c, now); }
  }

  /** Something about the tables or their rooms changed: whoever looks at the list gets the new one, whoever waits at a door that is gone hears it. */
  changed() {
    if (this.timer) return;
    this.timer = setTimeout(() => {
      this.timer = 0;
      for (const c of [...this.by.values()]) {
        if (c.p.look) this.tables(c);
        if (!c.p.knock) continue;
        const h = this.by.get(c.p.knock);
        if (h && h.p.table && this.open(h)) continue;
        c.p.knock = '';
        this.save(c);
        this.say(c, { t: 'let', ok: false, why: h && h.p.table && !h.p.table.free ? 'full' : 'gone' });
      }
    }, 250);
  }
}

const DO = new Map(Object.entries({
  list(c, m) {
    this.unlist(c);
    this.lists(c, m);
    this.enter(c);
    this.save(c);
    this.relate(c);
    for (const id of [...c.asked]) { const q = this.by.get(id); if (!q || !c.p.wants.has(q.p.code)) c.asked.delete(id); }
    if (c.p.look || c.p.table) this.changed();             // (blocked: gone from each other's list)
  },
  state(c, m) {
    const s = m.s === 'game' ? 'game' : 'online', name = m.name === undefined ? c.p.name : cleanName(m.name);
    if (s === c.p.s && name === c.p.name) return;
    const named = name !== c.p.name;
    Object.assign(c.p, { s, name });
    this.save(c);
    for (const q of c.links) this.on(q, c);
    if (named && c.p.table) this.changed();
  },
  refuse(c, m) {
    const q = this.by.get(m.to);
    if (q && q.p.wants.has(c.p.code)) this.say(q, { t: 'no', code: c.p.code });
  },
  invite(c, m, now) {
    const no = why => this.say(c, { t: 'sent', to: String(m.to).slice(0, 22), ok: false, why });
    const r = ROOM.test(m.code) && this.relay.rooms.get(m.code), free = whole(m.free, 1, 5);
    if (!r || !r.host || !free) return no('room');
    if (!this.often(this.invites, c, INVITES, now)) return no('slow');
    const q = this.there(c, m.to);
    if (!q) return no('away');
    this.say(q, { t: 'invite', from: c.p.id, name: c.p.name, code: m.code, free, format: m.format === 'constructed' ? 'constructed' : 'commander' });
    this.say(c, { t: 'sent', to: q.p.id, ok: true });
  },
  uninvite(c, m) { const q = this.there(c, m.to); if (q) this.say(q, { t: 'uninvite', from: c.p.id }); },
  answer(c, m) { const q = this.there(c, m.to); if (q) this.say(q, { t: 'answer', from: c.p.id, ok: m.ok === true }); },
  table(c, m) {
    const was = c.p.table, no = why => { c.p.table = null; this.save(c); if (was) this.changed(); this.say(c, { t: 'table', ok: false, why }); };
    if (m.open !== true) { if (was) { c.p.table = null; this.save(c); this.changed(); } return; }
    const r = ROOM.test(m.code) && this.relay.rooms.get(m.code), people = whole(m.people, 2, 6);
    if (!r || !r.host || typeof m.key !== 'string' || !this.same(r.key, m.key)) return no('room');
    if (!people) return no('bad');
    if (!was) { let mine = 0; for (const q of this.by.values()) if (q.p.table && q.ip === c.ip) mine++; if (mine >= TABLES_PER_IP) return no('many'); }
    c.p.table = { id: was ? was.id : b64(crypto.getRandomValues(new Uint8Array(9))), at: was ? was.at : Date.now(), code: m.code, format: m.format === 'constructed' ? 'constructed' : 'commander',
      power: whole(m.power, 1, 3), people, free: whole(m.free, 1, people - 1) };
    this.save(c);
    this.changed();
    this.say(c, { t: 'table', ok: true });
  },
  find(c, m) {
    c.p.look = m.on === true;
    c.told = '';
    this.save(c);
    if (c.p.look) this.tables(c);
  },
  knock(c, m, now) {
    const no = why => this.say(c, { t: 'let', ok: false, why });
    if (!this.often(this.knocks, c, KNOCKS, now)) return no('slow');
    const h = [...this.by.values()].find(q => q !== c && q.p.table && q.p.table.id === m.table);
    if (!h || !this.open(h) || this.apart(c, h) || this.silent(h, now)) return no('gone');
    if (c.p.knock && c.p.knock !== h.p.id) DO.get('unknock').call(this, c);
    c.p.knock = h.p.id;
    this.save(c);
    this.say(h, { t: 'knock', from: c.p.id, code: c.p.code, name: c.p.name });
  },
  unknock(c) {
    const h = c.p.knock && this.by.get(c.p.knock);
    c.p.knock = '';
    this.save(c);
    if (h) this.say(h, { t: 'unknock', from: c.p.id });
  },
  /** The host lets somebody in who asked (only then does the room's code go out), or not. */
  let(c, m) {
    const q = this.by.get(m.to);
    if (!q || q.p.knock !== c.p.id) return;
    const ok = m.ok === true && !!c.p.table && this.open(c);
    q.p.knock = '';
    this.save(q);
    this.say(q, ok ? { t: 'let', ok: true, code: c.p.table.code, ...(/^[A-Za-z0-9_-]{16,64}$/.test(m.pass) ? { pass: m.pass } : {}) } : { t: 'let', ok: false, why: m.ok === true ? 'gone' : 'no' });
  },
}));
