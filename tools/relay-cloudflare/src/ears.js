// Proliferate relay for Cloudflare Workers: who only listens for open tables. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
//
// GET /opentables: a line that says nothing and hears the open tables, for the small card "Smiles is looking for 2 more players" in the app's menus
// (docs/MULTIPLAYER.md, "Somebody needs players"). No name, no key, no friend code; nothing about it is stored. Its address counts for the limits, as everywhere.
//
//   What it costs   One request to the Worker and one to the object for each line, and then nothing: the object sleeps, what we send is free, and "P" is
//                   answered without waking us. So a listener is no line of friends.js or relay.js and has no object in our memory: only its socket, by a tag.
//   What it hears   {"t":"tables","list":[...]} at the start if there are any, and when the list changed, at most once in PAUSE (a host who opens and closes
//                   a table all the time wakes nobody more often). by = a scrambled number that only somebody who knows the host's friend code can check:
//                   so the app leaves out whom the player blocked, without us hearing the list of the blocked.
//   Switched off    LISTENERS = "0": refused; the apps try again rarely and say nothing.
const EAR = 'ear', SHOWN = 20, PER_IP = 16, LISTENERS = 2000, PAUSE = 5000, SILENT = 150_000, BEHIND = 64 * 1024;

export const by = async (table, code) => [...new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(table + '\n' + code))).subarray(0, 4)].map(b => b.toString(16).padStart(2, '0')).join('');

export class Ears {
  constructor(relay, max) { Object.assign(this, { relay, ctx: relay.ctx, max: /^\d+$/.test(max ?? '') ? Number(max) : LISTENERS, told: '[]', timer: 0 }); }

  get any() { return this.ctx.getWebSockets(EAR).length > 0; }

  /** May this address have one more? null = yes. */
  refuses(ip) {
    if (this.ctx.getWebSockets(EAR + ' ' + ip).length >= PER_IP) return 'too many connections';
    if (this.ctx.getWebSockets(EAR).length < this.max) return null;
    this.clean();
    return 'too many connections';                         // (this one comes back later; the silent ones are gone then)
  }

  async open(ip) {
    const [client, ws] = Object.values(new WebSocketPair());
    this.ctx.acceptWebSocket(ws, [EAR, EAR + ' ' + ip]);
    ws.serializeAttachment({ ear: Date.now() });
    const l = await this.list();
    if (l !== '[]') this.send(ws, l);
    return new Response(null, { status: 101, webSocket: client });
  }

  /** It said something: nobody who listens does. */
  spoke(ws) { if (this.ctx.getTags(ws).includes(EAR)) try { ws.close(1008, 'only listening here'); } catch { /* closed */ } }

  async list() {
    const { people } = this.relay;
    return JSON.stringify(await Promise.all(people.shown(null).slice(0, SHOWN).map(async q => ({ ...people.row(q), by: await by(q.p.table.id, q.p.code) }))));
  }

  /** The open tables may have changed (friends.js). */
  changed() {
    if (this.timer || !this.any) return;
    this.timer = setTimeout(async () => {
      this.timer = 0;
      const l = await this.list();
      if (l === this.told) return;
      this.told = l;
      this.clean();
      for (const ws of this.ctx.getWebSockets(EAR)) this.send(ws, l);
    }, PAUSE);
  }

  send(ws, l) { try { if (ws.bufferedAmount > BEHIND) ws.close(1013, 'too slow'); else ws.send(`{"t":"tables","list":${l}}`); } catch { /* closed */ } }

  /** Apps say "P" every minute: who didn't for so long is gone (a PC that fell asleep). */
  clean() {
    const now = Date.now();
    for (const ws of this.ctx.getWebSockets(EAR)) if (now - Math.max(ws.deserializeAttachment()?.ear || 0, this.ctx.getWebSocketAutoResponseTimestamp(ws)?.getTime() || 0) > SILENT) try { ws.close(1001, 'no answer'); } catch { /* closed */ }
  }
}
