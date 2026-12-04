import { DecimalPipe, isPlatformBrowser, PercentPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  PLATFORM_ID,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, of, throwError } from 'rxjs';

import {
  AddonDataApiService,
  GameDataApiService,
  type AddonItemSummarySalvageInner,
  type ItemDestroy,
  type ItemDestroyYieldsInner,
  type ItemDestroyYieldsInnerResultsInner,
} from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { LocaleService } from '@core/services/locale.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { toQuality } from '@core/utils/filter';
import { gameVersionOf } from '@core/utils/forever-realm';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import {
  DestroyActionComponent,
  DestroySourceComponent,
} from '@shared/destroy-source/destroy-source.component';
import { ItemLinkComponent, type ItemLinkMode } from '@shared/item-link/item-link.component';
import {
  PriceSourceComponent,
  PriceSourceLegendComponent,
} from '@shared/price-source/price-source.component';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import {
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  formatCopperCurrency,
  formatQuality,
  ItemStatCardComponent,
  LocaleDatePipe,
  PillToggleComponent,
  type PillToggleOption,
  SkeletonDirective,
  SymbolIconComponent,
} from '@ui';

import type { RegionCode } from './market-item-detail.helpers';

/** The item's destroy yields on the house; null when it has none (404), on MoP Classic and during SSR. */
export function injectItemDestroy(
  itemId: () => number,
  region: () => RegionCode,
  realmSlug: () => string,
) {
  const api = inject(GameDataApiService);
  const realm = inject(RealmSelectionService).selected;
  const user = inject(AuthService).user;
  const locale = inject(LocaleService);
  const browser = isPlatformBrowser(inject(PLATFORM_ID));
  const resource = rxResource({
    params: () =>
      browser && gameVersionOf(realm()) !== 'classic'
        ? {
            itemId: itemId(),
            region: region(),
            realmSlug: realmSlug(),
            locale: locale.apiLocaleOverride(),
            signedIn: user() != null,
          }
        : undefined,
    stream: ({ params }) =>
      api
        .getItemDestroy(params.itemId, params.region, params.realmSlug, params.locale)
        .pipe(
          catchError((error: unknown) =>
            error instanceof HttpErrorResponse && error.status === 404
              ? of(null)
              : throwError(() => error),
          ),
        ),
  });
  return {
    data: computed(() => (resource.hasValue() ? resource.value() : null)),
    error: computed(() => resource.error() != null),
    loading: resource.isLoading,
  };
}

/** The "Destroy · casts: 412" jump link, when the item has yields. */
export function destroySection(destroy: ItemDestroy | null): { id: string; label: string }[] {
  const best = destroy?.yields[0];
  if (!best) return [];
  const count = best.casts;
  return [
    {
      id: 'destroy',
      label:
        count == null
          ? $localize`:@@itemDetail.section.destroy:Destroy`
          : $localize`:@@itemDetail.section.destroyCasts:Destroy · casts: ${count}:count:`,
    },
  ];
}

/** Item detail "Destroy": what disenchanting, milling or prospecting the item gives, and the player's own destroys. */
@Component({
  selector: 'app-item-destroy',
  imports: [
    DataBuildComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DecimalPipe,
    DestroyActionComponent,
    DestroySourceComponent,
    ItemLinkComponent,
    ItemStatCardComponent,
    LocaleDatePipe,
    PercentPipe,
    PillToggleComponent,
    PriceSourceComponent,
    PriceSourceLegendComponent,
    RouterLink,
    SkeletonDirective,
    SORT_TABLE,
    SymbolIconComponent,
  ],
  templateUrl: './item-destroy.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemDestroyComponent {
  readonly sectionId = input.required<string>();
  readonly destroy = input<ItemDestroy | null | undefined>();
  readonly itemId = input.required<number>();
  readonly itemName = input('');
  readonly loading = input(false);
  readonly error = input(false);
  readonly linkMode = input<ItemLinkMode>('modal');

  private readonly addonApi = inject(AddonDataApiService);
  private readonly user = inject(AuthService).user;
  private readonly realm = inject(RealmSelectionService).selected;
  protected readonly formatLocale = inject(LocaleService).formatLocale();

  /** The first trusted yield (what the rows use), else the best one. */
  protected readonly selectedSource = linkedSignal<string>(() => {
    const yields = this.destroy()?.yields ?? [];
    return (yields.find((candidate) => candidate.trusted) ?? yields[0])?.source ?? '';
  });
  protected readonly selected = computed<ItemDestroyYieldsInner | undefined>(() =>
    this.destroy()?.yields.find((candidate) => candidate.source === this.selectedSource()),
  );
  protected readonly ownYield = computed(() =>
    this.destroy()?.yields.find((candidate) => candidate.source === 'own'),
  );
  protected readonly sourceOptions = computed<readonly PillToggleOption[]>(() =>
    (this.destroy()?.yields ?? []).map((candidate) => ({
      id: candidate.source,
      label: sourceLabel(candidate),
      disabled: candidate.source === 'own' && !candidate.trusted,
    })),
  );
  protected readonly ownTooFew = computed(() => {
    const own = this.ownYield();
    const min = this.destroy()?.minCasts ?? 0;
    return own && !own.trusted
      ? $localize`:@@destroy.ownTooFew:Your own yields show from ${min}:min: casts (${own.casts ?? 0}:casts: so far).`
      : '';
  });

  protected readonly heading = computed(() => {
    const destroy = this.destroy();
    if (!destroy) return '';
    const item = this.itemName();
    if (destroy.action === 'mill') return $localize`:@@destroy.heading.mill:Milling ${item}:item:`;
    if (destroy.action === 'prospect') {
      return $localize`:@@destroy.heading.prospect:Prospecting ${item}:item:`;
    }
    if (!destroy.gearType)
      return $localize`:@@destroy.heading.disenchant:Disenchanting ${item}:item:`;
    const quality = formatQuality(toQuality(destroy.quality ?? undefined)).toLocaleLowerCase();
    const gear =
      destroy.gearType === 'weapon'
        ? $localize`:@@destroy.gear.weapon:weapons`
        : $localize`:@@destroy.gear.armor:armor`;
    const { itemLevelMin: min, itemLevelMax: max } = destroy;
    return min != null && max != null
      ? $localize`:@@destroy.heading.gearLevels:Disenchanting ${quality}:quality: ${gear}:gear:, item level ${min}:min:–${max}:max:`
      : $localize`:@@destroy.heading.gear:Disenchanting ${quality}:quality: ${gear}:gear:`;
  });

  /** "9.4 herbs" destroyed per cast; empty when a cast takes one item. */
  protected readonly inputsCaption = computed(() => {
    const inputs = this.selected()?.inputsPerCast ?? 1;
    if (inputs === 1) return '';
    const count = new Intl.NumberFormat(this.formatLocale, { maximumFractionDigits: 1 }).format(
      inputs,
    );
    switch (this.destroy()?.action) {
      case 'mill':
        return $localize`:@@destroy.inputs.herbs:${count}:count: herbs`;
      case 'prospect':
        return $localize`:@@destroy.inputs.ore:${count}:count: ore`;
      default:
        return $localize`:@@destroy.inputs.items:${count}:count: items`;
    }
  });

  protected readonly inputsHeader = computed(() => {
    switch (this.destroy()?.action) {
      case 'mill':
        return $localize`:@@destroy.inputsHeader.herbs:Herbs`;
      case 'prospect':
        return $localize`:@@destroy.inputsHeader.ore:Ore`;
      default:
        return $localize`:@@destroy.inputsHeader.items:Items`;
    }
  });

  protected readonly buyingCaption = computed(() => {
    const price = this.destroy()?.buyPrice;
    return price == null
      ? ''
      : $localize`:@@destroy.vsBuying:vs. buying at ${formatCopperCurrency(price)}:price:`;
  });

  private readonly summary = rxResource({
    params: () => {
      const gameVersion = gameVersionOf(this.realm());
      return this.user() && this.destroy() && gameVersion !== 'classic'
        ? { gameVersion, itemId: this.itemId() }
        : undefined;
    },
    stream: ({ params }) => this.addonApi.getAddonItemSummary(params.gameVersion, params.itemId),
  });
  /** The signed-in player's own destroys of the item, newest first. */
  protected readonly salvage = computed(() =>
    this.summary.hasValue() ? (this.summary.value()?.salvage ?? []) : [],
  );

  /** Share scales every row alike, so it sorts like value. */
  protected readonly resultColumns: SortColumns<ItemDestroyYieldsInnerResultsInner> = {
    result: (result) => result.name ?? `#${result.itemId}`,
    perCast: (result) => result.perCast ?? this.perCast(result.perInput),
    chance: (result) => result.chance,
    price: (result) => result.price,
    value: (result) => result.value,
    share: (result) => result.value,
  };
  protected readonly salvageColumns: SortColumns<AddonItemSummarySalvageInner> = {
    when: (entry) => Date.parse(entry.ts),
    inputs: (entry) => entry.inputs,
    itemWorth: (entry) => (entry.itemWorth == null ? null : entry.itemWorth * entry.inputs),
    resultsWorth: (entry) => entry.resultsWorth,
    made: (entry) => this.made(entry),
  };

  protected quality(quality: string | null | undefined) {
    return toQuality(quality ?? undefined);
  }

  protected perCast(value: number | null | undefined): number | null {
    return value == null ? null : value * (this.selected()?.inputsPerCast ?? 1);
  }

  protected share(value: number | null | undefined): number | null {
    const total = this.selected()?.valuePerItem;
    return value == null || !total ? null : value / total;
  }

  protected made(entry: {
    inputs: number;
    itemWorth?: number | null;
    resultsWorth?: number | null;
  }): number | null {
    return entry.itemWorth == null || entry.resultsWorth == null
      ? null
      : entry.resultsWorth - entry.itemWorth * entry.inputs;
  }
}

function sourceLabel(candidate: ItemDestroyYieldsInner): string {
  const casts = candidate.casts ?? 0;
  switch (candidate.source) {
    case 'own':
      return $localize`:@@destroy.yield.own:Yours · casts: ${casts}:casts:`;
    case 'community':
      return $localize`:@@destroy.yield.community:Community · casts: ${casts}:casts:`;
    default:
      return $localize`:@@destroySource.researched:Researched`;
  }
}
