// The passkeys in Settings (server version only): add one for this device, see them all, remove one. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { esc, toast, confirmDialog, promptDialog } from '../common/ui.js';
import { passkeysWork, prepare, list, add, remove, cancelled } from '../common/passkey.js';

const device = () => { const u = navigator.userAgent; return (/iPhone|iPad|Android|Windows|Mac|Linux/.exec(u) || ['This device'])[0]; };
const day = t => new Date(t).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });

export async function mountPasskeys(box) {
  let keys = [];
  const failed = e => { if (!cancelled(e)) toast(e.name === 'InvalidStateError' ? 'This device has a passkey here already.' : e.message, 'bad'); };
  async function paint() {
    try { keys = await list(); } catch { box.hidden = true; return; }   // (no passcode: nothing to sign in to)
    box.hidden = false;
    box.innerHTML = `<div class="set-row"><div class="lbl"><b>Passkeys</b><span>${passkeysWork
      ? 'Sign in with your fingerprint, face or screen lock instead of the setup passcode. The passcode keeps working.'
      : 'Sign in without the passcode. To add one, open this server at an https address with a name.'}</span></div>
      ${passkeysWork ? '<button type="button" class="btn" data-add>Add a passkey</button>' : ''}</div>
      ${keys.map(k => `<div class="set-row"><div class="lbl"><b>${esc(k.name)}</b><span>${esc(k.rp)} · added ${esc(day(k.added))}${k.used ? ` · last used ${esc(day(k.used))}` : ''}</span></div>
        <button type="button" class="btn" data-remove="${esc(k.id)}" aria-label="Remove the passkey ${esc(k.name)}">Remove</button></div>`).join('')}`;
    if (passkeysWork) prepare('add').catch(() => { /* asked again at the press */ });
  }
  box.addEventListener('click', async e => {
    const b = e.target.closest('button');
    if (!b) return;
    try {
      if (b.dataset.remove) {
        const k = keys.find(x => x.id === b.dataset.remove);
        if (!k || !await confirmDialog(`Remove "${k.name}"?`, 'Browsers that signed in with it are signed out. Delete it on the device too.', 'Remove', 'danger')) return;
        await remove(k.id);
      } else if ('add' in b.dataset) {
        const name = await promptDialog('Add a passkey', 'Name of this device', device(), 'Go on');
        if (name === null) return;
        await add(name, keys.filter(k => k.rp === location.hostname).map(k => k.id));
        toast('Passkey added.');
      }
    } catch (err) { failed(err); }
    await paint();
  });
  await paint();
}
