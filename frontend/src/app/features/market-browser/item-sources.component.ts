import { DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import {
  GameDataApiService,
  type ItemSources,
  type ItemSourcesDroppedByInner,
  type ItemSourcesSalvageInner,
  type ItemSourcesSoldByInner,
  type ItemSourcesTaughtByInner,
} from '@api/generated';
import { LocaleService } from '@core/services/locale.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { gameVersionOf } from '@core/utils/forever-realm';
import { toQuality } from '@core/utils/quality-order';
import { CopperToCurrencyPipe, CurrencyAmountComponent, LocaleDatePipe } from '@ui';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { CurseforgeLinkComponent } from '@shared/curseforge-link/curseforge-link.component';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { formatCoordinates } from '@shared/map-picture/map.helpers';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import { ItemSourcesMapComponent } from './item-sources-map.component';
import {
  dropSourceName,
  hasAnySource,
  npcName,
  ratio,
  salvageInputLabel,
} from './item-sources.helpers';

/** Where an item comes from, from players' contributed Tradewright data. */
@Component({
  selector: 'app-item-sources',
  imports: [
    DataBuildComponent,
    CurseforgeLinkComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DecimalPipe,
    ItemLinkComponent,
    ItemSourcesMapComponent,
    LocaleDatePipe,
    PercentPipe,
    RouterLink,
    SORT_TABLE,
  ],
  templateUrl: './item-sources.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemSourcesComponent {
  private readonly api = inject(GameDataApiService);
  private readonly locale = inject(LocaleService);
  private readonly realm = inject(RealmSelectionService).selected;

  readonly sources = input.required<ItemSources>();
  protected readonly gameVersion = computed<'retail' | 'forever'>(() =>
    gameVersionOf(this.realm()) === 'forever' ? 'forever' : 'retail',
  );
  readonly sectionIdPrefix = input.required<string>();

  private readonly mapsResource = rxResource({
    params: () => {
      const ids = [...new Set(this.sources().places.map((place) => place.mapId))];
      if (!ids.length) return undefined;
      return { gameVersion: this.gameVersion(), ids, locale: this.locale.apiLocaleOverride() };
    },
    stream: ({ params }) => this.api.listGameMaps(params.gameVersion, params.ids, params.locale),
  });
  protected readonly maps = computed(() =>
    this.mapsResource.hasValue() ? this.mapsResource.value() : [],
  );
  /** Where each vendor was first seen: "Dornogal (47.2, 61.8)". */
  protected readonly vendorZones = computed(() => {
    const zones = new Map<number, string>();
    for (const place of this.sources().places) {
      if (place.kind !== 'npc' || zones.has(place.refId)) continue;
      const mapName = this.maps().find((map) => map.id === place.mapId)?.name ?? '';
      zones.set(place.refId, `${mapName} (${formatCoordinates(place.x, place.y)})`.trim());
    }
    return zones;
  });
  protected readonly vendorLastSeen = computed(
    () =>
      this.sources()
        .soldBy.map((sale) => sale.seenAt ?? '')
        .sort()
        .at(-1) || null,
  );
  protected readonly hasAny = computed(() => hasAnySource(this.sources()));
  protected readonly kills = computed(() => this.loots(true));
  protected readonly nonKillLoots = computed(() => this.loots(false));
  protected readonly casts = computed(() =>
    this.sources().salvage.reduce((sum, salvage) => sum + salvage.casts, 0),
  );

  private loots(fromKills: boolean): number {
    return this.sources()
      .droppedBy.filter((drop) => (drop.sourceKind === 'kill') === fromKills)
      .reduce((sum, drop) => sum + drop.opened, 0);
  }

  protected readonly npcName = npcName;
  protected readonly dropSourceName = dropSourceName;
  protected readonly ratio = ratio;
  protected readonly salvageInputLabel = salvageInputLabel;
  protected readonly toQuality = toQuality;
  protected readonly dropKinds: Record<string, string> = {
    kill: $localize`:@@itemSources.dropKind.kill:Kill`,
    gather: $localize`:@@itemSources.dropKind.gather:Gathered from a creature`,
    pickpocket: $localize`:@@itemSources.dropKind.pickpocket:Pickpocket`,
    object: $localize`:@@itemSources.dropKind.object:Node or container`,
    fishing: $localize`:@@itemSources.dropKind.fishing:Fishing`,
  };
  protected readonly salvageActions: Record<string, string> = {
    prospect: $localize`:@@itemSources.salvage.prospect:Prospected`,
    mill: $localize`:@@itemSources.salvage.mill:Milled`,
    disenchant: $localize`:@@itemSources.salvage.disenchant:Disenchanted`,
  };
  protected readonly teachKinds: Record<string, string> = {
    taught: $localize`:@@itemSources.teach.taught:Trainer`,
    rank: $localize`:@@itemSources.teach.rank:Rank up`,
    recipeItem: $localize`:@@itemSources.teach.recipeItem:Recipe item`,
  };

  protected readonly soldByColumns: SortColumns<ItemSourcesSoldByInner> = {
    vendor: (sale) => npcName(sale.npcId, sale.npcName),
    zone: (sale) => this.vendorZones().get(sale.npcId),
    price: (sale) => sale.price,
    stock: (sale) => sale.limited,
    players: (sale) => sale.players,
  };
  protected readonly droppedByColumns: SortColumns<ItemSourcesDroppedByInner> = {
    source: (drop) => dropSourceName(drop),
    kind: (drop) => this.dropKinds[drop.sourceKind],
    chance: (drop) => ratio(drop.held, drop.opened),
    perLoot: (drop) => ratio(drop.amount, drop.held),
    seen: (drop) => drop.opened,
    players: (drop) => drop.players,
  };
  protected readonly salvageColumns: SortColumns<ItemSourcesSalvageInner> = {
    action: (salvage) => this.salvageActions[salvage.action],
    from: (salvage) => salvageInputLabel(salvage.key, salvage.inputName),
    perCast: (salvage) => ratio(salvage.amount, salvage.casts),
    casts: (salvage) => salvage.casts,
    players: (salvage) => salvage.players,
  };
  protected readonly taughtByColumns: SortColumns<ItemSourcesTaughtByInner> = {
    teacher: (teacher) => npcName(teacher.npcId, teacher.npcName),
    kind: (teacher) => this.teachKinds[teacher.kind],
    skill: (teacher) => teacher.skillRequired,
    cost: (teacher) => teacher.cost,
    players: (teacher) => teacher.players,
  };
}
