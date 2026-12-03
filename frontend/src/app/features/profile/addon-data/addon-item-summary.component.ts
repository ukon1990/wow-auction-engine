import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { AddonDataApiService } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { CopperToCurrencyPipe, CurrencyAmountComponent } from '@ui';

/** The signed-in player's own stock and recent trades of an item, from their addon uploads. */
@Component({
  selector: 'app-addon-item-summary',
  imports: [CopperToCurrencyPipe, CurrencyAmountComponent, DecimalPipe],
  template: `
    @if (visibleSummary(); as summary) {
      <section class="ee-glass grid gap-3 rounded-lg p-inner-padding">
        <div class="flex flex-wrap items-center gap-3">
          <h2 class="ee-section-heading text-on-surface" i18n="@@addonData.itemSummary.title">
            Your stock and sales
          </h2>
          <span
            class="rounded-full border border-white/10 px-3 py-1 text-xs text-on-surface-variant"
            i18n="@@addonData.itemSummary.private"
            >Only you see this</span
          >
        </div>
        <dl class="flex flex-wrap gap-6">
          <div class="grid gap-1">
            <dt class="ee-label text-outline" i18n="@@addonData.itemSummary.inStock">In stock</dt>
            <dd class="ee-data text-lg">{{ summary.inStock | number }}</dd>
            <!-- prettier-ignore -->
            <dd class="text-xs text-on-surface-variant" i18n="@@addonData.itemSummary.characters">{summary.characters, plural, =1 {On 1 character} other {On {{ summary.characters }} characters} }</dd>
          </div>
          <div class="grid gap-1">
            <dt class="ee-label text-outline" i18n="@@addonData.itemSummary.sold">Sold, 30 days</dt>
            <dd class="ee-data text-lg">{{ summary.sold | number }}</dd>
            @if (summary.avgSale != null) {
              <dd class="flex gap-1 text-xs text-on-surface-variant">
                <span i18n="@@addonData.itemSummary.average">Average</span>
                <ee-currency-amount [amount]="summary.avgSale | copperToCurrency" />
              </dd>
            }
          </div>
          <div class="grid gap-1">
            <dt class="ee-label text-outline" i18n="@@addonData.itemSummary.bought">
              Bought, 30 days
            </dt>
            <dd class="ee-data text-lg">{{ summary.bought | number }}</dd>
            @if (summary.avgBuy != null) {
              <dd class="flex gap-1 text-xs text-on-surface-variant">
                <span i18n="@@addonData.itemSummary.average">Average</span>
                <ee-currency-amount [amount]="summary.avgBuy | copperToCurrency" />
              </dd>
            }
          </div>
        </dl>
      </section>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddonItemSummaryComponent {
  private readonly api = inject(AddonDataApiService);
  private readonly user = inject(AuthService).user;
  private readonly realm = inject(RealmSelectionService).selected;

  readonly itemId = input.required<number>();

  private readonly summary = rxResource({
    params: () => {
      const gameVersion = this.realm()?.gameVersion ?? 'retail';
      return this.user() && gameVersion !== 'classic'
        ? { gameVersion, itemId: this.itemId() }
        : undefined;
    },
    stream: ({ params }) => this.api.getAddonItemSummary(params.gameVersion, params.itemId),
  });
  protected readonly visibleSummary = computed(() => {
    const summary = this.summary.hasValue() ? this.summary.value() : undefined;
    return summary && (summary.inStock > 0 || summary.posted > 0 || summary.bought > 0)
      ? summary
      : null;
  });
}
