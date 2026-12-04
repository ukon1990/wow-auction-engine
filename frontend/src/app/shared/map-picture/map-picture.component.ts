import { CdkConnectedOverlay, type ConnectedPosition, Overlay } from '@angular/cdk/overlay';
import { TemplatePortal } from '@angular/cdk/portal';
import { DecimalPipe, DOCUMENT, NgTemplateOutlet } from '@angular/common';
import {
  afterNextRender,
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  type ElementRef,
  inject,
  InjectionToken,
  input,
  model,
  output,
  signal,
  type TemplateRef,
  untracked,
  ViewContainerRef,
  viewChild,
  viewChildren,
  ViewEncapsulation,
} from '@angular/core';
import type * as Leaflet from 'leaflet';

import type { GameMap, MapPoint, MapRect, WorldAtlas } from '@api/generated';
import { TOOLTIP_CARD_CLASS } from '@shared/template-tooltip/template-tooltip.directive';
import { TooltipLayerService } from '@ui';
import { atlasLayers, atlasMaxZoom, mapsToBuild, rootSize } from './atlas-layers';
import {
  fromLatLng,
  type MapMarker,
  type MapPin,
  type PictureSize,
  pinDiameter,
  PLACE_KIND_COLORS,
  PLACE_KIND_LABELS,
  PLACE_KINDS,
  type PlaceKind,
  type SpawnArea,
  toLatLng,
} from './map.helpers';

type LeafletModule = typeof Leaflet;

/**
 * Loads Leaflet in its own lazy chunk, with its stylesheet (a separate, not injected bundle in `angular.json`, so
 * neither weighs on the first page load); tests provide a fake.
 */
export const LEAFLET_LOADER = new InjectionToken<() => Promise<LeafletModule>>('LEAFLET_LOADER', {
  factory: () => {
    const document = inject(DOCUMENT);
    return async () => {
      const [lib] = await Promise.all([import('leaflet'), loadStylesheet(document, 'leaflet.css')]);
      // Leaflet is CommonJS: production builds put it under `default`, the dev server does not.
      return (lib as { default?: LeafletModule }).default ?? lib;
    };
  },
});

/** Adds the stylesheet once, relative to the locale's base href; resolves when it has loaded (or failed). */
function loadStylesheet(document: Document, href: string): Promise<void> {
  if (document.querySelector(`link[href="${href}"]`)) return Promise.resolve();
  return new Promise((resolve) => {
    const link = document.createElement('link');
    link.rel = 'stylesheet';
    link.href = href;
    link.onload = link.onerror = () => resolve();
    document.head.append(link);
  });
}

/**
 * One game map as a pannable, zoomable Leaflet map (tiles once the picture is built, else the single picture) with
 * kind filter chips, pins and markers for the maps inside it. A map without a picture, or whose single picture is
 * still being prepared (503), shows a note instead; callers list the places too, as the keyboard path. Projected
 * content (floor buttons) sits on the map's top left.
 *
 * With an `atlas`, it draws every map of the atlas on one flat map instead (`map` is then the root): pins and
 * markers are 0..1 of the root, `focus` frames a part of it, and each move reports the part in view.
 *
 * With a `popup` template, a clicked pin (or a `selectedKey` set by the caller) opens it as a card at the pin, in the
 * page's overlay layer so the map box never clips it; the card takes the focus, and Escape, its close button or a
 * click on the map closes it (giving the focus back). With a `tooltip` template
 * (context: the pin), it is shown on hover instead of the pin's label.
 *
 * Leaflet loads in the browser only, once the map box has a size. Scroll-wheel zoom waits until the map is focused
 * (clicked or tabbed to), so scrolling the page never gets caught by the map.
 */
@Component({
  selector: 'app-map-picture',
  imports: [CdkConnectedOverlay, DecimalPipe, NgTemplateOutlet],
  templateUrl: './map-picture.component.html',
  styleUrl: './map-picture.component.css',
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MapPictureComponent {
  readonly gameVersion = input.required<'retail' | 'forever'>();
  readonly map = input.required<Pick<GameMap, 'id' | 'name' | 'hasPicture' | 'picture'>>();
  readonly pins = input.required<readonly MapPin[]>();
  readonly markers = input<readonly MapMarker[]>([]);
  /** A closed loop through these spots (a farming route), drawn under the pins. */
  readonly path = input<readonly MapPoint[]>([]);
  /** Soft outlines drawn under the pins (the selected target's spawn areas). */
  readonly areas = input<readonly SpawnArea[]>([]);
  /** Shows the kind chips that hide and show pins. */
  readonly filters = input(true);
  readonly hiddenKinds = model<ReadonlySet<PlaceKind>>(new Set());
  /** The kind filters' counts, when not the pins' (places in count bubbles too). */
  readonly kindCounts = input<Record<PlaceKind, number> | null>(null);
  readonly atlas = input<WorldAtlas | null>(null);
  readonly focus = input<MapRect | null>(null);
  /** Atlas only: the part of the root in view (0..1), after each move. */
  readonly viewChange = output<MapRect>();
  readonly markerSelected = output<number>();
  /** The card shown at the selected pin; without it, pins only have their tooltip. */
  readonly popup = input<TemplateRef<unknown> | null>(null);
  /** Shown at a hovered pin instead of its label; the place lists and the popup are the keyboard path. */
  readonly tooltip = input<TemplateRef<{ $implicit: MapPin }> | null>(null);
  /** The pin whose card is open; pins are not tab stops, the callers' place lists are the keyboard path. */
  readonly selectedKey = model<string | null>(null);

  private readonly loadLeaflet = inject(LEAFLET_LOADER);
  private readonly container = viewChild.required<ElementRef<HTMLElement>>('container');
  private readonly markerButtons = viewChildren<ElementRef<HTMLElement>>('markerButton');
  private readonly popupCard = viewChild<ElementRef<HTMLElement>>('popupCard');
  private readonly cardOverlay = viewChild(CdkConnectedOverlay);
  private readonly cardFrame = viewChild.required<TemplateRef<unknown>>('cardFrame');
  private readonly overlay = inject(Overlay);
  private readonly viewContainer = inject(ViewContainerRef);
  private readonly tooltipLayer = inject(TooltipLayerService);
  private readonly leaflet = signal<{ lib: LeafletModule; view: Leaflet.Map } | null>(null);
  private readonly failedPictureId = signal<number | null>(null);
  /** The single picture's natural size, for maps whose tiles are not built yet. */
  private readonly singlePicture = signal<{ id: number; size: PictureSize } | null>(null);
  private bounds?: Leaflet.LatLngBounds;
  /** The pin whose card is shown, where the focus goes back to, and whether the card still has to take it. */
  private card: { key: string; returnFocus?: HTMLElement; focus: boolean } | null = null;
  /** The element at the selected pin that the card hangs from in the page's overlay layer; null while hidden. */
  protected readonly cardAnchor = signal<HTMLElement | null>(null);
  /** Below 900 px (the `phone` variant) the card is a sheet at the bottom of the screen instead. */
  protected readonly phone = signal(false);
  /** Below the pin, else above, right or left, pushed into the window; the card scrolls inside. */
  protected readonly cardPositions: ConnectedPosition[] = [
    { originX: 'center', originY: 'bottom', overlayX: 'center', overlayY: 'top', offsetY: 6 },
    { originX: 'center', originY: 'top', overlayX: 'center', overlayY: 'bottom', offsetY: -6 },
    { originX: 'end', originY: 'center', overlayX: 'start', overlayY: 'center', offsetX: 6 },
    { originX: 'start', originY: 'center', overlayX: 'end', overlayY: 'center', offsetX: -6 },
  ];
  /** The map last fitted into view: a redraw of the same map keeps the user's pan and zoom. */
  private fittedId?: number;
  private loading = false;
  private destroyed = false;
  /** Atlas maps whose tiles were requested to queue their build. */
  private readonly buildRequested = new Set<number>();

  protected readonly pictureFailed = computed(
    () => this.failedPictureId() === this.map().id && !this.map().picture,
  );
  protected readonly showPicture = computed(
    () => !!this.atlas() || (this.map().hasPicture && !this.pictureFailed()),
  );
  private readonly pictureSize = computed<PictureSize | null>(() => {
    const atlas = this.atlas();
    if (atlas) return rootSize(atlas);
    const single = this.singlePicture();
    return this.map().picture ?? (single?.id === this.map().id ? single.size : null);
  });
  /** The box takes the picture's shape, up to 60% of the screen height (50% on phones). */
  protected readonly aspectRatio = computed(() => {
    const size = this.pictureSize();
    return size ? `${size.width} / ${size.height}` : '3 / 2';
  });
  /** The focus as Leaflet bounds, once the map is ready. */
  private readonly focusBounds = computed(() => {
    const focus = this.focus();
    const size = this.pictureSize();
    const lib = this.leaflet()?.lib;
    return focus && size && lib
      ? lib.latLngBounds(toLatLng(focus.x0, focus.y0, size), toLatLng(focus.x1, focus.y1, size))
      : null;
  });
  /** The SSR server and the browser both reach the API under `/api`; the server's internal origin must not leak. */
  private readonly mapUrl = computed(() => `/api/maps/${this.gameVersion()}/${this.map().id}`);
  protected readonly mapLabel = computed(
    () =>
      $localize`:@@itemMap.mapLabel:Map of ${this.map().name}:name:. Drag or use the arrow keys to move, plus and minus to zoom.`,
  );
  protected readonly kindChips = computed(() =>
    PLACE_KINDS.map((kind) => ({
      kind,
      label: PLACE_KIND_LABELS[kind],
      count: this.kindCounts()?.[kind] ?? this.pins().filter((pin) => pin.kind === kind).length,
    })),
  );
  private readonly visiblePins = computed(() =>
    this.pins().filter(
      (pin) => pin.order != null || !this.filters() || !this.hiddenKinds().has(pin.kind),
    ),
  );
  /** The selected pin's target, whose pins are ringed while the others fade. */
  private readonly selectedTarget = computed(
    () => this.visiblePins().find((pin) => pin.key === this.selectedKey())?.target,
  );
  protected readonly kindColors = PLACE_KIND_COLORS;

  constructor() {
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      const query = matchMedia('(width < 900px)');
      const sync = () => this.phone.set(query.matches);
      sync();
      query.addEventListener('change', sync);
      destroyRef.onDestroy(() => query.removeEventListener('change', sync));
    });
    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(() => void this.resized());
      observer.observe(this.container().nativeElement);
      destroyRef.onDestroy(() => {
        this.destroyed = true;
        observer.disconnect();
        this.leaflet()?.view.remove();
      });
    });
    afterRenderEffect((onCleanup) => this.drawPicture(onCleanup));
    afterRenderEffect((onCleanup) => this.drawPath(onCleanup));
    afterRenderEffect((onCleanup) => this.drawAreas(onCleanup));
    afterRenderEffect((onCleanup) => this.drawPins(onCleanup));
    afterRenderEffect((onCleanup) => this.drawMarkers(onCleanup));
    afterRenderEffect((onCleanup) => this.drawPopup(onCleanup));
    afterRenderEffect((onCleanup) => this.drawSheet(onCleanup));
    // Once the card is rendered at its (new) pin.
    afterRenderEffect(() => this.cardAnchor() && this.popupCard() && this.focusCard());
    // Each new focus is flown to once; a redraw (a fetched atlas, a resized box) keeps the user's view.
    let flownTo: MapRect | null = null;
    afterRenderEffect(() => {
      const bounds = this.focusBounds();
      const view = this.leaflet()?.view;
      if (!bounds || !view || this.focus() === flownTo) return;
      flownTo = this.focus();
      view.fitBounds(bounds);
    });
  }

  protected toggleKind(kind: PlaceKind): void {
    this.hiddenKinds.update((hidden) => {
      const next = new Set(hidden);
      if (!next.delete(kind)) next.add(kind);
      return next;
    });
  }

  /** Closes the card and gives the focus back to where it was before the card took it (the map, if that is gone). */
  protected closePopup(): void {
    const returnFocus = this.card?.returnFocus;
    this.selectedKey.set(null);
    (returnFocus?.isConnected ? returnFocus : this.container().nativeElement).focus();
  }

  protected resetView(): void {
    if (this.bounds) this.leaflet()?.view.fitBounds(this.bounds);
  }

  /** Creates the Leaflet map once the box has a size, and keeps it fitting the box afterwards. */
  private async resized(): Promise<void> {
    const element = this.container().nativeElement;
    if (!element.clientWidth || !element.clientHeight) return;
    const current = this.leaflet();
    if (current) {
      const wholeMapShown = current.view.getZoom() - current.view.getMinZoom() < 0.01;
      current.view.invalidateSize();
      this.fitMinZoom(current.view);
      if (wholeMapShown) this.resetView();
      return;
    }
    if (this.loading) return;
    this.loading = true;
    const lib = await this.loadLeaflet();
    if (this.destroyed) return;
    // No start view: until the first fit, min zoom and max bounds would queue an animated move over the focus.
    const view = lib.map(element, {
      crs: lib.CRS.Simple,
      zoomSnap: 0,
      zoomDelta: 0.5,
      scrollWheelZoom: false,
      attributionControl: false,
      zoomControl: false,
    });
    lib.control
      .zoom({
        position: 'topright',
        zoomInTitle: $localize`:@@itemMap.zoomIn:Zoom in`,
        zoomOutTitle: $localize`:@@itemMap.zoomOut:Zoom out`,
      })
      .addTo(view);
    element.addEventListener('focusin', () => view.scrollWheelZoom.enable());
    element.addEventListener('focusout', (event) => {
      if (!element.contains(event.relatedTarget as Node | null)) view.scrollWheelZoom.disable();
    });
    view.on('moveend', () => this.moved(view));
    // A click on the map or Escape while it has the focus closes the card.
    view.on('click', () => this.selectedKey.set(null));
    element.addEventListener('keydown', (event) => {
      if (event.key === 'Escape') this.selectedKey.set(null);
    });
    // Spawn areas sit under the pins (overlay pane, z-index 400).
    view.createPane('tw-areas').style.zIndex = '350';
    this.leaflet.set({ lib, view });
  }

  /** Atlas only: reports the part in view and queues the tiles of the maps zoomed into; a hidden map has none. */
  private moved(view: Leaflet.Map): void {
    const atlas = this.atlas();
    const size = this.pictureSize();
    const box = view.getSize();
    if (!atlas || !size || !box.x || !box.y) return;
    const bounds = view.getBounds();
    const topLeft = fromLatLng([bounds.getNorth(), bounds.getWest()], size);
    const bottomRight = fromLatLng([bounds.getSouth(), bounds.getEast()], size);
    const rect = { x0: topLeft.x, y0: topLeft.y, x1: bottomRight.x, y1: bottomRight.y };
    for (const id of mapsToBuild(atlas, rect)) {
      if (this.buildRequested.has(id)) continue;
      this.buildRequested.add(id);
      new Image().src = `/api/maps/${this.gameVersion()}/${id}/tiles/0/0/0`;
    }
    this.viewChange.emit(rect);
  }

  private drawPicture(onCleanup: (cleanup: () => void) => void): void {
    const leaflet = this.leaflet();
    const map = this.map();
    if (!leaflet || !this.showPicture()) return;
    const size = this.pictureSize();
    if (!size) {
      // Undefined: the caller does not know yet whether tiles exist, so it is too early for the single picture.
      if (map.picture === null) this.measureSinglePicture(map.id);
      return;
    }
    const { lib, view } = leaflet;
    const bounds = lib.latLngBounds(toLatLng(0, 0, size), toLatLng(1, 1, size));
    const atlas = this.atlas();
    if (atlas) {
      const layer = atlasLayers(lib, atlas, size, `/api/maps/${this.gameVersion()}`);
      this.showLayer(view, map.id, layer, bounds, atlasMaxZoom(atlas), onCleanup);
      return;
    }
    const layer = map.picture
      ? lib.tileLayer(`${this.mapUrl()}/tiles/{z}/{x}/{y}?v=${map.picture.build}`, {
          bounds,
          tileSize: map.picture.tileSize,
          minZoom: -8,
          minNativeZoom: 0,
          maxNativeZoom: size.maxZoom,
          maxZoom: size.maxZoom + 1,
          noWrap: true,
        })
      : lib.imageOverlay(`${this.mapUrl()}/picture`, bounds);
    this.showLayer(view, map.id, layer, bounds, size.maxZoom + 1, onCleanup);
  }

  /** Shows the picture's layer; a newly shown map opens whole, or framed on the focus. */
  private showLayer(
    view: Leaflet.Map,
    mapId: number,
    layer: Leaflet.Layer,
    bounds: Leaflet.LatLngBounds,
    maxZoom: number,
    onCleanup: (cleanup: () => void) => void,
  ): void {
    this.bounds = bounds;
    view.setMaxZoom(maxZoom);
    this.fitMinZoom(view);
    view.setMaxBounds(bounds.pad(0.25));
    if (this.fittedId !== mapId) view.fitBounds(untracked(this.focusBounds) ?? bounds);
    this.fittedId = mapId;
    layer.addTo(view);
    onCleanup(() => layer.remove());
  }

  /** The least zoom shows the whole picture; a tiny picture in a large box stays at most at the greatest zoom. */
  private fitMinZoom(view: Leaflet.Map): void {
    if (!this.bounds) return;
    const box = view.getSize();
    const picture = view.project(this.bounds.getSouthEast(), 0);
    view.setMinZoom(
      Math.min(view.getMaxZoom(), Math.log2(Math.min(box.x / picture.x, box.y / picture.y))),
    );
  }

  /** The natural size of the single picture; a failed load (503 while it is built) shows the note instead. */
  private measureSinglePicture(mapId: number): void {
    const image = new Image();
    image.onload = () =>
      this.singlePicture.set({
        id: mapId,
        size: { width: image.naturalWidth, height: image.naturalHeight, maxZoom: 0 },
      });
    image.onerror = () => this.failedPictureId.set(mapId);
    image.src = `${this.mapUrl()}/picture`;
  }

  private drawPins(onCleanup: (cleanup: () => void) => void): void {
    const leaflet = this.leaflet();
    const size = this.pictureSize();
    if (!leaflet || !size || !this.showPicture()) return;
    const { lib, view } = leaflet;
    const tooltip = this.tooltip();
    const hideTip = () => this.tooltipLayer.hide(this);
    const target = this.selectedTarget();
    const group = lib.layerGroup(
      this.visiblePins().map((pin) => {
        const at = toLatLng(pin.x, pin.y, size);
        const state =
          (!target ? '' : pin.target === target ? ' tw-map-match' : ' tw-map-faded') +
          (pin.seen ? ' tw-map-seen' : '');
        const layer = (
          pin.portraitUrl || pin.order != null
            ? lib.marker(at, { icon: this.markerIcon(lib, pin, state), keyboard: false })
            : lib.circleMarker(at, {
                radius: pin.size / 2,
                className: `tw-map-pin tw-map-pin--${pin.kind}${state}`,
                weight: 2,
                fillOpacity: 0.9,
                // A pin click must not reach the map, whose click closes the card.
                bubblingMouseEvents: false,
              })
        ).on('click', () => {
          // The card replaces the hover tooltip.
          hideTip();
          if (this.popup()) this.selectedKey.set(pin.key);
        });
        return tooltip
          ? layer.on({
              // The selected pin has its card instead.
              mouseover: () =>
                pin.key !== this.selectedKey() && this.showTip(view, tooltip, pin, at),
              mouseout: hideTip,
            })
          : layer.bindTooltip(pin.label, { direction: 'right', className: 'tw-map-tooltip' });
      }),
    );
    group.addTo(view);
    // Chrome makes interactive SVG paths tab stops; the place lists are the keyboard path instead.
    group.eachLayer((pin) => (pin as Leaflet.Path).getElement()?.setAttribute('tabindex', '-1'));
    view.on('movestart', hideTip);
    onCleanup(() => {
      group.remove();
      view.off('movestart', hideTip);
      hideTip();
    });
  }

  /** The tooltip template in the page's tooltip layer, right of the pin, so the map box never clips it. */
  private showTip(
    view: Leaflet.Map,
    template: TemplateRef<{ $implicit: MapPin }>,
    pin: MapPin,
    latLng: Leaflet.LatLngExpression,
  ): void {
    const point = view.latLngToContainerPoint(latLng);
    const box = view.getContainer().getBoundingClientRect();
    this.tooltipLayer.point.set({ x: box.left + point.x + pin.size / 2, y: box.top + point.y });
    this.tooltipLayer.show({
      owner: this,
      template,
      context: { $implicit: pin },
      panelClass: TOOLTIP_CARD_CLASS,
    });
  }

  /**
   * A route stop's numbered badge, else a round portrait ringed in the kind's colour; loaded lazily, so pins far out
   * of view cost little.
   */
  private markerIcon(lib: LeafletModule, pin: MapPin, state: string): Leaflet.DivIcon {
    const document = this.container().nativeElement.ownerDocument;
    const diameter = pinDiameter(pin);
    if (pin.order != null) {
      const badge = document.createElement('span');
      badge.textContent = String(pin.order);
      badge.className = 'tw-map-stop';
      return lib.divIcon({
        html: badge,
        className: 'tw-map-marker',
        iconSize: [diameter, diameter],
      });
    }
    const image = document.createElement('img');
    image.src = pin.portraitUrl!;
    image.alt = '';
    image.loading = 'lazy';
    image.decoding = 'async';
    image.className = `tw-map-portrait tw-map-portrait--${pin.kind}`;
    return lib.divIcon({
      html: image,
      className: `tw-map-marker${state}`,
      iconSize: [diameter, diameter],
    });
  }

  /** The route's loop as one closed line, not clickable, so the pins on it stay easy to hit. */
  private drawPath(onCleanup: (cleanup: () => void) => void): void {
    const leaflet = this.leaflet();
    const size = this.pictureSize();
    const path = this.path();
    if (!leaflet || !size || !this.showPicture() || path.length < 2) return;
    const line = leaflet.lib
      .polygon(
        path.map((spot) => toLatLng(spot.x, spot.y, size)),
        { className: 'tw-map-route', fill: false, weight: 3, interactive: false },
      )
      .addTo(leaflet.view);
    onCleanup(() => line.remove());
  }

  /** The spawn areas as soft outlines under the pins, not clickable. */
  private drawAreas(onCleanup: (cleanup: () => void) => void): void {
    const leaflet = this.leaflet();
    const size = this.pictureSize();
    if (!leaflet || !size || !this.showPicture()) return;
    const group = leaflet.lib
      .layerGroup(
        this.areas().map((area) =>
          leaflet.lib.polygon(
            area.points.map((spot) => toLatLng(spot.x, spot.y, size)),
            {
              className: `tw-map-area tw-map-area--${area.kind}`,
              pane: 'tw-areas',
              interactive: false,
            },
          ),
        ),
      )
      .addTo(leaflet.view);
    onCleanup(() => group.remove());
  }

  /**
   * The child-map buttons are rendered by the template and moved onto the map as marker icons. Each sits in a span
   * that Angular owns as the view's root, so Angular never looks for a moved button when the list changes.
   */
  private drawMarkers(onCleanup: (cleanup: () => void) => void): void {
    const leaflet = this.leaflet();
    const size = this.pictureSize();
    const buttons = this.markerButtons();
    const markers = this.markers();
    if (!leaflet || !size || !this.showPicture() || buttons.length !== markers.length) return;
    const { lib, view } = leaflet;
    const group = lib.layerGroup(
      markers.map((marker, index) =>
        lib.marker(toLatLng(marker.x, marker.y, size), {
          icon: lib.divIcon({
            html: buttons[index].nativeElement,
            className: 'tw-map-marker',
            iconSize: undefined,
          }),
          keyboard: false,
        }),
      ),
    );
    group.addTo(view);
    onCleanup(() => group.remove());
  }

  /**
   * Hangs the card from an invisible marker at the selected pin (so it follows pans, zooms and page scrolls) and
   * focuses its first link once for each newly selected pin; hides it while the pin is out of view, and clears the
   * selection when the pin is no longer shown. The map never moves for the card.
   */
  private drawPopup(onCleanup: (cleanup: () => void) => void): void {
    const leaflet = this.leaflet();
    const size = this.pictureSize();
    const key = this.selectedKey();
    const pin = this.popup() ? this.visiblePins().find((each) => each.key === key) : undefined;
    if (!leaflet || !size) return;
    if (!pin) {
      if (key == null || this.card?.key === key) {
        this.card = null;
        this.selectedKey.set(null);
      }
      this.cardAnchor.set(null);
      return;
    }
    const { lib, view } = leaflet;
    if (this.card?.key !== pin.key) this.newCard(pin.key);
    const at = toLatLng(pin.x, pin.y, size);
    const diameter = pinDiameter(pin);
    const anchor = lib
      .marker(at, {
        icon: lib.divIcon({ className: 'tw-map-anchor', iconSize: [diameter, diameter] }),
        interactive: false,
        keyboard: false,
      })
      .addTo(view);
    const place = () => {
      this.cardAnchor.set(view.getBounds().contains(at) ? (anchor.getElement() ?? null) : null);
      const overlay = untracked(this.cardOverlay)?.overlayRef;
      if (overlay?.hasAttached()) overlay.updatePosition();
    };
    place();
    view.on('move zoomend', place);
    onCleanup(() => {
      view.off('move zoomend', place);
      anchor.remove();
    });
  }

  /**
   * On phones the card is a sheet at the bottom of the screen, in the overlay layer (a `fixed` element inside the
   * page's glass panels would be placed in the panel), so it never covers the map or drifts from its pin.
   */
  private drawSheet(onCleanup: (cleanup: () => void) => void): void {
    if (!this.phone() || !this.cardAnchor()) return;
    const ref = this.overlay.create({
      positionStrategy: this.overlay.position().global().bottom('0').left('0'),
      width: '100%',
      panelClass: ['px-2', 'pb-[max(0.5rem,env(safe-area-inset-bottom))]'],
    });
    ref.attach(new TemplatePortal(untracked(this.cardFrame), this.viewContainer));
    onCleanup(() => ref.dispose());
  }

  /** A card for a newly selected pin; moving on from one card to the next keeps where the first took the focus from. */
  private newCard(key: string): void {
    const active = this.container().nativeElement.ownerDocument.activeElement as HTMLElement;
    const inCard = untracked(this.popupCard)?.nativeElement.contains(active);
    this.card = {
      key,
      returnFocus: this.card?.returnFocus ?? (inCard ? undefined : active),
      focus: true,
    };
  }

  /** Focuses the card's first link or button, once for each newly selected pin. */
  private focusCard(): void {
    const target = this.popupCard()?.nativeElement.querySelector<HTMLElement>('a, button');
    if (!target || !this.card?.focus) return;
    this.card.focus = false;
    target.focus();
  }
}
