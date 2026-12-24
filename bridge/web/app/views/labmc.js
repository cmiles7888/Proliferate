// Proliferate: Deck Lab "Monte Carlo" tab. Simulates many opening hands of the deck on the
// left and shows what that means for its lands: the average number of lands in a hand, how
// often each land count comes up, and how the simulation compares with the exact expectation.
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { esc, icon, toast } from '../common/ui.js';
import { lookupMany, isLand } from '../common/cards.js';
import { deckCards } from '../common/deckeditor.js';
import { barChart } from '../common/charts.js';

const DEFAULT_SIMS = 1000;
const MAX_SIMS = 50000;

/** The library as one name per card, commanders out (the same deck the sample hand deals). */
function libraryOf(r) {
  const cmd = [...(r && r.commanders) || []];
  const lib = [];
  for (const c of deckCards(r)) {
    let n = c.count;
    const ci = cmd.indexOf(c.name);
    if (ci >= 0) { n--; cmd.splice(ci, 1); }
    for (let i = 0; i < n; i++) lib.push(c.name);
  }
  return lib;
}

/** Deal `sims` random opening hands from the library and count their lands.
 *  lib: one card name per card; isLandMap: name -> boolean; handSize: cards dealt (7).
 *  Returns { avg, counts, maxK }: counts[k] = number of hands with exactly k lands. */
function simulate(lib, isLandMap, sims, handSize) {
  const n = lib.length;
  const totalLands = lib.reduce((a, name) => a + (isLandMap.get(name) ? 1 : 0), 0);
  const maxK = Math.min(handSize, totalLands);
  // cards that are lands, by library position: shuffling positions keeps the flags in step
  const isLandAt = Uint8Array.from(lib, name => isLandMap.get(name) ? 1 : 0);
  const order = Uint32Array.from({ length: n }, (_, i) => i);
  const counts = new Array(maxK + 1).fill(0);
  let sum = 0;
  for (let s = 0; s < sims; s++) {
    for (let i = n - 1; i > 0; i--) {   // Fisher–Yates shuffle of the positions
      const j = Math.floor(Math.random() * (i + 1));
      const t = order[i]; order[i] = order[j]; order[j] = t;
    }
    let lands = 0;
    for (let i = 0; i < handSize; i++) lands += isLandAt[order[i]];
    counts[lands]++;
    sum += lands;
  }
  return { avg: sum / sims, counts, maxK };
}

/** renderMonteCarlo(body, {editor, name(), format()}) -> cleanup */
export function renderMonteCarlo(body, ctx) {
  const ed = ctx.editor;
  let alive = true, seq = 0;
  let data = null;   // { lib, isLandMap, lands, total, handSize, unknown }
  let sims = DEFAULT_SIMS;

  async function load() {
    const my = ++seq;
    if (!ed.text().trim()) {
      body.innerHTML = `<div class="empty">${icon('decks', 'lg')}<h3>No deck yet</h3><p>Paste a list on the left to simulate its opening hands.</p></div>`;
      return;
    }
    const r = ed.result;
    if (!r) {
      body.innerHTML = ed.error
        ? `<div class="notice bad">${icon('warn')}<div>${esc(ed.error.message)}</div></div>`
        : `<div class="row small dim"><span class="spinner"></span> Checking the list…</div>`;
      return;
    }
    const lib = libraryOf(r);
    if (!lib.length) {
      body.innerHTML = `<div class="empty">${icon('decks', 'lg')}<h3>No cards to deal</h3><p>The list has no cards besides the commander.</p></div>`;
      return;
    }
    body.innerHTML = `<div class="row small dim"><span class="spinner"></span> Looking up card details…</div>`;
    let res;
    try { res = await lookupMany([...new Set(lib)]); } catch (e) { res = { cards: new Map(), error: e }; }
    if (!alive || my !== seq) return;
    if (!res || !res.cards) {
      body.innerHTML = `<div class="notice bad">${icon('warn')}<div>${esc((res && res.error && res.error.message) || 'Card details did not load.')}</div></div>`;
      return;
    }
    // lands come from the card database; a name it does not know is left out of the count (as the hand tab does)
    const isLandMap = new Map();
    let unknown = 0;
    for (const name of new Set(lib)) {
      const c = res.cards.get(name);
      isLandMap.set(name, !!(c && c.found && isLand(c)));
      if (!c || !c.found) unknown++;
    }
    const lands = lib.reduce((a, name) => a + (isLandMap.get(name) ? 1 : 0), 0);
    data = { lib, isLandMap, lands, total: lib.length, handSize: Math.min(7, lib.length), unknown };
    draw();
  }

  function draw() {
    const d = data;
    const exact = d.lands * d.handSize / d.total;
    const result = simulate(d.lib, d.isLandMap, sims, d.handSize);
    const pct = k => result.counts[k] ? (100 * result.counts[k] / sims) : 0;
    const items = result.counts.map((count, k) => ({
      label: String(k),
      value: Math.round(1000 * count / sims) / 10,
      tip: `${k} land${k === 1 ? '' : 's'}: ${count} of ${sims} hands (${(100 * count / sims).toFixed(1)}%)`,
    }));
    const zeroPct = pct(0);
    body.innerHTML = `
      <p class="small dim" style="margin:0 0 12px">Each simulation shuffles the library and deals ${d.handSize} cards, then counts the lands in that hand. ${sims.toLocaleString()} simulated hands; no mulligans.</p>
      ${d.unknown ? `<div class="notice warn" style="margin-bottom:12px">${icon('warn')}<div>${d.unknown} card name${d.unknown === 1 ? '' : 's'} had no details from the server, so ${d.unknown === 1 ? 'it counts' : 'they count'} as non-land.</div></div>` : ''}
      <div class="stat-tiles">
        <div class="stat" title="Lands in the library: every card the deck draws from"><div class="k">Lands in library</div><div class="v">${d.lands} <small>of ${d.total}</small></div></div>
        <div class="stat" title="Average lands in the opening hand, over all simulated hands"><div class="k">Average in hand</div><div class="v">${result.avg.toFixed(2)}</div></div>
        <div class="stat" title="The exact expected number: lands × hand size ÷ library size. The simulation should land close to it."><div class="k">Exact expectation</div><div class="v">${exact.toFixed(2)}</div></div>
        <div class="stat" title="Opening hands with no land at all"><div class="k">No-land hands</div><div class="v">${zeroPct.toFixed(1)}<small>%</small></div></div>
      </div>
      <section aria-label="Lands in the opening hand distribution">
        <div class="row between"><h3>Lands in the opening hand</h3><span class="tiny dim">share of the ${sims.toLocaleString()} hands (%)</span></div>
        <div id="mcChart"></div>
      </section>
      <div class="row" style="margin-top:14px;gap:10px;flex-wrap:wrap">
        <label class="small dim" for="mcSims">Simulations</label>
        <input type="number" id="mcSims" value="${sims}" min="100" max="${MAX_SIMS}" step="100" aria-label="Number of simulated hands">
        <button type="button" class="btn primary" data-act="run">${icon('shuffle', 'sm')} Simulate again</button>
        <button type="button" class="btn" data-act="reset">Reset to ${DEFAULT_SIMS.toLocaleString()}</button>
      </div>`;
    body.querySelector('#mcChart').appendChild(barChart(items, { ariaLabel: 'Share of simulated hands by number of lands' }));
    body.querySelector('[data-act="run"]').onclick = () => {
      const n = Math.round(Number(body.querySelector('#mcSims').value));
      if (!(n >= 100 && n <= MAX_SIMS)) { toast(`Pick between 100 and ${MAX_SIMS.toLocaleString()} simulations.`, 'warn'); return; }
      sims = n;
      draw();
    };
    body.querySelector('[data-act="reset"]').onclick = () => { sims = DEFAULT_SIMS; draw(); };
  }

  load();
  return () => { alive = false; };
}
