import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { defer, type Observable, of, Subject, throwError } from 'rxjs';

import {
  AddonDataApiService,
  GameDataApiService,
  type ItemSources,
  type WorldAtlas,
  type WorldAtlasMap,
  type WorldDungeons,
  type WorldPlace,
  type WorldSearch,
  type WorldSource,
  type WorldZonePlaces,
} from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { MapPictureComponent } from '@shared/map-picture/map-picture.component';
import { WorldPage } from './world.page';
import { WorldProfessionsService } from './world-professions';

function map(
  overrides: Partial<WorldAtlasMap> & Pick<WorldAtlasMap, 'id' | 'name'>,
): WorldAtlasMap {
  const { places = 0, totalPlaces = 0 } = overrides;
  return {
    type: 'zone',
    hasPicture: true,
    places,
    totalPlaces,
    placesByKind: { node: 0, mob: places, vendor: 0, trainer: 0 },
    totalPlacesByKind: { node: 0, mob: totalPlaces, vendor: 0, trainer: 0 },
    ...overrides,
  };
}

const deadmines = { group: 148, index: 1, name: 'The Deadmines' };
const atlas: WorldAtlas = {
  rootId: 946,
  maps: [
    map({ id: 946, name: 'Cosmic', type: 'cosmic', totalPlaces: 8 }),
    map({
      id: 13,
      name: 'Eastern Kingdoms',
      type: 'continent',
      parentId: 946,
      totalPlaces: 8,
      rect: { x0: 0.4, y0: 0.2, x1: 0.6, y1: 0.6 },
    }),
    map({
      id: 49,
      name: 'Redridge',
      parentId: 13,
      places: 3,
      totalPlaces: 4,
      rect: { x0: 0.5, y0: 0.4, x1: 0.55, y1: 0.45 },
    }),
    map({
      id: 50,
      name: 'Lakeshire',
      parentId: 49,
      places: 1,
      totalPlaces: 1,
      rect: { x0: 0.52, y0: 0.42, x1: 0.53, y1: 0.43 },
    }),
    map({
      id: 52,
      name: 'Westfall',
      parentId: 13,
      places: 1,
      totalPlaces: 4,
      rect: { x0: 0.45, y0: 0.5, x1: 0.5, y1: 0.55 },
    }),
    map({
      id: 36,
      name: 'The Deadmines',
      type: 'dungeon',
      parentId: 52,
      places: 2,
      totalPlaces: 2,
      entrance: { x: 0.47, y: 0.53 },
      floor: deadmines,
    }),
    map({
      id: 37,
      name: 'The Deadmines',
      type: 'dungeon',
      parentId: 52,
      places: 1,
      totalPlaces: 1,
      floor: { group: 148, index: 2, name: 'Ironclad Cove' },
    }),
  ],
};

function place(overrides: Partial<WorldPlace>): WorldPlace {
  return { kind: 'npc', refId: 1, role: 'mob', x: 0.5, y: 0.5, players: 2, ...overrides };
}

const redridge: WorldZonePlaces = {
  mapId: 49,
  players: 3,
  kills: 412,
  nodeLoots: 10,
  valuePerKill: 10_400,
  professions: ['skinning'],
  places: [
    place({
      refId: 7,
      name: 'Redridge Mystic',
      kills: 16,
      itemsDropped: 9,
      valuePerLoot: 500,
      worth: { coin: 100, vendor: 50, auction: 350, total: 500 },
      portraitUrl: 'https://s3/npc/7.jpg',
      facts: { levelMin: 20, levelMax: 21, reactionHorde: 'hostile', seenAtOnce: 4 },
      dataBuild: { scope: 'current', build: '1.60.1' },
    }),
    place({ refId: 7, name: 'Redridge Mystic', x: 0.2, kills: 16, itemsDropped: 9 }),
    place({
      refId: 8,
      name: 'Martie',
      role: 'vendor',
      itemsSold: 14,
      valuePerLoot: null,
      dataBuild: { scope: 'olderOnly', build: '1.59.2' },
    }),
  ],
};

const api = {
  getWorldAtlas: vi.fn(() => of(atlas)),
  getWorldNpc: vi.fn((_gameVersion: string, id: number): Observable<WorldSource> =>
    of({
      kind: 'npc',
      id,
      players: 2,
      professions: [],
      sells: [],
      trains: [],
      places: [],
      drops: [
        {
          sourceKind: 'kill',
          opened: 16,
          items: [{ itemId: 858, name: 'Lesser Healing Potion', held: 4, amount: 4, value: 400 }],
        },
      ],
    }),
  ),
  getWorldZonePlaces: vi.fn((_gameVersion: string, mapId: number): Observable<WorldZonePlaces> =>
    of(
      mapId === 49
        ? redridge
        : {
            mapId,
            players: 1,
            kills: 1,
            nodeLoots: 0,
            professions: [],
            places: [place({ refId: mapId })],
          },
    ),
  ),
  searchWorld: vi.fn((): Observable<WorldSearch> =>
    of({
      npcs: [{ npcId: 7, name: 'Redridge Mystic', role: 'mob', mapName: 'Redridge' }],
      objects: [],
      zones: [{ mapId: 49, name: 'Redridge', type: 'zone', places: 3, hasPicture: true }],
      items: [{ itemId: 858, name: 'Lesser Healing Potion', quality: 'COMMON', places: 2 }],
    }),
  ),
  listWorldRoutes: vi.fn(),
  listWorldDungeons: vi.fn((): Observable<WorldDungeons> =>
    of({
      professions: [],
      dungeons: [
        {
          instanceId: 1209,
          name: 'The Rookery',
          runs: 6,
          players: 2,
          mobsPerRun: 41,
          valuePerRun: 52_000,
        },
      ],
    }),
  ),
  getItemSources: vi.fn((): Observable<ItemSources> =>
    of({
      name: 'Lesser Healing Potion',
      quality: 'COMMON',
      contributors: 1,
      soldBy: [],
      droppedBy: [],
      salvage: [],
      taughtBy: [],
      places: [
        { kind: 'npc', refId: 7, mapId: 49, x: 0.5, y: 0.5 },
        { kind: 'npc', refId: 7, mapId: 49, x: 0.2, y: 0.5 },
        { kind: 'npc', refId: 52, mapId: 52, x: 0.5, y: 0.5 },
      ],
    }),
  ),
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
  return { harness, element: harness.routeNativeElement as HTMLElement };
}

/** The flat map, or the map of a dungeon. */
function mapPicture(harness: RouterTestingHarness, flat = true): MapPictureComponent {
  return harness.fixture.debugElement
    .queryAll(By.directive(MapPictureComponent))
    .map((debug) => debug.componentInstance as MapPictureComponent)
    .find((picture) => !!picture.atlas() === flat)!;
}

/** The selected pin's card, rendered from the map's popup template (the map shows it only once Leaflet runs). */
function pinCard(picture: MapPictureComponent): HTMLElement {
  const view = picture.popup()!.createEmbeddedView(null);
  view.detectChanges();
  const box = document.createElement('div');
  box.append(...(view.rootNodes as Node[]));
  return box;
}

/** Types a term into the search and waits for its results. */
async function searchFor(harness: RouterTestingHarness, element: HTMLElement, term = 'red') {
  const input = element.querySelector<HTMLInputElement>('#world-search')!;
  input.value = term;
  input.dispatchEvent(new Event('input'));
  await new Promise((resolve) => setTimeout(resolve, 300));
  await harness.fixture.whenStable();
  const press = async (key: string) => {
    input.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    await harness.fixture.whenStable();
  };
  const active = () =>
    element.querySelector(`#${input.getAttribute('aria-activedescendant')}`)?.textContent;
  return { input, press, active };
}

/** Moves the flat map's view to the part of the root around a spot. */
async function viewAround(harness: RouterTestingHarness, left: number, top: number) {
  mapPicture(harness).viewChange.emit({
    x0: left - 0.035,
    y0: top - 0.035,
    x1: left + 0.035,
    y1: top + 0.035,
  });
  await harness.fixture.whenStable();
}

describe('WorldPage', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.clearAllMocks();
    localStorage.clear();
  });

  it('nests cities and dungeons under their zone and flies to the zone with most places', async () => {
    const { harness, element } = await render();
    const zoneLinks = [...element.querySelectorAll('nav[aria-label="Zones"] a')].map((link) =>
      [...link.children].map((part) => part.textContent?.trim()).join(' | '),
    );

    expect(zoneLinks).toEqual([
      'Redridge | 3',
      '› Lakeshire · city | 1',
      'Westfall | 1',
      '› The Deadmines · dungeon | 2',
      '› The Deadmines · dungeon | 1',
    ]);
    expect(api.getWorldAtlas).toHaveBeenCalledWith('forever', undefined, undefined);
    expect(api.getWorldZonePlaces).toHaveBeenCalledWith(
      'forever',
      49,
      undefined,
      'eu',
      'forever',
      undefined,
    );
    expect(element.textContent).toContain('412 kills');
    expect(element.textContent).toContain('Value per kill 1g 4s');
    expect(mapPicture(harness).focus()).toEqual(atlas.maps[2].rect);
  });

  it('shows count bubbles far out and the places of zones zoomed into, on the root', async () => {
    const { harness } = await render();

    mapPicture(harness).viewChange.emit({ x0: 0, y0: 0, x1: 1, y1: 1 });
    await harness.fixture.whenStable();
    expect(mapPicture(harness).markers()).toEqual([
      expect.objectContaining({ id: 13, name: 'Eastern Kingdoms', count: 8, x: 0.5, y: 0.4 }),
    ]);
    expect(mapPicture(harness).pins()).toEqual([]);

    await viewAround(harness, 0.525, 0.425);
    const flat = mapPicture(harness);
    expect(flat.markers()).toEqual([
      expect.objectContaining({ id: 50, name: 'Lakeshire', count: 1 }),
    ]);
    const mystic = flat.pins().filter((pin) => pin.label.startsWith('Redridge Mystic'));
    expect(mystic.map(({ x, y }) => [x, y].map((value) => value.toFixed(3)))).toEqual([
      ['0.525', '0.425'],
      ['0.510', '0.425'],
    ]);
    expect(mystic.map((pin) => pin.portraitUrl)).toEqual(['https://s3/npc/7.jpg', undefined]);
  });

  it('counts the shown kinds in the bubbles and every kind in view on the filters', async () => {
    const kinds = (mob: number, vendor: number) => ({ node: 0, mob, vendor, trainer: 0 });
    const byId: Record<number, ReturnType<typeof kinds>> = {
      946: kinds(7, 1),
      13: kinds(7, 1),
      49: kinds(3, 1),
      52: kinds(4, 0),
    };
    api.getWorldAtlas.mockReturnValueOnce(
      of({
        ...atlas,
        maps: atlas.maps.map((each) => ({
          ...each,
          totalPlacesByKind: byId[each.id] ?? each.totalPlacesByKind,
        })),
      }),
    );
    const { harness } = await render();
    const flat = mapPicture(harness);
    const bubbles = () => flat.markers().map(({ id, count }) => [id, count]);

    flat.viewChange.emit({ x0: 0.4, y0: 0.2, x1: 0.6, y1: 0.6 });
    await harness.fixture.whenStable();
    expect(bubbles()).toEqual([
      [49, 4],
      [52, 4],
    ]);
    expect(flat.kindCounts()).toEqual({ node: 0, mob: 7, vendor: 1, trainer: 0 });

    flat.hiddenKinds.set(new Set(['mob']));
    await harness.fixture.whenStable();
    expect(bubbles()).toEqual([[49, 1]]);
    expect(flat.kindCounts()).toEqual({ node: 0, mob: 7, vendor: 1, trainer: 0 });
  });

  it('makes the zone under the view centre the current one without flying there', async () => {
    const { harness, element } = await render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');

    await viewAround(harness, 0.475, 0.525);

    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({ queryParams: { zone: 52 }, replaceUrl: true }),
    );
    expect(element.querySelector('#zone-title')?.textContent).toBe('Westfall');
    // Still the first flight, to the zone with most places.
    expect(mapPicture(harness).focus()).toEqual(atlas.maps[2].rect);
    expect(mapPicture(harness).markers()).toContainEqual(
      expect.objectContaining({
        id: 36,
        name: 'The Deadmines · dungeon',
        count: 3,
        x: 0.47,
        y: 0.53,
      }),
    );
    const chips = element.querySelector('nav[aria-labelledby="inner-maps-title"]');
    expect(chips?.textContent?.replace(/\s+/g, ' ')).toContain('The Deadmines · dungeon · 3');
  });

  it('names the world or continent in view when zoomed out', async () => {
    const { harness, element } = await render();

    mapPicture(harness).viewChange.emit({ x0: 0, y0: 0, x1: 1, y1: 1 });
    await harness.fixture.whenStable();
    expect(element.querySelector('#zone-title')?.textContent).toBe('Cosmic');

    mapPicture(harness).viewChange.emit({ x0: 0.38, y0: 0.2, x1: 0.62, y1: 0.6 });
    await harness.fixture.whenStable();
    expect(element.querySelector('#zone-title')?.textContent).toBe('Eastern Kingdoms');
  });

  it('flies to a picked zone even when it is the current one', async () => {
    const { harness, element } = await render();
    await viewAround(harness, 0.525, 0.425);
    const before = mapPicture(harness).focus();

    mapPicture(harness).markerSelected.emit(49);
    await harness.fixture.whenStable();
    expect(mapPicture(harness).focus()).not.toBe(before);
    expect(mapPicture(harness).focus()).toEqual(atlas.maps[2].rect);

    const flown = mapPicture(harness).focus();
    [...element.querySelectorAll<HTMLElement>('nav[aria-label="Zones"] a')][0].click();
    await harness.fixture.whenStable();
    expect(mapPicture(harness).focus()).not.toBe(flown);
  });

  it('keeps an open dungeon when the hidden flat map reports a view', async () => {
    const { harness } = await render('/world?zone=36');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');

    await viewAround(harness, 0.525, 0.425);

    expect(navigate).not.toHaveBeenCalled();
  });

  it('tries the atlas again while it is being prepared, with a note', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let tries = 0;
    api.getWorldAtlas.mockReturnValueOnce(
      defer(() => (tries++ ? of(atlas) : throwError(() => new Error('503')))),
    );
    const rendered = render();

    await vi.advanceTimersByTimeAsync(1000);
    expect(document.body.textContent).toContain('The map is being prepared.');
    await vi.advanceTimersByTimeAsync(10_000);
    const { element } = await rendered;
    expect(tries).toBe(2);
    expect(element.textContent).not.toContain('being prepared');
  });

  it('shows the build progress of the maps in view, and asks for it more often meanwhile', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const queued = { state: 'queued' as const, done: 0, total: 0, etaSeconds: null };
    const progress = { state: 'building' as const, done: 62, total: 100, etaSeconds: 900 };
    const building = (statuses: Record<number, WorldAtlasMap['building']>): WorldAtlas => ({
      ...atlas,
      maps: atlas.maps.map((each) => ({ ...each, building: statuses[each.id] ?? null })),
    });
    const atlases = [building({ 13: queued }), building({ 13: progress, 946: queued }), atlas];
    let fetches = 0;
    api.getWorldAtlas.mockImplementation(() => of(atlases[Math.min(fetches++, 2)]));
    const { harness, element } = await render('/world?zone=49');
    const status = () => element.querySelector('[role="status"]')!;
    const drawn = mapPicture(harness).atlas();

    expect(status().textContent).toContain('Waiting to build the minimap of Eastern Kingdoms.');
    await vi.advanceTimersByTimeAsync(20_000);
    await harness.fixture.whenStable();
    expect(fetches).toBe(2);
    expect(status().textContent?.replace(/\s+/g, ' ')).toContain(
      'Building the minimap of Eastern Kingdoms: 62% (about 15 minutes left)1 more map is waiting or being built.',
    );
    expect(mapPicture(harness).atlas()).toBe(drawn);

    await vi.advanceTimersByTimeAsync(20_000);
    await harness.fixture.whenStable();
    expect(status().classList).toContain('hidden');
    await vi.advanceTimersByTimeAsync(120_000);
    expect(fetches).toBe(3);
    await vi.advanceTimersByTimeAsync(20_000);
    expect(fetches).toBe(4);
    api.getWorldAtlas.mockImplementation(() => of(atlas));
  });

  it('opens a dungeon as its own map with its floors and a way back', async () => {
    const { harness, element } = await render('/world?zone=36');

    const dungeon = mapPicture(harness, false);
    expect(dungeon.map().id).toBe(36);
    expect(dungeon.pins()).toEqual([expect.objectContaining({ x: 0.5, y: 0.5 })]);
    expect(mapPicture(harness).focus()).toBeNull();
    expect(element.querySelector('app-map-picture')?.closest('.hidden')).not.toBeNull();
    const floors = [...element.querySelectorAll('[aria-label="Floors"] a')];
    expect(floors.map((floor) => floor.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
      'The Deadmines · 2',
      'Ironclad Cove · 1',
    ]);
    expect(floors[1].getAttribute('href')).toBe('/world?zone=37');
    const back = [...element.querySelectorAll('a')].find((link) =>
      link.textContent?.includes('Back to Westfall'),
    );
    expect(back?.getAttribute('href')).toBe('/world?zone=52');
  });

  it('lists each NPC once, worth first with its split, and sorts by best value', async () => {
    const { harness, element } = await render('/world?zone=49');
    const buttons = () => [...element.querySelectorAll('ul button')];
    const rows = () => buttons().map((link) => link.textContent?.replace(/\s+/g, ' '));

    expect(rows()).toHaveLength(2);
    expect(rows()[0]).toContain('Redridge Mystic');
    expect(rows()[0]).toContain('Mob · 16 kills · 9 items · 50.0, 50.0');
    expect(buttons()[0].querySelector('ee-currency-amount')).not.toBeNull();
    expect(rows()[0]).toContain('AH 3s 50c');
    expect(rows()[0]).toContain('Vendor 50c');
    expect(rows()[0]).toContain('Coin 1s');
    expect(buttons()[0].querySelector('img')?.getAttribute('src')).toBe('https://s3/npc/7.jpg');
    expect(rows()[1]).toContain('Vendor · 50.0, 50.0');
    expect(rows()[1]).toContain('Sells 14 items');
    expect(buttons()[1].querySelector('ee-currency-amount, img')).toBeNull();

    [...element.querySelectorAll('button')]
      .find((button) => button.textContent?.includes('Best value'))!
      .click();
    await harness.fixture.whenStable();

    expect(rows()[0]).toContain('Redridge Mystic');
    expect(element.textContent).toContain('after the 5% cut');
  });

  it('sorts by worth with the applied professions and refetches when a profession is toggled', async () => {
    api.getWorldZonePlaces.mockReturnValueOnce(
      of({
        ...redridge,
        places: [
          place({
            refId: 7,
            name: 'Redridge Mystic',
            valuePerLoot: 500,
            worthWithProfessions: 500,
          }),
          place({ refId: 9, name: 'Tarantula', valuePerLoot: 300, worthWithProfessions: 900 }),
        ],
      }),
    );
    const { harness, element } = await render('/world?zone=49');
    const button = (text: string) =>
      [...element.querySelectorAll('button')].find((each) => each.textContent?.includes(text))!;
    button('Best value').click();
    await harness.fixture.whenStable();

    expect(element.querySelector('ul button')?.textContent).toContain('Tarantula');
    expect(button('Skinning').getAttribute('aria-pressed')).toBe('true');
    expect(button('Mining').getAttribute('aria-pressed')).toBe('false');

    button('Mining').click();
    await harness.fixture.whenStable();

    expect(api.getWorldZonePlaces).toHaveBeenLastCalledWith(
      'forever',
      expect.any(Number),
      undefined,
      'eu',
      'forever',
      ['skinning', 'mining'],
    );
    expect(button('Mining').getAttribute('aria-pressed')).toBe('true');
  });

  it('drops places that arrive for an earlier profession choice', async () => {
    const { harness, element } = await render('/world?zone=49');
    const stale = new Subject<WorldZonePlaces>();
    api.getWorldZonePlaces.mockImplementationOnce(() => stale);
    [...element.querySelectorAll('button')]
      .find((each) => each.textContent?.includes('Mining'))!
      .click();
    await harness.fixture.whenStable();
    TestBed.inject(WorldProfessionsService).set([]);
    await harness.fixture.whenStable();

    stale.next({ ...redridge, places: [place({ refId: 9, name: 'Stale Tarantula' })] });
    await harness.fixture.whenStable();

    expect(element.querySelector('ul')?.textContent).toContain('Redridge Mystic');
    expect(element.textContent).not.toContain('Stale Tarantula');
  });

  it('shows a card with a link to the NPC page for a clicked pin', async () => {
    const { harness, element } = await render();
    await viewAround(harness, 0.525, 0.425);
    const flat = mapPicture(harness);

    flat.selectedKey.set(flat.pins().find((pin) => pin.label.startsWith('Martie'))!.key);
    await harness.fixture.whenStable();

    const link = [...pinCard(flat).querySelectorAll('a')].find((anchor) =>
      anchor.textContent?.includes('Open NPC'),
    );
    expect(link?.getAttribute('href')).toBe('/world/npc/8');
    expect(pinCard(flat).textContent).toContain('seen by 2 players');
    const rows = [...element.querySelectorAll('ul button')].map((row) => row.textContent ?? '');
    expect(rows.find((row) => row.includes('Martie'))).toContain(
      'Only from an older patch (1.59.2)',
    );
    expect(rows.join()).not.toContain('Patch 1.60.1');
  });

  it('marks an NPC only seen near a spot on its pin and card', async () => {
    api.getWorldZonePlaces.mockReturnValueOnce(
      of({ ...redridge, places: [place({ refId: 9, name: 'Lurker', seen: true })] }),
    );
    const { harness } = await render();
    await viewAround(harness, 0.525, 0.425);
    const flat = mapPicture(harness);

    const [lurker] = flat.pins();
    expect(lurker).toEqual(expect.objectContaining({ seen: true }));
    flat.selectedKey.set(lurker.key);
    await harness.fixture.whenStable();
    expect(pinCard(flat).textContent).toContain('Seen near here');
  });

  it('shows the summary, facts and sightings of a pin in its card, the name linked', async () => {
    const { harness } = await render();
    await viewAround(harness, 0.525, 0.425);
    const flat = mapPicture(harness);
    expect(flat.tooltip()).not.toBeNull();

    flat.selectedKey.set(flat.pins().find((pin) => pin.label.startsWith('Redridge'))!.key);
    await harness.fixture.whenStable();

    const box = pinCard(flat);
    const text = box.textContent!.replace(/\s+/g, ' ');
    expect(text).toContain('Level 20–21');
    expect(text).toContain('Horde: hostile');
    expect(text).not.toContain('Alliance:');
    expect(text).toContain('Mob · 16 kills · 9 items');
    expect(text).toContain('AH 3s 50c');
    expect(text).toContain('up to 4 at once');
    expect(text).toContain('Patch 1.60.1');
    const card = box.querySelector('app-place-summary a');
    expect(card?.textContent?.trim()).toBe('Redridge Mystic');
    expect(card?.getAttribute('href')).toBe('/world/npc/7');
  });

  it('opens the card of a picked row at its pin, flying to the zone when its pins are not shown', async () => {
    const { harness, element } = await render('/world?zone=49');
    const flat = mapPicture(harness);
    const flownTo = flat.focus();

    element.querySelector<HTMLButtonElement>('ul button')!.click();
    await harness.fixture.whenStable();

    expect(flat.selectedKey()).toBe('49:npc:7');
    expect(flat.focus()).not.toBe(flownTo);
    expect(flat.focus()).toEqual({ x0: 0.5, y0: 0.4, x1: 0.55, y1: 0.45 });
    expect(element.querySelector('ul button')?.getAttribute('aria-pressed')).toBe('true');
  });

  it('shows the pin tooltip with the top drops on hovering or focusing a list row', async () => {
    const { harness, element } = await render('/world?zone=49');
    const row = element.querySelector<HTMLButtonElement>('ul button')!;
    const tooltip = () => document.querySelector('[role="tooltip"]');
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(hover: hover)' }));
    vi.spyOn(row, 'matches').mockImplementation((selector) => selector === ':focus-visible');

    for (const event of [new MouseEvent('mouseenter'), new FocusEvent('focusin')]) {
      row.dispatchEvent(event);
      await new Promise((resolve) => setTimeout(resolve, 350));
      await harness.fixture.whenStable();

      const text = tooltip()?.textContent?.replace(/\s+/g, ' ');
      expect(text).toContain('Redridge Mystic');
      expect(text).toContain('Top drops');
      expect(tooltip()?.querySelector('tbody tr')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        'Lesser Healing Potion25% 1s',
      );
      expect(row.getAttribute('aria-describedby')).toBe(tooltip()?.id);
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      await harness.fixture.whenStable();
      expect(tooltip()).toBeNull();
    }
    expect(api.getWorldNpc).toHaveBeenCalledTimes(1);
    vi.unstubAllGlobals();
  });

  it('searches after two characters and groups the results', async () => {
    const { harness, element } = await render();
    api.searchWorld.mockReturnValueOnce(
      of({
        npcs: [{ npcId: 7, name: 'Redridge Mystic', role: 'mob', mapName: 'Redridge' }],
        objects: [],
        zones: [{ mapId: 49, name: 'Redridge', type: 'zone', places: 3, hasPicture: true }],
        items: [{ itemId: 858, name: 'Lesser Healing Potion', quality: 'COMMON', places: 2 }],
        dungeons: [{ instanceId: 1209, name: 'The Rookery' }],
      }),
    );
    const input = element.querySelector<HTMLInputElement>('#world-search')!;

    input.value = 'r';
    input.dispatchEvent(new Event('input'));
    await harness.fixture.whenStable();
    expect(api.searchWorld).not.toHaveBeenCalled();

    input.value = 'red';
    input.dispatchEvent(new Event('input'));
    await new Promise((resolve) => setTimeout(resolve, 300));
    await harness.fixture.whenStable();

    const results = element.querySelector('[role="listbox"]')!;
    expect(api.searchWorld).toHaveBeenCalledWith('forever', 'red', undefined);
    expect(input.getAttribute('aria-expanded')).toBe('true');
    expect(input.getAttribute('aria-controls')).toBe(results.id);
    expect(
      [...results.querySelectorAll('[role="group"]')].map((group) =>
        element.querySelector(`#${group.getAttribute('aria-labelledby')}`)?.textContent?.trim(),
      ),
    ).toEqual(['NPCs', 'Zones', 'Items', 'Dungeons']);
    expect(results.querySelectorAll('[role="option"]')).toHaveLength(4);
    expect(results.textContent).toContain('Lesser Healing Potion');

    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    results.querySelector<HTMLElement>('[role="option"]')!.click();
    expect(navigate).toHaveBeenCalledWith(['npc', 7], expect.anything());
    results.querySelectorAll<HTMLElement>('[role="option"]')[3]!.click();
    expect(navigate).toHaveBeenCalledWith(['dungeon', 1209], expect.anything());
  });

  it('draws no farming route while the dungeons are listed', async () => {
    const { element } = await render('/world?list=dungeons&route=49');
    const pressed = (label: string) =>
      [...element.querySelectorAll('button')]
        .find((button) => button.textContent?.trim() === label)
        ?.getAttribute('aria-pressed');

    expect(api.listWorldRoutes).not.toHaveBeenCalled();
    expect(pressed('Farming routes')).toBe('false');
    expect(pressed('Dungeons')).toBe('true');
  });

  it('lists the dungeons players ran when no one shared places', async () => {
    api.getWorldAtlas.mockReturnValueOnce(of({ ...atlas, maps: [] }));
    const { element } = await render();

    expect(element.textContent).toContain('No one has shared places for this game version yet.');
    expect(element.querySelector('a[href$="/world/dungeon/1209"]')?.textContent).toBe(
      'The Rookery',
    );
  });

  it('lists the dungeons players ran in a tab kept in the address', async () => {
    const { harness, element } = await render();
    const tab = [...element.querySelectorAll('button')].find(
      (button) => button.textContent?.trim() === 'Dungeons',
    )!;

    tab.click();
    await harness.fixture.whenStable();

    expect(TestBed.inject(Router).url).toContain('list=dungeons');
    expect(tab.getAttribute('aria-pressed')).toBe('true');
    expect(api.listWorldDungeons).toHaveBeenCalledWith(
      'forever',
      undefined,
      'eu',
      'forever',
      undefined,
    );
    expect(element.querySelector('a[href$="/world/dungeon/1209"]')?.textContent).toBe(
      'The Rookery',
    );
  });

  it('moves through the results across groups with the keyboard, picks with Enter and closes with Escape', async () => {
    const { harness, element } = await render();
    const { input, press, active } = await searchFor(harness, element);

    expect(input.getAttribute('aria-activedescendant')).toBeNull();
    await press('ArrowDown');
    expect(active()).toContain('Redridge Mystic');
    await press('ArrowDown');
    expect(active()).toContain('3 places');
    await press('ArrowDown');
    expect(active()).toContain('Lesser Healing Potion');
    await press('ArrowDown');
    expect(active()).toContain('Redridge Mystic');
    await press('ArrowUp');
    expect(active()).toContain('Lesser Healing Potion');
    await press('Home');
    expect(active()).toContain('Redridge Mystic');
    await press('End');
    expect(active()).toContain('Lesser Healing Potion');

    await press('Escape');
    expect(input.getAttribute('aria-expanded')).toBe('false');
    expect(element.querySelector('[role="listbox"]')).toBeNull();
    expect(input.value).toBe('red');
    await press('Escape');
    expect(input.value).toBe('');

    const again = await searchFor(harness, element);
    await again.press('ArrowDown');
    await again.press('ArrowDown');
    await again.press('Enter');
    expect(TestBed.inject(Router).url).toBe('/world?zone=49');
    expect(input.value).toBe('');
  });

  it('shows the places of a picked item, flies to the zone with most of them and clears with the chip', async () => {
    const { harness, element } = await render('/world?zone=52');
    const router = TestBed.inject(Router);
    const { press } = await searchFor(harness, element, 'potion');

    await press('End');
    await press('Enter');
    await harness.fixture.whenStable();

    expect(api.getItemSources).toHaveBeenCalledWith(858, 'forever', undefined);
    expect(router.url).toBe('/world?zone=49&item=858');
    const chip = element.querySelector('[role="status"]')!;
    expect(chip.textContent?.replace(/\s+/g, ' ')).toContain('Where to get Lesser Healing Potion');
    const rows = [...element.querySelectorAll('ul button')].map((row) => row.textContent);
    expect(rows).toHaveLength(1);
    expect(rows[0]).toContain('Redridge Mystic');
    expect(mapPicture(harness).focus()).toEqual(atlas.maps[2].rect);

    chip.querySelector<HTMLButtonElement>('button[aria-label="Show all places"]')!.click();
    await harness.fixture.whenStable();
    expect(router.url).toBe('/world?zone=49');
    expect(element.querySelectorAll('ul button')).toHaveLength(2);
  });

  it('filters to an item from the address and keeps it while browsing zones', async () => {
    const { harness, element } = await render('/world?zone=52&item=858');

    expect(element.querySelectorAll('ul button')).toHaveLength(1);
    expect(api.getWorldAtlas).toHaveBeenCalledWith('forever', undefined, 858);
    expect(TestBed.inject(Router).url).toBe('/world?zone=52&item=858');
    element.querySelector<HTMLAnchorElement>('nav[aria-label="Zones"] a')!.click();
    await harness.fixture.whenStable();
    expect(TestBed.inject(Router).url).toBe('/world?zone=49&item=858');
  });
});
