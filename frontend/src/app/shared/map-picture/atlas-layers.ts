import type * as Leaflet from 'leaflet';

import type { GameMapPicture, MapRect, WorldAtlas, WorldAtlasMap } from '@api/generated';
import { type PictureSize, toLatLng } from './map.helpers';

/** The root map is this many map units (pixels at zoom 0) wide, so zoom z draws it 256 · 2^z px wide. */
const ROOT_UNITS = 256;
const TILE = 256;
/** The game's map art is 1002 × 668 (3:2); the root takes its built picture's shape when it has one. */
const ART_ASPECT = 2 / 3;
/** Tiles answered 503 (the server cannot read the game's tables right now) are asked for again after this long (ms). */
const TILE_RETRY_MS = 30_000;
const MINIMAP_TYPES = new Set<WorldAtlasMap['type']>(['continent', 'zone']);
const FLAT_TYPES = new Set<WorldAtlasMap['type']>(['cosmic', 'world', 'continent', 'zone']);

export const rectWidth = (rect: MapRect) => rect.x1 - rect.x0;
export const intersects = (first: MapRect, second: MapRect) =>
  first.x0 < second.x1 && second.x0 < first.x1 && first.y0 < second.y1 && second.y0 < first.y1;

/** The root map's size in map units: the atlas draws every map at its rect (0..1 of the root) in this space. */
export function rootSize({ rootId, maps }: WorldAtlas): PictureSize {
  const picture = maps.find((map) => map.id === rootId)?.picture;
  const aspect = picture ? picture.height / picture.width : ART_ASPECT;
  return { width: ROOT_UNITS, height: ROOT_UNITS * aspect, maxZoom: 0 };
}

/** The map's width on screen at a zoom of the flat map. */
const screenWidth = (rect: MapRect, zoom: number) => rectWidth(rect) * ROOT_UNITS * 2 ** zoom;

/** The level of the map's own pyramid whose pixels best match its size on screen (`pixels` wide). */
export function pyramidLevel(pixels: number, picture: GameMapPicture): number {
  const level = Math.round(picture.maxZoom + Math.log2(pixels / picture.width));
  return Math.min(picture.maxZoom, Math.max(0, level));
}

export interface TileDraw {
  readonly url: string;
  readonly left: number;
  readonly top: number;
  readonly width: number;
  readonly height: number;
}

/**
 * The map's own tiles that cover one 256 px tile of the flat map (`coords`), each with where it is drawn in that
 * tile, and the map's area in it (`clip`, which cuts off the black padding of edge tiles). Beyond the map's greatest
 * level its tiles are scaled up.
 */
export function tileDraws(
  coords: { x: number; y: number; z: number },
  rect: MapRect,
  picture: GameMapPicture,
  root: PictureSize,
): { clip: Omit<TileDraw, 'url'>; tiles: TileDraw[] } {
  const scale = 2 ** coords.z;
  const left = rect.x0 * root.width * scale - coords.x * TILE;
  const top = rect.y0 * root.height * scale - coords.y * TILE;
  const width = rectWidth(rect) * root.width * scale;
  const height = (rect.y1 - rect.y0) * root.height * scale;
  const level = pyramidLevel(width, picture);
  const levelScale = 2 ** (picture.maxZoom - level);
  const tileWidth = (picture.tileSize * width * levelScale) / picture.width;
  const tileHeight = (picture.tileSize * height * levelScale) / picture.height;
  const range = (offset: number, size: number, count: number) => {
    const first = Math.max(0, Math.floor(-offset / size));
    const last = Math.min(count - 1, Math.ceil((TILE - offset) / size) - 1);
    return Array.from({ length: Math.max(0, last - first + 1) }, (_, index) => first + index);
  };
  const columns = range(left, tileWidth, Math.ceil(picture.width / levelScale / picture.tileSize));
  const rows = range(top, tileHeight, Math.ceil(picture.height / levelScale / picture.tileSize));
  const tiles = rows.flatMap((row) =>
    columns.map((column) => {
      // Whole pixels, so neighbouring tiles share their edge instead of leaving a half-covered seam.
      const [x0, y0] = [Math.round(left + column * tileWidth), Math.round(top + row * tileHeight)];
      const [x1, y1] = [
        Math.round(left + (column + 1) * tileWidth),
        Math.round(top + (row + 1) * tileHeight),
      ];
      return {
        url: `${level}/${column}/${row}`,
        left: x0,
        top: y0,
        width: x1 - x0,
        height: y1 - y0,
      };
    }),
  );
  return { clip: { left, top, width, height }, tiles };
}

/**
 * Whether a map above it is from the same game map's minimap: its tiles show this map too, and until they are built
 * this map waits for them rather than patching the world art.
 */
function coveredByTiles(map: WorldAtlasMap, byId: ReadonlyMap<number, WorldAtlasMap>): boolean {
  for (let parent = byId.get(map.parentId ?? 0); parent; parent = byId.get(parent.parentId ?? 0)) {
    if (map.minimapMapId != null && parent.minimapMapId === map.minimapMapId) return true;
  }
  return false;
}

const depthOf = (map: WorldAtlasMap, byId: ReadonlyMap<number, WorldAtlasMap>) => {
  let depth = 0;
  for (let parent = byId.get(map.parentId ?? 0); parent; parent = byId.get(parent.parentId ?? 0))
    depth++;
  return depth;
};

/**
 * The maps the flat map draws: on the root (with a rect), above dungeon level, not already in a parent's tiles.
 * Cosmic and world maps show their art; continents and zones only minimap tiles, which fit the art around them.
 */
function drawnMaps({ maps }: WorldAtlas): WorldAtlasMap[] {
  const byId = new Map(maps.map((map) => [map.id, map]));
  return maps.filter(
    (map) =>
      map.rect &&
      map.hasPicture &&
      FLAT_TYPES.has(map.type) &&
      (!MINIMAP_TYPES.has(map.type) || map.minimapMapId != null) &&
      !coveredByTiles(map, byId),
  );
}

/**
 * Continents and zones in view, at least a quarter of the view wide, whose tiles are not built yet: requesting one
 * of their tiles queues the build (the atlas is fetched again later to pick up the picture).
 */
export function mapsToBuild(atlas: WorldAtlas, view: MapRect): number[] {
  return drawnMaps(atlas)
    .filter(
      (map) =>
        !map.picture &&
        MINIMAP_TYPES.has(map.type) &&
        intersects(map.rect!, view) &&
        rectWidth(map.rect!) >= rectWidth(view) / 4,
    )
    .map((map) => map.id);
}

/** The greatest zoom: every map can be drawn twice its full size, and small zones fill a few screens. */
export function atlasMaxZoom({ maps }: WorldAtlas): number {
  return Math.max(
    ...maps.map((map) =>
      map.rect
        ? Math.log2(Math.max(4096, (map.picture?.width ?? 0) * 2) / screenWidth(map.rect, 0))
        : 0,
    ),
  );
}

/**
 * The flat map's pictures, deeper maps above: maps with built tiles as tile layers that compose their own pyramid
 * into the flat map's tiles, at every zoom (zoomed out from the pyramid's coarse levels); cosmic and world maps
 * without tiles as their single art picture. Continents and zones without tiles draw nothing, so the art below shows.
 */
export function atlasLayers(
  lib: typeof Leaflet,
  atlas: WorldAtlas,
  root: PictureSize,
  mapsUrl: string,
): Leaflet.LayerGroup {
  const byId = new Map(atlas.maps.map((map) => [map.id, map]));
  const layers = drawnMaps(atlas).flatMap((map): Leaflet.Layer[] => {
    const rect = map.rect!;
    const bounds = lib.latLngBounds(
      toLatLng(rect.x0, rect.y0, root),
      toLatLng(rect.x1, rect.y1, root),
    );
    const zIndex = depthOf(map, byId);
    if (map.picture)
      return [tileLayer(lib, `${mapsUrl}/${map.id}`, rect, map.picture, root, { bounds, zIndex })];
    return MINIMAP_TYPES.has(map.type)
      ? []
      : [lib.imageOverlay(`${mapsUrl}/${map.id}/picture`, bounds, { pane: 'tilePane', zIndex })];
  });
  return lib.layerGroup(layers);
}

/**
 * Draws the map's own tiles into one tile of the flat map: tiles not stored (open sea) answer 404 and stay empty,
 * those answered 503 are asked for again later. Aborting `signal` (the tile left the view) stops the downloads.
 */
export async function drawTiles(
  context: CanvasRenderingContext2D,
  tiles: readonly TileDraw[],
  urlOf: (tile: TileDraw) => string,
  signal: AbortSignal,
): Promise<void> {
  const draw = async (tile: TileDraw): Promise<void> => {
    const response = await fetch(urlOf(tile), { signal });
    if (response.status === 503) {
      setTimeout(() => void draw(tile).catch(() => undefined), TILE_RETRY_MS);
    } else if (response.ok) {
      const image = await createImageBitmap(await response.blob());
      context.drawImage(image, tile.left, tile.top, tile.width, tile.height);
    }
  };
  await Promise.all(tiles.map((tile) => draw(tile).catch(() => undefined)));
}

function tileLayer(
  lib: typeof Leaflet,
  mapUrl: string,
  rect: MapRect,
  picture: GameMapPicture,
  root: PictureSize,
  options: Leaflet.GridLayerOptions,
): Leaflet.GridLayer {
  const downloads = new WeakMap<HTMLElement, AbortController>();
  const AtlasTiles: new (options: Leaflet.GridLayerOptions) => Leaflet.GridLayer =
    lib.GridLayer.extend({
      createTile(coords: Leaflet.Coords, done: Leaflet.DoneCallback) {
        const canvas = document.createElement('canvas');
        canvas.width = canvas.height = TILE;
        // Adds up the half-covered pixels where scaled tiles meet at fractional zooms (Leaflet's tile seams).
        canvas.style.mixBlendMode = 'plus-lighter';
        const context = canvas.getContext('2d')!;
        const { clip, tiles } = tileDraws(coords, rect, picture, root);
        context.rect(clip.left, clip.top, clip.width, clip.height);
        context.clip();
        const abort = new AbortController();
        downloads.set(canvas, abort);
        const urlOf = (tile: TileDraw) => `${mapUrl}/tiles/${tile.url}?v=${picture.build}`;
        // Always after returning: Leaflet ignores a tile reported ready before it has the tile.
        void drawTiles(context, tiles, urlOf, abort.signal).then(() => done(undefined, canvas));
        return canvas;
      },
    });
  const layer = new AtlasTiles({ ...options, minZoom: -8, noWrap: true });
  layer.on('tileunload', (event) => downloads.get((event as Leaflet.TileEvent).tile)?.abort());
  return layer;
}
