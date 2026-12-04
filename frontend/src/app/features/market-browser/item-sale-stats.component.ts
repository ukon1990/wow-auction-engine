import { DecimalPipe, isPlatformBrowser, PercentPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  PLATFORM_ID,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { GameDataApiService, type ItemSaleStats } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { gameVersionOf } from '@core/utils/forever-realm';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { CurseforgeLinkComponent } from '@shared/curseforge-link/curseforge-link.component';
import { CopperToCurrencyPipe, CurrencyAmountComponent, ItemStatCardComponent } from '@ui';

const SOURCE_LABELS: Record<ItemSaleStats.SourceEnum, string> = {
  own: $localize`:@@saleStats.source.own:Yours`,
  community: $localize`:@@saleStats.source.community:Community`,
  tsm: 'TSM',
  none: '',
};
const ESTIMATE_LABEL = $localize`:@@saleStats.source.estimate:Estimate`;

/**
 * Sale rate and average sale price cards, labelled by source; loaded in the browser for Retail and Forever. Without
 * own, community or TSM figures the sale rate falls back to [estimate], the house's snapshot estimate.
 */
@Component({
  selector: 'app-item-sale-stats',
  imports: [
    DataBuildComponent,
    CurseforgeLinkComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DecimalPipe,
    ItemStatCardComponent,
    PercentPipe,
    RouterLink,
  ],
  template: `
    @if (stats(); as stats) {
      <ee-item-stat-card
        [label]="label(saleRateLabel)"
        [value]="(saleRate() | percent: '1.0-0') ?? '—'"
      >
        @if (stats.source !== 'tsm') {
          <p class="mt-2 ee-data text-on-surface-variant">
            @if (stats.source === 'own') {
              <ng-container i18n="@@saleStats.own.caption">{stats.own!.posts, plural,
                =1 {Your 1 post, 30 days.}
                other {Your {{ stats.own!.posts | number }} posts, 30 days.}
              }</ng-container>
              @if (stats.community?.saleRate != null) {
                <ng-container i18n="@@saleStats.own.community">{stats.community!.players, plural,
                  =1 {Community: {{ stats.community!.saleRate | percent: '1.0-0' }} (1 player)}
                  other {
                    Community: {{ stats.community!.saleRate | percent: '1.0-0' }} ({{
                    stats.community!.players | number }} players)
                  }
                }</ng-container>
              }
            } @else if (stats.source === 'community') {
              <ng-container i18n="@@saleStats.community.players">{stats.community!.players, plural,
                =1 {From 1 player}
                other {From {{ stats.community!.players | number }} players}
              }</ng-container
              >,
              <ng-container i18n="@@saleStats.community.posts">{stats.community!.posts, plural,
                =1 {1 post, 30 days}
                other {{{ stats.community!.posts | number }} posts, 30 days}
              }</ng-container>
              <app-data-build class="ml-1" [dataBuild]="stats.community!.dataBuild" />
            } @else {
              <ng-container i18n="@@saleStats.belowMinimum">{stats.minPlayers, plural,
                =1 {From {{ stats.community?.players ?? 0 | number }} of 1 player needed.}
                other {
                  From {{ stats.community?.players ?? 0 | number }} of {{ stats.minPlayers | number
                  }} players needed.
                }
              }</ng-container>
              <a
                class="font-semibold text-primary underline"
                routerLink="/profile/addon-data"
                i18n="@@saleStats.contribute"
                >Contribute</a
              >
              ·
              <app-curseforge-link />
            }
          </p>
        }
      </ee-item-stat-card>
      <ee-item-stat-card
        [label]="label(avgSalePriceLabel)"
        icon="payments"
        value="—"
        [currency]="
          stats.avgSalePrice != null ? (stats.avgSalePrice | copperToCurrency) : undefined
        "
      >
        @if (stats.source === 'own' && stats.community?.avgSalePrice != null) {
          <p class="mt-2 ee-data text-on-surface-variant" i18n="@@saleStats.own.communityPrice">
            Community:
            <ee-currency-amount [amount]="stats.community!.avgSalePrice! | copperToCurrency" />
          </p>
        }
      </ee-item-stat-card>
    }
  `,
  host: { class: 'contents' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemSaleStatsComponent {
  private readonly api = inject(GameDataApiService);
  private readonly realm = inject(RealmSelectionService).selected;
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly itemId = input.required<number>();
  readonly region = input.required<'us' | 'eu' | 'kr' | 'tw'>();
  readonly estimate = input<number | null | undefined>(null);

  protected readonly saleRateLabel = $localize`:@@market.column.saleRate:Sale rate`;
  protected readonly avgSalePriceLabel = $localize`:@@saleStats.avgSalePrice:Avg. sale price`;

  private readonly resource = rxResource({
    params: () => {
      const gameVersion = gameVersionOf(this.realm());
      if (!this.browser || gameVersion === 'classic') return undefined;
      return { gameVersion, itemId: this.itemId(), region: this.region() };
    },
    stream: ({ params }) =>
      this.api.getItemSaleStats(params.itemId, params.gameVersion, params.region),
  });
  protected readonly stats = computed(() =>
    this.resource.hasValue() ? this.resource.value() : null,
  );

  protected readonly saleRate = computed(() => this.stats()?.saleRate ?? this.estimate() ?? null);

  protected label(name: string): string {
    const stats = this.stats();
    if (name === this.saleRateLabel && stats?.saleRate == null && this.estimate() != null) {
      return `${name} · ${ESTIMATE_LABEL}`;
    }
    const source = SOURCE_LABELS[stats?.source ?? 'none'];
    return source ? `${name} · ${source}` : name;
  }
}
