import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { CurrencyAmount } from '../../models/ui-models';
import { CurrencyAmountComponent } from '../primitives/currency-amount.component';
import { SymbolIconComponent, SymbolIconName } from '../primitives/symbol-icon.component';

export type StatCardTone = 'default' | 'primary' | 'good' | 'bad';

@Component({
  selector: 'ee-item-stat-card',
  imports: [CurrencyAmountComponent, SymbolIconComponent],
  template: `
    <section [class]="cardClass()">
      <span class="ee-label flex items-center gap-2 text-outline">
        <ee-symbol-icon class="text-base" [name]="icon()" />
        {{ label() }}
      </span>
      <div class="mt-2 flex flex-wrap items-baseline gap-2 @3xs:mt-3">
        @if (currency()) {
          <ee-currency-amount [amount]="currency()!" [emphasis]="tone() === 'primary'" />
        } @else {
          <span class="font-space-mono text-xl font-bold text-on-surface @3xs:text-3xl">{{
            value()
          }}</span>
          @if (unit()) {
            <span class="ee-data text-outline">{{ unit() }}</span>
          }
        }
      </div>
      @if (caption()) {
        <p [class]="captionClass()">{{ caption() }}</p>
      }
      <ng-content />
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemStatCardComponent {
  readonly label = input.required<string>();
  readonly icon = input<SymbolIconName>('query_stats');
  readonly value = input<string | number>('');
  readonly unit = input('');
  readonly caption = input('');
  readonly currency = input<CurrencyAmount | undefined>();
  readonly tone = input<StatCardTone>('default');

  protected cardClass(): string {
    const emphasis =
      this.tone() === 'primary' ? 'border-primary/30 shadow-[0_0_10px_rgba(236,185,19,0.1)]' : '';
    // A container, so a half-width tile on a phone gets smaller numbers (@3xs is 16rem).
    return `@container ee-glass h-full min-w-0 rounded-lg p-3 @3xs:p-inner-padding ${emphasis}`;
  }

  protected captionClass(): string {
    const toneClasses: Record<StatCardTone, string> = {
      default: 'text-on-surface-variant',
      primary: 'text-primary',
      good: 'text-tertiary-container',
      bad: 'text-error',
    };
    return `mt-2 ee-data break-words ${toneClasses[this.tone()]}`;
  }
}
