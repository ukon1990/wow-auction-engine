import type { WorldAtlasMap, WorldPlace } from '@api/generated';
import {
  atlasLayout,
  buildingMaps,
  flatMapOf,
  innerMaps,
  kindsInView,
  shownPlaces,
  spawnsOf,
  toRoot,
  zoneAtCentre,
} from './world-atlas.helpers';

function map(overrides: Partial<WorldAtlasMap> & Pick<WorldAtlasMap, 'id'>): WorldAtlasMap {
  const { places = 1, totalPlaces = 1 } = overrides;
  return {
    name: `Map ${overrides.id}`,
    type: 'zone',
    hasPicture: true,
    places,
    totalPlaces,
    placesByKind: { node: 0, mob: places, vendor: 0, trainer: 0 },
    totalPlacesByKind: { node: 0, mob: totalPlaces, vendor: 0, trainer: 0 },
    ...overrides,
  };
}

const maps = [
  map({ id: 1, type: 'cosmic', places: 0, totalPlaces: 9, rect: { x0: 0, y0: 0, x1: 1, y1: 1 } }),
  map({
    id: 2,
    type: 'continent',
    parentId: 1,
    places: 0,
    totalPlaces: 9,
    rect: { x0: 0.4, y0: 0.4, x1: 0.75, y1: 0.8 },
  }),
  map({ id: 3, parentId: 2, totalPlaces: 4, rect: { x0: 0.4, y0: 0.4, x1: 0.5, y1: 0.5 } }),
  map({ id: 4, parentId: 3, totalPlaces: 1, rect: { x0: 0.42, y0: 0.42, x1: 0.44, y1: 0.44 } }),
  map({
    id: 5,
    parentId: 2,
    places: 0,
    totalPlaces: 0,
    rect: { x0: 0.6, y0: 0.6, x1: 0.7, y1: 0.7 },
  }),
  map({
    id: 6,
    type: 'dungeon',
    parentId: 3,
    totalPlaces: 2,
    entrance: { x: 0.45, y: 0.45 },
    floor: { group: 9, index: 1, name: 'Upper' },
  }),
  map({ id: 7, type: 'dungeon', parentId: 3, floor: { group: 9, index: 2, name: 'Lower' } }),
  map({ id: 8, type: 'micro', parentId: 3, totalPlaces: 5 }),
];

/** The root with a zone of mobs and a node, and a zone of only mobs. */
const mixed = [
  maps[0],
  map({
    id: 3,
    parentId: 1,
    totalPlacesByKind: { node: 1, mob: 3, vendor: 0, trainer: 0 },
    rect: { x0: 0.4, y0: 0.4, x1: 0.5, y1: 0.5 },
  }),
  map({
    id: 9,
    parentId: 1,
    totalPlacesByKind: { node: 0, mob: 2, vendor: 0, trainer: 0 },
    rect: { x0: 0.6, y0: 0.6, x1: 0.7, y1: 0.7 },
  }),
];
const whole = { x0: 0, y0: 0, x1: 1, y1: 1 };

describe('toRoot', () => {
  it('puts a spot on a map at its place on the root', () => {
    expect(toRoot({ x0: 0.2, y0: 0.4, x1: 0.6, y1: 0.5 }, { x: 0.5, y: 1 })).toEqual({
      x: 0.4,
      y: 0.5,
    });
  });
});

describe('zoneAtCentre', () => {
  it('picks the map with places under the centre whose width is closest to the view', () => {
    expect(zoneAtCentre(maps, { x0: 0.38, y0: 0.38, x1: 0.48, y1: 0.48 })?.id).toBe(3);
    expect(zoneAtCentre(maps, { x0: 0.42, y0: 0.42, x1: 0.44, y1: 0.44 })?.id).toBe(4);
  });

  it('picks the continent or the world when zoomed out', () => {
    expect(zoneAtCentre(maps, { x0: 0.6, y0: 0.6, x1: 0.7, y1: 0.7 })?.id).toBe(2);
    expect(zoneAtCentre(maps, { x0: 0, y0: 0, x1: 1, y1: 1 })?.id).toBe(1);
  });

  it('keeps the selected map when another fits as well (floors on one spot)', () => {
    const floors = [3, 9].map((id) => map({ id, rect: { x0: 0.4, y0: 0.4, x1: 0.5, y1: 0.5 } }));
    const view = { x0: 0.4, y0: 0.4, x1: 0.5, y1: 0.5 };

    expect(zoneAtCentre(floors, view)?.id).toBe(3);
    expect(zoneAtCentre(floors, view, 9)?.id).toBe(9);
  });

  it('finds none outside every map with data', () => {
    expect(zoneAtCentre(maps.slice(1), { x0: 0.8, y0: 0.8, x1: 0.9, y1: 0.9 })).toBeUndefined();
  });
});

describe('flatMapOf', () => {
  it('finds the zone around a dungeon, and none for a loop of parents', () => {
    const byId = new Map(maps.map((each) => [each.id, each]));
    const loop = [map({ id: 20, parentId: 21 }), map({ id: 21, parentId: 20 })];

    expect(flatMapOf(maps[5], byId)?.id).toBe(3);
    expect(flatMapOf(loop[0], new Map(loop.map((each) => [each.id, each])))).toBeUndefined();
  });
});

describe('atlasLayout', () => {
  it('shows a count bubble for maps small in the view', () => {
    const layout = atlasLayout(maps, 1, { x0: 0, y0: 0, x1: 1, y1: 1 });

    expect([...layout.expanded]).toEqual([1]);
    expect(layout.bubbles).toEqual([
      { id: 2, name: 'Map 2', count: 9, x: 0.575, y: expect.closeTo(0.6), size: 36 },
    ]);
  });

  it('expands the maps zoomed into, with bubbles for the maps inside them', () => {
    const layout = atlasLayout(maps, 1, { x0: 0.35, y0: 0.35, x1: 0.55, y1: 0.55 });

    expect([...layout.expanded]).toEqual([1, 2, 3]);
    expect(layout.bubbles.map((bubble) => bubble.id)).toEqual([4]);
  });

  it('counts only the kinds shown: no bubble for a map with only hidden kinds', () => {
    const noMobs = (each: WorldAtlasMap) => shownPlaces(each.totalPlacesByKind, new Set(['mob']));

    expect(atlasLayout(mixed, 1, whole, noMobs).bubbles).toEqual([
      { id: 3, name: 'Map 3', count: 1, x: 0.45, y: 0.45, size: 28 },
    ]);
  });
});

describe('kindsInView', () => {
  it('sums the places of each kind in the bubbles in view, hidden kinds too', () => {
    expect(kindsInView(mixed, 1, whole)).toEqual({ node: 1, mob: 5, vendor: 0, trainer: 0 });
  });
});

describe('innerMaps', () => {
  it('lists dungeons and caves of their zone once per floor group, most places first', () => {
    const byId = new Map(maps.map((each) => [each.id, each]));

    expect(innerMaps(maps, byId)).toEqual([
      { map: maps[7], name: 'Map 8 · cave or building', count: 5, zoneId: 3, entrance: undefined },
      {
        map: maps[5],
        name: 'Map 6 · dungeon',
        count: 3,
        zoneId: 3,
        entrance: { x: 0.45, y: 0.45 },
      },
    ]);
  });
});

describe('buildingMaps', () => {
  const building = { state: 'building' as const, done: 1, total: 4 };
  const all = maps.map((each) => ({
    ...each,
    building: [2, 4, 5, 6].includes(each.id) ? building : null,
  }));

  it('lists the selected map and its parents first, then the others in view', () => {
    expect(
      buildingMaps(all, 4, { x0: 0.55, y0: 0.55, x1: 0.8, y1: 0.8 }).map(({ id }) => id),
    ).toEqual([4, 2, 5]);
  });

  it('lists only the open map and its parents without a view', () => {
    expect(buildingMaps(all, 6, null).map(({ id }) => id)).toEqual([6, 2]);
    expect(buildingMaps(maps, 4, { x0: 0, y0: 0, x1: 1, y1: 1 })).toEqual([]);
  });
});

describe('spawnsOf', () => {
  const spot = (left: number, refId = 7) =>
    ({ kind: 'npc', refId, role: 'mob', x: left, y: 0.5 }) as WorldPlace;
  const places = [spot(0.1), spot(0.11), spot(0.5), spot(0.105, 8), spot(0.9)];
  const halfRect = { x0: 0, y0: 0, x1: 0.5, y1: 1 };

  it('counts the target’s spots in view and outlines the close ones per map, in their colour', () => {
    const spawns = spawnsOf(spot(0.1), [1, 2], { x0: 0, y0: 0, x1: 0.4, y1: 1 }, (id) => [
      id === 1 ? halfRect : { x0: 0.5, y0: 0, x1: 1, y1: 1 },
      places,
    ]);

    expect(spawns?.spots).toBe(3);
    expect(spawns?.count).toBe(2);
    expect(spawns?.areas).toHaveLength(1);
    expect(spawns?.areas[0].kind).toBe('mob');
    expect(Math.max(...spawns!.areas[0].points.map((point) => point.x))).toBeLessThan(0.06);
  });

  it('takes every spot of a map shown on its own, and nothing without a selection', () => {
    expect(spawnsOf(spot(0.1), [3], null, () => [undefined, places])?.spots).toBe(4);
    expect(spawnsOf(undefined, [3], null, () => [undefined, places])).toBeNull();
  });
});
