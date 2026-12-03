import { DecimalPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';

import { AddonDataApiService, type AddonInventoryItemsInner } from '@api/generated';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import {
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  ItemStatCardComponent,
  LocaleDatePipe,
  SearchInputComponent,
  SelectInputComponent,
} from '@ui';
import {
  ADDON_HEADER,
  ADDON_NUMBER_HEADER,
  addonCharacterOptions,
  AddonDataFrameComponent,
  addonItemName,
  addonQuality,
  addonResource,
  injectAddonGameVersion,
} from './addon-data-frame.component';

@Component({
  selector: 'app-addon-inventory-page',
  imports: [
    AddonDataFrameComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DecimalPipe,
    ItemLinkComponent,
    ItemStatCardComponent,
    LocaleDatePipe,
    SearchInputComponent,
    SelectInputComponent,
    SORT_TABLE,
  ],
  template: `
    <app-addon-data-frame [gameVersion]="gameVersion()" [error]="inventory.error()">
      @if (inventory.value(); as data) {
        @if (data.importedAt) {
          <p class="text-sm text-on-surface-variant" i18n="@@addonData.inventory.importedAt">
            From the upload of {{ data.importedAt | eeDate: 'short' }}, valued at current prices.
          </p>
        }
        <div class="grid gap-4 sm:grid-cols-3">
          <ee-item-stat-card
            label="Value at market price"
            i18n-label="@@addonData.inventory.value"
            icon="payments"
            tone="primary"
            [currency]="data.totalValue | copperToCurrency"
            caption="Each character at its own realm's or house's prices"
            i18n-caption="@@addonData.inventory.valueCaption"
          />
          <ee-item-stat-card
            label="Gold on characters"
            i18n-label="@@addonData.inventory.money"
            icon="person"
            [currency]="data.money | copperToCurrency"
            [caption]="charactersCaption(data.characters.length)"
          />
          <ee-item-stat-card
            label="Items"
            i18n-label="@@addonData.inventory.items"
            icon="deployed_code"
            [value]="(data.itemCount | number) ?? ''"
            [caption]="unpricedCaption(data.unpricedCount)"
          />
        </div>
        <section class="grid gap-3 rounded-lg border border-white/10 bg-surface-container-high p-4">
          <div class="flex flex-wrap items-end gap-3">
            <ee-search-input
              class="min-w-0 flex-[1_1_260px]"
              [showLabel]="true"
              placeholder="Item name"
              i18n-placeholder="@@addonData.search.placeholder"
              [value]="search()"
              (valueChanged)="search.set($event)"
            />
            <ee-select-input
              label="Character"
              i18n-label="@@addonData.character"
              [options]="characterOptions()"
              [value]="character()"
              (valueChanged)="character.set($event)"
            />
            <ee-select-input
              label="Where"
              i18n-label="@@addonData.inventory.where"
              [options]="places"
              [value]="place()"
              (valueChanged)="place.set($event)"
            />
          </div>
          <div class="overflow-x-auto">
            <table
              class="w-full text-left text-sm"
              [appSortTable]="items()"
              [sortColumns]="columns"
              sortBy="value"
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
                    appSortHeader="bags"
                    i18n="@@addonData.inventory.bags"
                  >
                    Bags
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="bank"
                    i18n="@@addonData.inventory.bank"
                  >
                    Bank
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="warband"
                    i18n="@@addonData.inventory.warband"
                  >
                    Warband
                  </th>
                  <th
                    [class]="numberHeader"
                    scope="col"
                    appSortHeader="total"
                    i18n="@@addonData.inventory.total"
                  >
                    Total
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
                    appSortHeader="value"
                    i18n="@@addonData.inventory.itemValue"
                  >
                    Value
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
                    <td class="ee-data px-3 py-2 text-right">{{ item.bags | number }}</td>
                    <td class="ee-data px-3 py-2 text-right">{{ item.bank | number }}</td>
                    <td class="ee-data px-3 py-2 text-right">{{ item.warband | number }}</td>
                    <td class="ee-data px-3 py-2 text-right">{{ item.total | number }}</td>
                    @if (item.unitPrice != null) {
                      <td class="px-3 py-2 text-right">
                        <ee-currency-amount [amount]="item.unitPrice | copperToCurrency" />
                      </td>
                      <td class="px-3 py-2 text-right">
                        <ee-currency-amount [amount]="item.value | copperToCurrency" />
                      </td>
                    } @else {
                      <td class="px-3 py-2 text-right text-outline">—</td>
                      <td
                        class="px-3 py-2 text-right text-outline"
                        i18n="@@addonData.inventory.noPrice"
                      >
                        No price
                      </td>
                    }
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
          <p class="text-xs text-on-surface-variant" i18n="@@addonData.inventory.note">
            Forever characters are valued at their faction's Forever auction house. Items without a
            listing show "No price".
          </p>
        </section>
      }
    </app-addon-data-frame>
  `,
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddonInventoryPage {
  private readonly api = inject(AddonDataApiService);

  protected readonly gameVersion = injectAddonGameVersion();
  protected readonly character = linkedSignal({ source: this.gameVersion, computation: () => '' });
  protected readonly search = signal('');
  protected readonly place = signal('');
  protected readonly places = [
    { id: '', label: $localize`:@@addonData.inventory.where.all:Bags, bank and warband bank` },
    { id: 'bags', label: $localize`:@@addonData.inventory.where.bags:Bags` },
    { id: 'bank', label: $localize`:@@addonData.inventory.where.bank:Bank` },
    { id: 'warband', label: $localize`:@@addonData.inventory.where.warband:Warband bank` },
  ] as const;
  protected readonly inventory = addonResource(
    () => ({ gameVersion: this.gameVersion(), character: this.character() }),
    ({ gameVersion, character }) => this.api.getAddonInventory(gameVersion, character || undefined),
  );
  protected readonly items = computed(() => {
    const search = this.search().trim().toLowerCase();
    const place = this.place() as '' | 'bags' | 'bank' | 'warband';
    return (this.inventory.value()?.items ?? []).filter(
      (item) => (!place || item[place] > 0) && addonItemName(item).toLowerCase().includes(search),
    );
  });
  protected readonly characterOptions = computed(() =>
    addonCharacterOptions(this.inventory.value()?.characters.map(({ key }) => key)),
  );
  protected readonly columns: SortColumns<AddonInventoryItemsInner> = {
    item: addonItemName,
    bags: (item) => item.bags,
    bank: (item) => item.bank,
    warband: (item) => item.warband,
    total: (item) => item.total,
    unitPrice: (item) => item.unitPrice,
    value: (item) => (item.unitPrice == null ? null : item.value),
  };
  protected readonly itemName = addonItemName;
  protected readonly quality = addonQuality;
  protected readonly header = ADDON_HEADER;
  protected readonly numberHeader = ADDON_NUMBER_HEADER;

  // "Label: count" reads right in every locale without plural forms; the card caption is plain text.
  protected charactersCaption(count: number): string {
    return $localize`:@@addonData.inventory.moneyCaption:Characters: ${count}:count:`;
  }

  protected unpricedCaption(count: number): string {
    return $localize`:@@addonData.inventory.unpriced:Without a price: ${count}:count:`;
  }
}
