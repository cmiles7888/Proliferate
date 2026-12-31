// The passkeys in Settings (server version only): add one for this device, see them all, remove one, turn the passcode off. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { esc, toast, confirmDialog, promptDialog } from '../common/ui.js';
import { passkeysWork, prepare, list, add, remove, cancelled, passcodeOff, passcodeOn } from '../common/passkey.js';

const device = () => { const u = navigator.userAgent; return (/iPhone|iPad|Android|Windows|Mac|Linux/.exec(u) || ['This device'])[0]; };
const day = t => new Date(t).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });

export async function mountPasskeys(box) {
  let keys = [], off = false;
  const here = () => keys.filter(k => k.rp === location.hostname);
  const failed = e => { if (!cancelled(e)) toast(e.name === 'InvalidStateError' ? 'This device has a passkey here already.' : e.message, 'bad'); };
  async function paint() {
    try { ({ passkeys: keys, passcodeOff: off } = await list()); } catch { box.hidden = true; return; }   // (no passcode: nothing to sign in to)
    box.hidden = false;
    box.innerHTML = `<div class="set-row"><div class="lbl"><b>Passkeys</b><span>${passkeysWork
      ? 'Sign in with your fingerprint, face or screen lock instead of the setup passcode.'
      : 'Sign in without the passcode. To add one, open this server at an https address with a name.'}</span></div>
      ${passkeysWork ? '<button type="button" class="btn" data-add>Add a passkey</button>' : ''}</div>
      ${keys.map(k => `<div class="set-row"><div class="lbl"><b>${esc(k.name)}</b><span>${esc(k.rp)} · added ${esc(day(k.added))}${k.used ? ` · last used ${esc(day(k.used))}` : ''}</span></div>
        <button type="button" class="btn" data-remove="${esc(k.id)}" aria-label="Remove the passkey ${esc(k.name)}">Remove</button></div>`).join('')}
      ${off || passkeysWork && here().length ? `<div class="set-row"><div class="lbl"><b>Setup passcode</b><span>${off
        ? 'Turned off: only a passkey signs in.'
        : 'Works beside your passkeys. Turn it off to let only passkeys sign in.'}</span></div>
        <button type="button" class="btn" data-passcode="${off ? 'on' : 'off'}">${off ? 'Turn on' : 'Turn off'}</button></div>` : ''}`;
    if (passkeysWork) for (const p of here().length && !off ? ['add', 'login'] : ['add']) prepare(p).catch(() => { /* asked again at the press */ });
  }
  box.addEventListener('click', async e => {
    const b = e.target.closest('button');
    if (!b) return;
    try {
      if (b.dataset.remove) {
        const k = keys.find(x => x.id === b.dataset.remove);
        if (!k || !await confirmDialog(`Remove "${k.name}"?`, 'Browsers that signed in with it are signed out. Delete it on the device too.', 'Remove', 'danger')) return;
        await remove(k.id);
      } else if (b.dataset.passcode === 'off') {
        if (!await confirmDialog('Turn off the setup passcode?', 'Confirm with your passkey next. Every browser that signed in with the passcode is signed out, and only your passkeys sign in, at the address they were made at. If you lose them all, run "./server.sh passcode on" on the server.', 'Turn off')) return;
        await passcodeOff();
        toast('The passcode is turned off.');
      } else if (b.dataset.passcode === 'on') {
        await passcodeOn();
        toast('The passcode works again.');
      } else if ('add' in b.dataset) {
        const name = await promptDialog('Add a passkey', 'Name of this device', device(), 'Go on');
        if (name === null) return;
        await add(name, here().map(k => k.id));
        toast('Passkey added.');
      }
    } catch (err) { failed(err); }
    await paint();
  });
  await paint();
}
