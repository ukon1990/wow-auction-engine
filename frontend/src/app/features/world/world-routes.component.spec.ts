import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { type Observable, of, throwError } from 'rxjs';

import {
  AddonDataApiService,
  GameDataApiService,
  type WorldAtlas,
  type WorldRoutes,
} from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { MapPictureComponent } from '@shared/map-picture/map-picture.component';
import { WorldPage } from './world.page';
import { routeStopPins, stopOf, wayTargetOf, type WorldRoute } from './world-routes';

/** Mobs only. */
const mobs = (places: number, totalPlaces: number) => ({
  places,
  totalPlaces,
  placesByKind: { node: 0, mob: places, vendor: 0, trainer: 0 },
  totalPlacesByKind: { node: 0, mob: totalPlaces, vendor: 0, trainer: 0 },
});

const atlas: WorldAtlas = {
  rootId: 946,
  maps: [
    {
      id: 946,
      name: 'Cosmic',
      type: 'cosmic',
      hasPicture: true,
      ...mobs(0, 5),
    },
    {
      id: 49,
      name: 'Redridge',
      type: 'zone',
      parentId: 946,
      hasPicture: true,
      ...mobs(5, 5),
      rect: { x0: 0.5, y0: 0.4, x1: 0.7, y1: 0.6 },
    },
  ],
};

function route(overrides: Partial<WorldRoute> = {}): WorldRoute {
  return {
    mapId: 49,
    mapName: 'Redridge',
    perLoot: 3_800,
    perHour: 1_234_500,
    perLap: 20_000,
    lapSeconds: 330,
    kills: 12,
    loots: 480,
    players: 3,
    rating: 'good',
    dataBuild: { scope: 'current', build: '1.60.1' },
    onTheWay: [],
    drops: [],
    stops: [
      {
        x: 0.5,
        y: 0.5,
        perLap: 12_000,
        targets: [
          {
            kind: 'npc',
            refId: 7,
            name: 'Redridge Mystic',
            kills: 3,
            perKill: 4_000,
            perLoot: 4_000,
            loots: 400,
          },
          { kind: 'npc', refId: 9, kills: 1, perKill: 500, perLoot: 500, loots: 40 },
        ],
      },
      {
        x: 0,
        y: 1,
        perLap: 8_000,
        targets: [
          {
            kind: 'object',
            refId: 1731,
            name: 'Copper Vein',
            kills: 1,
            perKill: 8_000,
            perLoot: 8_000,
            loots: 40,
          },
        ],
      },
    ],
    ...overrides,
  };
}

const routes = (overrides: Partial<WorldRoutes> = {}): WorldRoutes => ({
  goal: 'gold',
  professions: [],
  assumptions: {
    respawnSeconds: 300,
    speedYardsPerSecond: 7,
    secondsPerKill: 8,
    secondsPerGather: 3,
  },
  routes: [
    route(),
    route({ mapId: 52, mapName: 'Westfall', perHour: 300_000, rating: 'fewLoots', loots: 4 }),
  ],
  ...overrides,
});

const api = {
  getWorldAtlas: vi.fn(() => of(atlas)),
  getWorldZonePlaces: vi.fn((_gameVersion: string, mapId: number) =>
    of({ mapId, players: 1, kills: 1, nodeLoots: 0, professions: [], places: [] }),
  ),
  getItemSources: vi.fn(() =>
    of({
      name: 'Linen Cloth',
      contributors: 1,
      soldBy: [],
      droppedBy: [],
      salvage: [],
      taughtBy: [],
      places: [],
    }),
  ),
  listWorldRoutes: vi.fn((): Observable<WorldRoutes> => of(routes())),
};

async function render(url = '/world') {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'world', component: WorldPage }]),
      { provide: GameDataApiService, useValue: api },
      { provide: AuthService, useValue: { user: signal(null), loaded: signal(true) } },
      { provide: AddonDataApiService, useValue: {} },
      {
        provide: RealmSelectionService,
        useValue: { selected: signal({ gameVersion: 'forever', region: 'eu', slug: 'forever' }) },
      },
    ],
  });
  const harness = await RouterTestingHarness.create(url);
  await harness.fixture.whenStable();
  const element = harness.routeNativeElement as HTMLElement;
  const button = (text: string) =>
    [...element.querySelectorAll<HTMLButtonElement>('button')].find((each) =>
      each.textContent?.trim().startsWith(text),
    )!;
  const click = async (text: string) => {
    button(text).click();
    await harness.fixture.whenStable();
  };
  const flatMap = () =>
    harness.fixture.debugElement.query(By.directive(MapPictureComponent))
      .componentInstance as MapPictureComponent;
  return { harness, element, button, click, flatMap };
}

const text = (element: Element) => element.textContent?.replace(/\s+/g, ' ').trim() ?? '';

describe('World farming routes', () => {
  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
  });

  it('places stops in walk order as numbered pins and finds a stop by its pin key', () => {
    const pins = routeStopPins(route(), (spot) => ({ x: spot.x / 2, y: spot.y / 2 }));

    expect(pins.map(({ key, kind, x, y, order }) => ({ key, kind, x, y, order }))).toEqual([
      { key: 'route:0', kind: 'mob', x: 0.25, y: 0.25, order: 1 },
      { key: 'route:1', kind: 'node', x: 0, y: 0.5, order: 2 },
    ]);
    expect(pins[0].label).toBe('Stop 1: Redridge Mystic, NPC #9');
    expect(stopOf(route(), 'route:1')?.number).toBe(2);
    expect(stopOf(route(), '49:npc:7')).toBeUndefined();
    expect(stopOf(undefined, 'route:0')).toBeUndefined();
    const gnoll = { kind: 'npc' as const, refId: 12, perLoot: 900, loots: 30, spots: [] };
    expect(wayTargetOf(route({ onTheWay: [gnoll] }), 'way:0:3')).toBe(gnoll);
    expect(wayTargetOf(route({ onTheWay: [gnoll] }), 'route:0')).toBeUndefined();
  });

  it('asks for routes only once the panel opens, and lists them ranked with their numbers', async () => {
    const { element, click } = await render();
    expect(api.listWorldRoutes).not.toHaveBeenCalled();

    await click('Farming routes');

    expect(api.listWorldRoutes).toHaveBeenCalledWith(
      'forever',
      'eu',
      'forever',
      undefined,
      'gold',
      undefined,
      undefined,
      undefined,
      undefined,
    );
    const rows = [...element.querySelectorAll('ol[aria-label="Farming routes"] > li')].map(text);
    expect(rows[0]).toMatch(
      /^Redridge ?Good ?38 ?s? ?per loot ?Est\. ?123 ?g? ?45 ?s? ?\/ h · 5\.5 min per lap/,
    );
    expect(rows[0]).toContain('2 stops · 12 kills per lap · 480 loots from 3 players');
    expect(rows[0]).toContain('Patch 1.60.1');
    expect(rows[1]).toContain('WestfallFew loots');
    expect(text(element)).toContain('7 yards per second, 8 s per kill or node and 5 min respawn');
  });

  it('draws a picked route as a numbered loop with its stops listed, linkable and clearable', async () => {
    const { harness, element, click, flatMap } = await render();
    const router = TestBed.inject(Router);
    await click('Farming routes');

    await click('Redridge');

    expect(router.url).toBe('/world?route=49&zone=49');
    expect(flatMap().path()).toEqual([
      { x: 0.6, y: 0.5 },
      { x: 0.5, y: 0.6 },
    ]);
    expect(
      flatMap()
        .pins()
        .map((pin) => pin.order),
    ).toEqual([1, 2]);
    const focus = flatMap().focus()!;
    expect([focus.x0, focus.y0, focus.x1, focus.y1].map((value) => value.toFixed(3))).toEqual([
      '0.475',
      '0.475',
      '0.625',
      '0.625',
    ]);
    expect(flatMap().filters()).toBe(false);
    const stops = element.querySelector('section[aria-labelledby="route-stops-title"]')!;
    expect(text(stops)).toContain('Route on Redridge');
    expect(text(stops)).toContain(
      'Stop 1Redridge Mystic3 per lapNPC #91 per lap 2 Stop 2Copper Vein',
    );
    expect(stops.querySelector('a')?.getAttribute('href')).toBe('/world/npc/7');

    stops.querySelector<HTMLButtonElement>('button[aria-label="Show stop 2 on the map"]')!.click();
    await harness.fixture.whenStable();
    expect(flatMap().selectedKey()).toBe('route:1');

    await click('Clear route');
    expect(router.url).toBe('/world?zone=49');
    expect(flatMap().path()).toEqual([]);
  });

  it("shows the selected route's expected loot, most valuable first and sortable", async () => {
    api.listWorldRoutes.mockReturnValueOnce(
      of(
        routes({
          routes: [
            route({
              drops: [
                {
                  itemId: 2589,
                  name: 'Linen Cloth',
                  amountPerLoot: 0.5,
                  chance: 0.25,
                  valuePerLoot: 120,
                  way: 'kill',
                },
                { itemId: 2770, amountPerLoot: 1.5, chance: 1, valuePerLoot: 900, way: 'mining' },
              ],
            }),
          ],
        }),
      ),
    );
    const { harness, element, click } = await render();
    await click('Farming routes');
    await click('Redridge');

    const table = element.querySelector('table[aria-labelledby="route-drops-title"]')!;
    expect(text(element.querySelector('#route-drops-title')!)).toBe('Expected loot');
    const rows = () => [...table.querySelectorAll('tbody tr')].map(text);
    // Per lap: 1.5 per loot × 12 kills per lap.
    expect(rows()[0]).toMatch(/^#2770 ?Mining · 1\.5 per loot · 18 per lap ?100% ?9 ?s?$/);
    expect(rows()[1]).toMatch(
      /^Linen Cloth ?Kill · 0\.5 per loot · 6 per lap ?25% ?1 ?s? ?20 ?c?$/,
    );

    table.querySelector<HTMLButtonElement>('th[aria-sort="descending"] button')!.click();
    await harness.fixture.whenStable();
    expect(table.querySelector('th[aria-sort="ascending"]')?.textContent).toContain(
      'Value per loot',
    );
    expect(rows()[0]).toContain('Linen Cloth');
  });

  it('restores the route from the address with the panel open, and Places clears it', async () => {
    const { element, click, flatMap } = await render('/world?route=49');

    expect(element.querySelector('#route-stops-title')).not.toBeNull();
    expect(flatMap().pins()).toHaveLength(2);

    await click('Places');
    expect(TestBed.inject(Router).url).toBe('/world');
  });

  it('drops a route from the address that the loaded routes do not have', async () => {
    await render('/world?route=77');

    expect(api.listWorldRoutes).toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/world');
  });

  it('plans for the picked item and the stored character level', async () => {
    localStorage.setItem('tw.world.level', '150');
    api.listWorldRoutes.mockReturnValueOnce(
      of(
        routes({
          goal: 'item',
          itemId: 2589,
          routes: [
            route({
              perHour: 42,
              wantedPerLoot: 0.25,
              share: 0.2,
              onTheWay: [
                {
                  kind: 'npc',
                  refId: 12,
                  name: 'Redridge Gnoll',
                  perLoot: 900,
                  loots: 30,
                  spots: [
                    { x: 0.1, y: 0.1 },
                    { x: 0.2, y: 0.1 },
                  ],
                },
              ],
            }),
          ],
        }),
      ),
    );
    const { element, click, flatMap } = await render('/world?item=2589');
    await click('Farming routes');

    expect(text(element)).toContain('Route for Linen Cloth');
    expect(api.listWorldRoutes).toHaveBeenLastCalledWith(
      'forever',
      'eu',
      'forever',
      undefined,
      'item',
      2589,
      undefined,
      undefined,
      100,
    );
    const row = text(element.querySelector('ol[aria-label="Farming routes"] > li')!);
    expect(row).toMatch(/0\.25 ?per loot ?· 20% chance/);
    expect(row).toContain('Est. 42 / h');

    await click('Redridge');
    const way = element.querySelector('ul[aria-labelledby="route-way-title"]')!;
    expect(text(way)).toMatch(/^Redridge Gnoll ?9 ?s? ?per loot$/);
    expect(way.querySelector('a')?.getAttribute('href')).toBe('/world/npc/12');
    const wayPins = flatMap()
      .pins()
      .filter((pin) => pin.order == null);
    expect(wayPins.map(({ key, kind, label }) => ({ key, kind, label }))).toEqual([
      { key: 'way:0:0', kind: 'mob', label: 'Redridge Gnoll (on the way)' },
      { key: 'way:0:1', kind: 'mob', label: 'Redridge Gnoll (on the way)' },
    ]);
    expect(flatMap().path()).toHaveLength(2);

    const level = element.querySelector<HTMLInputElement>('input[type="number"]')!;
    level.value = '150';
    level.dispatchEvent(new Event('change'));
    expect(level.value).toBe('100');
    level.value = '';
    level.dispatchEvent(new Event('change'));
    await click('Gold');
    expect(api.listWorldRoutes).toHaveBeenLastCalledWith(
      'forever',
      'eu',
      'forever',
      undefined,
      'gold',
      undefined,
      undefined,
      undefined,
      undefined,
    );
    expect(localStorage.getItem('tw.world.level')).toBeNull();
  });

  it('asks for an item before an item route, and shows empty and error states', async () => {
    const { element, click } = await render();
    api.listWorldRoutes.mockReturnValueOnce(of(routes({ routes: [] })));
    await click('Farming routes');
    expect(text(element)).toContain('No routes yet');

    await click('Item');
    expect(text(element)).toContain('Pick an item in the search above');
    expect(api.listWorldRoutes).toHaveBeenCalledTimes(1);

    api.listWorldRoutes.mockReturnValueOnce(throwError(() => new Error('down')));
    await click('Gold');
    expect(element.querySelector('[role="alert"]')?.textContent).toContain(
      'Routes could not be loaded',
    );
  });
});
