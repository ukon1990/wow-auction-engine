import {
  defaultCharacterLocation,
  preferredTreeId,
  realmOptionsForRegion,
  resolveProfileTreeId,
} from './profession-profiles.page';

describe('ProfessionProfilesPage tree selection', () => {
  it('selects the specialization tree with the highest exported tree ID', () => {
    expect(
      preferredTreeId([
        { id: 12, externalTreeId: 900 },
        { id: 38, externalTreeId: 700 },
        { id: 21, externalTreeId: 1200 },
      ]),
    ).toBe(21);
  });

  it('has no selection when no specialization trees are available', () => {
    expect(preferredTreeId([])).toBeNull();
  });

  it('keeps the saved profile tree even when another tree has a higher exported ID', () => {
    const trees = [
      { id: 12, externalTreeId: 900 },
      { id: 38, externalTreeId: 1200 },
    ];
    expect(resolveProfileTreeId({ treeId: 12 }, trees)).toBe(12);
  });

  it('falls back to the highest exported tree when the profile has no saved tree', () => {
    const trees = [
      { id: 12, externalTreeId: 900 },
      { id: 38, externalTreeId: 1200 },
    ];
    expect(resolveProfileTreeId({ treeId: null }, trees)).toBe(38);
  });
});

describe('ProfessionProfilesPage realm options', () => {
  const realms = [
    { region: 'eu', slug: 'twisting-nether', name: 'Twisting Nether' },
    { region: 'us', slug: 'area-52', name: 'Area 52' },
    { region: 'eu', slug: 'argent-dawn', name: 'Argent Dawn' },
  ] as const;

  it('offers only realms of the chosen region, sorted by name, keyed by slug', () => {
    expect(realmOptionsForRegion(realms, 'eu')).toEqual([
      { id: 'argent-dawn', label: 'Argent Dawn' },
      { id: 'twisting-nether', label: 'Twisting Nether' },
    ]);
  });

  it('has no options for a region without realms', () => {
    expect(realmOptionsForRegion(realms, 'kr')).toEqual([]);
  });
});

describe('ProfessionProfilesPage default character location', () => {
  const selectedRealm = { region: 'eu', slug: 'argent-dawn' } as const;

  it('preselects the selected realm when the user has not chosen a location yet', () => {
    expect(defaultCharacterLocation(selectedRealm, false)).toEqual({
      region: 'eu',
      realmSlug: 'argent-dawn',
    });
  });

  it('keeps the region or realm the user picked while the realm catalogue loaded', () => {
    expect(defaultCharacterLocation(selectedRealm, true)).toBeNull();
  });

  it('has no default without a selected realm', () => {
    expect(defaultCharacterLocation(null, false)).toBeNull();
  });
});
