// Names that strangers read (open tables, friend requests): no rude words, no links or addresses. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// The app has the same rules and the same two lists (bridge/src/mtgar/bridge/CleanNames.java); friendslist.check.mjs compares them.
const ANYWHERE = 'nigger nigga faggot kike wetback fuck cunt whore rapist hitler nazi pussy penis vagina porn shithead bitch asshole dickhead kkk'.split(' ');
const ALONE = 'fag fags gook chink spic coon tranny retard shit slut rape cock dick cum tits anal nazis heil jizz twat wank'.split(' ');
const LETTER = { 0: 'o', 1: 'i', 3: 'e', 4: 'a', 5: 's', 7: 't', '@': 'a', $: 's', '!': 'i' };

export function rude(name) {
  const plain = String(name).normalize('NFKD').toLowerCase().replace(/[013457@$!]/g, c => LETTER[c]).replace(/[^a-z ]/g, '');
  const glued = plain.replace(/ /g, '');
  return ANYWHERE.some(w => glued.includes(w)) || plain.split(' ').some(w => ALONE.includes(w)) || ALONE.includes(glued);
}

/** At most 24 characters, plain ones. A name that is rude, or a link, an e-mail address or a phone number, becomes "Player". */
export function cleanName(raw) {
  let n = String(raw ?? '').replace(/[\p{C}\p{Z}\s]+/gu, ' ').replace(/[<>"`\\]/g, '').trim();
  n = [...n].slice(0, 24).join('').trim();
  if (!n || /^you$/i.test(n)) return 'Player';
  if (rude(n) || /:\/\/|www\.|[a-z0-9-]\.[a-z]{2,}|\S@\S|(?:\d[ .-]?){7,}/i.test(n)) return 'Player';
  return n;
}
