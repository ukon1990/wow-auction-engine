import { DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import type Highcharts from 'highcharts/esm/highcharts';

import {
  AddonDataApiService,
  AddonProfitDaysInner,
  type AddonProfitItemsInner,
} from '@api/generated';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import {
  ChartPanelComponent,
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  EE_FORMAT_LOCALE,
  ItemStatCardComponent,
  PillToggleComponent,
} from '@ui';
import {
  ADDON_HEADER,
  ADDON_NUMBER_HEADER,
  AddonDataFrameComponent,
  addonItemName,
  addonQuality,
  addonPeriodOptions,
  addonResource,
  injectAddonGameVersion,
} from './addon-data-frame.component';

const COPPER_PER_GOLD = 10_000;
const AXIS_STYLE = { color: 'var(--color-outline)' };
const ALL_DAYS = 3650;
const DAY_MS = 86_400_000;

@Component({
  selector: 'app-addon-profit-page',
  imports: [
    AddonDataFrameComponent,
    ChartPanelComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DecimalPipe,
    ItemLinkComponent,
    ItemStatCardComponent,
    PercentPipe,
    PillToggleComponent,
    SORT_TABLE,
  ],
  template: `
    <app-addon-data-frame [gameVersion]="gameVersion()" [error]="profit.error()">
      <ee-pill-toggle
        label="Period"
        i18n-label="@@addonData.period"
        [options]="periods"
        [value]="days()"
        (valueChange)="days.set($event)"
      />
      @if (profit.value(); as data) {
        <div class="grid gap-4 sm:grid-cols-3">
          <ee-item-stat-card
            label="Income"
            i18n-label="@@addonData.profit.income"
            icon="payments"
            tone="good"
            [currency]="data.income | copperToCurrency"
            [caption]="bySource(data.incomeBySource)"
          />
          <ee-item-stat-card
            label="Spent"
            i18n-label="@@addonData.profit.spent"
            icon="receipt_long"
            tone="bad"
            [currency]="data.spent | copperToCurrency"
            [caption]="bySource(data.spentBySource)"
          />
          <ee-item-stat-card
            label="Profit"
            i18n-label="@@addonData.profit.profit"
            icon="show_chart"
            tone="primary"
            [currency]="data.profit | copperToCurrency"
            [caption]="perDayCaption(data.profit, data.days)"
          />
        </div>
        <ee-chart-panel
          i18n-title="@@addonData.profit.chartTitle"
          title="Gold per day"
          [rangeLabel]="periodLabel()"
          [options]="chartOptions()"
          i18n-description="@@addonData.profit.chartHint"
          description="Income and spending per day from the addon's daily ledger, all characters. The totals are in the cards above."
        />
        <section class="grid gap-3 rounded-lg border border-white/10 bg-surface-container-high p-4">
          <h2 class="ee-section-heading text-on-surface" i18n="@@addonData.profit.byItem">
            By item
          </h2>
          <div class="overflow-x-auto">
            <table
              class="w-full text-left text-sm"
              [appSortTable]="data.items"
              [sortColumns]="columns"
              sortBy="profit"
              #table="sortTable"
            >
              <thead class="bg-surface-container-highest">
                <tr>
                  <th
                    [class]="header"
                    scope="col"
                    appSortHeader="item"
                    i18n="@@addonData.column.item"
                  >
                    Item
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="sold"
                    i18n="@@addonData.profit.sold"
                  >
                    Sold
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="avgSale"
                    i18n="@@addonData.profit.avgSale"
                  >
                    Avg sale
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="bought"
                    i18n="@@addonData.profit.bought"
                  >
                    Bought
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="avgBuy"
                    i18n="@@addonData.profit.avgBuy"
                  >
                    Avg buy
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="saleRate"
                    i18n="@@addonData.profit.saleRate"
                  >
                    Sale rate
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="profit"
                    i18n="@@addonData.profit.profit"
                  >
                    Profit
                  </th>
                </tr>
              </thead>
              <tbody>
                @for (item of table.rows(); track item.itemId) {
                  <tr class="border-t border-white/5">
                    <td class="px-3 py-2">
                      <app-item-link
                        [itemId]="item.itemId"
                        [name]="itemName(item)"
                        [quality]="quality(item.quality)"
                        [iconUrl]="item.mediaUrl"
                        [showIcon]="true"
                      />
                    </td>
                    <td class="ee-data px-3 py-2 text-right">{{ item.sold | number }}</td>
                    <td class="px-3 py-2 text-right">
                      <ee-currency-amount [amount]="item.avgSale | copperToCurrency" />
                    </td>
                    <td class="ee-data px-3 py-2 text-right">{{ item.bought | number }}</td>
                    <td class="px-3 py-2 text-right">
                      <ee-currency-amount [amount]="item.avgBuy | copperToCurrency" />
                    </td>
                    <td class="ee-data px-3 py-2 text-right">
                      {{ item.saleRate == null ? '—' : (item.saleRate | percent) }}
                    </td>
                    <td class="px-3 py-2 text-right">
                      <ee-currency-amount [amount]="item.profit | copperToCurrency" />
                    </td>
                  </tr>
                } @empty {
                  <tr>
                    <td
                      class="px-3 py-6 text-center text-outline"
                      colspan="7"
                      i18n="@@addonData.noMatches"
                    >
                      Nothing matches these filters.
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>
      }
    </app-addon-data-frame>
  `,
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddonProfitPage {
  private readonly api = inject(AddonDataApiService);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);

  protected readonly periods = addonPeriodOptions();
  protected readonly gameVersion = injectAddonGameVersion();
  protected readonly days = signal('30');
  protected readonly profit = addonResource(
    () => ({ gameVersion: this.gameVersion(), days: Number(this.days()) }),
    ({ gameVersion, days }) => this.api.getAddonProfit(gameVersion, days),
  );
  protected readonly chartOptions = computed((): Highcharts.Options => {
    const days = this.profit.value()?.days ?? [];
    const column = (
      name: string,
      color: string,
      copper: (day: AddonProfitDaysInner) => number,
    ) => ({
      type: 'column' as const,
      name,
      color,
      data: days.map((day) => [Date.parse(day.day), Math.round(copper(day) / COPPER_PER_GOLD)]),
    });
    return {
      chart: { type: 'column' },
      legend: {
        enabled: true,
        itemStyle: AXIS_STYLE,
        itemHoverStyle: { color: 'var(--color-on-surface)' },
      },
      tooltip: { enabled: true, shared: true, valueSuffix: ' g', xDateFormat: '%e %b %Y' },
      xAxis: {
        type: 'datetime',
        categories: undefined,
        title: { text: $localize`:@@addonData.profit.axisDay:Day`, style: AXIS_STYLE },
        labels: { format: '{value:%e %b}', style: AXIS_STYLE },
      },
      yAxis: {
        min: 0,
        title: { text: $localize`:@@addonData.profit.axisGold:Gold`, style: AXIS_STYLE },
        labels: { style: AXIS_STYLE },
      },
      series: [
        column(this.incomeLabel, 'var(--color-tertiary-container)', (day) => day.income),
        column(this.spentLabel, 'var(--color-error)', (day) => day.spent),
      ],
    };
  });
  protected readonly periodLabel = computed(
    () => this.periods.find(({ id }) => id === this.days())?.label ?? '',
  );
  protected readonly columns: SortColumns<AddonProfitItemsInner> = {
    item: addonItemName,
    sold: (item) => item.sold,
    avgSale: (item) => item.avgSale,
    bought: (item) => item.bought,
    avgBuy: (item) => item.avgBuy,
    saleRate: (item) => item.saleRate,
    profit: (item) => item.profit,
  };
  protected readonly itemName = addonItemName;
  protected readonly quality = addonQuality;
  protected readonly header = ADDON_HEADER;
  protected readonly numberHeader = ADDON_NUMBER_HEADER;

  private readonly incomeLabel = $localize`:@@addonData.profit.income:Income`;
  private readonly spentLabel = $localize`:@@addonData.profit.spent:Spent`;

  /** "Auction 151,000 g · Vendor 18,020 g", largest first. */
  protected bySource(amounts: Readonly<Record<string, number>>): string {
    return Object.entries(amounts)
      .filter(([, copper]) => copper > 0)
      .sort(([, left], [, right]) => right - left)
      .map(([source, copper]) => `${sourceLabel(source)} ${this.gold(copper)}`)
      .join(' · ');
  }

  /** Profit over the selected period's days; "All" spans the first to the last day with data. */
  protected perDayCaption(profit: number, days: readonly AddonProfitDaysInner[]): string {
    const period = Number(this.days());
    const span =
      period === ALL_DAYS && days.length
        ? (Date.parse(days.at(-1)!.day) - Date.parse(days[0]!.day)) / DAY_MS + 1
        : period;
    const perDay = this.gold(profit / span);
    return $localize`:@@addonData.profit.perDay:${perDay}:perDay: per day`;
  }

  private gold(copper: number): string {
    return `${Math.round(copper / COPPER_PER_GOLD).toLocaleString(this.formatLocale())} g`;
  }
}

function sourceLabel(source: string): string {
  switch (source) {
    case 'auction':
      return $localize`:@@addonData.source.auction:Auction`;
    case 'vendor':
      return $localize`:@@addonData.source.vendor:Vendor`;
    case 'mail':
      return $localize`:@@addonData.source.mail:Mail`;
    case 'loot':
      return $localize`:@@addonData.source.loot:Loot`;
    case 'quest':
      return $localize`:@@addonData.source.quest:Quests`;
    default:
      return $localize`:@@addonData.source.other:Other`;
  }
}
