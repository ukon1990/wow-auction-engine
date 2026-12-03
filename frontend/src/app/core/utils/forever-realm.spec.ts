import { Realm } from '@api/generated';

import {
  foreverSiblingSlug,
  hasCrafting,
  hasExpansions,
  realmDisplayName,
  realmFactionNote,
  realmHeaderName,
  realmListName,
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
    expect(realmHeaderName(foreverHorde)).toBe('Forever · Normal');
    expect(realmHeaderName(realm())).toBe('Stormrage');
    expect(
      realmDisplayName(realm({ gameVersion: 'forever', ruleset: 'rp-pvp', faction: 'blackwater' })),
    ).toBe('Forever · RP-PvP · Blackwater');
  });

  it('labels MoP Classic realms and hides crafting there', () => {
    const everlook = realm({ name: 'Everlook', slug: 'classic-everlook', gameVersion: 'classic' });

    expect(realmDisplayName(everlook)).toBe('MoP Classic · Everlook');
    expect(hasCrafting(everlook)).toBe(false);
    expect(hasCrafting(realm())).toBe(true);
    expect(hasExpansions('classic')).toBe(true);
  });

  it('drops the version prefix in picker rows', () => {
    expect(realmListName(realm({ name: 'Everlook', gameVersion: 'classic' }))).toBe('Everlook');
    expect(realmListName(foreverHorde)).toBe('Normal · Horde');
  });

  it('finds the sibling house of a faction', () => {
    expect(foreverSiblingSlug(foreverHorde, 'blackwater')).toBe('forever-normal-blackwater');
  });

  it('notes Blackwater as the neutral house', () => {
    expect(realmFactionNote(foreverHorde)).toBe('Horde');
    expect(realmFactionNote(realm({ faction: 'blackwater' }))).toBe('Neutral, cross-faction');
  });

  it('has expansion data only outside Forever', () => {
    expect(hasExpansions('retail')).toBe(true);
    expect(hasExpansions('forever')).toBe(false);
  });
});
