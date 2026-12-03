import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { SymbolIconComponent } from '@ui';

/** Marks a sale rate that is not from TSM: the player's own sales or players' contributed sales. */
@Component({
  selector: 'app-sale-rate-source',
  imports: [SymbolIconComponent],
  template: `
    @if (source() === 'own') {
      <span class="text-xs text-primary" title="From your own sales" i18n-title="@@saleRate.ownHint"
        ><ee-symbol-icon name="person" /><span class="sr-only" i18n="@@saleStats.source.own"
          >Yours</span
        ></span
      >
    } @else if (source() === 'community') {
      <span
        class="text-xs text-outline"
        title="From players' contributed sales"
        i18n-title="@@saleRate.communityHint"
        ><ee-symbol-icon name="groups" /><span class="sr-only" i18n="@@saleStats.source.community"
          >Community</span
        ></span
      >
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SaleRateSourceComponent {
  readonly source = input<string | null | undefined>();
}
