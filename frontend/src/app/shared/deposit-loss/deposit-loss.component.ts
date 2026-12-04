import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { SaleRateSourceComponent } from '@shared/sale-rate-source/sale-rate-source.component';
import { copperToCurrencyAmount, CurrencyAmountComponent } from '@ui';

/**
 * The expected auction deposit loss already taken off a craft's profit (the addon's rule, at the sale rate): label,
 * amount and the sale rate's source mark. Shows nothing without a loss.
 */
@Component({
  selector: 'app-deposit-loss',
  imports: [CurrencyAmountComponent, SaleRateSourceComponent],
  host: { '[class.hidden]': '!loss()' },
  template: `
    <span
      title="Deposit × unsold postings per sale, from the sale rate"
      i18n-title="@@crafting.depositLossHint"
      i18n="@@crafting.depositLoss"
      >Deposit loss (expected)</span
    >
    <span class="inline-flex items-center gap-1"
      ><ee-currency-amount compact [amount]="amount()" /><app-sale-rate-source [source]="source()"
    /></span>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DepositLossComponent {
  readonly loss = input<number | null | undefined>();
  /** Where the sale rate comes from, as on the sale rate column. */
  readonly source = input<string | null | undefined>();

  protected readonly amount = computed(() => copperToCurrencyAmount(-(this.loss() ?? 0)));
}
