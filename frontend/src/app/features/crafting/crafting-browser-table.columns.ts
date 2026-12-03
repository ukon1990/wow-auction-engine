import type { ColumnDef } from '@tanstack/angular-table';
import { flexRenderComponent } from '@tanstack/angular-table';

import { destroyColumns } from '@shared/destroy-source/destroy-cell.component';

import { CraftingCurrencyCellComponent } from './crafting-currency-cell.component';
import { CraftingItemCellComponent } from './crafting-item-cell.component';
import { CraftingPercentCellComponent } from './crafting-percent-cell.component';
import type { CraftingTableRow } from './crafting-browser.models';

type ColumnMeta = {
  readonly align: 'left' | 'right';
  readonly gridTrack: string;
  readonly cardRole: 'primary' | 'metric' | 'detail';
  readonly cardLabel?: string;
  readonly cardPriority: number;
};

const GRID_HEADER =
  'grid w-full gap-4 border-b border-white/10 bg-surface-container-high px-container-padding py-4 ee-label text-outline';

const GRID_ROW =
  'grid w-full items-center gap-4 px-container-padding py-3 text-left transition hover:bg-white/5 select-text';

const GRID_ROW_SKELETON = 'grid w-full items-center gap-4 px-container-padding py-3 text-left';

export function craftingBrowserHeaderRowClass(): string {
  return GRID_HEADER;
}

export function craftingBrowserRowClass(): string {
  return GRID_ROW;
}

export function craftingBrowserSkeletonRowClass(): string {
  return GRID_ROW_SKELETON;
}

export function craftingBrowserRowGridTemplateColumns(
  columns: readonly ColumnDef<CraftingTableRow, unknown>[],
): string {
  return columns.map((column) => (column.meta as ColumnMeta).gridTrack).join(' ');
}

/** [cardView]: one "Destroy" line instead of the destroy value and profit columns. */
export function createCraftingBrowserTableColumns(
  cardView = false,
): ColumnDef<CraftingTableRow, unknown>[] {
  return [
    {
      id: 'itemName',
      accessorKey: 'craftedItemName',
      header: $localize`:@@crafting.column.item:Item`,
      meta: {
        align: 'left',
        gridTrack: 'minmax(11rem, 1fr)',
        cardRole: 'primary',
        cardPriority: 0,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingItemCellComponent),
    },
    {
      id: 'reagentCost',
      accessorKey: 'reagentCostCopper',
      header: $localize`:@@crafting.column.materialCost:Mat. cost`,
      meta: {
        align: 'right',
        gridTrack: 'minmax(7rem, 9rem)',
        cardRole: 'metric',
        cardLabel: $localize`:@@crafting.column.materialCost:Mat. cost`,
        cardPriority: 30,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingCurrencyCellComponent),
    },
    {
      id: 'outputPrice',
      accessorKey: 'outputPriceCopper',
      header: $localize`:@@crafting.column.buyout:Buyout`,
      meta: {
        align: 'right',
        gridTrack: 'minmax(7rem, 9rem)',
        cardRole: 'metric',
        cardLabel: $localize`:@@crafting.column.buyout:Buyout`,
        cardPriority: 20,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingCurrencyCellComponent),
    },
    {
      id: 'profit',
      accessorKey: 'profitCopper',
      header: $localize`:@@crafting.column.profit:Profit`,
      meta: {
        align: 'right',
        gridTrack: 'minmax(7rem, 9rem)',
        cardRole: 'metric',
        cardLabel: $localize`:@@crafting.column.profit:Profit`,
        cardPriority: 10,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingCurrencyCellComponent),
    },
    {
      id: 'roiPercent',
      accessorKey: 'roiPercent',
      header: $localize`:@@crafting.column.roi:ROI`,
      meta: {
        align: 'right',
        gridTrack: '5.5rem',
        cardRole: 'metric',
        cardLabel: $localize`:@@crafting.column.roi:ROI`,
        cardPriority: 40,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingPercentCellComponent),
    },
    ...destroyColumns<CraftingTableRow>(
      cardView,
      $localize`:@@destroy.column.profit:Destroy profit`,
      42,
    ),
    {
      id: 'outputPriceChangePercent',
      accessorKey: 'outputPriceChangePercent',
      header: $localize`:@@market.column.change24h:24h`,
      meta: {
        align: 'right',
        gridTrack: '5rem',
        cardRole: 'metric',
        cardLabel: $localize`:@@market.column.change24h:24h`,
        cardPriority: 25,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingPercentCellComponent),
    },
    {
      id: 'listingQuantity',
      accessorKey: 'listingQuantity',
      header: $localize`:@@market.column.quantity:Quantity`,
      meta: {
        align: 'right',
        gridTrack: '7.5rem',
        cardRole: 'metric',
        cardLabel: $localize`:@@market.column.quantity:Quantity`,
        cardPriority: 45,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingPercentCellComponent),
    },
    {
      id: 'saleRate',
      accessorKey: 'saleRate',
      header: $localize`:@@crafting.column.saleRate:Sale rate`,
      meta: {
        align: 'right',
        gridTrack: '6.5rem',
        cardRole: 'metric',
        cardLabel: $localize`:@@crafting.column.saleRate:Sale rate`,
        cardPriority: 55,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingPercentCellComponent),
    },
    {
      id: 'soldPerDay',
      accessorKey: 'soldPerDay',
      header: $localize`:@@crafting.column.soldPerDay:Avg sold/day`,
      meta: {
        align: 'right',
        gridTrack: '7.5rem',
        cardRole: 'metric',
        cardLabel: $localize`:@@crafting.column.soldPerDay:Avg sold/day`,
        cardPriority: 56,
      } satisfies ColumnMeta,
      cell: () => flexRenderComponent(CraftingPercentCellComponent),
    },
  ];
}
