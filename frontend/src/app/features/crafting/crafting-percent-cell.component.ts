import { DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

import { RealmSelectionService } from '@core/services/realm-selection.service';
import { perDayDigits, TrendComponent } from '@ui';
import { SaleRateSourceComponent } from '@shared/sale-rate-source/sale-rate-source.component';

import type { CraftingTableRow } from './crafting-browser.models';

@Component({
  selector: 'app-crafting-percent-cell',
  imports: [DecimalPipe, PercentPipe, SaleRateSourceComponent, TrendComponent],
  template: `
    @switch (columnId()) {
      @case ('saleRate') {
        @if (value() != null) {
          <div class="ee-data text-on-surface">
            {{ value()! | percent: '1.0-1' : selectedLocaleForNumberPipe() }}
            <app-sale-rate-source [source]="row().saleRateSource" />
          </div>
        } @else {
          <span class="text-outline">—</span>
        }
      }
      @case ('soldPerDay') {
        @if (value() != null) {
          <div class="ee-data text-on-surface">
            {{ value()! | number: perDayDigits(value()) : selectedLocaleForNumberPipe() }}
          </div>
        } @else {
          <span class="text-outline">—</span>
        }
      }
      @case ('outputPriceChangePercent') {
        <ee-trend [value]="value()" [locale]="selectedLocaleForNumberPipe()" />
      }
      @case ('listingQuantity') {
        @if (value() != null) {
          <span class="inline-flex items-baseline gap-2">
            @if (row().listingQuantityChangePercent != null) {
              <ee-trend
                class="text-xs"
                [value]="row().listingQuantityChangePercent"
                [locale]="selectedLocaleForNumberPipe()"
              />
            }
            <span class="ee-data text-on-surface">
              {{ value()! | number: '1.0-0' : selectedLocaleForNumberPipe() }}
            </span>
          </span>
        } @else {
          <span class="text-outline">—</span>
        }
      }
      @default {
        @if (value() != null) {
          <div class="ee-data" [class]="value()! < 0 ? 'text-error' : 'text-on-surface'">
            {{ value()! > maxRoi ? '>' : ''
            }}{{ min(value()!) | number: '1.0-0' : selectedLocaleForNumberPipe() }}%
          </div>
        } @else {
          <span class="text-outline">—</span>
        }
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CraftingPercentCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<CraftingTableRow, unknown>>();
  private readonly realmSelection = inject(RealmSelectionService);

  protected readonly perDayDigits = perDayDigits;

  protected columnId(): string {
    return this.ctx.column.id;
  }

  /** A higher ROI comes from a joke price; it shows as ">9,999%". */
  protected readonly maxRoi = 9999;

  protected min(roi: number): number {
    return Math.min(roi, this.maxRoi);
  }

  protected row(): CraftingTableRow {
    return this.ctx.row.original;
  }

  protected value(): number | null {
    const row = this.ctx.row.original;
    switch (this.columnId()) {
      case 'roiPercent':
        return row.roiPercent;
      case 'outputPriceChangePercent':
        return row.outputPriceChangePercent;
      case 'saleRate':
        return row.saleRate;
      case 'soldPerDay':
        return row.soldPerDay;
      case 'listingQuantity':
        return row.listingQuantity;
      default:
        return null;
    }
  }

  protected selectedLocaleForNumberPipe(): string | undefined {
    return this.realmSelection.selected()?.locale?.replace('_', '-');
  }
}
