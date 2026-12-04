import type {
  MapPoint,
  MapRect,
  PlaceKindCounts,
  WorldAtlas,
  WorldAtlasMap,
  WorldPlace,
} from '@api/generated';
import { intersects, rectWidth } from '@shared/map-picture/atlas-layers';
import {
  type MapMarker,
  mapTypeLabel,
  PLACE_KINDS,
  type PlaceKind,
  type SpawnArea,
} from '@shared/map-picture/map.helpers';
import { groupSpots, paddedHull } from '@shared/map-picture/spawn-areas';

/** A map at least this share of the view wide shows its pins and the bubbles of the maps inside it. */
const EXPAND_SHARE = 0.4;

/** The atlas with the root's rect set to the whole root, so every map on the flat map has a rect. */
export const withRootRect = (atlas: WorldAtlas): WorldAtlas => ({
  ...atlas,
  maps: atlas.maps.map((map) =>
    map.id === atlas.rootId ? { ...map, rect: { x0: 0, y0: 0, x1: 1, y1: 1 } } : map,
  ),
});

/** A spot (0..1) on a map, as a spot on the root, through the map's rect. */
export const toRoot = (rect: MapRect, { x, y }: MapPoint): MapPoint => ({
  x: rect.x0 + x * rectWidth(rect),
  y: rect.y0 + y * (rect.y1 - rect.y0),
});

/** The map itself if it is on the flat map, else the nearest parent that is (a dungeon's zone). */
export function flatMapOf(
  map: WorldAtlasMap | undefined,
  byId: ReadonlyMap<number, WorldAtlasMap>,
): WorldAtlasMap | undefined {
  const seen = new Set<number>();
  while (map && !map.rect && !seen.has(map.id)) {
    seen.add(map.id);
    map = byId.get(map.parentId ?? 0);
  }
  return map?.rect ? map : undefined;
}

/**
 * The map being looked at: of the maps with places under the view's centre, the one closest in width to the view (the
 * world or a continent when zoomed out); the `selected` one when it fits as well. Undefined outside them.
 */
export function zoneAtCentre(
  maps: readonly WorldAtlasMap[],
  view: MapRect,
  selected?: number,
): WorldAtlasMap | undefined {
  const centreX = (view.x0 + view.x1) / 2;
  const centreY = (view.y0 + view.y1) / 2;
  const misfit = (rect: MapRect) => Math.abs(Math.log(rectWidth(rect) / rectWidth(view)));
  return maps
    .filter(
      ({ rect, totalPlaces }) =>
        totalPlaces &&
        rect &&
        rect.x0 <= centreX &&
        centreX <= rect.x1 &&
        rect.y0 <= centreY &&
        centreY <= rect.y1,
    )
    .reduce<WorldAtlasMap | undefined>((best, map) => {
      const diff = best ? misfit(map.rect!) - misfit(best.rect!) : -1;
      return diff < 0 || (diff === 0 && map.id === selected) ? map : best;
    }, undefined);
}

/** Places of the kinds not hidden, of a map's counts per kind. */
export const shownPlaces = (counts: PlaceKindCounts, hidden: ReadonlySet<PlaceKind>) =>
  PLACE_KINDS.reduce((sum, kind) => (hidden.has(kind) ? sum : sum + counts[kind]), 0);

/** A map's places counted for the flat map. */
type PlaceCount = (map: WorldAtlasMap) => number;

/** Count bubble sizes: 28 px for one place, 8 px more for each tenfold. */
const bubbleSize = (count: number) => Math.round(28 + 8 * Math.log10(count));

/**
 * What the flat map shows for the view: going down from the root, maps in view with places that are wide enough are
 * `expanded` (their own places show as pins, and the maps inside them are looked at), smaller ones show as one count
 * bubble. Places are counted by `count` (the kinds shown, say).
 */
export function atlasLayout(
  maps: readonly WorldAtlasMap[],
  rootId: number,
  view: MapRect,
  count: PlaceCount = (map) => map.totalPlaces,
): { expanded: ReadonlySet<number>; bubbles: MapMarker[] } {
  const expanded = new Set([rootId]);
  const bubbles: MapMarker[] = [];
  const visit = (parentId: number) => {
    for (const map of maps) {
      const rect = map.rect;
      if (map.parentId !== parentId || !count(map) || !rect || !intersects(rect, view)) continue;
      if (rectWidth(rect) >= EXPAND_SHARE * rectWidth(view)) {
        expanded.add(map.id);
        visit(map.id);
      } else {
        const centre = toRoot(rect, { x: 0.5, y: 0.5 });
        bubbles.push({
          id: map.id,
          name: map.name,
          count: count(map),
          ...centre,
          size: bubbleSize(count(map)),
        });
      }
    }
  };
  visit(rootId);
  return { expanded, bubbles };
}

/** A dungeon, cave or building in a space of its own; the floors of one place count as one. */
export interface InnerMap {
  /** The floor to open first: the lowest with places. */
  readonly map: WorldAtlasMap;
  readonly name: string;
  readonly count: number;
  /** The map on the flat map it lies in. */
  readonly zoneId: number;
  readonly entrance?: MapPoint;
}

/**
 * The maps without a rect whose parent is on the flat map, with places (counted by `count`), one per floor group, most
 * places first.
 */
export function innerMaps(
  maps: readonly WorldAtlasMap[],
  byId: ReadonlyMap<number, WorldAtlasMap>,
  count: PlaceCount = (map) => map.totalPlaces,
): InnerMap[] {
  const groups = new Map<string, InnerMap>();
  const inner = maps
    .filter((map) => !map.rect && count(map) && byId.get(map.parentId ?? 0)?.rect)
    .sort((first, second) => (first.floor?.index ?? 0) - (second.floor?.index ?? 0));
  for (const map of inner) {
    const key = map.floor ? `group ${map.floor.group}` : `map ${map.id}`;
    const group = groups.get(key);
    const type = mapTypeLabel({ map, depth: 1, count: count(map) });
    groups.set(key, {
      map: group?.map ?? map,
      name: group?.name ?? (type ? `${map.name} · ${type}` : map.name),
      count: (group?.count ?? 0) + count(map),
      zoneId: map.parentId!,
      entrance: group?.entrance ?? map.entrance ?? undefined,
    });
  }
  return [...groups.values()].sort((first, second) => second.count - first.count);
}

/**
 * Places of each kind in view, of hidden kinds too, for the kind filters: on the maps expanded with every kind shown,
 * in their dungeons and in the bubbles.
 */
export function kindsInView(
  maps: readonly WorldAtlasMap[],
  rootId: number,
  view: MapRect,
): Record<PlaceKind, number> {
  const byId = new Map(maps.map((map) => [map.id, map]));
  const all = (map: WorldAtlasMap) => shownPlaces(map.totalPlacesByKind, new Set());
  const { expanded, bubbles } = atlasLayout(maps, rootId, view, all);
  const sum = (counts: number[]) => counts.reduce((total, count) => total + count, 0);
  const of = (kind: PlaceKind) =>
    sum([...expanded].map((id) => byId.get(id)?.placesByKind[kind] ?? 0)) +
    sum(bubbles.map((bubble) => byId.get(bubble.id)!.totalPlacesByKind[kind])) +
    sum(
      innerMaps(maps, byId, (map) => map.totalPlacesByKind[kind])
        .filter((inner) => inner.entrance && expanded.has(inner.zoneId))
        .map((inner) => inner.count),
    );
  return Object.fromEntries(PLACE_KINDS.map((kind) => [kind, of(kind)])) as Record<
    PlaceKind,
    number
  >;
}

/**
 * Maps whose picture the server is building: the selected map and its parents first, then the others in `view` (none
 * while a map of its own is open, `view` null).
 */
export function buildingMaps(
  maps: readonly WorldAtlasMap[],
  selectedId: number | undefined,
  view: MapRect | null,
): WorldAtlasMap[] {
  const byId = new Map(maps.map((map) => [map.id, map]));
  const ids = new Set<number>();
  let map = byId.get(selectedId ?? 0);
  while (map && !ids.has(map.id)) {
    ids.add(map.id);
    map = byId.get(map.parentId ?? 0);
  }
  for (const each of maps) if (view && each.rect && intersects(each.rect, view)) ids.add(each.id);
  return [...ids].map((id) => byId.get(id)!).filter((map) => map.building);
}

/** Spots of one target closer than this (share of their map's width) are one spawn area, outlined this far around. */
const SPAWN_DISTANCE = 0.02;
const SPAWN_PADDING = 0.008;

/**
 * The spots of `place`'s NPC or object in `view` on the given maps (`mapOf`: their rect on the root, if any, and
 * places), grouped into spawn areas that never span maps; areas of more than one spot get an outline.
 */
export function spawnsOf(
  place: WorldPlace | undefined,
  mapIds: readonly number[],
  view: MapRect | null,
  mapOf: (id: number) => readonly [MapRect | null | undefined, readonly WorldPlace[]],
): { spots: number; count: number; areas: SpawnArea[] } | null {
  if (!place) return null;
  const groups = mapIds.flatMap((id) => {
    const [rect, places] = mapOf(id);
    const position = (spot: MapPoint) => (rect ? toRoot(rect, spot) : spot);
    const inView = ({ x, y }: MapPoint) =>
      !rect || !view || (view.x0 <= x && x <= view.x1 && view.y0 <= y && y <= view.y1);
    const spots = places.filter(
      (spot) => spot.kind === place.kind && spot.refId === place.refId && inView(position(spot)),
    );
    return groupSpots(spots, SPAWN_DISTANCE).map((group) => ({ group, position }));
  });
  return {
    spots: groups.reduce((sum, { group }) => sum + group.length, 0),
    count: groups.length,
    areas: groups
      .filter(({ group }) => group.length > 1)
      .map(({ group, position }) => ({
        kind: place.role,
        points: paddedHull(group, SPAWN_PADDING).map(position),
      })),
  };
}
