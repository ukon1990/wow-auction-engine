import { DecimalPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';

import { AddonDataApiService, AddonLedgerPageEventsInner } from '@api/generated';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import {
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  LocaleDatePipe,
  PaginationComponent,
  SelectInputComponent,
} from '@ui';
import {
  ADDON_HEADER,
  ADDON_NUMBER_HEADER,
  addonCharacterOptions,
  AddonDataFrameComponent,
  addonItemName,
  addonQuality,
  addonPeriodOptions,
  addonResource,
  injectAddonGameVersion,
} from './addon-data-frame.component';

type Kind = AddonLedgerPageEventsInner.KindEnum;

const PAGE_SIZE = 50;
const INCOME_KINDS = new Set<Kind>(['sell', 'vendor']);

@Component({
  selector: 'app-addon-sales-page',
  imports: [
    AddonDataFrameComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DecimalPipe,
    ItemLinkComponent,
    LocaleDatePipe,
    PaginationComponent,
    SelectInputComponent,
    SORT_TABLE,
  ],
  template: `
    <app-addon-data-frame [gameVersion]="gameVersion()" [error]="ledger.error()">
      <section class="grid gap-3 rounded-lg border border-white/10 bg-surface-container-high p-4">
        <div class="flex flex-wrap items-end gap-3">
          <ee-select-input
            label="Period"
            i18n-label="@@addonData.period"
            [options]="periods"
            [value]="days()"
            (valueChanged)="days.set($event)"
          />
          <ee-select-input
            label="Character"
            i18n-label="@@addonData.character"
            [options]="characterOptions()"
            [value]="character()"
            (valueChanged)="character.set($event)"
          />
        </div>
        <div
          class="flex flex-wrap gap-2"
          role="group"
          aria-label="Kind"
          i18n-aria-label="@@addonData.ledger.kinds"
        >
          @for (kind of allKinds; track kind) {
            <button
              type="button"
              [class]="
                'min-h-11 rounded-full border px-3 text-sm ' +
                (kinds().includes(kind)
                  ? 'border-primary text-primary'
                  : 'border-white/10 text-on-surface-variant')
              "
              [attr.aria-pressed]="kinds().includes(kind)"
              (click)="toggleKind(kind)"
            >
              {{ kindLabel(kind) }}
              <span class="ee-data">{{ ledger.value()?.kindCounts?.[kind] ?? 0 | number }}</span>
            </button>
          }
        </div>
        <div class="overflow-x-auto">
          <table
            class="w-full text-left text-sm"
            [appSortTable]="events()"
            [sortColumns]="columns"
            sortBy="when"
            #table="sortTable"
          >
            <thead class="bg-surface-container-highest">
              <tr>
                <th
                  [class]="header"
                  scope="col"
                  appSortHeader="when"
                  i18n="@@addonData.ledger.when"
                >
                  When
                </th>
                <th
                  [class]="header"
                  scope="col"
                  appSortHeader="kind"
                  i18n="@@addonData.ledger.kind"
                >
                  Kind
                </th>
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
                  appSortHeader="quantity"
                  i18n="@@addonData.ledger.quantity"
                >
                  Qty
                </th>
                <th
                  [class]="numberHeader"
                  scope="col"
                  appSortHeader="unitPrice"
                  i18n="@@addonData.column.unit"
                >
                  Unit price
                </th>
                <th
                  [class]="numberHeader"
                  scope="col"
                  appSortHeader="total"
                  i18n="@@addonData.ledger.total"
                >
                  Total
                </th>
                <th
                  [class]="numberHeader"
                  scope="col"
                  appSortHeader="net"
                  i18n="@@addonData.ledger.net"
                >
                  After cut
                </th>
                <th
                  [class]="header"
                  scope="col"
                  appSortHeader="character"
                  i18n="@@addonData.character"
                >
                  Character
                </th>
              </tr>
            </thead>
            <tbody>
              @for (event of table.rows(); track $index) {
                <tr class="border-t border-white/5">
                  <td class="ee-data whitespace-nowrap px-3 py-2">
                    {{ event.ts | eeDate: 'short' }}
                  </td>
                  <td [class]="'px-3 py-2 font-semibold ' + kindTone(event.kind)">
                    {{ kindLabel(event.kind) }}
                  </td>
                  <td class="px-3 py-2">
                    <app-item-link
                      [itemId]="event.itemId"
                      [name]="itemName(event)"
                      [quality]="quality(event.quality)"
                      [iconUrl]="event.mediaUrl"
                      [showIcon]="true"
                    />
                  </td>
                  <td class="ee-data px-3 py-2 text-right">{{ event.quantity | number }}</td>
                  <td class="px-3 py-2 text-right">
                    <ee-currency-amount [amount]="event.unitCopper | copperToCurrency" />
                  </td>
                  <td class="px-3 py-2 text-right">
                    <ee-currency-amount [amount]="event.totalCopper | copperToCurrency" />
                  </td>
                  <td class="px-3 py-2 text-right">
                    @if (event.kind === 'expired' && event.depositCopper) {
                      <span class="inline-flex items-center gap-1 text-error">
                        <ee-currency-amount [amount]="-event.depositCopper | copperToCurrency" />
                        <span i18n="@@addonData.ledger.deposit">deposit</span>
                      </span>
                    } @else {
                      <ee-currency-amount [amount]="event.netCopper | copperToCurrency" />
                    }
                  </td>
                  <td class="px-3 py-2">{{ event.character }}</td>
                </tr>
              } @empty {
                <tr>
                  <td class="px-3 py-6 text-center text-outline" colspan="8">
                    @if (kinds().length) {
                      <ng-container i18n="@@addonData.noMatches"
                        >Nothing matches these filters.</ng-container
                      >
                    } @else {
                      <ng-container i18n="@@addonData.ledger.noKinds"
                        >Choose at least one kind.</ng-container
                      >
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        @if (pageState(); as state) {
          <p class="text-xs text-on-surface-variant" i18n="@@addonData.ledger.sortPage">
            Sorting a column sorts this page.
          </p>
          <ee-pagination
            class="ee-data text-on-surface-variant"
            [pageState]="state"
            (pageChange)="page.set($event)"
          />
        }
        <p class="text-xs text-on-surface-variant" i18n="@@addonData.ledger.note">
          Buyer names are never uploaded. Entries that were uploaded before are not added twice.
        </p>
      </section>
    </app-addon-data-frame>
  `,
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddonSalesPage {
  private readonly api = inject(AddonDataApiService);

  protected readonly allKinds = Object.values(AddonLedgerPageEventsInner.KindEnum);
  protected readonly periods = addonPeriodOptions();
  protected readonly gameVersion = injectAddonGameVersion();
  protected readonly character = linkedSignal({ source: this.gameVersion, computation: () => '' });
  protected readonly days = signal('30');
  protected readonly kinds = signal<readonly Kind[]>(this.allKinds);
  private readonly filters = computed(() => ({
    gameVersion: this.gameVersion(),
    days: Number(this.days()),
    kinds: this.kinds(),
    character: this.character(),
  }));
  protected readonly page = linkedSignal({ source: this.filters, computation: () => 0 });

  /** No kind chosen means no rows, so nothing is asked. */
  protected readonly ledger = addonResource(
    () => (this.kinds().length ? { ...this.filters(), page: this.page() } : undefined),
    ({ gameVersion, days, kinds, character, page }) =>
      this.api.getAddonLedger(
        gameVersion,
        days,
        [...kinds],
        character || undefined,
        undefined,
        page,
        PAGE_SIZE,
      ),
  );
  protected readonly events = computed(() =>
    this.kinds().length ? (this.ledger.value()?.events ?? []) : [],
  );
  protected readonly characterOptions = computed(() =>
    addonCharacterOptions(this.ledger.value()?.characters),
  );
  protected readonly pageState = computed(() => {
    const total = this.ledger.value()?.total ?? 0;
    return this.kinds().length && total > PAGE_SIZE
      ? {
          page: this.page(),
          pageSize: PAGE_SIZE,
          totalItems: total,
          totalPages: Math.ceil(total / PAGE_SIZE),
        }
      : null;
  });
  protected readonly columns: SortColumns<AddonLedgerPageEventsInner> = {
    when: (event) => Date.parse(event.ts),
    kind: (event) => this.kindLabel(event.kind),
    item: addonItemName,
    quantity: (event) => event.quantity,
    unitPrice: (event) => event.unitCopper,
    total: (event) => event.totalCopper,
    net: (event) =>
      event.kind === 'expired' && event.depositCopper ? -event.depositCopper : event.netCopper,
    character: (event) => event.character,
  };
  protected readonly itemName = addonItemName;
  protected readonly quality = addonQuality;
  protected readonly header = ADDON_HEADER;
  protected readonly numberHeader = ADDON_NUMBER_HEADER;

  protected toggleKind(kind: Kind): void {
    this.kinds.update((kinds) =>
      kinds.includes(kind) ? kinds.filter((item) => item !== kind) : [...kinds, kind],
    );
  }

  protected kindTone(kind: Kind): string {
    if (INCOME_KINDS.has(kind)) return 'text-tertiary-container';
    return kind === 'buy' ? 'text-error' : 'text-on-surface-variant';
  }

  protected kindLabel(kind: Kind): string {
    switch (kind) {
      case 'sell':
        return $localize`:@@addonData.kind.sell:Sold`;
      case 'buy':
        return $localize`:@@addonData.kind.buy:Bought`;
      case 'expired':
        return $localize`:@@addonData.kind.expired:Expired`;
      case 'cancel':
        return $localize`:@@addonData.kind.cancel:Cancelled`;
      default:
        return $localize`:@@addonData.kind.vendor:Vendor`;
    }
  }
}
