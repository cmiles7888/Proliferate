// Proliferate: searchable pick list (decks, precons). Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { esc, icon, pips } from './ui.js';

/**
 * makePicker(root, items, opts)
 *   items: [{value, label, colors?, sub?}]
 *   opts: {selected, onPick(value, item), placeholder, maxHeight, label, empty}
 * Returns {set(value), value(), setItems(items)}.
 * 0.3.6 (owner: "it doesn't just pick the deck and then go back to a small format"): a choice folds the list to one row with
 * "Change"; the row opens it again, Esc folds it without a new choice.
 * Keyboard: type in the box, ArrowDown into the list, arrows move, Enter/Space picks.
 */
export function makePicker(root, items, opts = {}) {
  let selected = opts.selected ?? null, all = items;
  root.innerHTML = `
    <div class="search">${icon('search', 'sm')}<input type="search" placeholder="${esc(opts.placeholder || 'Search…')}" aria-label="${esc(opts.label || 'Search')}"></div>
    <div class="list" role="listbox" aria-label="${esc(opts.label || 'Choices')}" style="margin-top:10px;${opts.maxHeight ? 'max-height:' + opts.maxHeight + 'px' : ''}"></div>`;
  const input = root.querySelector('input');
  const list = root.querySelector('.list');

  function draw() {
    const q = input.value.trim().toLowerCase();
    const shown = q ? all.filter(i => i.label.toLowerCase().includes(q) || (i.sub || '').toLowerCase().includes(q)) : all;
    if (!shown.length) {
      list.innerHTML = `<div class="empty small" style="padding:20px">${esc(q ? `Nothing matches “${input.value}”.` : (opts.empty || 'Nothing here yet.'))}</div>`;
      return;
    }
    list.innerHTML = shown.map(i => `<button type="button" class="list-item" role="option" data-v="${esc(i.value)}" aria-selected="${i.value === selected}">
        ${i.colors != null ? pips(i.colors) : ''}<span class="name">${esc(i.label)}</span>${i.sub ? `<span class="dim tiny nowrap">${esc(i.sub)}</span>` : ''}</button>`).join('');
  }
  input.addEventListener('input', draw);
  input.addEventListener('keydown', e => {
    if (e.key === 'ArrowDown') { e.preventDefault(); const f = list.querySelector('.list-item'); f && f.focus(); }
    if (e.key === 'Enter') { e.preventDefault(); const f = list.querySelector('.list-item'); f && f.click(); }
  });
  list.addEventListener('keydown', e => {
    const items = [...list.querySelectorAll('.list-item')];
    const i = items.indexOf(document.activeElement);
    if (e.key === 'ArrowDown' && i < items.length - 1) { e.preventDefault(); items[i + 1].focus(); }
    if (e.key === 'ArrowUp') { e.preventDefault(); i > 0 ? items[i - 1].focus() : input.focus(); }
  });
  list.addEventListener('click', e => {
    const b = e.target.closest('.list-item');
    if (!b) return;
    selected = b.dataset.v;
    list.querySelectorAll('.list-item').forEach(x => x.setAttribute('aria-selected', String(x === b)));
    const byKey = e.detail === 0;
    fold(true); if (byKey) field.focus();   // (the keyboard goes on from the row)
    paintField();   // 0.3.3: the narrow layout's row too: it kept the old name when the window was made narrow later
    opts.onPick && opts.onPick(selected, all.find(i => i.value === selected));
  });
  draw();
  const toChoice = () => { const s = list.querySelector('[aria-selected="true"]'); if (s) requestAnimationFrame(() => { list.scrollTop = s.offsetTop - list.offsetTop - 60; }); };
  function fold(on) {
    on = on && all.some(i => i.value === selected);   // (nothing chosen, or it is gone: the list stays)
    root.classList.toggle('pick-folded', on);
    if (on && input.value) { input.value = ''; draw(); }
  }
  root.addEventListener('keydown', e => { if (e.key === 'Escape' && !root.classList.contains('pick-folded') && all.some(i => i.value === selected)) { e.preventDefault(); e.stopPropagation(); fold(true); field.focus(); } });
  if (selected) toChoice();
  // R29 screens: on a phone the inline search + list (184 precons: a 14,000 px page, or a small box that trapped swipes)
  // is replaced by one row showing the choice; a tap opens a full-screen picker (search on top, the list fills the
  // screen). The row is hidden everywhere else (mobile.css), so the desktop keeps its inline list.
  const field = document.createElement('button');
  field.type = 'button';
  field.className = 'm-pick-field';
  field.setAttribute('aria-haspopup', 'dialog');
  const paintField = () => {
    const it = all.find(i => i.value === selected);
    field.innerHTML = it ? `${it.colors != null ? pips(it.colors) : ''}<span class="name">${esc(it.label)}</span><span class="m-pick-go" aria-hidden="true">Change</span>`
      : `<span class="name dim">${esc(opts.choose || `Choose… (${all.length})`)}</span><span class="m-pick-go" aria-hidden="true">${icon('search', 'sm')}</span>`;
    field.setAttribute('aria-label', `${opts.label || 'Choice'}: ${it ? it.label : 'none chosen'}. Tap to choose.`);
  };
  paintField();
  root.prepend(field);
  fold(true);
  field.addEventListener('click', () => {
    if (document.documentElement.classList.contains('phone')) { openFull(); return; }
    fold(false); toChoice();
    if (!document.documentElement.classList.contains('touch')) input.focus();
  });
  function openFull() {
    const d = document.createElement('dialog');
    d.className = 'modal wide m-full m-picker';
    d.setAttribute('aria-label', opts.label || 'Choose');
    d.innerHTML = `<form method="dialog"><div class="m-body"><h2>${esc(opts.label || 'Choose')}</h2>
      <div class="search">${icon('search', 'sm')}<input type="search" placeholder="${esc(opts.placeholder || 'Search…')}" aria-label="${esc(opts.label || 'Search')}" autocomplete="off" spellcheck="false"></div>
      <div class="list" role="listbox" aria-label="${esc(opts.label || 'Choices')}"></div></div></form>`;
    const q = d.querySelector('input'), box = d.querySelector('.list');
    const paint = () => {
      const t = q.value.trim().toLowerCase();
      const shown = t ? all.filter(i => i.label.toLowerCase().includes(t) || (i.sub || '').toLowerCase().includes(t)) : all;
      box.innerHTML = shown.length ? shown.map(i => `<button type="button" class="list-item" role="option" data-v="${esc(i.value)}" aria-selected="${i.value === selected}">
          ${i.colors != null ? pips(i.colors) : ''}<span class="name">${esc(i.label)}</span>${i.sub ? `<span class="dim tiny nowrap">${esc(i.sub)}</span>` : ''}</button>`).join('')
        : `<div class="empty small" style="padding:20px">${esc(t ? `Nothing matches “${q.value}”.` : (opts.empty || 'Nothing here yet.'))}</div>`;
    };
    q.addEventListener('input', paint);
    q.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); box.querySelector('.list-item')?.click(); } });
    box.addEventListener('click', e => {
      const b = e.target.closest('.list-item');
      if (!b) return;
      selected = b.dataset.v;
      draw(); paintField(); fold(true);
      d.close();
      opts.onPick && opts.onPick(selected, all.find(i => i.value === selected));
    });
    d.addEventListener('close', () => setTimeout(() => d.remove(), 50));
    paint();
    document.body.append(d);
    d.showModal();
    d.tabIndex = -1; d.focus();   // no keyboard pop-up until the search box is tapped
    const s = box.querySelector('[aria-selected="true"]');
    if (s) requestAnimationFrame(() => s.scrollIntoView({ block: 'center' }));
  }
  return {
    value: () => selected,
    set: v => { const same = v === selected; selected = v; draw(); paintField(); if (!same || !all.some(i => i.value === v)) fold(true); },
    setItems: it => { all = it; draw(); paintField(); if (root.classList.contains('pick-folded')) fold(true); },
    /** Opens the list (a filter above it was used). */
    open: () => fold(false),
    input,
  };
}
