import { ChangeDetectionStrategy, Component } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

import { DepositLossComponent } from '@shared/deposit-loss/deposit-loss.component';
import { PriceCellComponent } from '@shared/price-cell/price-cell.component';
import { copperToCurrencyAmount, CurrencyAmountComponent } from '@ui';

import type { CraftingTableRow } from './crafting-browser.models';

@Component({
  selector: 'app-crafting-currency-cell',
  imports: [CurrencyAmountComponent, DepositLossComponent, PriceCellComponent],
  template: `
    @if (copper(); as value) {
      @if (columnId() === 'outputPrice') {
        <app-price-cell
          [copper]="value"
          [p25Copper]="row().outputP25PriceCopper"
          [p75Copper]="row().outputP75PriceCopper"
        />
      } @else {
        <ee-currency-amount compact [class]="tone(value)" [amount]="amount(value)" />
        @if (columnId() === 'reagentCost' && row().reagentPriceSummary; as summary) {
          <span class="block text-xs text-outline"
            ><span class="sr-only" i18n="@@crafting.reagentPriceSources"
              >Reagent price sources:</span
            >&ngsp;{{ summary }}</span
          >
        }
        @if (columnId() === 'profit') {
          <app-deposit-loss
            class="flex flex-wrap gap-x-1 text-xs text-outline"
            [loss]="row().depositLoss"
            [source]="row().saleRateSource"
          />
        }
      }
    } @else {
      <span class="text-outline">—</span>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CraftingCurrencyCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<CraftingTableRow, unknown>>();

  protected row(): CraftingTableRow {
    return this.ctx.row.original;
  }

  protected columnId(): string {
    return this.ctx.column.id;
  }

  protected copper(): number | null {
    const row = this.row();
    switch (this.columnId()) {
      case 'outputPrice':
        return row.outputPriceCopper;
      case 'reagentCost':
        return row.reagentCostCopper;
      case 'profit':
        return row.profitCopper;
      default:
        return null;
    }
  }

  protected amount(copper: number) {
    return copperToCurrencyAmount(copper);
  }

  /** Profit reads green or red; a profit on an output that is not selling is muted. */
  protected tone(copper: number): string {
    if (this.columnId() !== 'profit') return '';
    if (copper < 0) return '[&>span]:text-error';
    return this.row().outputNotSelling ? '[&>span]:text-outline' : '[&>span]:text-green-300';
  }
}
