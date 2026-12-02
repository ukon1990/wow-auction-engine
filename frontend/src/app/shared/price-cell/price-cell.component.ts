import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { copperToCurrencyAmount, CurrencyAmountComponent, formatCopperCurrency } from '@ui';

/** The cheapest listing is flagged when it is at least this far under the typical price. */
const BELOW_TYPICAL_FRACTION = 0.2;

/**
 * A price on one line. The typical price range (25th to 75th percentile of the listings) is in the tooltip;
 * a chip appears only when the cheapest listing is far below it, so a few underpriced units stand out.
 */
@Component({
  selector: 'app-price-cell',
  imports: [CurrencyAmountComponent],
  template: `
    <span class="inline-flex max-w-full flex-col items-end gap-0.5" [attr.title]="spreadTitle()">
      <ee-currency-amount compact [amount]="amount()" />
      @if (belowTypicalPercent(); as percent) {
        <span
          class="rounded bg-primary/15 px-1 text-[11px] leading-4 whitespace-nowrap text-primary"
        >
          {{ belowTypicalLabel(percent) }}
        </span>
      }
    </span>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PriceCellComponent {
  readonly copper = input.required<number>();
  readonly p25Copper = input<number | null | undefined>();
  readonly p75Copper = input<number | null | undefined>();

  protected readonly amount = computed(() => copperToCurrencyAmount(this.copper()));

  protected readonly belowTypicalPercent = computed(() => {
    const p25 = this.p25Copper();
    if (!p25 || p25 <= 0) return null;
    const below = 1 - this.copper() / p25;
    return below >= BELOW_TYPICAL_FRACTION ? Math.round(below * 100) : null;
  });

  protected readonly spreadTitle = computed(() => {
    const p25 = this.p25Copper();
    const p75 = this.p75Copper();
    if (p25 == null || p75 == null) return null;
    const range = `${formatCopperCurrency(p25)} – ${formatCopperCurrency(p75)}`;
    return $localize`:@@market.price.typicalRange:Typical price: ${range}:range:`;
  });

  protected belowTypicalLabel(percent: number): string {
    return $localize`:@@market.price.belowTypical:${percent}:percent:% below typical`;
  }
}
