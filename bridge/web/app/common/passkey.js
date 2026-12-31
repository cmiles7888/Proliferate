// Passkeys of the server version (Passkeys.java): the browser's side, for the first page (server.html) and Settings (views/passkeys.js).
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.

/** Browsers have passkeys only at an https address with a name (or localhost), not at one of numbers. */
export const passkeysWork = !!(globalThis.isSecureContext && globalThis.PublicKeyCredential && navigator.credentials) && !/^(\[|[\d.]+$)/.test(location.hostname);

const b64 = buf => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const raw = s => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0));

async function ask(path, body) {
  const r = await fetch(path, body ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) } : {});
  let j = null;
  try { j = await r.json(); } catch { /* not ours */ }
  if (!j || j.ok === false) throw new Error((j && j.error) || (r.status === 401 ? 'Sign in again to go on.' : 'The server did not answer. Try again.'));
  return j;
}

// Fetched before the button is pressed: Safari wants the passkey window to open right at the tap. A challenge lasts five minutes.
const ready = {};
export async function prepare(purpose) {
  const h = ready[purpose];
  if (h && Date.now() - h.at < 4 * 60_000) return h.challenge;
  const { challenge } = await ask(`/passkeys/challenge?for=${purpose}`);
  ready[purpose] = { challenge, at: Date.now() };
  return challenge;
}

/** The person closed the browser's window: nothing to say. */
export const cancelled = e => e && (e.name === 'NotAllowedError' || e.name === 'AbortError');

/** Has the device sign a challenge and sends the answer there. */
async function confirm(path, more) {
  const challenge = raw(await prepare('login'));
  const c = await navigator.credentials.get({ publicKey: { challenge, rpId: location.hostname, userVerification: 'required', timeout: 120_000 } });
  delete ready.login;
  const r = c.response;
  return ask(path, { id: b64(c.rawId), clientData: b64(r.clientDataJSON), authData: b64(r.authenticatorData), signature: b64(r.signature), ...more });
}

/** Signs in; the answer is where to go on. */
export const signIn = async next => (await confirm('/passkeys/login', { next })).next;

/** Passkeys only from now on: a passkey has to say so, which shows that it works. This browser is then signed in with it. */
export const passcodeOff = () => confirm('/passkeys/passcode-off');
export const passcodeOn = () => ask('/passkeys/passcode-on', {});

/** {passkeys, passcodeOff} */
export const list = () => ask('/passkeys');
export const remove = id => ask('/passkeys/remove', { id });

/** Makes a passkey on this device and has the server keep its public half. */
export async function add(name, known = []) {
  const challenge = raw(await prepare('add'));
  const c = await navigator.credentials.create({ publicKey: {
    challenge, rp: { id: location.hostname, name: 'Proliferate' },
    user: { id: crypto.getRandomValues(new Uint8Array(16)), name: 'Proliferate setup', displayName: 'Proliferate setup' },
    pubKeyCredParams: [{ type: 'public-key', alg: -7 }, { type: 'public-key', alg: -257 }],
    authenticatorSelection: { residentKey: 'required', requireResidentKey: true, userVerification: 'required' },
    excludeCredentials: known.map(id => ({ type: 'public-key', id: raw(id) })), timeout: 120_000,
  } });
  delete ready.add;
  const r = c.response, key = r.getPublicKey && r.getPublicKey();
  if (!key) throw new Error("This browser's passkeys don't work here. Try a newer one.");
  return ask('/passkeys/add', { name, id: b64(c.rawId), clientData: b64(r.clientDataJSON), authData: b64(r.getAuthenticatorData()), publicKey: b64(key) });
}
