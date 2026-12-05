import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';

import { Realm, RealmApiService } from '@api/generated';
import { RealmSelectionService } from './realm-selection.service';

const realmFixture: Realm = {
  region: Realm.RegionEnum.Eu,
  name: 'Stormrage',
  slug: 'stormrage',
  category: 'PvP',
  gameVersion: 'retail',
  locale: 'en_GB',
  timezone: 'Europe/Paris',
};

const otherRealm: Realm = {
  region: Realm.RegionEnum.Us,
  name: 'Illidan',
  slug: 'illidan',
  category: 'PvE',
  gameVersion: 'retail',
  locale: 'en_US',
  timezone: 'America/Chicago',
};

const ahStub = {
  connectedRealmId: 1,
  lastDailyPriceUpdate: null,
  lastModified: null,
  nextUpdate: null,
};

const detailFixture = {
  realm: realmFixture,
  auctionHouse: ahStub,
  commodity: { ...ahStub, connectedRealmId: -2 },
};

type RealmApiTestStub = {
  listRealms?: () => Observable<Realm[]>;
  getRealm?: (region: string, slug: string) => Observable<unknown>;
};

function createService(api: RealmApiTestStub): RealmSelectionService {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: RealmApiService,
        useValue: {
          listRealms: () => of([]),
          getRealm: () => throwError(() => new Error('getRealm not mocked')),
          ...api,
        } as RealmApiService,
      },
    ],
  });
  return TestBed.inject(RealmSelectionService);
}

describe('RealmSelectionService', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('loads the catalog once and caches the result', async () => {
    const listRealms = vitest.fn().mockReturnValue(of([realmFixture]));
    const service = createService({ listRealms });

    await service.ensureCatalogLoaded();
    await service.ensureCatalogLoaded();

    expect(listRealms).toHaveBeenCalledTimes(1);
    expect(service.realms()).toEqual([realmFixture]);
  });

  it('persists the selection to localStorage when select() is called', () => {
    const service = createService({ listRealms: () => of([realmFixture]) });

    service.select(realmFixture);

    expect(service.selected()?.slug).toBe('stormrage');
    expect(localStorage.getItem('wae.selectedRealm')).toBe(
      JSON.stringify({ region: 'eu', slug: 'stormrage' }),
    );
  });

  it('rehydrates the selection from localStorage on construction', () => {
    localStorage.setItem('wae.selectedRealm', JSON.stringify({ region: 'eu', slug: 'stormrage' }));

    const service = createService({ listRealms: () => of([realmFixture]) });

    expect(service.selected()?.region).toBe('eu');
    expect(service.selected()?.slug).toBe('stormrage');
  });

  it('infers a Forever placeholder from a forever- slug', () => {
    const service = createService({});

    service.selectPlaceholderFromUrl('eu', 'forever-rp-pvp-alliance');

    expect(service.selected()).toMatchObject({
      gameVersion: 'forever',
      ruleset: 'rp-pvp',
      faction: 'alliance',
    });
  });

  it('infers a MoP Classic placeholder from a classic- slug', () => {
    const service = createService({});

    service.selectPlaceholderFromUrl('eu', 'classic-everlook');

    expect(service.selected()?.gameVersion).toBe('classic');
  });

  it('replaces the placeholder selection with the full realm once the catalog loads', async () => {
    localStorage.setItem('wae.selectedRealm', JSON.stringify({ region: 'eu', slug: 'stormrage' }));
    const service = createService({ listRealms: () => of([realmFixture, otherRealm]) });

    await service.ensureCatalogLoaded();

    expect(service.selected()?.name).toBe('Stormrage');
    expect(service.selected()?.timezone).toBe('Europe/Paris');
  });

  it('clears a stored selection that no longer exists in the catalog', async () => {
    localStorage.setItem(
      'wae.selectedRealm',
      JSON.stringify({ region: 'eu', slug: 'ghost-realm' }),
    );
    const service = createService({ listRealms: () => of([realmFixture]) });

    await service.ensureCatalogLoaded();

    expect(service.selected()).toBeNull();
    expect(localStorage.getItem('wae.selectedRealm')).toBeNull();
  });

  it('ignores unrelated localStorage shapes', () => {
    localStorage.setItem('wae.selectedRealm', 'not-json');
    const service = createService({ listRealms: () => of([realmFixture]) });

    expect(service.selected()).toBeNull();
  });

  it('findBy is case-insensitive on region and slug', async () => {
    const service = createService({ listRealms: () => of([realmFixture]) });
    await service.ensureCatalogLoaded();

    expect(service.findBy('EU', 'StormRage')?.slug).toBe('stormrage');
    expect(service.findBy('eu', 'unknown')).toBeNull();
  });

  it('clear() removes selection in memory and storage', () => {
    const service = createService({ listRealms: () => of([realmFixture]) });
    service.select(realmFixture);

    service.clear();

    expect(service.selected()).toBeNull();
    expect(localStorage.getItem('wae.selectedRealm')).toBeNull();
  });

  it('propagates catalog load errors so callers can react, and tries again next time', async () => {
    let calls = 0;
    const service = createService({
      listRealms: () => (++calls === 1 ? throwError(() => new Error('boom')) : of([realmFixture])),
    });

    await expect(service.ensureCatalogLoaded()).rejects.toThrow('boom');
    await expect(service.ensureCatalogLoaded()).resolves.toEqual([realmFixture]);
  });

  it('hydrateSelectedFromApi fetches detail and selects the full realm', async () => {
    const getRealm = vitest.fn().mockReturnValue(of(detailFixture));
    const service = createService({ getRealm });

    const ok = await service.hydrateSelectedFromApi('eu', 'stormrage');

    expect(ok).toBe(true);
    expect(getRealm).toHaveBeenCalledWith('eu', 'stormrage');
    expect(service.selected()?.name).toBe('Stormrage');
    expect(localStorage.getItem('wae.selectedRealm')).toBe(
      JSON.stringify({ region: 'eu', slug: 'stormrage' }),
    );
  });

  it('hydrates a stored placeholder selection from the API', async () => {
    localStorage.setItem('wae.selectedRealm', JSON.stringify({ region: 'eu', slug: 'stormrage' }));
    const getRealm = vitest.fn().mockReturnValue(of(detailFixture));
    const service = createService({ getRealm });

    const ok = await service.hydrateStoredSelectionFromApi();

    expect(ok).toBe(true);
    expect(getRealm).toHaveBeenCalledWith('eu', 'stormrage');
    expect(service.selected()?.locale).toBe('en_GB');
  });

  it('does not refetch a selected realm that already has locale data', async () => {
    const getRealm = vitest.fn();
    const service = createService({ getRealm });
    service.select(realmFixture);

    const ok = await service.hydrateStoredSelectionFromApi();

    expect(ok).toBe(true);
    expect(getRealm).not.toHaveBeenCalled();
  });

  it('keeps the selection on a refresh without new auction data', async () => {
    const getRealm = vitest.fn().mockReturnValue(of(detailFixture));
    const service = createService({ getRealm });
    await service.hydrateSelectedFromApi('eu', 'stormrage');
    const selected = service.selected();
    const version = service.marketDataVersion();

    await service.hydrateStoredSelectionFromApi(true);

    expect(getRealm).toHaveBeenCalledTimes(2);
    expect(service.selected()).toBe(selected);
    expect(service.marketDataVersion()).toBe(version);
  });

  it('changes the market data version when a refresh finds new auction data', async () => {
    const getRealm = vitest.fn().mockReturnValue(of(detailFixture));
    const service = createService({ getRealm });
    await service.hydrateSelectedFromApi('eu', 'stormrage');
    const version = service.marketDataVersion();
    getRealm.mockReturnValue(
      of({
        ...detailFixture,
        commodity: { connectedRealmId: -2, lastModified: '2099-01-01T00:00:00Z' },
      }),
    );

    await service.hydrateStoredSelectionFromApi(true);

    expect(service.marketDataVersion()).not.toBe(version);
  });

  it('hydrateSelectedFromApi returns false when the API fails', async () => {
    const service = createService({
      getRealm: () => throwError(() => new Error('404')),
    });

    const ok = await service.hydrateSelectedFromApi('eu', 'nope');

    expect(ok).toBe(false);
  });

  it('hydrateSelectedFromApi returns false for an unknown region code', async () => {
    const getRealm = vitest.fn();
    const service = createService({ getRealm });

    const ok = await service.hydrateSelectedFromApi('zz', 'stormrage');

    expect(ok).toBe(false);
    expect(getRealm).not.toHaveBeenCalled();
  });

  it('switches a Forever house to another faction on the same page and remembers it', async () => {
    const service = createService({});
    const router = TestBed.inject(Router);
    const navigate = vitest.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    vitest
      .spyOn(router, 'url', 'get')
      .mockReturnValue('/eu/forever-normal-horde/auctions?query=ore');
    service.select({
      ...realmFixture,
      slug: 'forever-normal-horde',
      gameVersion: 'forever',
      ruleset: 'normal',
      faction: 'horde',
    });

    await service.switchFaction('blackwater');

    expect(navigate).toHaveBeenCalledWith('/eu/forever-normal-blackwater/auctions?query=ore');
    expect(service.preferredFaction()).toBe('blackwater');
    expect(localStorage.getItem('wae.preferredFaction')).toBe('blackwater');
  });

  it('does not switch faction outside Forever', async () => {
    const service = createService({});
    const navigate = vitest.spyOn(TestBed.inject(Router), 'navigateByUrl');
    service.select(realmFixture);

    expect(await service.switchFaction('horde')).toBe(false);
    expect(navigate).not.toHaveBeenCalled();
  });

  describe('recent realms', () => {
    afterEach(() => vitest.restoreAllMocks());
    const slugs = (service: RealmSelectionService) => service.recent().map((realm) => realm.slug);
    const classicRealm: Realm = { ...otherRealm, slug: 'classic-everlook', gameVersion: 'classic' };

    it('keeps the newest first, without duplicates, at most 8, across reloads', () => {
      const service = createService({});
      for (let index = 0; index < 10; index++)
        service.select({ ...realmFixture, slug: `r${index}` });
      service.select({ ...realmFixture, slug: 'r5' });

      expect(slugs(service)).toEqual(['r5', 'r9', 'r8', 'r7', 'r6', 'r4', 'r3', 'r2']);
      expect(slugs(createService({}))).toEqual(slugs(service));
    });

    it('copies the old single selection in once', () => {
      localStorage.setItem(
        'wae.selectedRealm',
        JSON.stringify({ region: 'eu', slug: 'stormrage' }),
      );

      expect(slugs(createService({}))).toEqual(['stormrage']);
    });

    it('ignores bad JSON and invalid entries', () => {
      localStorage.setItem('wae.recentRealms', '{nope');
      expect(slugs(createService({}))).toEqual([]);

      localStorage.setItem(
        'wae.recentRealms',
        JSON.stringify([{ region: 'xx', slug: 'a' }, { region: 'us', slug: 'illidan' }, null]),
      );
      expect(slugs(createService({}))).toEqual(['illidan']);
    });

    it('drops realms the catalogue no longer has', async () => {
      localStorage.setItem(
        'wae.recentRealms',
        JSON.stringify([
          { region: 'eu', slug: 'gone' },
          { region: 'us', slug: 'illidan' },
        ]),
      );
      const service = createService({ listRealms: () => of([otherRealm]) });

      await service.ensureCatalogLoaded();

      expect(service.recent()).toEqual([otherRealm]);
    });

    it('forgets one realm or all of them', () => {
      const service = createService({});
      service.select(otherRealm);
      service.select(realmFixture);

      service.forget(realmFixture);
      expect(slugs(service)).toEqual(['illidan']);
      service.clearRecent();
      expect(slugs(createService({}))).toEqual([]);
    });

    it('adds the characters’ realms after the visited ones, but not realms the player removed', () => {
      const service = createService({});
      service.select(realmFixture);
      service.forget(realmFixture);
      service.select(otherRealm);

      service.addKnown([realmFixture, otherRealm, classicRealm]);
      expect(slugs(service)).toEqual(['illidan', 'classic-everlook']);

      service.select(realmFixture);
      service.forget(classicRealm);
      service.addKnown([realmFixture, classicRealm]);
      expect(slugs(createService({}))).toEqual([realmFixture.slug, 'illidan']);
    });

    it('lists the characters’ realms besides 8 visited ones, and Clear list keeps them out', () => {
      const service = createService({});
      for (let index = 0; index < 8; index++)
        service.select({ ...realmFixture, slug: `r${index}` });
      service.addKnown([otherRealm]);
      expect(slugs(service)).toEqual(['r7', 'r6', 'r5', 'r4', 'r3', 'r2', 'r1', 'r0', 'illidan']);
      expect(slugs(createService({}))).toEqual(slugs(service));

      service.clearRecent();
      service.addKnown([{ ...realmFixture, slug: 'r3' }, otherRealm]);
      expect(slugs(service)).toEqual([]);
    });

    it('works without storage', () => {
      vitest.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new Error('disabled');
      });
      vitest.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new Error('disabled');
      });
      const service = createService({});
      expect(service.recent()).toEqual([]);

      service.select(realmFixture);
      expect(slugs(service)).toEqual(['stormrage']);
    });

    it.each([
      ['/eu/stormrage/item/42?scope=realm', otherRealm, '/us/illidan/item/42'],
      ['/eu/stormrage/crafting?q=x', classicRealm, '/us/classic-everlook/auctions'],
      ['/eu/stormrage/world/npc/7', classicRealm, '/us/classic-everlook/auctions'],
      ['/eu/stormrage/item/42', classicRealm, '/us/classic-everlook/auctions'],
      ['/eu/stormrage/dashboards/9', classicRealm, '/us/classic-everlook/dashboards'],
      ['/login', otherRealm, '/us/illidan/dashboards'],
    ])('switches from %s to the matching section', async (url, target, expected) => {
      const service = createService({});
      const router = TestBed.inject(Router);
      service.select(realmFixture);
      vitest.spyOn(router, 'url', 'get').mockReturnValue(url);
      const navigate = vitest.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

      await service.switchTo(target);

      expect(navigate).toHaveBeenCalledWith(expected);
    });

    it('drops stored entries with unsafe slugs', () => {
      localStorage.setItem(
        'wae.recentRealms',
        JSON.stringify([
          { region: 'eu', slug: '../admin?x=1' },
          { region: 'us', slug: 'illidan' },
        ]),
      );
      expect(slugs(createService({}))).toEqual(['illidan']);
    });
  });
});
