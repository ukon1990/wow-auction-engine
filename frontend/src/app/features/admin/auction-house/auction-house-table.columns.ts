import { AuctionHouse, AuctionHousePageSortBy } from '@api/generated';
import { ColumnDef, flexRenderComponent } from '@tanstack/angular-table';
import { DateTimeColumnComponent } from '@ui';
import { AuctionHouseActionsCellComponent } from './auction-house-actions-cell.component';
import { delayLabel } from './auction-house-display';
import { AuctionHouseNextUpdateCellComponent } from './auction-house-next-update-cell.component';

export interface AuctionHouseActions {
  onDetails: (house: AuctionHouse) => void;
  onUpdateNow: (house: AuctionHouse) => void;
  onToggleAutoUpdate: (house: AuctionHouse) => void;
  isSaving: (house: AuctionHouse) => boolean;
}

export function createAuctionHouseColumns(
  actions: AuctionHouseActions,
): ColumnDef<AuctionHouse, unknown>[] {
  return [
    {
      id: 'connectedRealmId',
      accessorKey: 'connectedRealmId',
      header: $localize`:@@admin.auction-house.column.id:ID`,
      enableSorting: false,
      meta: {
        gridTrack: '3.5rem',
        cardRole: 'detail',
        cardLabel: $localize`:@@admin.auction-house.column.id:ID`,
      },
    },
    {
      id: AuctionHousePageSortBy.Region,
      accessorKey: 'region',
      header: $localize`:@@admin.auction-house.column.region:Region`,
      meta: {
        gridTrack: '5rem',
        cardRole: 'detail',
        cardLabel: $localize`:@@admin.auction-house.column.region:Region`,
      },
    },
    {
      id: AuctionHousePageSortBy.Name,
      header: $localize`:@@admin.auction-house.column.realms:Realms`,
      accessorFn: (house) => house.realms,
      meta: { gridTrack: 'minmax(9rem, 2fr)', cardRole: 'primary' },
      cell: (info) => {
        const names = (info.row.original.realms ?? []).map((realm) => realm.name);
        return names.length > 2
          ? `${names.slice(0, 2).join(', ')} +${names.length - 2}`
          : names.join(', ') || '—';
      },
    },
    {
      id: AuctionHousePageSortBy.LastModified,
      accessorKey: 'lastModified',
      header: $localize`:@@admin.auction-house.column.lastModified:Updated at`,
      meta: {
        gridTrack: '8rem',
        cardRole: 'detail',
        cardLabel: $localize`:@@admin.auction-house.column.lastModified:Updated at`,
      },
      cell: () => flexRenderComponent(DateTimeColumnComponent),
    },
    {
      id: AuctionHousePageSortBy.NextUpdate,
      accessorKey: 'nextUpdate',
      header: $localize`:@@admin.auction-house.column.nextUpdate:Next update`,
      meta: {
        gridTrack: '8rem',
        cardRole: 'detail',
        cardLabel: $localize`:@@admin.auction-house.column.nextUpdate:Next update`,
      },
      cell: () => flexRenderComponent(AuctionHouseNextUpdateCellComponent),
    },
    {
      id: AuctionHousePageSortBy.AvgDelay,
      accessorKey: 'avgDelay',
      header: $localize`:@@admin.auction-house.column.delays:Delay (min / avg / max)`,
      meta: {
        gridTrack: '13rem',
        cardRole: 'detail',
        cardLabel: $localize`:@@admin.auction-house.column.delays:Delay (min / avg / max)`,
      },
      cell: (info) => delayLabel(info.row.original),
    },
    {
      id: 'autoUpdate',
      accessorKey: 'autoUpdate',
      header: $localize`:@@admin.auction-house.column.autoUpdate:Auto update`,
      enableSorting: false,
      meta: {
        gridTrack: '5rem',
        cardRole: 'detail',
        cardLabel: $localize`:@@admin.auction-house.column.autoUpdate:Auto update`,
      },
      cell: (info) =>
        info.row.original.autoUpdate
          ? $localize`:@@admin.auction-house.enabled:Enabled`
          : $localize`:@@admin.auction-house.disabled:Disabled`,
    },
    {
      id: 'actions',
      header: $localize`:@@admin.auction-house.actions:Actions`,
      enableSorting: false,
      meta: { gridTrack: '3.5rem', cardRole: 'detail', ...actions },
      cell: () => flexRenderComponent(AuctionHouseActionsCellComponent),
    },
  ];
}
