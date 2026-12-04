import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import type { WorldProfession, WorthByProfession } from '@api/generated';
import { CopperToCurrencyPipe, CurrencyAmountComponent, formatCopperCurrency } from '@ui';
import { professionParts } from './world-professions';

/** A value with the applied professions, and below it the base and each profession's part when any adds something. */
@Component({
  selector: 'app-worth-split',
  imports: [CopperToCurrencyPipe, CurrencyAmountComponent],
  host: { class: 'inline-flex flex-col items-end gap-1 text-right' },
  template: `
    <ee-currency-amount [amount]="total() | copperToCurrency" [emphasis]="true" />
    @if (parts().length) {
      <span class="flex flex-wrap justify-end gap-1 text-[0.7rem] text-on-surface-variant">
        <span i18n="@@world.worthBase">Base {{ copper(worth()?.base) }}</span>
        @for (part of parts(); track part.label) {
          <span class="rounded-full border border-secondary/50 px-1.5 text-secondary"
            >+ {{ part.label }} {{ copper(part.value) }}</span
          >
        }
      </span>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorthSplitComponent {
  readonly total = input.required<number>();
  readonly worth = input<WorthByProfession | null>();
  /** The professions `total` applies. */
  readonly professions = input<readonly WorldProfession[]>([]);

  protected readonly parts = computed(() => professionParts(this.worth(), this.professions()));
  protected readonly copper = formatCopperCurrency;
}
