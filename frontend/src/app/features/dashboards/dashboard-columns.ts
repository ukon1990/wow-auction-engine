import type { ColumnDef } from '@tanstack/angular-table';
import { flexRenderComponent } from '@tanstack/angular-table';

import {
  AuctionMarketSearchRow,
  CraftingMarketSearchRow,
  DashboardDefinition,
  DashboardRows,
} from '@api/generated';
import { toMarketRow } from '@core/mappers/auction-mapper';
import { toCraftingRow } from '@core/mappers/crafting-mapper';
import type { CraftingTableRow } from '@features/crafting/crafting-browser.models';
import { createCraftingBrowserTableColumns } from '@features/crafting/crafting-browser-table.columns';
import { createMarketBrowserTableColumns } from '@features/market-browser/market-browser-table.columns';
import {
  copperToCurrencyAmount,
  CurrencyAmountComponent,
  formatQuality,
  MarketItemRow,
  SortingState,
} from '@ui';

import { fieldLabel } from './dashboard-labels';

export type DashboardMarketRow = MarketItemRow & {
  readonly tsmMarketValue: number | null;
  readonly tsmHistorical: number | null;
  readonly usualPrice: number | null;
  readonly vendorSellPrice: number | null;
  readonly expansionName: string | null;
};

export type DashboardCraftingRow = CraftingTableRow & { readonly craftedQuantity: number };

export type DashboardRow = DashboardMarketRow | DashboardCraftingRow;

type DashboardColumn = ColumnDef<DashboardRow, unknown>;

/**
 * Field ids whose browser column has another id, and that id; other ids (saleRate, soldPerDay) are the column id.
 */
const BROWSER_COLUMN_IDS: Record<DashboardDefinition.SourceEnum, Record<string, string>> = {
  market: {
    item: 'itemName',
    price: 'selectedPrice',
    quantity: 'selectedQuantity',
    tsmSaleRate: 'saleRate',
    tsmSoldPerDay: 'soldPerDay',
  },
  crafting: {
    item: 'itemName',
    reagentCost: 'reagentCost',
    outputPrice: 'outputPrice',
    profit: 'profit',
    roi: 'roiPercent',
  },
};

/** The table column id for a definition field id (sort state uses it too). */
export function dashboardColumnId(source: DashboardDefinition.SourceEnum, fieldId: string): string {
  return BROWSER_COLUMN_IDS[source][fieldId] ?? fieldId;
}

/**
 * Columns in definition order; ids without a column are skipped. Header sorting is off: the definition sorts.
 * With `previewValues` (cards): the item, then that many number or gold columns (text columns are left out).
 */
export function createDashboardColumns(
  definition: DashboardDefinition,
  locale: string,
  previewValues?: number,
): DashboardColumn[] {
  const available = new Map(
    [...browserColumns(definition.source), ...extraColumns(locale)].map((column) => [
      column.id,
      column,
    ]),
  );
  const fields =
    previewValues === undefined
      ? definition.columns
      : ['item', ...definition.columns.filter((fieldId) => fieldId !== 'item')];
  const columns = fields
    .map((fieldId) => available.get(dashboardColumnId(definition.source, fieldId)))
    .filter((column): column is DashboardColumn => column !== undefined)
    // tsmSaleRate and saleRate (and the sold per day pair) share the browser column, which shows TSM, else ours.
    .filter((column, index, all) => all.indexOf(column) === index)
    .map((column) => ({ ...column, enableSorting: false }));
  if (previewValues === undefined) return columns;
  const [item, ...rest] = columns;
  const values = rest.filter(
    (column) => (column.meta as { align?: string } | undefined)?.align === 'right',
  );
  return [item, ...values.slice(0, previewValues)];
}

export function dashboardSorting(definition: DashboardDefinition): SortingState {
  const sort = definition.sort;
  if (!sort) return [];
  return [
    { id: dashboardColumnId(definition.source, sort.field), desc: sort.direction === 'desc' },
  ];
}

export function dashboardGridTemplate(columns: readonly DashboardColumn[]): string {
  return columns.map((column) => (column.meta as { gridTrack: string }).gridTrack).join(' ');
}

export function toDashboardRows(rows: DashboardRows | null | undefined): DashboardRow[] {
  if (!rows) return [];
  return rows.source === 'market'
    ? (rows.marketRows ?? []).map(toDashboardMarketRow)
    : (rows.craftingRows ?? []).map(toDashboardCraftingRow);
}

function toDashboardMarketRow(row: AuctionMarketSearchRow): DashboardMarketRow {
  return {
    ...toMarketRow(row),
    tsmMarketValue: row.tsmMarketValue ?? null,
    tsmHistorical: row.tsmHistorical ?? null,
    usualPrice: row.usualPrice ?? null,
    vendorSellPrice: row.vendorSellPrice ?? null,
    expansionName: row.item.expansion?.name ?? null,
  };
}

function toDashboardCraftingRow(row: CraftingMarketSearchRow): DashboardCraftingRow {
  return { ...toCraftingRow(row), craftedQuantity: row.craftedQuantity };
}

function browserColumns(source: DashboardDefinition.SourceEnum): DashboardColumn[] {
  const columns =
    source === 'market' ? createMarketBrowserTableColumns() : createCraftingBrowserTableColumns();
  return columns as DashboardColumn[];
}

function extraColumns(locale: string): DashboardColumn[] {
  const numberFormat = new Intl.NumberFormat(locale, { maximumFractionDigits: 1 });
  return [
    // Our market value: the 25th-percentile listing price, else the cheapest listing.
    currencyColumn('marketValue', (row) => {
      const market = row as DashboardMarketRow;
      return market.p25PriceCopper ?? market.listingPriceCopper ?? null;
    }),
    currencyColumn('tsmMarketValue', (row) => (row as DashboardMarketRow).tsmMarketValue),
    currencyColumn('tsmHistorical', (row) => (row as DashboardMarketRow).tsmHistorical),
    currencyColumn('otherFactionPrice', (row) => {
      const prices = ((row as DashboardMarketRow).factionPrices ?? []).flatMap(
        (price) => price.priceCopper ?? [],
      );
      return prices.length ? Math.min(...prices) : null;
    }),
    currencyColumn('usualPrice', (row) => (row as DashboardMarketRow).usualPrice),
    currencyColumn('vendorSellPrice', (row) => (row as DashboardMarketRow).vendorSellPrice),
    textColumn('itemQuality', (row) => formatQuality((row as DashboardMarketRow).quality), 'left'),
    textColumn('itemClass', (row) => (row as DashboardMarketRow).itemClassName ?? null, 'left'),
    textColumn(
      'itemSubclass',
      (row) => (row as DashboardMarketRow).itemSubclassName ?? null,
      'left',
    ),
    textColumn('expansion', (row) => (row as DashboardMarketRow).expansionName, 'left'),
    textColumn('profession', (row) => (row as DashboardCraftingRow).professionName, 'left'),
    textColumn(
      'craftedQuantity',
      (row) => numberFormat.format((row as DashboardCraftingRow).craftedQuantity),
      'right',
    ),
    textColumn(
      'outputListingAgeHours',
      (row) => formatOptional(numberFormat, (row as DashboardCraftingRow).outputListingAgeHours),
      'right',
    ),
  ];
}

function formatOptional(
  format: Intl.NumberFormat,
  value: number | null | undefined,
): string | null {
  return value == null ? null : format.format(value);
}

function meta(id: string, align: 'left' | 'right') {
  return {
    align,
    gridTrack: 'minmax(5.5rem, max-content)',
    cardRole: align === 'left' ? 'detail' : 'metric',
    cardLabel: fieldLabel(id),
    cardPriority: 60,
  } as const;
}

function currencyColumn(id: string, copper: (row: DashboardRow) => number | null): DashboardColumn {
  return {
    id,
    accessorFn: copper,
    header: fieldLabel(id),
    meta: meta(id, 'right'),
    cell: (info) => {
      const value = info.getValue() as number | null;
      return value == null
        ? '—'
        : flexRenderComponent(CurrencyAmountComponent, {
            inputs: { amount: copperToCurrencyAmount(value) },
          });
    },
  };
}

function textColumn(
  id: string,
  text: (row: DashboardRow) => string | null,
  align: 'left' | 'right',
): DashboardColumn {
  return {
    id,
    accessorFn: text,
    header: fieldLabel(id),
    meta: meta(id, align),
    cell: (info) => (info.getValue() as string | null) ?? '—',
  };
}
