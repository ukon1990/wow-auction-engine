import { DecimalPipe, PercentPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  linkedSignal,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  GameDataApiService,
  type WorldSource,
  type WorldSourceDropsInnerItemsInner,
  type WorldSourceSellsInner,
  type WorldSourceTrainsInner,
} from '@api/generated';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { toQuality } from '@core/utils/quality-order';
import { getWowheadPageUrl } from '@core/utils/wowhead-tooltip-url';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { CurseforgeLinkComponent } from '@shared/curseforge-link/curseforge-link.component';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { MapPictureComponent } from '@shared/map-picture/map-picture.component';
import {
  formatCoordinates,
  npcName,
  objectName,
  PLACE_KIND_COLORS,
  type PlaceKind,
  SEEN_NEAR_LABEL,
} from '@shared/map-picture/map.helpers';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import {
  BetaBadgeComponent,
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  formatCopperCurrency,
  LocaleDatePipe,
  PageFrameComponent,
} from '@ui';
import { NpcFactsComponent } from './npc-facts.component';
import { ProfessionPickerComponent } from './profession-picker.component';
import { professionParts, WorldProfessionsService } from './world-professions';
import { dungeonName, injectWorldQuery, WORLD_ROLE_LABELS } from './world.helpers';

/** What players saw one NPC or object do: drops per way of looting, wares, training, and where it stands. */
@Component({
  selector: 'app-world-source-page',
  imports: [
    BetaBadgeComponent,
    DataBuildComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    CurseforgeLinkComponent,
    DecimalPipe,
    ItemLinkComponent,
    LocaleDatePipe,
    MapPictureComponent,
    NpcFactsComponent,
    PageFrameComponent,
    PercentPipe,
    ProfessionPickerComponent,
    RouterLink,
    SORT_TABLE,
  ],
  templateUrl: './world-source.page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorldSourcePage {
  private readonly api = inject(GameDataApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly query = injectWorldQuery();
  private readonly professions = inject(WorldProfessionsService);
  private readonly realm = inject(RealmSelectionService).selected;
  protected readonly gameVersion = this.query.gameVersion;

  private readonly routeParams = toSignal(this.route.paramMap);
  protected readonly kind: 'npc' | 'object' =
    this.route.snapshot.data['kind'] === 'object' ? 'object' : 'npc';
  protected readonly id = computed(() => Number(this.routeParams()?.get('id')));

  private readonly resource = rxResource({
    params: () => {
      const params = this.query.params();
      const request = this.professions.request();
      return params && request && this.id() ? { ...params, ...request, id: this.id() } : undefined;
    },
    stream: ({ params: { gameVersion, id, locale, region, realmSlug, professions } }) =>
      this.kind === 'npc'
        ? this.api.getWorldNpc(gameVersion, id, locale, region, realmSlug, professions)
        : this.api.getWorldObject(gameVersion, id, locale, region, realmSlug, professions),
  });
  /** Angular wraps a non-Error failure (an HttpErrorResponse) and keeps it as the `cause`. */
  private readonly notFound = computed(() => {
    const error = this.resource.error() as { status?: number; cause?: { status?: number } };
    return (error?.status ?? error?.cause?.status) === 404;
  });
  protected readonly loadFailed = computed(() => !!this.resource.error() && !this.notFound());
  /** Null while loading or after a failure; an empty source when nothing was contributed (404). */
  protected readonly source = computed<WorldSource | null>(() => {
    if (this.resource.hasValue()) return this.resource.value();
    if (!this.notFound()) return null;
    const empty = { kind: this.kind, id: this.id(), players: 0 };
    return { ...empty, professions: [], drops: [], sells: [], trains: [], places: [] };
  });
  protected readonly name = computed(() =>
    (this.kind === 'npc' ? npcName : objectName)(this.id(), this.source()?.name),
  );
  protected readonly role = computed<PlaceKind>(() => {
    const source = this.source();
    if (this.kind === 'object') return 'node';
    if (source?.sells.length) return 'vendor';
    return source?.trains.length ? 'trainer' : 'mob';
  });
  protected readonly empty = computed(() => {
    const source = this.source();
    return !!source && !source.drops.length && !source.sells.length && !source.trains.length;
  });
  /** The applied professions' parts of the value, when any adds something. */
  protected readonly professionParts = computed(() =>
    professionParts(this.source()?.worthByProfession, this.source()?.professions),
  );
  protected readonly kills = computed(
    () => this.source()?.drops.find((drop) => drop.sourceKind === 'kill')?.opened ?? 0,
  );
  protected readonly wowheadUrl = computed(() =>
    this.kind === 'npc' ? getWowheadPageUrl(this.gameVersion(), this.id(), 'npc') : null,
  );

  private readonly mapsResource = rxResource({
    params: () => {
      const params = this.query.params();
      const ids = [...new Set(this.source()?.places.map((place) => place.mapId))];
      return params && ids.length ? { ...params, ids } : undefined;
    },
    stream: ({ params }) => this.api.listGameMaps(params.gameVersion, params.ids, params.locale),
  });
  /** The maps it stands on, most places first. */
  protected readonly placeMaps = computed(() => {
    const maps = this.mapsResource.hasValue() ? this.mapsResource.value() : [];
    const places = this.source()?.places ?? [];
    return maps
      .map((map) => ({ map, places: places.filter((place) => place.mapId === map.id) }))
      .filter((entry) => entry.places.length)
      .sort((first, second) => second.places.length - first.places.length);
  });
  /** Places on maps the catalogue doesn't know: listed by map id and coordinates. */
  protected readonly unknownPlaces = computed(() => {
    if (!this.mapsResource.hasValue()) return [];
    const known = new Set(this.mapsResource.value().map((map) => map.id));
    return (this.source()?.places ?? []).filter((place) => !known.has(place.mapId));
  });
  protected readonly zonesSeen = computed(() =>
    this.placeMaps()
      .map((entry) => entry.map.name)
      .join(', '),
  );
  protected readonly selectedMap = linkedSignal(() => this.placeMaps()[0]);
  protected readonly pins = computed(() =>
    (this.selectedMap()?.places ?? []).map((place, index) => ({
      key: String(index),
      kind: this.role(),
      x: place.x,
      y: place.y,
      size: 14,
      seen: place.seen,
      label: [
        this.name(),
        formatCoordinates(place.x, place.y),
        ...(place.seen ? [SEEN_NEAR_LABEL] : []),
      ].join(', '),
    })),
  );

  protected readonly worldLink = computed(() => {
    const realm = this.realm();
    return realm ? ['/', realm.region, realm.slug, 'world'] : ['/realms'];
  });

  protected readonly coordinates = formatCoordinates;
  protected readonly roleLabels = WORLD_ROLE_LABELS;
  protected readonly dungeonName = dungeonName;
  protected readonly kindColors = PLACE_KIND_COLORS;
  protected readonly npcEyebrow = $localize`:@@world.npc.eyebrow:NPC · players' Tradewright data`;
  protected readonly objectEyebrow = $localize`:@@world.object.eyebrow:Object · players' Tradewright data`;
  protected readonly quality = toQuality;
  protected readonly copper = formatCopperCurrency;
  protected readonly ratio = (part: number, whole: number) => (whole > 0 ? part / whole : null);
  protected readonly dropKinds: Record<string, string> = {
    kill: $localize`:@@world.drops.kill:Drops`,
    pickpocket: $localize`:@@itemSources.dropKind.pickpocket:Pickpocket`,
    gather: $localize`:@@world.drops.gather:Skinning and gathering`,
    object: $localize`:@@world.drops.object:Loot`,
    fishing: $localize`:@@itemSources.dropKind.fishing:Fishing`,
  };
  protected readonly teachKinds: Record<string, string> = {
    taught: $localize`:@@itemSources.teach.taught:Trainer`,
    rank: $localize`:@@itemSources.teach.rank:Rank up`,
  };
  protected readonly dropColumns: SortColumns<WorldSourceDropsInnerItemsInner> = {
    item: (item) => item.name ?? `#${item.itemId}`,
    chance: (item) => item.held,
    perLoot: (item) => this.ratio(item.amount, item.held),
    price: (item) => item.unitPrice,
    value: (item) => item.value,
  };
  protected readonly sellColumns: SortColumns<WorldSourceSellsInner> = {
    item: (sale) => sale.name ?? `#${sale.itemId}`,
    price: (sale) => sale.price,
    stock: (sale) => sale.limited,
    ah: (sale) => sale.unitPrice,
  };
  protected readonly trainColumns: SortColumns<WorldSourceTrainsInner> = {
    service: (train) => train.service,
    kind: (train) => this.teachKinds[train.kind],
    skill: (train) => train.skillRequired,
    cost: (train) => train.cost,
  };

  constructor() {
    const pageTitle = inject(PageTitleStrategy);
    effect(() => {
      if (this.source()) pageTitle.setPageTitle(this.name());
    });
  }
}
