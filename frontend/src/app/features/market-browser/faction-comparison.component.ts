import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  SymbolIconComponent,
  TrendComponent,
} from '@ui';

import { AuctionMarketFactionPrice, AuctionMarketItemDetailResponse } from '@api/generated';
import { FACTION_BADGE_CLASS } from '@core/components/faction-switcher/faction-switcher.component';
import { itemDetailQueryParams } from '@core/services/item-detail-url.helpers';
import { LocaleService } from '@core/services/locale.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { factionLabel } from '@core/utils/forever-realm';

interface ComparisonRow extends AuctionMarketFactionPrice {
  readonly label: string;
  readonly cheapest: boolean;
  /** Price against the selected house, in percent; null for the selected house or without prices. */
  readonly vsSelectedPercent: number | null;
}

/** Item detail section: the item's price on every house of the selected WoW Forever ruleset. */
@Component({
  selector: 'app-faction-comparison',
  imports: [
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DecimalPipe,
    RouterLink,
    SymbolIconComponent,
    TrendComponent,
  ],
  template: `
    <div class="mb-4 flex flex-wrap items-baseline gap-3">
      <h2 class="ee-section-heading flex items-center gap-2 text-on-surface">
        <ee-symbol-icon class="text-outline" name="swords" />
        <ng-container i18n="@@itemDetail.acrossFactions">Across factions</ng-container>
      </h2>
      <span class="text-xs text-on-surface-variant" i18n="@@itemDetail.acrossFactionsCaption"
        >Lowest buyout on each house of this ruleset</span
      >
    </div>
    <div class="overflow-x-auto">
      <table class="w-full min-w-[34rem] text-sm">
        <thead>
          <tr class="bg-surface-container-high text-left">
            <th class="ee-label px-4 py-2.5 text-outline" i18n="@@itemDetail.faction.house">
              House
            </th>
            <th
              class="ee-label px-4 py-2.5 text-right text-outline"
              i18n="@@itemDetail.lowestPrice"
            >
              Lowest price
            </th>
            <th
              class="ee-label px-4 py-2.5 text-right text-outline"
              i18n="@@market.column.quantity"
            >
              Quantity
            </th>
            <th
              class="ee-label px-4 py-2.5 text-right text-outline"
              i18n="@@market.column.change24h"
            >
              24h
            </th>
            <th
              class="ee-label px-4 py-2.5 text-right text-outline"
              i18n="@@itemDetail.faction.vsHere"
            >
              Vs this house
            </th>
            <th class="px-4 py-2.5">
              <span class="sr-only" i18n="@@itemDetail.faction.open">Open</span>
            </th>
          </tr>
        </thead>
        <tbody>
          @for (row of rows(); track row.faction) {
            <tr class="border-t border-white/5" [class]="row.cheapest ? 'bg-green-300/10' : ''">
              <td class="px-4 py-3">
                <span class="flex flex-wrap items-center gap-2">
                  <span
                    class="inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-semibold {{
                      badgeClass(row)
                    }}"
                    >{{ row.label }}</span
                  >
                  @if (row.selected) {
                    <span class="text-xs text-on-surface-variant" i18n="@@itemDetail.faction.here"
                      >this house</span
                    >
                  }
                </span>
              </td>
              <td class="px-4 py-3 text-right">
                @if (row.price != null) {
                  <ee-currency-amount [amount]="row.price | copperToCurrency" />
                  @if (row.cheapest) {
                    <span
                      class="block text-[11px] text-green-300"
                      i18n="@@itemDetail.faction.cheapest"
                      >cheapest</span
                    >
                  }
                } @else {
                  <span class="text-outline" i18n="@@itemDetail.faction.notListed">not listed</span>
                }
              </td>
              <td class="ee-data px-4 py-3 text-right">
                {{ row.quantity != null ? (row.quantity | number: '1.0-0' : locale()) : '—' }}
              </td>
              <td class="px-4 py-3 text-right">
                <ee-trend [value]="row.priceChangePercent" [locale]="locale()" />
              </td>
              <td class="ee-data px-4 py-3 text-right" [class]="vsClass(row)">
                {{ vsLabel(row) }}
              </td>
              <td class="px-4 py-3 text-right">
                @if (!row.selected) {
                  <a
                    class="inline-flex items-center gap-1 text-primary hover:underline"
                    [routerLink]="['/', region(), row.realmSlug, 'item', itemId()]"
                    [queryParams]="queryParams()"
                    [attr.aria-label]="openLabel(row)"
                  >
                    <ng-container i18n="@@itemDetail.faction.open">Open</ng-container>
                    <ee-symbol-icon class="text-[16px]" name="open_in_new" />
                  </a>
                }
              </td>
            </tr>
          }
        </tbody>
      </table>
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FactionComparisonComponent {
  private readonly selection = inject(RealmSelectionService);
  private readonly localeService = inject(LocaleService);
  protected readonly locale = computed(() => this.localeService.formatLocale());

  readonly detail = input.required<AuctionMarketItemDetailResponse>();

  protected readonly itemId = computed(() => this.detail().item.id);
  protected readonly region = computed(() => this.selection.selected()?.region ?? '');
  protected readonly queryParams = computed(() => {
    const key = this.detail().listingKey;
    return itemDetailQueryParams({ itemId: this.itemId(), ...key });
  });

  protected readonly rows = computed<readonly ComparisonRow[]>(() => {
    const prices = this.detail().factionComparison;
    const here = prices.find((price) => price.selected)?.price;
    const listed = prices.map((price) => price.price).filter((price) => price != null);
    const lowest = listed.length > 1 ? Math.min(...listed) : null;
    return prices.map((price) => ({
      ...price,
      label: factionLabel(price.faction),
      cheapest: price.price != null && price.price === lowest,
      vsSelectedPercent:
        price.selected || price.price == null || !here ? null : ((price.price - here) * 100) / here,
    }));
  });

  protected badgeClass(row: ComparisonRow): string {
    return FACTION_BADGE_CLASS[row.faction];
  }

  protected openLabel(row: ComparisonRow): string {
    const house = row.label;
    return $localize`:@@itemDetail.faction.openOn:Open on ${house}:house:`;
  }

  protected vsLabel(row: ComparisonRow): string {
    const percent = row.vsSelectedPercent;
    if (percent == null) return '—';
    const rounded = Math.round(percent);
    return `${rounded > 0 ? '+' : rounded < 0 ? '−' : ''}${Math.abs(rounded)}%`;
  }

  protected vsClass(row: ComparisonRow): string {
    const percent = row.vsSelectedPercent ?? 0;
    if (Math.round(percent) === 0) return 'text-outline';
    return percent < 0 ? 'text-green-300' : 'text-error';
  }
}
