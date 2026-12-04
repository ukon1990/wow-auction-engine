import { Component, type TemplateRef, viewChild } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import type { GameMap, MapRect, WorldAtlas } from '@api/generated';
import { TooltipLayerService } from '@ui';
import { LEAFLET_LOADER, MapPictureComponent } from './map-picture.component';
import { fromLatLng, type MapPin, toLatLng } from './map.helpers';

/** Place counts per kind that the tests here do not look at. */
const noKinds = {
  placesByKind: { node: 0, mob: 0, vendor: 0, trainer: 0 },
  totalPlacesByKind: { node: 0, mob: 0, vendor: 0, trainer: 0 },
};

const picture = { width: 4096, height: 2048, maxZoom: 4, tileSize: 256, build: '11.2.0.1' };
const zone: GameMap = { id: 2248, name: 'Isle of Dorn', type: 'zone', hasPicture: true, picture };

function pin(overrides: Partial<MapPin>): MapPin {
  return {
    key: 'a',
    kind: 'node',
    x: 0.25,
    y: 0.5,
    size: 20,
    label: 'Bismuth deposit',
    ...overrides,
  };
}

/** Records what the component draws, standing in for Leaflet, which jsdom cannot render. */
function fakeLeaflet() {
  const anchor = document.createElement('div');
  const layer = () => {
    const self = {
      addTo: () => self,
      remove: vi.fn(),
      on: vi.fn((_event: unknown, _handler?: (event?: unknown) => void) => self),
      bindTooltip: vi.fn((_content: unknown, _options?: object) => self),
      eachLayer: vi.fn(),
      addLayer: vi.fn(() => self),
      removeLayer: vi.fn(() => self),
      getElement: () => anchor,
    };
    return self;
  };
  const handlers: Record<string, () => void> = {};
  const view = {
    handlers,
    on: vi.fn((event: string, handler: () => void) => (handlers[event] = handler)),
    off: vi.fn(),
    getBounds: () => ({
      getNorth: () => -20,
      getWest: () => 64,
      getSouth: () => -60,
      getEast: () => 128,
      contains: () => true,
    }),
    remove: vi.fn(),
    getSize: () => ({ x: 512, y: 256 }),
    latLngToContainerPoint: () => ({ x: 100, y: 50 }),
    getContainer: () => ({ getBoundingClientRect: () => ({ left: 10, top: 20 }) }),
    project: () => ({ x: 256, y: 128 }),
    getZoom: () => 1,
    getMinZoom: () => 1,
    getMaxZoom: () => 5,
    setMinZoom: vi.fn(),
    setMaxZoom: vi.fn(),
    setMaxBounds: vi.fn(),
    fitBounds: vi.fn(),
    invalidateSize: vi.fn(),
    createPane: () => document.createElement('div'),
    scrollWheelZoom: { enable: vi.fn(), disable: vi.fn() },
  };
  const bounds = { pad: () => bounds, getSouthEast: () => [0, 0] };
  // Like Leaflet, moves the content into the popup's own div; 'remove' handlers run on close.
  const popup = {
    options: {} as { offset?: unknown },
    content: document.createElement('div'),
    removed: [] as (() => void)[],
    open: false,
    setContent: vi.fn((card: HTMLElement) => (popup.content.append(card), popup)),
    on: vi.fn((_event: string, handler: () => void) => (popup.removed.push(handler), popup)),
    setLatLng: vi.fn(() => popup),
    openOn: vi.fn(() => ((popup.open = true), popup)),
    close: vi.fn(() => {
      if (popup.open) popup.removed.forEach((handler) => handler());
      popup.open = false;
      return popup;
    }),
  };
  const lib = {
    popup: vi.fn(() => popup),
    CRS: { Simple: {} },
    map: vi.fn(() => view),
    control: { zoom: () => layer() },
    latLngBounds: vi.fn(() => bounds),
    tileLayer: vi.fn(layer),
    imageOverlay: vi.fn(layer),
    circleMarker: vi.fn(layer),
    polygon: vi.fn(layer),
    marker: vi.fn(layer),
    // Like Leaflet, moves the given element into the marker's own div.
    divIcon: vi.fn(({ html }: { html: HTMLElement }) => document.createElement('div').append(html)),
    layerGroup: vi.fn(layer),
    GridLayer: {
      extend: () =>
        class {
          constructor(readonly options: object) {}
          on = vi.fn();
        },
    },
  };
  return { lib, view, popup };
}

/** A card template for the popup and one for the tooltip, as callers give them. */
@Component({
  template: `<ng-template #card><a href="/npc/8">Martie</a></ng-template>
    <ng-template #tip let-pin>Tip for {{ pin.label }}</ng-template>`,
})
class CardHost {
  readonly card = viewChild.required<TemplateRef<unknown>>('card');
  readonly tip = viewChild.required<TemplateRef<{ $implicit: MapPin }>>('tip');
}

async function render(
  map: GameMap = zone,
  pins = [pin({})],
  atlas: WorldAtlas | null = null,
  focus: MapRect | null = null,
  withPopup = false,
) {
  const leaflet = fakeLeaflet();
  TestBed.configureTestingModule({
    imports: [MapPictureComponent],
    providers: [{ provide: LEAFLET_LOADER, useValue: () => Promise.resolve(leaflet.lib) }],
  });
  const fixture = TestBed.createComponent(MapPictureComponent);
  fixture.componentRef.setInput('gameVersion', 'retail');
  fixture.componentRef.setInput('map', map);
  fixture.componentRef.setInput('pins', pins);
  fixture.componentRef.setInput('atlas', atlas);
  fixture.componentRef.setInput('focus', focus);
  const element = fixture.nativeElement as HTMLElement;
  Object.defineProperties(element.querySelector('[role="region"]')!, {
    clientWidth: { value: 512 },
    clientHeight: { value: 256 },
  });
  // Created after the box has its size: rendering it runs the map's first render too.
  if (withPopup) {
    const host = TestBed.createComponent(CardHost);
    host.detectChanges();
    fixture.componentRef.setInput('popup', host.componentInstance.card());
  }
  await fixture.whenStable();
  await new Promise((resolve) => setTimeout(resolve));
  await fixture.whenStable();
  return { fixture, element, ...leaflet };
}

describe('map coordinates', () => {
  it('puts addon spots on the picture pixels at the most detailed zoom, and back', () => {
    expect(toLatLng(0, 0, picture)).toEqual([-0, 0]);
    expect(toLatLng(1, 1, picture)).toEqual([-128, 256]);
    expect(toLatLng(0.25, 0.5, picture)).toEqual([-64, 64]);
    expect(fromLatLng([-64, 64], picture)).toEqual({ x: 0.25, y: 0.5 });
  });
});

describe('MapPictureComponent', () => {
  beforeEach(() => {
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(private readonly callback: () => void) {}
        observe() {
          this.callback();
        }
        disconnect() {}
      },
    );
  });
  afterEach(() => vi.unstubAllGlobals());

  it('shows the tiles and one pin per visible place, colored by kind and sized by loots', async () => {
    const { element, lib } = await render(zone, [
      pin({}),
      pin({ key: 'b', kind: 'mob', x: 0.5, size: 28, label: 'Thunderhide' }),
    ]);

    expect(element.querySelector('[role="region"]')?.getAttribute('aria-label')).toContain(
      'Map of Isle of Dorn',
    );
    expect(lib.tileLayer).toHaveBeenCalledWith(
      '/api/maps/retail/2248/tiles/{z}/{x}/{y}?v=11.2.0.1',
      expect.objectContaining({ maxNativeZoom: 4, maxZoom: 5, tileSize: 256 }),
    );
    expect(lib.circleMarker).toHaveBeenCalledWith(
      [-64, 64],
      expect.objectContaining({ radius: 10, className: 'tw-map-pin tw-map-pin--node' }),
    );
    expect(lib.circleMarker).toHaveBeenCalledWith(
      [-64, 128],
      expect.objectContaining({ radius: 14, className: 'tw-map-pin tw-map-pin--mob' }),
    );
  });

  it('draws a pin with a portrait as a round picture ringed by kind, one without as a circle', async () => {
    const { lib } = await render(zone, [
      pin({}),
      pin({ key: 'b', kind: 'mob', size: 20, portraitUrl: 'https://s3/npc/8.jpg' }),
    ]);

    expect(lib.circleMarker).toHaveBeenCalledTimes(1);
    expect(lib.marker).toHaveBeenCalledWith(
      [-64, 64],
      expect.objectContaining({ icon: undefined, keyboard: false }),
    );
    const [[icon]] = lib.divIcon.mock.calls as unknown as [
      [{ html: HTMLImageElement; iconSize: number[] }],
    ];
    expect(icon.html.src).toBe('https://s3/npc/8.jpg');
    expect(icon.html.className).toBe('tw-map-portrait tw-map-portrait--mob');
    expect(icon.iconSize).toEqual([28, 28]);
  });

  it('draws a sighting lighter, as a circle or a portrait', async () => {
    const { lib } = await render(zone, [
      pin({ seen: true }),
      pin({ key: 'b', kind: 'mob', seen: true, portraitUrl: 'https://s3/npc/8.jpg' }),
    ]);

    expect(lib.circleMarker).toHaveBeenCalledWith(
      [-64, 64],
      expect.objectContaining({ className: 'tw-map-pin tw-map-pin--node tw-map-seen' }),
    );
    const [[icon]] = lib.divIcon.mock.calls as unknown as [[{ className: string }]];
    expect(icon.className).toBe('tw-map-marker tw-map-seen');
  });

  it('hides the pins of a kind when its chip is turned off, not while the chips are off', async () => {
    const { fixture, element, lib } = await render(zone, [
      pin({}),
      pin({ key: 'b', kind: 'mob', label: 'Thunderhide' }),
    ]);
    lib.circleMarker.mockClear();

    [...element.querySelectorAll('button')]
      .find((button) => button.textContent?.includes('Mobs'))!
      .click();
    await fixture.whenStable();

    expect(lib.circleMarker).toHaveBeenCalledTimes(1);
    expect(lib.circleMarker).toHaveBeenCalledWith(
      [-64, 64],
      expect.objectContaining({ className: 'tw-map-pin tw-map-pin--node' }),
    );

    fixture.componentRef.setInput('filters', false);
    await fixture.whenStable();
    expect(lib.circleMarker).toHaveBeenCalledTimes(3);
  });

  it('draws a route as a closed loop with numbered stops that the kind chips never hide', async () => {
    const { fixture, element, lib } = await render(zone, [
      pin({ key: 'route:0', kind: 'mob', order: 1 }),
      pin({ key: 'route:1', kind: 'mob', x: 0.5, order: 2 }),
      pin({ key: 'b', kind: 'mob', label: 'Thunderhide' }),
    ]);
    fixture.componentRef.setInput('path', [
      { x: 0.25, y: 0.5 },
      { x: 0.5, y: 0.5 },
    ]);
    await fixture.whenStable();

    expect(lib.polygon).toHaveBeenCalledWith(
      [
        [-64, 64],
        [-64, 128],
      ],
      expect.objectContaining({ className: 'tw-map-route', fill: false, interactive: false }),
    );
    const badges = () =>
      lib.divIcon.mock.calls
        .map(([icon]) => icon.html as HTMLElement)
        .filter((html) => html.className === 'tw-map-stop')
        .map((html) => html.textContent);
    expect(badges()).toEqual(['1', '2']);

    expect(lib.circleMarker).toHaveBeenCalledTimes(1);

    lib.divIcon.mockClear();
    lib.circleMarker.mockClear();
    [...element.querySelectorAll('button')]
      .find((button) => button.textContent?.includes('Mobs'))!
      .click();
    await fixture.whenStable();
    expect(badges()).toEqual(['1', '2']);
    expect(lib.circleMarker).not.toHaveBeenCalled();
  });

  it('rings the pins of the selected pin’s target, fades the others and outlines its spawn areas', async () => {
    const { fixture, lib } = await render(zone, [
      pin({ target: 'npc:8' }),
      pin({ key: 'b', kind: 'mob', target: 'npc:8', x: 0.5 }),
      pin({ key: 'c', kind: 'mob', target: 'npc:9' }),
    ]);
    lib.circleMarker.mockClear();

    fixture.componentInstance.selectedKey.set('a');
    fixture.componentRef.setInput('areas', [
      {
        kind: 'mob',
        points: [
          { x: 0.25, y: 0.5 },
          { x: 0.5, y: 0.5 },
        ],
      },
    ]);
    await fixture.whenStable();

    const calls = lib.circleMarker.mock.calls as unknown as [unknown, { className: string }][];
    expect(calls.map(([, options]) => options.className)).toEqual([
      'tw-map-pin tw-map-pin--node tw-map-match',
      'tw-map-pin tw-map-pin--mob tw-map-match',
      'tw-map-pin tw-map-pin--mob tw-map-faded',
    ]);
    expect(lib.polygon).toHaveBeenCalledWith(
      [
        [-64, 64],
        [-64, 128],
      ],
      expect.objectContaining({ className: 'tw-map-area tw-map-area--mob', interactive: false }),
    );
  });

  it('marks child maps with buttons that open them', async () => {
    const { fixture, lib } = await render();
    const opened = vi.fn();
    fixture.componentInstance.markerSelected.subscribe(opened);
    fixture.componentRef.setInput('markers', [
      { id: 2300, name: 'Earthen Cave', count: 3, x: 0.5, y: 0.5 },
    ]);
    await fixture.whenStable();

    expect(lib.marker).toHaveBeenCalledWith([-64, 128], expect.anything());
    lib.divIcon.mock.calls
      .map(([icon]) => icon.html)
      .find((button) => button.textContent?.includes('Earthen Cave · 3 places'))!
      .click();
    expect(opened).toHaveBeenCalledWith(2300);

    fixture.componentRef.setInput('markers', [
      { id: 2301, name: 'Deep Cave', count: 1, x: 0.25, y: 0.25 },
      { id: 2300, name: 'Earthen Cave', count: 3, x: 0.5, y: 0.5 },
    ]);
    await fixture.whenStable();
    expect(lib.marker).toHaveBeenCalledWith([-32, 64], expect.anything());
  });

  it('waits for the picture to be known before fetching the single picture', async () => {
    const image = vi.fn();
    vi.stubGlobal('Image', image);
    const { lib } = await render({ ...zone, picture: undefined });

    expect(image).not.toHaveBeenCalled();
    expect(lib.imageOverlay).not.toHaveBeenCalled();
  });

  it('shows the single picture until the tiles are built, and a note while it is prepared', async () => {
    vi.stubGlobal(
      'Image',
      class {
        onerror?: () => void;
        set src(_url: string) {
          setTimeout(() => this.onerror?.());
        }
      },
    );
    const { fixture, element } = await render({ ...zone, picture: null });
    await new Promise((resolve) => setTimeout(resolve));
    await fixture.whenStable();

    expect(element.textContent).toContain('The map picture is being prepared.');
    expect(element.querySelector('[role="region"]')?.closest('.hidden')).not.toBeNull();
  });

  it('shows the label as tooltip, or the tooltip template in the page layer at the hovered pin', async () => {
    const { fixture, lib, view } = await render(zone, [
      pin({}),
      pin({ key: 'b', label: 'Thunderhide' }),
    ]);
    const marker = (index: number) => lib.circleMarker.mock.results.at(index)!.value;
    expect(marker(0).bindTooltip).toHaveBeenCalledWith('Bismuth deposit', expect.anything());

    const host = TestBed.createComponent(CardHost);
    host.detectChanges();
    fixture.componentRef.setInput('tooltip', host.componentInstance.tip());
    await fixture.whenStable();
    expect(marker(-1).bindTooltip).not.toHaveBeenCalled();
    const [handlers] = marker(-1).on.mock.calls.find(
      ([events]: unknown[]) => typeof events === 'object',
    )! as [{ mouseover: () => void; mouseout: () => void }];
    const layer = TestBed.inject(TooltipLayerService);
    handlers.mouseover();
    await fixture.whenStable();

    expect(layer.content()?.context).toEqual({ $implicit: expect.objectContaining({ key: 'b' }) });
    expect(layer.point()).toEqual({ x: 120, y: 70 });
    expect(document.body.textContent).toContain('Tip for Thunderhide');
    view.handlers['movestart']();
    expect(layer.content()).toBeNull();
    handlers.mouseover();
    handlers.mouseout();
    expect(layer.content()).toBeNull();
  });

  describe('with a popup', () => {
    const pins = [pin({}), pin({ key: 'b', x: 0.5, size: 28, label: 'Thunderhide' })];
    const clickPin = (lib: ReturnType<typeof fakeLeaflet>['lib'], index: number) =>
      lib.circleMarker.mock.results[index].value.on.mock.calls.find(
        ([event]: unknown[]) => event === 'click',
      )![1]();

    const card = () => document.querySelector<HTMLElement>('.tw-map-card');

    it('opens the card at a clicked pin outside the map, without moving the map, and moves it to the next pin', async () => {
      const { fixture, element, lib, view } = await render(zone, pins, null, null, true);

      clickPin(lib, 0);
      await fixture.whenStable();
      expect(fixture.componentInstance.selectedKey()).toBe('a');
      expect(lib.popup).not.toHaveBeenCalled();
      expect(view.fitBounds).toHaveBeenCalledTimes(1);
      expect(lib.marker).toHaveBeenLastCalledWith(
        [-64, 64],
        expect.objectContaining({ interactive: false }),
      );
      expect(card()?.textContent).toContain('Martie');
      expect(element.contains(card())).toBe(false);
      expect(document.activeElement?.textContent).toBe('Martie');

      fixture.componentInstance.selectedKey.set('b');
      await fixture.whenStable();
      expect(lib.marker).toHaveBeenLastCalledWith([-64, 128], expect.anything());
      expect(view.on).toHaveBeenCalledWith('move zoomend', expect.any(Function));
    });

    it('closes on Escape, the close button and a click on the map, giving the focus back', async () => {
      const { fixture, element, view } = await render(zone, pins, null, null, true);
      const row = document.body.appendChild(document.createElement('button'));
      row.focus();

      fixture.componentInstance.selectedKey.set('a');
      await fixture.whenStable();
      card()!
        .querySelector('a')!
        .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      expect(fixture.componentInstance.selectedKey()).toBeNull();
      expect(document.activeElement).toBe(row);

      fixture.componentInstance.selectedKey.set('b');
      await fixture.whenStable();
      card()!.querySelector<HTMLElement>('[aria-label="Close details"]')!.click();
      expect(fixture.componentInstance.selectedKey()).toBeNull();
      await fixture.whenStable();
      expect(card()).toBeNull();

      fixture.componentInstance.selectedKey.set('a');
      await fixture.whenStable();
      view.handlers['click']();
      expect(fixture.componentInstance.selectedKey()).toBeNull();

      fixture.componentInstance.selectedKey.set('a');
      await fixture.whenStable();
      element
        .querySelector('[role="region"]')!
        .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      expect(fixture.componentInstance.selectedKey()).toBeNull();
      row.remove();
    });

    it('closes when the pin is no longer shown', async () => {
      const { fixture } = await render(zone, pins, null, null, true);
      fixture.componentInstance.selectedKey.set('a');
      await fixture.whenStable();

      fixture.componentRef.setInput('pins', [pins[1]]);
      await fixture.whenStable();

      expect(fixture.componentInstance.selectedKey()).toBeNull();
      expect(card()).toBeNull();
    });

    it('leaves pins without a card when there is no popup', async () => {
      const { fixture, lib } = await render(zone, pins);
      clickPin(lib, 0);
      await fixture.whenStable();
      expect(fixture.componentInstance.selectedKey()).toBeNull();
      expect(lib.popup).not.toHaveBeenCalled();
    });
  });

  describe('with an atlas', () => {
    const root: GameMap = { id: 946, name: 'Cosmic', type: 'cosmic', hasPicture: true };
    const continent = {
      id: 13,
      name: 'Eastern Kingdoms',
      type: 'continent' as const,
      parentId: 946,
    };
    const atlas: WorldAtlas = {
      rootId: 946,
      maps: [
        { ...root, places: 0, totalPlaces: 4, ...noKinds, rect: { x0: 0, y0: 0, x1: 1, y1: 1 } },
        {
          ...continent,
          hasPicture: true,
          minimapMapId: 0,
          picture: { ...picture, width: 20_000, height: 13_000, maxZoom: 7 },
          places: 0,
          totalPlaces: 4,
          ...noKinds,
          rect: { x0: 0.5, y0: 0.25, x1: 0.75, y1: 0.75 },
        },
      ],
    };

    it('draws the root art and the continent tiles at their spots on the root', async () => {
      const { lib } = await render(root, [], atlas);

      expect(lib.imageOverlay).toHaveBeenCalledWith(
        '/api/maps/retail/946/picture',
        expect.anything(),
        expect.objectContaining({ pane: 'tilePane', zIndex: 0 }),
      );
      // 256 map units wide, 3:2 like the game's map art.
      expect(lib.latLngBounds).toHaveBeenCalledWith([-0, 0], [-512 / 3, 256]);
      expect(lib.latLngBounds).toHaveBeenCalledWith([-256 / 6, 128], [-128, 192]);
      expect(lib.tileLayer).not.toHaveBeenCalled();
      // The continent's tiles show at every zoom, above the art.
      expect(lib.layerGroup).toHaveBeenCalledWith([
        expect.anything(),
        expect.objectContaining({ options: expect.objectContaining({ zIndex: 1 }) }),
      ]);
    });

    it('reports the part of the root in view after each move, and flies to the focus', async () => {
      const { fixture, view } = await render(root, [], atlas);
      const moved = vi.fn();
      fixture.componentInstance.viewChange.subscribe(moved);

      view.handlers['moveend']();
      expect(moved).toHaveBeenCalledWith({
        x0: 0.25,
        y0: 20 / (512 / 3),
        x1: 0.5,
        y1: 60 / (512 / 3),
      });

      view.fitBounds.mockClear();
      fixture.componentRef.setInput('focus', atlas.maps[1].rect);
      await fixture.whenStable();
      expect(view.fitBounds).toHaveBeenCalledTimes(1);

      // A fetched atlas redraws the pictures but keeps the view.
      fixture.componentRef.setInput('atlas', { ...atlas, maps: [...atlas.maps] });
      await fixture.whenStable();
      expect(view.fitBounds).toHaveBeenCalledTimes(1);
    });

    it('opens framed on a focus set before it was created, with no earlier view to animate from', async () => {
      const { lib, view } = await render(root, [], atlas, atlas.maps[1].rect!);

      // A start view would make Leaflet animate to the least zoom on the next frame, over the focus.
      expect(lib.map).toHaveBeenCalledWith(
        expect.anything(),
        expect.not.objectContaining({ zoom: 0 }),
      );
      expect(lib.latLngBounds).toHaveBeenCalledWith([-256 / 6, 128], [-128, 192]);
      expect(view.fitBounds).toHaveBeenCalled();
    });

    it('reports nothing while hidden (no size)', async () => {
      const { fixture, view } = await render(root, [], atlas);
      const moved = vi.fn();
      fixture.componentInstance.viewChange.subscribe(moved);
      view.getSize = () => ({ x: 0, y: 0 });

      view.handlers['moveend']();

      expect(moved).not.toHaveBeenCalled();
    });

    it('shows count bubbles that open their map', async () => {
      const { fixture, lib } = await render(root, [], atlas);
      const opened = vi.fn();
      fixture.componentInstance.markerSelected.subscribe(opened);
      fixture.componentRef.setInput('markers', [
        { id: 13, name: 'Eastern Kingdoms', count: 365, x: 0.6, y: 0.5, size: 48 },
      ]);
      await fixture.whenStable();

      const bubble = lib.divIcon.mock.calls.map(([icon]) => icon.html).at(-1)!;
      expect(bubble.querySelector('[aria-hidden="true"]')?.textContent).toBe('365');
      expect(bubble.querySelector('.sr-only')?.textContent).toContain(
        'Eastern Kingdoms · 365 places',
      );
      expect(bubble.style.height).toBe('48px');
      bubble.click();
      expect(opened).toHaveBeenCalledWith(13);
    });
  });
});
