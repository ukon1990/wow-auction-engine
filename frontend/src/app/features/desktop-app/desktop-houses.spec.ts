import { Realm, RealmDetail } from '@api/generated';
import { TradewrightUpload } from '../../utilities/process';

import {
  characterRealms,
  findRealm,
  housesOfRealm,
  scanRegion,
  uniqueHouses,
} from './desktop-houses';

function upload(overrides: Partial<TradewrightUpload> = {}): TradewrightUpload {
  return {
    gameVersion: 'retail',
    addonVersion: '1.3.0',
    formats: {},
    collectorId: null,
    characters: [
      { name: 'Ane', realm: 'TwistingNether', faction: 'horde' },
      { name: 'Bo', realm: 'TwistingNether', faction: 'horde' },
      { name: 'Cy', realm: 'Draenor', faction: 'alliance' },
    ],
    files: [],
    counts: {} as TradewrightUpload['counts'],
    sections: {
      holdings: {},
      warbandBank: null,
      ledgerEvents: [],
      income: {},
      salvageLog: [],
      walletHistory: {},
      sources: null,
      scans: null,
      professionsByCharacter: {},
    },
    ...overrides,
  };
}

function realm(overrides: Partial<Realm>): Realm {
  return {
    region: 'eu',
    name: 'Draenor',
    category: '',
    slug: 'draenor',
    locale: 'en_GB',
    timezone: 'Europe/Paris',
    gameVersion: 'retail',
    ...overrides,
  };
}

describe('scanRegion', () => {
  it('reads the region of most scan keys', () => {
    const scans = {
      items: { '3:1305:3371': {}, '3:1305:2589': {}, '1:60:3371': {} },
      commodities: { '3:2589': {} },
    };
    const parsed = upload({ sections: { ...upload().sections, scans } });

    expect(scanRegion(parsed)).toBe('eu');
  });

  it('is null without scans', () => {
    expect(scanRegion(upload())).toBeNull();
  });
});

describe('characterRealms', () => {
  it('lists each Retail realm once', () => {
    expect(characterRealms(upload(), {})).toEqual([
      { gameVersion: 'retail', realmName: 'TwistingNether' },
      { gameVersion: 'retail', realmName: 'Draenor' },
    ]);
  });

  it('maps Forever characters to their ruleset and faction house, skipping unknown ones', () => {
    const forever = upload({
      gameVersion: 'forever',
      characters: [
        { name: 'Ane', realm: 'Nightslayer', faction: 'horde' },
        { name: 'Bo', realm: 'Nightslayer', faction: 'neutral' },
        { name: 'Cy', realm: 'Dreamscythe', faction: 'alliance' },
      ],
    });

    expect(characterRealms(forever, { Nightslayer: 'pvp' })).toEqual([
      { gameVersion: 'forever', slug: 'forever-pvp-horde' },
    ]);
  });
});

describe('findRealm', () => {
  const catalogue = [
    realm({ name: 'Twisting Nether', slug: 'twisting-nether' }),
    realm({ name: 'Draenor', slug: 'draenor', region: 'us' }),
    realm({ name: 'Normal', slug: 'forever-pvp-horde', gameVersion: 'forever' }),
  ];

  it('matches the addon realm name without spaces in the region', () => {
    expect(
      findRealm({ gameVersion: 'retail', realmName: 'TwistingNether' }, 'eu', catalogue)?.slug,
    ).toBe('twisting-nether');
    expect(findRealm({ gameVersion: 'retail', realmName: 'Draenor' }, 'eu', catalogue)).toBeNull();
  });

  it('matches Forever houses by slug', () => {
    expect(
      findRealm({ gameVersion: 'forever', slug: 'forever-pvp-horde' }, 'eu', catalogue)?.name,
    ).toBe('Normal');
  });
});

describe('housesOfRealm', () => {
  it('returns the realm house and the commodity house', () => {
    const detail = {
      realm: realm({}),
      auctionHouse: { connectedRealmId: 1305 },
      commodity: { connectedRealmId: -3 },
    } as RealmDetail;

    expect(housesOfRealm(detail)).toEqual([
      { region: 'eu', auctionHouseId: 1305, label: 'Draenor', slug: 'draenor' },
      { region: 'eu', auctionHouseId: -3, label: 'Commodities EU', slug: 'draenor' },
    ]);
  });

  it('drops duplicates across realms', () => {
    const house = { region: 'eu', auctionHouseId: -3, label: 'Commodities EU' };
    expect(uniqueHouses([house, { ...house, label: 'again' }])).toEqual([house]);
  });
});
