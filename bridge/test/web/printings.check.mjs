// "Change printing" (common/printfacts.js): what is found, how the game's list and Scryfall's go together, which set code is asked
export default async ({ eq, page }) => {
  const m = await page('common/printfacts.js');
  eq('sets the game names otherwise', ['MB1', 'cfx', 'UGF', 'C21'].map(m.scrySet), ['plst', 'con', 'ugin', 'c21']);
  const p = (set, setName, year, number, tags = [], more = {}) => ({ set, code: set, scry: set.toLowerCase(), setName, year, date: year + '-01-01', number, tags, ...more });
  const list = [p('XLN', 'Tales with cmr Inside', '2024', '1'), p('CMR', 'Commander Legends', '2020', '472'), p('CMM', 'Commander Masters', '2023', '410', ['Borderless']), p('C20', 'Commander 2020', '2020', '252', [], { artist: 'Mike Bierek' }), p('MPS_KLD', 'Kaladesh Inventions', '2016', '24', ['Full art'], { scry: 'mps' })];
  const find = (q, tag) => m.searchPrints(list, q, tag).map(x => x.set);
  eq('nothing typed', find('').length, 5);
  eq('a set name', find('commander legends'), ['CMR']);
  eq('the set of that very name first', m.searchPrints([p('CLB', 'Commander Legends: Battle for Baldur\'s Gate', '2022', '871'), list[1]], 'Commander Legends').map(x => x.set), ['CMR', 'CLB']);
  eq('words in any order', find('legends COMMANDER'), ['CMR']);
  eq('a set code comes first', find('cmr'), ['CMR', 'XLN']);
  eq('a year', find('2020'), ['CMR', 'C20']);
  eq('Scryfall\'s code', find('mps'), ['MPS_KLD']);
  eq('a number', find('#410'), ['CMM']);
  eq('a kind', find('borderless'), ['CMM']);
  eq('an artist', find('bierek'), ['C20']);
  eq('a filter and words', [find('', 'Full art'), find('2020', 'Full art')], [['MPS_KLD'], []]);
  eq('no such', find('zzz'), []);
  eq('the one in the deck, whichever way its set is written', [m.samePrint(list[4], { set: 'MPS_KLD', number: '24' }), m.samePrint(list[4], { set: 'mps', number: 24 }), m.samePrint(list[4], { set: 'CMR', number: '24' })], [true, true, false]);

  const card = (set, collector_number, x = {}) => ({ name: 'Sol Ring', set, collector_number, set_name: set, released_at: '2026-01-01', lang: 'en', finishes: ['foil', 'nonfoil'], image_uris: { normal: `https://cards.scryfall.io/normal/front/${set}${collector_number}.jpg?1` }, ...x });
  const s = m.slim(card('sld', '1494★', { border_color: 'borderless', finishes: ['foil'], lang: 'ja', frame_effects: ['showcase'] }), 'Sol Ring');
  eq('what is kept of a Scryfall card', [s.u, s.t, s.l], ['front/sld1494★.jpg?1', ['Borderless', 'Showcase', 'Foil only'], 'Japanese']);
  eq('two faces: the picture of the one asked for', m.slim({ ...card('isd', '51'), image_uris: undefined, card_faces: [{ name: 'A', image_uris: { normal: 'a' } }, { name: 'B', image_uris: { normal: 'b' } }] }, 'B').u, 'b');
  const own = [{ ...p('CMR', 'Commander Legends', '2020', '472'), tags: undefined, kind: undefined }, { ...p('CMM', 'Commander Masters', '2023', '410'), tags: undefined, kind: 'Borderless' }];
  const scry = [card('cmr', '472'), card('sld', '9'), card('new', '1'), card('cmr', '9', { digital: true })].map(c => m.slim(c, 'Sol Ring'));
  const got = m.mergePrints(own, scry, { sets: ['cmr', 'cmm', 'sld'] });
  eq('Scryfall adds pictures, and printings of sets the game knows', [got.prints.map(x => [x.set, !!x.url, x.tags]), got.unknown], [[['SLD', true, []], ['CMM', false, ['Borderless']], ['CMR', true, []]], 1]);
  eq('offline: the game\'s own list', m.mergePrints(own, []).prints.map(x => x.set), ['CMR', 'CMM']);
};
