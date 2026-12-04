import type { GameMap, GameMapPicture, MapPoint } from '@api/generated';

export type PlaceKind = 'node' | 'mob' | 'vendor' | 'trainer';
export const PLACE_KINDS: readonly PlaceKind[] = ['node', 'mob', 'vendor', 'trainer'];

export const PLACE_KIND_LABELS: Record<PlaceKind, string> = {
  node: $localize`:@@itemMap.kind.node:Nodes`,
  mob: $localize`:@@itemMap.kind.mob:Mobs`,
  vendor: $localize`:@@itemMap.kind.vendor:Vendors`,
  trainer: $localize`:@@itemMap.kind.trainer:Trainers`,
};

/** A sighting's note: players saw the NPC from there, so it is only somewhere near. */
export const SEEN_NEAR_LABEL = $localize`:@@world.seenNear:Seen near here`;

export const PLACE_KIND_COLORS: Record<PlaceKind, string> = {
  node: 'bg-tertiary',
  mob: 'bg-error',
  vendor: 'bg-primary',
  trainer: 'bg-secondary',
};

/** One place on a map picture; `x` and `y` are 0..1 like the addon saves them. */
export interface MapPin {
  readonly key: string;
  readonly kind: PlaceKind;
  readonly x: number;
  readonly y: number;
  readonly size: number;
  readonly label: string;
  /** An NPC's portrait: drawn as a round picture ringed in the kind's colour instead of the plain circle. */
  readonly portraitUrl?: string | null;
  /** A route stop's number: drawn as a numbered badge, never hidden by the kind chips. */
  readonly order?: number;
  /** The NPC or object it is a spot of: selecting a pin rings the pins of its target and fades the others. */
  readonly target?: string;
  /** Only a sighting (see [SEEN_NEAR_LABEL]): drawn lighter with a dashed ring. */
  readonly seen?: boolean;
}

/** An outline around close spots of the selected target, in its kind's colour. */
export interface SpawnArea {
  readonly kind: PlaceKind;
  readonly points: readonly MapPoint[];
}

/** A pin's drawn width in px: portraits get room for their ring. */
export const pinDiameter = (pin: MapPin): number => (pin.portraitUrl ? pin.size + 8 : pin.size);

/**
 * A map inside the shown one (cave, city, floor, dungeon entrance) with places, marked at its spot; with a `size`
 * (px), a round count bubble instead.
 */
export interface MapMarker {
  readonly id: number;
  readonly name: string;
  readonly count: number;
  readonly x: number;
  readonly y: number;
  readonly size?: number;
}

/** A picker or list entry: a map with places, or a parent of one, indented under its zone. */
export interface MapOption {
  readonly map: GameMap;
  readonly depth: number;
  readonly count: number;
}

const MAP_TYPES: Record<string, string> = {
  city: $localize`:@@itemMap.type.city:city`,
  micro: $localize`:@@itemMap.type.micro:cave or building`,
  dungeon: $localize`:@@itemMap.type.dungeon:dungeon`,
  orphan: $localize`:@@itemMap.type.orphan:floor`,
};

/** "city", "cave or building", "dungeon" or "floor"; a zone inside another zone is a city; top zones have none. */
export const mapTypeLabel = (option: MapOption): string =>
  MAP_TYPES[option.depth > 0 && option.map.type === 'zone' ? 'city' : option.map.type] ?? '';

export const npcName = (id: number, name?: string | null): string =>
  name || $localize`:@@itemSources.npcFallback:NPC #${id}:id:`;

export const objectName = (id: number, name?: string | null): string =>
  name || $localize`:@@itemSources.objectFallback:Object #${id}:id:`;

export const formatCoordinates = (left: number, top: number): string =>
  `${(left * 100).toFixed(1)}, ${(top * 100).toFixed(1)}`;

/** A picture's size in pixels at its most detailed zoom level; zoom 0 is that size halved `maxZoom` times. */
export type PictureSize = Pick<GameMapPicture, 'width' | 'height' | 'maxZoom'>;

/**
 * Leaflet's simple-CRS position `[lat, lng]` of an addon spot (`left` to right and `top` to bottom, 0..1). One
 * map unit is one pixel at zoom 0, so at `maxZoom` the spot is pixel `(left · width, top · height)` from the top left,
 * where the tiles start too.
 */
export function toLatLng(left: number, top: number, size: PictureSize): [number, number] {
  const scale = 2 ** size.maxZoom;
  return [(-top * size.height) / scale, (left * size.width) / scale];
}

/** The addon spot of a Leaflet position: the inverse of {@link toLatLng}. */
export function fromLatLng(
  [lat, lng]: readonly [number, number],
  size: PictureSize,
): { x: number; y: number } {
  const scale = 2 ** size.maxZoom;
  return { x: (lng * scale) / size.width, y: (-lat * scale) / size.height };
}

/** Bigger pins where more loots were seen: 14 to 28 px. */
export const pinSize = (loots: number, most: number): number =>
  Math.round(14 + 14 * Math.sqrt(loots / Math.max(1, most)));

/**
 * Each top map (zone, dungeon, or a map whose parent is a continent or missing) with its child maps nested
 * below it. Only maps with places in them or below them are listed.
 */
export function mapOptions(
  maps: readonly GameMap[],
  placeCounts: ReadonlyMap<number, number>,
): MapOption[] {
  const isArea = (map?: GameMap) => !!map && !['cosmic', 'world', 'continent'].includes(map.type);
  const options: MapOption[] = [];
  const visit = (map: GameMap, depth: number) => {
    if (subtreeCount(maps, map.id, placeCounts) === 0) return;
    options.push({ map, depth, count: placeCounts.get(map.id) ?? 0 });
    for (const child of maps) if (child.parentId === map.id) visit(child, depth + 1);
  };
  for (const map of maps) {
    if (isArea(map) && !isArea(maps.find((parent) => parent.id === map.parentId))) visit(map, 0);
  }
  return options;
}

export function subtreeCount(
  maps: readonly GameMap[],
  mapId: number,
  placeCounts: ReadonlyMap<number, number>,
): number {
  return maps
    .filter((map) => map.parentId === mapId)
    .reduce(
      (sum, child) => sum + subtreeCount(maps, child.id, placeCounts),
      placeCounts.get(mapId) ?? 0,
    );
}

/** The maps inside `parentId` that know their spot on it and have places (`count`). */
export function childMarkers(
  maps: readonly GameMap[],
  parentId: number | undefined,
  count: (mapId: number) => number,
): MapMarker[] {
  return maps
    .filter((map) => map.parentId === parentId && map.inParent)
    .map((map) => ({
      id: map.id,
      name: map.name,
      count: count(map.id),
      x: (map.inParent!.x0 + map.inParent!.x1) / 2,
      y: (map.inParent!.y0 + map.inParent!.y1) / 2,
    }))
    .filter((marker) => marker.count > 0);
}
