// Proliferate relay for Cloudflare Workers. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
//
// "Play with friends" (docs/MULTIPLAYER.md): the same relay as tools/relay/Relay.java, on Cloudflare. This file is the front door:
// it sorts out what is no relay traffic, and hands the WebSockets to the one Durable Object that holds all rooms (relay.js).
//
//   GET /host        WebSocket of a host          GET /health   "ok"
//   GET /g/<CODE>    WebSocket of a friend        GET /<CODE>   the join page for a friend's browser (a static file, see scripts/)
import { address } from './address.js';
export { Relay } from './relay.js';

const text = (status, t) => new Response(t + '\n', { status, headers: { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store' } });

export default {
  async fetch(request, env) {
    if (request.method !== 'GET') return text(405, 'method not allowed');
    const path = new URL(request.url).pathname;
    if (path === '/health') return text(200, 'ok');
    if (path === '/') return text(200, 'Proliferate relay');
    if (path === '/host' || /^\/g\/[A-Za-z0-9]{6}$/.test(path)) {
      if ((request.headers.get('Upgrade') || '').toLowerCase() !== 'websocket') return text(400, 'WebSocket only');   // (refused here: costs no Durable Object request)
      const to = new Request(request);
      to.headers.set('x-relay-ip', address(request.headers, env.CLIENT_IP_HEADER));   // (always written here: a client can't choose it)
      return env.RELAY.getByName('relay', { locationHint: env.LOCATION || undefined }).fetch(to);
    }
    if (/^\/[A-Za-z0-9]{6}\/?$/.test(path)) return env.ASSETS.fetch(new Request(new URL('/app/join.html', request.url)));
    return text(404, 'not found');
  },
};
