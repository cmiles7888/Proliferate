// fb-0533: what attacking costs, before the attack is sent: for every creature, or only for some of them (Nils, Discipline Enforcer)
export default async ({ eq, page }) => {
  const { attackTaxes } = await page('table/decide.js');
  const o = (name, defender, attackTax) => ({ card: { name }, defender, ...(attackTax ? { attackTax } : {}) });
  eq('nothing to pay', attackTaxes([o('Bear', 'Ann'), o('Bear', 'Bob')]), []);
  eq('Propaganda: the same for each creature', attackTaxes([o('Bear', 'Ann', '{2}'), o('Ogre', 'Ann', '{2}'), o('Bear', 'Bob')]), [['Ann', '{2}', '']]);
  eq('Nils: only the creature with counters', attackTaxes([o('Cube', 'Ann', '{8}'), o('Ogre', 'Ann'), o('Cube', 'Bob')]), [['Ann', '{8}', 'Cube']]);
  eq('Nils: each its own number, equal ones once', attackTaxes([o('Cube', 'Ann', '{8}'), o('Ogre', 'Ann', '{1}'), o('Ogre', 'Ann', '{1}')]), [['Ann', '{8}', 'Cube'], ['Ann', '{1}', 'Ogre']]);
};
