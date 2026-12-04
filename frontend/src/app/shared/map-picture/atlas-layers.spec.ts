import type * as Leaflet from 'leaflet';

import type { WorldAtlas } from '@api/generated';
import {
  atlasLayers,
  drawTiles,
  mapsToBuild,
  pyramidLevel,
  rootSize,
  tileDraws,
} from './atlas-layers';

/** Place counts per kind that the tests here do not look at. */
const noKinds = {
  placesByKind: { node: 0, mob: 0, vendor: 0, trainer: 0 },
  totalPlacesByKind: { node: 0, mob: 0, vendor: 0, trainer: 0 },
};

/** Eastern Kingdoms-like: 8192 × 4096 px at level 5, so level 0 is 256 × 128. */
const picture = { width: 8192, height: 4096, maxZoom: 5, tileSize: 256, build: '11.2.0.1' };
const root = { width: 256, height: 128, maxZoom: 0 };

describe('pyramidLevel', () => {
  it('picks the level whose pixels match the size on screen, within the pyramid', () => {
    expect(pyramidLevel(8192, picture)).toBe(5);
    expect(pyramidLevel(1024, picture)).toBe(2);
    expect(pyramidLevel(1300, picture)).toBe(2);
    expect(pyramidLevel(100, picture)).toBe(0);
    expect(pyramidLevel(50_000, picture)).toBe(5);
  });
});

describe('tileDraws', () => {
  // The map covers the root's top right quarter: 128 × 64 units at zoom 0.
  const rect = { x0: 0.5, y0: 0, x1: 1, y1: 0.5 };

  it('draws the level that matches the zoom, offset to the map on the flat map', () => {
    // Zoom 3: the map is 1024 px wide, level 2 (1024 × 512 px, 4 × 2 tiles) and needs no scaling.
    const { clip, tiles } = tileDraws({ x: 4, y: 0, z: 3 }, rect, picture, root);

    expect(clip).toEqual({ left: 0, top: 0, width: 1024, height: 512 });
    expect(tiles).toEqual([{ url: '2/0/0', left: 0, top: 0, width: 256, height: 256 }]);
  });

  it('scales the top level up when zoomed in beyond it', () => {
    // Zoom 7: the map is 16 384 px wide, twice level 5, so each tile covers 512 px; tile (67, 3) is in column 1, row 1.
    const { tiles } = tileDraws({ x: 67, y: 3, z: 7 }, rect, picture, root);

    expect(tiles).toEqual([{ url: '5/1/1', left: -256, top: -256, width: 512, height: 512 }]);
  });

  it('draws one coarse tile when zoomed far out', () => {
    // Zoom −2: the map is 32 px wide, so the whole of level 0 fits one flat-map tile.
    const { tiles } = tileDraws({ x: 0, y: 0, z: -2 }, rect, picture, root);

    expect(tiles).toEqual([{ url: '0/0/0', left: 32, top: 0, width: 32, height: 32 }]);
  });

  it('draws tiles at whole pixels at fractional zooms, so neighbours share their edge', () => {
    // Zoom 3.3: the map is ~1260.7 px wide, level 2 tiles ~315.2 px, from x −275.3 and 39.9.
    const { tiles } = tileDraws({ x: 6, y: 0, z: 3.3 }, rect, picture, root);

    expect(tiles.map(({ url, left, width }) => [url, left, width])).toEqual([
      ['2/0/0', -275, 315],
      ['2/1/0', 40, 315],
    ]);
  });

  it('draws nothing for a tile outside the map', () => {
    expect(tileDraws({ x: 0, y: 0, z: 3 }, rect, picture, root).tiles).toEqual([]);
  });
});

describe('the atlas', () => {
  const atlas: WorldAtlas = {
    rootId: 946,
    maps: [
      {
        id: 946,
        name: 'Cosmic',
        type: 'cosmic',
        hasPicture: true,
        places: 0,
        totalPlaces: 2,
        ...noKinds,
      },
      {
        id: 13,
        name: 'Eastern Kingdoms',
        type: 'continent',
        parentId: 946,
        hasPicture: true,
        minimapMapId: 0,
        places: 0,
        totalPlaces: 2,
        ...noKinds,
        rect: { x0: 0.5, y0: 0, x1: 1, y1: 1 },
      },
      {
        id: 52,
        name: 'Westfall',
        type: 'zone',
        parentId: 13,
        hasPicture: true,
        minimapMapId: 0,
        places: 2,
        totalPlaces: 2,
        ...noKinds,
        rect: { x0: 0.6, y0: 0.6, x1: 0.7, y1: 0.7 },
      },
    ],
  };

  it('is 3:2 like the map art until the root has a picture', () => {
    expect(rootSize(atlas)).toEqual({ width: 256, height: 512 / 3, maxZoom: 0 });
    expect(rootSize({ ...atlas, maps: [{ ...atlas.maps[0], picture }] }).height).toBe(128);
  });

  it('queues the tiles of maps zoomed into whose tiles are not built, not of zones in them', () => {
    expect(mapsToBuild(atlas, { x0: 0, y0: 0, x1: 1, y1: 1 })).toEqual([13]);
    expect(mapsToBuild(atlas, { x0: 0.6, y0: 0.6, x1: 0.8, y1: 0.8 })).toEqual([13]);
    const built = {
      ...atlas,
      maps: atlas.maps.map((map) => (map.id === 13 ? { ...map, picture } : map)),
    };
    expect(mapsToBuild(built, { x0: 0.6, y0: 0.6, x1: 0.8, y1: 0.8 })).toEqual([]);
  });

  it('draws a zone on another game map than its built continent with its own tiles', () => {
    const elsewhere = {
      ...atlas,
      maps: atlas.maps.map((map) =>
        map.id === 13 ? { ...map, picture } : map.id === 52 ? { ...map, minimapMapId: 1 } : map,
      ),
    };

    expect(mapsToBuild(elsewhere, { x0: 0.6, y0: 0.6, x1: 0.8, y1: 0.8 })).toEqual([52]);
  });

  it('draws a built continent as one tile layer that also shows its zones', () => {
    const lib = {
      latLngBounds: vi.fn(),
      layerGroup: vi.fn(),
      GridLayer: {
        extend: () =>
          class {
            on = vi.fn();
            constructor(readonly options: object) {}
          },
      },
    };
    const built = {
      ...atlas,
      maps: atlas.maps.map((map) => (map.id === 52 ? map : { ...map, picture })),
    };

    atlasLayers(lib as unknown as typeof Leaflet, built, root, '/maps');

    // The cosmic map has no rect here; Westfall shows in Eastern Kingdoms' tiles.
    expect(lib.layerGroup).toHaveBeenCalledWith([
      expect.objectContaining({ options: expect.objectContaining({ zIndex: 1 }) }),
    ]);
  });

  it('draws a built zone nothing of its own while its continent on the same game map is not built', () => {
    const lib = { latLngBounds: vi.fn(), layerGroup: vi.fn() };
    const zoneBuilt = {
      ...atlas,
      maps: atlas.maps.map((map) => (map.id === 52 ? { ...map, picture } : map)),
    };

    atlasLayers(lib as unknown as typeof Leaflet, zoneBuilt, root, '/maps');

    expect(lib.layerGroup).toHaveBeenCalledWith([]);
  });

  it('draws continents and zones from minimap tiles only, never their map art', () => {
    const art = {
      ...atlas,
      maps: atlas.maps.map((map) => ({ ...map, minimapMapId: null })),
    };

    expect(mapsToBuild(art, { x0: 0.6, y0: 0.6, x1: 0.8, y1: 0.8 })).toEqual([]);
  });
});

describe('drawTiles', () => {
  const tile = { url: '2/0/0', left: 0, top: 0, width: 256, height: 256 };
  const context = { drawImage: vi.fn() } as unknown as CanvasRenderingContext2D;
  const urlOf = ({ url }: { url: string }) => `/tiles/${url}`;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.stubGlobal(
      'createImageBitmap',
      vi.fn(() => Promise.resolve('bitmap')),
    );
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    vi.clearAllMocks();
  });

  it('draws stored tiles, leaves missing ones empty and asks again for those not ready', async () => {
    const fetch = vi
      .fn()
      .mockResolvedValueOnce(new Response(null, { status: 503 }))
      .mockResolvedValueOnce(new Response(null, { status: 404 }))
      .mockResolvedValueOnce(new Response('jpeg'));
    vi.stubGlobal('fetch', fetch);

    await drawTiles(
      context,
      [tile, { ...tile, url: '2/1/0' }],
      urlOf,
      new AbortController().signal,
    );
    expect(context.drawImage).not.toHaveBeenCalled();

    await vi.advanceTimersByTimeAsync(30_000);
    expect(fetch).toHaveBeenLastCalledWith('/tiles/2/0/0', expect.anything());
    expect(context.drawImage).toHaveBeenCalledWith('bitmap', 0, 0, 256, 256);
  });

  it('downloads with the tile signal, so a tile leaving the view stops them', () => {
    const fetch = vi.fn(() => new Promise<Response>(() => undefined));
    vi.stubGlobal('fetch', fetch);
    const abort = new AbortController();

    void drawTiles(context, [tile], urlOf, abort.signal);

    expect(fetch).toHaveBeenCalledWith('/tiles/2/0/0', { signal: abort.signal });
  });
});
