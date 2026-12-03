import { DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

import { LocaleService } from '@core/services/locale.service';
import { PriceCellComponent } from '@shared/price-cell/price-cell.component';
import { SaleRateSourceComponent } from '@shared/sale-rate-source/sale-rate-source.component';
import { MarketItemRow, perDayDigits, TrendComponent } from '@ui';

@Component({
  selector: 'app-market-metric-cell',
  imports: [DecimalPipe, PercentPipe, PriceCellComponent, SaleRateSourceComponent, TrendComponent],
  template: `
    @switch (columnId()) {
      @case ('selectedPrice') {
        <app-price-cell
          [copper]="row().listingPriceCopper ?? 0"
          [p25Copper]="row().p25PriceCopper"
          [p75Copper]="row().p75PriceCopper"
        />
      }
      @case ('priceChange') {
        <ee-trend [value]="row().priceChangePercent" [locale]="locale()" />
      }
      @case ('selectedQuantity') {
        <span class="inline-flex items-baseline gap-2">
          @if (row().quantityChangePercent != null) {
            <ee-trend class="text-xs" [value]="row().quantityChangePercent" [locale]="locale()" />
          }
          <span class="ee-data text-on-surface">
            {{ row().selectedQuantity | number: '1.0-0' : locale() }}
          </span>
        </span>
      }
      @case ('saleRate') {
        @if (row().saleRate != null) {
          <span class="ee-data text-on-surface">
            {{ row().saleRate | percent: '1.0-1' : locale() }}
            <app-sale-rate-source [source]="row().saleRateSource" />
          </span>
        } @else {
          <span class="text-outline">—</span>
        }
      }
      @case ('soldPerDay') {
        @if (row().soldPerDay != null) {
          <span class="ee-data text-on-surface">
            {{ row().soldPerDay | number: perDayDigits(row().soldPerDay) : locale() }}
          </span>
        } @else {
          <span class="text-outline">—</span>
        }
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketMetricCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<MarketItemRow, unknown>>();
  private readonly localeService = inject(LocaleService);

  protected row(): MarketItemRow {
    return this.ctx.row.original;
  }

  protected columnId(): string {
    return this.ctx.column.id;
  }

  protected readonly perDayDigits = perDayDigits;

  protected locale(): string | undefined {
    return this.localeService.formatLocale();
  }
}
