import { ChangeDetectionStrategy, Component } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';
import {
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  MarketFactionPrice,
  MarketItemRow,
} from '@ui';

import { FACTION_BADGE_CLASS } from '@core/components/faction-switcher/faction-switcher.component';
import { factionLabel } from '@core/utils/forever-realm';

/** WoW Forever market cell: each other house's price of the row's variant and the best gap. */
@Component({
  selector: 'app-market-faction-cell',
  imports: [CopperToCurrencyPipe, CurrencyAmountComponent],
  template: `
    <span class="flex flex-wrap items-center justify-end gap-x-3 gap-y-1">
      @for (price of row().factionPrices ?? []; track price.faction) {
        <span class="inline-flex items-center gap-1.5">
          <span
            class="inline-flex h-5 w-5 items-center justify-center rounded-full text-[11px] font-semibold {{
              badgeClass(price)
            }}"
            [title]="label(price)"
            aria-hidden="true"
            >{{ label(price).charAt(0) }}</span
          >
          <span class="sr-only">{{ label(price) }}</span>
          @if (price.priceCopper != null) {
            <ee-currency-amount [amount]="price.priceCopper | copperToCurrency" />
          } @else {
            <span class="text-xs text-outline" i18n="@@itemDetail.faction.notListed"
              >not listed</span
            >
          }
        </span>
      }
      <span class="ee-data min-w-[3.5rem] text-right" [class]="gapClass()">{{ gapLabel() }}</span>
    </span>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketFactionCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<MarketItemRow, unknown>>();

  protected row(): MarketItemRow {
    return this.ctx.row.original;
  }

  protected label(price: MarketFactionPrice): string {
    return factionLabel(price.faction);
  }

  protected badgeClass(price: MarketFactionPrice): string {
    return FACTION_BADGE_CLASS[price.faction];
  }

  /** "+29%" when another house is cheaper, "−20%" when they are all dearer. */
  protected gapLabel(): string {
    const gap = this.row().factionGapPercent;
    if (gap == null) return '—';
    const rounded = Math.round(gap);
    return `${rounded > 0 ? '+' : rounded < 0 ? '−' : ''}${Math.abs(rounded)}%`;
  }

  protected gapClass(): string {
    const gap = Math.round(this.row().factionGapPercent ?? 0);
    if (gap === 0) return 'text-outline';
    return gap > 0 ? 'text-green-300' : 'text-error';
  }
}
