import { Realm } from '@api/generated';

import {
  hasExpansions,
  realmDisplayName,
  realmFactionNote,
  withoutTsmFields,
} from './forever-realm';

function realm(overrides: Partial<Realm> = {}): Realm {
  return {
    region: 'eu',
    name: 'Stormrage',
    slug: 'stormrage',
    gameVersion: 'retail',
    category: 'PvP',
    locale: 'en_GB',
    timezone: 'Europe/Paris',
    ...overrides,
  };
}

const foreverHorde = realm({
  slug: 'forever-normal-horde',
  gameVersion: 'forever',
  ruleset: 'normal',
  faction: 'horde',
});

describe('forever-realm', () => {
  it('labels retail realms by name and Forever houses by ruleset and faction', () => {
    expect(realmDisplayName(realm())).toBe('Stormrage');
    expect(realmDisplayName(foreverHorde)).toBe('Forever · Normal · Horde');
    expect(
      realmDisplayName(realm({ gameVersion: 'forever', ruleset: 'rp-pvp', faction: 'blackwater' })),
    ).toBe('Forever · RP-PvP · Blackwater');
  });

  it('notes Blackwater as the neutral house', () => {
    expect(realmFactionNote(foreverHorde)).toBe('Horde');
    expect(realmFactionNote(realm({ faction: 'blackwater' }))).toBe('Neutral, cross-faction');
  });

  it('has expansion data only outside Forever', () => {
    expect(hasExpansions('retail')).toBe(true);
    expect(hasExpansions('forever')).toBe(false);
  });

  it('drops TSM fields only for Forever', () => {
    const columns = [
      { id: 'itemName' },
      { id: 'saleRate' },
      { id: 'saleRatePercent' },
      { id: 'soldPerDay' },
    ];

    expect(withoutTsmFields(columns, false)).toEqual(columns);
    expect(withoutTsmFields(columns, true)).toEqual([{ id: 'itemName' }]);
  });
});
