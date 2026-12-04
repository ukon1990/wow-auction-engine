import { DecimalPipe, DOCUMENT, NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { filter, retry, switchMap, timer } from 'rxjs';

import {
  GameDataApiService,
  type MapPoint,
  type MapRect,
  type WorldPlace,
  type WorldProfession,
  type WorldZonePlaces,
} from '@api/generated';
import { toQuality } from '@core/utils/quality-order';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { CurseforgeLinkComponent } from '@shared/curseforge-link/curseforge-link.component';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { MapPictureComponent } from '@shared/map-picture/map-picture.component';
import {
  formatCoordinates,
  type MapPin,
  mapOptions,
  mapTypeLabel,
  type PlaceKind,
  pinSize,
} from '@shared/map-picture/map.helpers';
import { TemplateTooltipDirective } from '@shared/template-tooltip/template-tooltip.directive';
import {
  BetaBadgeComponent,
  formatCopperCurrency,
  PageFrameComponent,
  qualityToneClasses,
} from '@ui';
import { PlaceSummaryComponent } from './place-summary.component';
import { PlaceTipComponent } from './place-tip.component';
import { ProfessionPickerComponent } from './profession-picker.component';
import { RouteStopComponent } from './route-stop.component';
import {
  atlasLayout,
  buildingMaps,
  flatMapOf,
  innerMaps,
  kindsInView,
  shownPlaces,
  spawnsOf,
  toRoot,
  withRootRect,
  zoneAtCentre,
} from './world-atlas.helpers';
import { WorldProfessionsService } from './world-professions';
import {
  injectWorldRoutes,
  onTheWayPins,
  routeBounds,
  routeStopPins,
  stopKey,
  stopOf,
  targetName,
  wayTargetOf,
} from './world-routes';
import { WorldDungeonsComponent } from './world-dungeons.component';
import { WorldRoutesComponent } from './world-routes.component';
import { dungeonName, injectWorldQuery, placeName, WORLD_ROLE_LABELS } from './world.helpers';

/** One NPC or object on a map: its first place, how many places, and its page. */
interface WorldRow {
  readonly key: string;
  readonly name: string;
  readonly place: WorldPlace;
  readonly count: number;
  readonly link: readonly (string | number)[];
  /** The professions its map's values count. */
  readonly professions: readonly WorldProfession[];
}

/** The atlas is fetched again this often (ms), to pick up pictures built meanwhile and new places. */
const ATLAS_REFRESH_MS = 3 * 60_000;
/** … and this often while a map picture in view is being built, so its progress shows. */
const ATLAS_BUILDING_REFRESH_MS = 20_000;
const ATLAS_REFRESH_TICKS = ATLAS_REFRESH_MS / ATLAS_BUILDING_REFRESH_MS;
/** A failed atlas fetch (the server is still reading the game's tables) is tried again after this long (ms). */
const ATLAS_RETRY_MS = 10_000;

const sameIds = (first: ReadonlySet<number>, second: ReadonlySet<number>) =>
  first.size === second.size && [...first].every((id) => second.has(id));

const worthOf = (place: WorldPlace) => place.worthWithProfessions ?? place.valuePerLoot ?? -1;

/**
 * Vendors, mobs, nodes and trainers players saw, on one flat map of every world, with a search over all of them.
 * The map under the view's centre whose width is closest to the view's is the current one (`?zone=`, its heading and
 * place list): the world or a continent when zoomed out. Picking a zone always flies the map to it. Dungeons and other maps in a space of their own open as their own map, with their floors.
 */
@Component({
  selector: 'app-world-page',
  imports: [
    BetaBadgeComponent,
    DataBuildComponent,
    CurseforgeLinkComponent,
    DecimalPipe,
    ItemLinkComponent,
    MapPictureComponent,
    NgTemplateOutlet,
    PageFrameComponent,
    PlaceSummaryComponent,
    PlaceTipComponent,
    ProfessionPickerComponent,
    RouteStopComponent,
    RouterLink,
    TemplateTooltipDirective,
    WorldDungeonsComponent,
    WorldRoutesComponent,
  ],
  templateUrl: './world.page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorldPage {
  private readonly api = inject(GameDataApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);
  private readonly query = injectWorldQuery();
  private readonly professions = inject(WorldProfessionsService);
  protected readonly gameVersion = this.query.gameVersion;

  /** Set once a fetch of the atlas failed; until one succeeds, a note says the map is being prepared. */
  protected readonly atlasRetrying = signal(false);
  /**
   * Fetched again now and then (more often while a picture in view is built), and after a failure until it succeeds;
   * with the picked item's counts per kind, and again for another item without losing the map meanwhile.
   */
  private readonly atlasResource = rxResource({
    params: () => this.query.params(),
    stream: ({ params }) =>
      this.itemId$.pipe(
        switchMap((itemId) =>
          timer(0, ATLAS_BUILDING_REFRESH_MS).pipe(
            filter((tick) => tick % ATLAS_REFRESH_TICKS === 0 || !!this.buildNote()),
            switchMap(() =>
              this.api.getWorldAtlas(params.gameVersion, params.locale, itemId ?? undefined).pipe(
                retry({
                  delay: () => {
                    this.atlasRetrying.set(true);
                    return timer(ATLAS_RETRY_MS);
                  },
                }),
              ),
            ),
          ),
        ),
      ),
  });
  /** Without build progress, and a new value only when something changed, so the map is not redrawn for nothing. */
  protected readonly atlas = computed(
    () =>
      this.atlasResource.hasValue()
        ? withRootRect({
            ...this.atlasResource.value(),
            maps: this.atlasResource.value().maps.map((map) => ({ ...map, building: null })),
          })
        : null,
    { equal: (first, second) => JSON.stringify(first) === JSON.stringify(second) },
  );
  protected readonly loaded = computed(() => !!this.atlas());
  private readonly maps = computed(() => this.atlas()?.maps ?? []);
  private readonly mapsById = computed(() => new Map(this.maps().map((map) => [map.id, map])));
  protected readonly rootMap = computed(() => this.mapsById().get(this.atlas()?.rootId ?? 0));
  protected readonly zoneOptions = computed(() =>
    mapOptions(this.maps(), new Map(this.maps().map((map) => [map.id, map.places]))).map(
      (option) => ({ ...option, type: mapTypeLabel(option) }),
    ),
  );

  private readonly queryParams = toSignal(this.route.queryParamMap);
  /** The `item` query param: the map and the place list show only places that drop or sell it. */
  protected readonly itemId = computed(() => Number(this.queryParams()?.get('item')) || null);
  private readonly itemId$ = toObservable(this.itemId);
  /** The `zone` query param, else the selected route's map, else the zone with most places. */
  protected readonly selectedId = computed(
    () =>
      Number(this.queryParams()?.get('zone')) ||
      this.routeMapId() ||
      this.zoneOptions().reduce<{ id?: number; count: number }>(
        (best, option) =>
          option.count > best.count ? { id: option.map.id, count: option.count } : best,
        { count: 0 },
      ).id,
  );
  protected readonly selectedMap = computed(() => this.mapsById().get(this.selectedId() ?? 0));
  /** The selected map on the flat map, or the zone around the selected dungeon. */
  protected readonly flatZone = computed(() => flatMapOf(this.selectedMap(), this.mapsById()));
  /** The selected dungeon, cave or floor in a space of its own, shown as its own map. */
  protected readonly innerMap = computed(() => {
    const map = this.selectedMap();
    return map && !map.rect ? map : undefined;
  });
  /** Its floors, lowest first; none for a single floor. */
  protected readonly floors = computed(() => {
    const group = this.innerMap()?.floor?.group;
    const floors = this.maps()
      .filter((map) => group != null && map.floor?.group === group)
      .sort((first, second) => first.floor!.index - second.floor!.index);
    return floors.length > 1 ? floors : [];
  });

  /** The part of the root in view, and the map found under its centre (or last flown to). */
  private readonly view = signal<MapRect | null>(null);
  private readonly viewZoneId = signal<number | undefined>(undefined);
  /** Where the map flies: a new value each time, so picking the current zone again flies there too. */
  protected readonly focus = signal<MapRect | null>(null);
  private readonly layout = computed(() => {
    const view = this.view();
    const atlas = this.atlas();
    const hidden = this.hiddenKinds();
    return view && atlas
      ? atlasLayout(atlas.maps, atlas.rootId, view, (map) =>
          shownPlaces(map.totalPlacesByKind, hidden),
        )
      : null;
  });
  /** Places of each kind in view, for the kind filters while zoomed out. */
  protected readonly kindCounts = computed(() => {
    const view = this.view();
    const atlas = this.atlas();
    return view && atlas ? kindsInView(atlas.maps, atlas.rootId, view) : null;
  });
  /** The expanded maps, a new set only when they change, so pins are not redrawn on every move. */
  private readonly expanded = computed(() => this.layout()?.expanded ?? new Set<number>(), {
    equal: sameIds,
  });
  private readonly inner = computed(() =>
    innerMaps(this.maps(), this.mapsById(), (map) =>
      shownPlaces(map.totalPlacesByKind, this.hiddenKinds()),
    ),
  );
  /** Dungeons, caves and floors in the current zone, for the chips. */
  protected readonly innerChips = computed(() =>
    this.inner().filter((inner) => inner.zoneId === this.flatZone()?.id),
  );
  /** Count bubbles, and the entrances of dungeons in the expanded maps. */
  protected readonly markers = computed(() => {
    const layout = this.layout();
    if (!layout) return [];
    const entrances = this.inner()
      .filter((inner) => inner.entrance && this.expanded().has(inner.zoneId))
      .map((inner) => ({
        id: inner.map.id,
        name: inner.name,
        count: inner.count,
        ...inner.entrance!,
      }));
    return [...layout.bubbles, ...entrances];
  });

  /** The first map in view being built, and how many more are. */
  protected readonly buildNote = computed(() => {
    const maps = this.atlasResource.hasValue() ? this.atlasResource.value().maps : [];
    const [first, ...rest] = buildingMaps(
      maps,
      this.selectedId(),
      this.innerMap() ? null : this.view(),
    );
    if (!first?.building) return null;
    const { state, done, total, etaSeconds } = first.building;
    return {
      name: first.name,
      queued: state === 'queued',
      percent: total ? Math.floor((done * 100) / total) : null,
      minutes: etaSeconds == null ? null : Math.max(1, Math.round(etaSeconds / 60)),
      more: rest.length,
    };
  });

  /** Places per map, fetched once for the selected map and the expanded maps in view, and again for other professions. */
  private readonly placesByMap = signal<ReadonlyMap<number, WorldZonePlaces>>(new Map());
  private readonly neededMapIds = computed(() =>
    [this.selectedId() ?? 0, ...this.expanded()].filter((id) => this.mapsById().get(id)?.places),
  );
  protected readonly zonePlaces = computed(() => this.placesByMap().get(this.selectedId() ?? 0));

  protected readonly hiddenKinds = signal<ReadonlySet<PlaceKind>>(new Set());
  protected readonly bestValueFirst = signal(false);
  private readonly rows = computed(() => this.rowsOf(this.selectedId()));
  protected readonly hasValues = computed(() =>
    this.rows().some((row) => row.place.valuePerLoot != null),
  );
  protected readonly visibleRows = computed(() => {
    const rows = this.rows().filter((row) => !this.hiddenKinds().has(row.place.role));
    return this.bestValueFirst()
      ? rows.sort((first, second) => worthOf(second.place) - worthOf(first.place))
      : rows;
  });
  /** The `route` query param: the map whose farming route is drawn, instead of its places. */
  private readonly routeMapId = computed(() => Number(this.queryParams()?.get('route')) || null);
  /** The `list=dungeons` query param: the dungeons players ran show instead of the place list. */
  protected readonly dungeonsOpen = computed(() => this.queryParams()?.get('list') === 'dungeons');
  /** The farming routes show instead of the place list; open from the start with a route in the address, closed with the dungeons. */
  protected readonly routesOpen = linkedSignal({
    source: () => ({ mapId: this.routeMapId(), dungeons: this.dungeonsOpen() }),
    computation: ({ mapId, dungeons }, previous?: { value: boolean }) =>
      !dungeons && (!!mapId || (previous?.value ?? false)),
  });
  protected readonly routes = injectWorldRoutes(this.itemId, this.routeMapId, this.routesOpen);
  /** The selected route's numbered stops, loop and the box around them, on the flat map (`atlas`) or its own map. */
  private readonly routeLayer = computed(() => {
    const route = this.routes.selected();
    if (!route) return null;
    const rect = this.mapsById().get(route.mapId)?.rect;
    const position = (spot: MapPoint) => (rect ? toRoot(rect, spot) : spot);
    const box = routeBounds(route.stops);
    const [topLeft, bottomRight] = [
      position({ x: box.x0, y: box.y0 }),
      position({ x: box.x1, y: box.y1 }),
    ];
    return {
      mapId: route.mapId,
      atlas: !!rect,
      pins: [...onTheWayPins(route, position), ...routeStopPins(route, position)],
      path: route.stops.map(position),
      bounds: { x0: topLeft.x, y0: topLeft.y, x1: bottomRight.x, y1: bottomRight.y },
    };
  });
  protected readonly atlasRoute = computed(() =>
    this.routeLayer()?.atlas ? this.routeLayer() : null,
  );
  protected readonly innerRoute = computed(() => {
    const layer = this.routeLayer();
    return layer && !layer.atlas && layer.mapId === this.innerMap()?.id ? layer : null;
  });
  /** Pins of the expanded maps' places, on the root; only the route's stops while one is drawn there. */
  protected readonly atlasPins = computed(
    () =>
      this.atlasRoute()?.pins ??
      [...this.expanded()].flatMap((id) => {
        const rect = this.mapsById().get(id)?.rect;
        return rect ? this.pinsOf(id, (spot) => toRoot(rect, spot)) : [];
      }),
  );
  protected readonly innerPins = computed(
    () =>
      this.innerRoute()?.pins ??
      (this.innerMap() ? this.pinsOf(this.selectedId()!, (spot) => spot) : []),
  );
  protected readonly routeStop = (key: string | null) => stopOf(this.routes.selected(), key);
  protected readonly wayTarget = (key: string | null) => wayTargetOf(this.routes.selected(), key);
  protected readonly targetName = targetName;
  /** The pin or row last picked, shown as a card at its pin. */
  protected readonly selectedKey = signal<string | null>(null);
  /** Rows of every loaded map, for the cards and tooltips at their pins. */
  protected readonly rowsByKey = computed(
    () =>
      new Map(
        [...this.placesByMap().keys()].flatMap((id) =>
          this.rowsOf(id).map((row) => [row.key, row]),
        ),
      ),
  );
  protected readonly selectedRow = computed(() => this.rowsByKey().get(this.selectedKey() ?? ''));
  /** The selected NPC's or object's spots in view and spawn areas, on the maps whose pins are shown. */
  protected readonly spawns = computed(() =>
    spawnsOf(
      this.selectedRow()?.place,
      this.innerMap() ? [this.selectedId()!] : [...this.expanded()],
      this.view(),
      (id) => [this.mapsById().get(id)?.rect, this.placesOf(id)],
    ),
  );

  protected readonly search = signal('');
  /** Debounced: a new term cancels the wait and the request of the previous one. */
  private readonly searchResource = rxResource({
    params: () => {
      const params = this.query.params();
      const term = this.search().trim();
      return params && term.length >= 2 ? { ...params, term } : undefined;
    },
    stream: ({ params }) =>
      timer(250).pipe(
        switchMap(() => this.api.searchWorld(params.gameVersion, params.term, params.locale)),
      ),
  });
  protected readonly searchResults = computed(() =>
    this.searchResource.hasValue() && this.search().trim().length >= 2
      ? this.searchResource.value()
      : null,
  );
  /** The results list is open: after typing or arrowing down, until Escape, a pick or leaving the field. */
  protected readonly searchOpen = signal(false);
  /** What picking each result does, in list order (NPCs, objects, zones, items, dungeons), for the arrow keys. */
  private readonly searchOptions = computed(() => {
    const results = this.searchResults();
    const open = (link: readonly (string | number)[]) => () =>
      void this.router.navigate(link, { relativeTo: this.route });
    return results
      ? [
          ...results.npcs.map((npc) => open(['npc', npc.npcId])),
          ...results.objects.map((object) => open(['object', object.objectId])),
          ...results.zones.map((zone) => () => this.selectZone(zone.mapId)),
          ...results.items.map((item) => () => this.selectItem(item.itemId)),
          ...(results.dungeons ?? []).map((dungeon) => open(['dungeon', dungeon.instanceId])),
        ]
      : [];
  });
  /** The result the arrow keys point at (`aria-activedescendant`); none after new results. */
  protected readonly activeOption = linkedSignal({
    source: this.searchOptions,
    computation: () => -1,
  });

  private readonly itemResource = rxResource({
    params: () => {
      const params = this.query.params();
      const itemId = this.itemId();
      return params && itemId ? { ...params, itemId } : undefined;
    },
    stream: ({ params }) =>
      this.api.getItemSources(params.itemId, params.gameVersion, params.locale),
  });
  protected readonly item = computed(() =>
    this.itemId() && this.itemResource.hasValue() ? this.itemResource.value() : null,
  );
  private readonly itemPlaceKeys = computed(() => {
    const places = this.item()?.places;
    return places && new Set(places.map((place) => `${place.mapId}:${place.kind}:${place.refId}`));
  });
  /** Set when an item is picked: once its places are known, the map flies to the zone with most of them. */
  private readonly flyToItem = signal(false);
  protected readonly quality = toQuality;
  protected readonly qualityTone = (quality?: string | null) =>
    qualityToneClasses(toQuality(quality ?? undefined)).split(' ')[0];

  protected readonly roleLabels = WORLD_ROLE_LABELS;
  protected readonly dungeonName = dungeonName;
  protected readonly copper = formatCopperCurrency;
  protected readonly searchLabel = $localize`:@@world.search.label:Search NPCs, objects, zones, items and dungeons`;

  constructor() {
    effect(() => {
      const places = this.item()?.places;
      if (!places?.length || !this.loaded() || !this.flyToItem()) return;
      const counts = new Map<number, number>();
      for (const place of places) counts.set(place.mapId, (counts.get(place.mapId) ?? 0) + 1);
      const [zone] = [...counts].reduce((best, entry) => (entry[1] > best[1] ? entry : best));
      untracked(() => {
        this.flyToItem.set(false);
        void this.router.navigate([], {
          relativeTo: this.route,
          queryParams: { zone },
          queryParamsHandling: 'merge',
        });
      });
    });
    let fetchedFor: unknown;
    const requested = new Set<number>();
    // A selection that does not come from the view (a link, the address, the first load) flies the map there.
    effect(() => {
      const id = this.selectedId();
      if (this.loaded() && id !== untracked(this.viewZoneId)) untracked(() => this.flyTo(id));
    });
    // A `?route=` map without a route in the loaded results is dropped from the address.
    effect(() => {
      const { routes, loading, selected } = this.routes;
      if (this.routeMapId() && routes() && !loading() && !selected())
        untracked(() => this.selectRoute(null));
    });
    // A newly drawn route on the flat map is flown to, after the flight to its zone.
    let flownRoute: number | undefined;
    effect(() => {
      const layer = this.atlasRoute();
      if (layer?.mapId === flownRoute) return;
      flownRoute = layer?.mapId;
      if (layer)
        untracked(() => {
          this.viewZoneId.set(layer.mapId);
          this.focus.set(layer.bounds);
        });
    });
    effect(() => {
      const params = this.query.params();
      const request = this.professions.request();
      if (!params || !request) return;
      const basis = JSON.stringify([params, request]);
      if (basis !== fetchedFor) {
        fetchedFor = basis;
        requested.clear();
        this.placesByMap.set(new Map());
      }
      for (const mapId of this.neededMapIds()) {
        if (requested.has(mapId)) continue;
        requested.add(mapId);
        this.api
          .getWorldZonePlaces(
            params.gameVersion,
            mapId,
            params.locale,
            params.region,
            params.realmSlug,
            request.professions,
          )
          .pipe(takeUntilDestroyed(this.destroyRef))
          // A response for an earlier realm or profession choice is stale.
          .subscribe((places) => {
            if (basis === fetchedFor)
              this.placesByMap.update((all) => new Map(all).set(mapId, places));
          });
      }
    });
  }

  protected selectZone(zone: number): void {
    this.search.set('');
    this.flyTo(zone);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { zone },
      queryParamsHandling: 'merge',
    });
  }

  /** Shows only the places that drop or sell the item (`?item=`); `null` shows all again. */
  protected selectItem(item: number | null): void {
    this.search.set('');
    this.flyToItem.set(item != null);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { item },
      queryParamsHandling: 'merge',
    });
  }

  /** Shows the place list, the farming routes or the dungeons, scrolled to when asked; only routes keep a drawn route. */
  protected showList(list: 'places' | 'routes' | 'dungeons', scroll = false): void {
    if (scroll)
      this.document.getElementById('world-lists')?.scrollIntoView?.({ behavior: 'smooth' });
    this.routesOpen.set(list === 'routes');
    if (list !== 'routes') this.selectedKey.set(null);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        list: list === 'dungeons' ? list : null,
        ...(list === 'routes' ? {} : { route: null }),
      },
      queryParamsHandling: 'merge',
    });
  }

  /** Draws the map's farming route (the map flies to it); `null` clears it. */
  protected selectRoute(mapId: number | null): void {
    this.selectedKey.set(null);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: mapId ? { route: mapId, zone: mapId } : { route: null },
      queryParamsHandling: 'merge',
    });
  }

  /** Opens the card of a route stop at its numbered pin. */
  protected selectStop(index: number): void {
    this.selectRow(stopKey(index));
  }

  /** Combobox keys: arrows, Home and End move through the results, Enter picks, Escape closes, then clears. */
  protected searchKeydown(event: KeyboardEvent): void {
    const count = this.searchOptions().length;
    const open = this.searchOpen() && !!this.searchResults();
    const active = this.activeOption();
    const target = (
      {
        ArrowDown: active + 1,
        ArrowUp: (active < 0 ? count : active) - 1,
        Home: 0,
        End: count - 1,
      } as Record<string, number | undefined>
    )[event.key];
    if (target !== undefined && count && (open || event.key === 'ArrowDown')) {
      event.preventDefault();
      this.searchOpen.set(true);
      this.activeOption.set((target + count) % count);
      (event.target as HTMLElement).ownerDocument
        .getElementById(`world-search-option-${this.activeOption()}`)
        ?.scrollIntoView?.({ block: 'nearest' });
    } else if (event.key === 'Enter' && open && active >= 0) {
      event.preventDefault();
      this.pickOption(active);
    } else if (event.key === 'Escape') {
      event.preventDefault();
      if (open) this.searchOpen.set(false);
      else this.search.set('');
    }
  }

  protected pickOption(index: number): void {
    this.searchOpen.set(false);
    this.searchOptions()[index]?.();
  }

  /** Flies the flat map to a map on it; maps in a space of their own open as their own map instead. */
  protected flyTo(id: number | undefined): void {
    const rect = this.mapsById().get(id ?? 0)?.rect;
    if (!rect) return;
    this.viewZoneId.set(id);
    this.focus.set({ ...rect });
  }

  /** Opens the row's card at its pin; on the flat map, flies to the zone first when its pins are not shown. */
  protected selectRow(key: string): void {
    this.selectedKey.set(key);
    if (!this.innerMap() && !this.atlasPins().some((pin) => pin.key === key))
      this.flyTo(this.selectedId());
  }

  /** The map under the view's centre becomes the current one, without a history entry; not while a dungeon is open. */
  protected viewChanged(view: MapRect): void {
    if (this.innerMap()) return;
    this.view.set(view);
    const zone = zoneAtCentre(this.maps(), view, this.selectedId());
    if (!zone) return;
    this.viewZoneId.set(zone.id);
    if (zone.id !== this.selectedId())
      void this.router.navigate([], {
        relativeTo: this.route,
        queryParams: { zone: zone.id },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
  }

  private rowsOf(mapId: number | undefined): WorldRow[] {
    const rows = new Map<string, WorldRow>();
    for (const place of this.placesOf(mapId)) {
      const key = `${mapId}:${place.kind}:${place.refId}`;
      const row = rows.get(key);
      rows.set(key, {
        key,
        place: row?.place ?? place,
        count: (row?.count ?? 0) + 1,
        name: placeName(place),
        link: [place.kind, place.refId],
        professions: this.placesByMap().get(mapId ?? 0)?.professions ?? [],
      });
    }
    return [...rows.values()];
  }

  private pinsOf(mapId: number, position: (spot: MapPoint) => MapPoint): MapPin[] {
    const places = this.placesOf(mapId);
    const most = Math.max(...places.map((place) => place.kills ?? 0));
    return places.map((place) => ({
      key: `${mapId}:${place.kind}:${place.refId}`,
      kind: place.role,
      ...position(place),
      size: pinSize(place.kills ?? 0, most),
      portraitUrl: place.portraitUrl,
      target: `${place.kind}:${place.refId}`,
      seen: place.seen,
      label: [
        placeName(place),
        WORLD_ROLE_LABELS[place.role],
        formatCoordinates(place.x, place.y),
      ].join(', '),
    }));
  }

  /** The map's places, only those of the picked item when there is one. */
  private placesOf(mapId: number | undefined): WorldPlace[] {
    const keys = this.itemPlaceKeys();
    return (this.placesByMap().get(mapId ?? 0)?.places ?? []).filter(
      (place) => !keys || keys.has(`${mapId}:${place.kind}:${place.refId}`),
    );
  }
}
