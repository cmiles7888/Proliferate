// The full-screen button of the server version: in the menu (index.html), the phone's "More" sheet (mobile.js) and the
// table's top bar (table.js). Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// The whole page goes full screen, never one element, so windows and notices (they sit in <body>) stay visible.
// Any element with data-fullscreen is such a button. It stays hidden where a page may not do this (Safari on an iPhone)
// and in the app itself: only pages from WebFront have it (html.server = the app, html.served = a friend's join page and table).

const doc = document, page = doc.documentElement;
const can = !!page.matches?.('.server, .served') && !!(doc.fullscreenEnabled || doc.webkitFullscreenEnabled);
const isOn = () => !!(doc.fullscreenElement || doc.webkitFullscreenElement);
const ENTER = 'M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5', EXIT = 'M9 4v5H4M20 9h-5V4M15 20v-5h5M4 15h5v5';

/** The button's picture and words, in a class the place uses for its icons. */
export const fullscreenHtml = (cls, label = '') =>
  `<svg class="${cls}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${ENTER}"/></svg>${label}`;

/** Every button shows what a press does now. Call it after adding one (with its root while that is not in the page yet). */
export function syncFullscreen(root = doc) {
  if (!can) return;
  const on = isOn(), words = on ? 'Exit full screen' : 'Full screen';
  for (const b of root.querySelectorAll('[data-fullscreen]')) {
    b.hidden = false;
    b.title = words;
    b.setAttribute('aria-label', words);
    b.dataset.mlabel = words;   // (the table's "More" menu on a phone shows this)
    b.querySelector('path')?.setAttribute('d', on ? EXIT : ENTER);
    const l = b.querySelector('.label'), s = b.querySelector('.label-short');
    if (l) l.textContent = words;
    if (s) s.textContent = on ? 'Exit full' : 'Full screen';
  }
}

async function toggle() {
  try {
    if (isOn()) await (doc.exitFullscreen || doc.webkitExitFullscreen).call(doc);
    else if (page.requestFullscreen) await page.requestFullscreen({ navigationUI: 'hide' });
    else await page.webkitRequestFullscreen();
  } catch (e) { console.warn('full screen', e); }   // the browser said no: the button still shows the truth
  syncFullscreen();
}

if (can) {   // (elsewhere the buttons stay hidden, as index.html and table.js write them)
  doc.addEventListener('click', e => { if (e.target instanceof Element && e.target.closest('[data-fullscreen]')) toggle(); });
  doc.addEventListener('keydown', e => {   // (the menu's entries are links without an address: Enter and Space press them here)
    if ((e.key !== 'Enter' && e.key !== ' ') || e.repeat || !(e.target instanceof Element) || !e.target.matches('a[data-fullscreen]')) return;
    e.preventDefault(); e.target.click();
  });
  for (const n of ['fullscreenchange', 'webkitfullscreenchange']) doc.addEventListener(n, () => syncFullscreen());   // (also Esc and Android's Back)
  syncFullscreen();
}
