// Proliferate: which host runs this page (R21 android). Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// The Android app's WebView adds "Proliferate-Android/<version>" to its user agent, so this is known at once, before any
// request; GET /api/status also says "platform": "android" (shell.js checks that too). On Android, <html> gets the class
// "android": mobile.css hides what only makes sense on a PC (Open folder, the app's self-update, card downloads).
export const androidApp = /\bProliferate-Android\//.test(navigator.userAgent || '');

/**
 * The server version (docs/UBUNTU-SERVER.md): this page is open on another device than the one Proliferate runs on. WebFront writes the class into
 * the page itself, so it is known at once. mobile.css hides what only works at that computer (Open folder, the app's self-update).
 */
export const onServer = !!globalThis.document?.documentElement?.classList?.contains('server');   // (some checks load this without a page)
/** The game's socket as this page reaches it: the server's own address (ws://127.0.0.1:7779/) means nothing on another device. */
export const socketHere = u => onServer && typeof u === 'string' && /^ws:\/\/127\.0\.0\.1[:/]/.test(u) ? `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws` : u;

// A page on plain http from another computer gets no clipboard from the browser; the old way still copies after a tap.
if (onServer && !navigator.clipboard) {
  const writeText = async t => {
    const a = document.createElement('textarea'), was = document.activeElement;
    a.value = t; a.readOnly = true; a.style.cssText = 'position:fixed;top:0;left:0;opacity:0;font-size:16px';
    ([...document.querySelectorAll('dialog[open]')].pop() || document.body).append(a);
    a.select();
    let ok = false;
    try { ok = document.execCommand('copy'); } finally { a.remove(); was?.focus?.({ preventScroll: true }); }
    if (!ok) throw new Error('not copied');
  };
  try { Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true }); } catch { /* stays without */ }
}

export function markPlatform(name, os) {
  if (name === 'android') document.documentElement.classList.add('android');
  if (os === 'mac') document.documentElement.classList.add('mac');   // 2026-12-20 Mac app: hints say "Mac", not "Windows"
}

if (androidApp) markPlatform('android');
