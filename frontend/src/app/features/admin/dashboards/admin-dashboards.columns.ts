import { Signal } from '@angular/core';
import { ColumnDef, createColumnHelper, flexRenderComponent } from '@tanstack/angular-table';

import { Dashboard, Realm } from '@api/generated';
import { sourceLabel } from '@features/dashboards/dashboard-labels';

import { AdminDashboardCellComponent } from './admin-dashboard-cell.component';

export interface AdminDashboardTableActions {
  readonly realm: Signal<Realm | null>;
  readonly move: (dashboard: Dashboard, offset: -1 | 1) => void;
  readonly togglePublished: (dashboard: Dashboard) => void;
  /** Ids whose publish toggle is in flight; their button is disabled meanwhile. */
  readonly publishing: Signal<ReadonlySet<number>>;
  readonly remove: (dashboard: Dashboard) => void;
}

export type AdminDashboardColumnMeta = AdminDashboardTableActions & {
  readonly align: 'left' | 'right';
  readonly gridTrack: string;
};

/** Columns of the admin default-dashboard table; every cell but Source renders `AdminDashboardCellComponent`. */
export function createAdminDashboardColumns(
  actions: AdminDashboardTableActions,
  realmName: string,
): ColumnDef<Dashboard, unknown>[] {
  const helper = createColumnHelper<Dashboard>();
  const meta = (gridTrack: string, align: 'left' | 'right' = 'left') =>
    ({ ...actions, align, gridTrack }) satisfies AdminDashboardColumnMeta;
  const cell = () => flexRenderComponent(AdminDashboardCellComponent);
  return [
    helper.display({
      id: 'order',
      header: $localize`:@@admin.dashboards.column.order:Order`,
      enableSorting: false,
      meta: meta('6rem'),
      cell,
    }),
    helper.display({
      id: 'title',
      header: $localize`:@@admin.dashboards.column.title:Title`,
      enableSorting: false,
      meta: meta('minmax(14rem, 2fr)'),
      cell,
    }),
    helper.accessor((dashboard) => sourceLabel(dashboard.definition.source), {
      id: 'source',
      header: $localize`:@@admin.dashboards.column.source:Source`,
      enableSorting: false,
      meta: meta('minmax(6rem, 0.6fr)'),
    }),
    helper.display({
      id: 'worksOn',
      header: $localize`:@@admin.dashboards.column.worksOn:Works on`,
      enableSorting: false,
      meta: meta('minmax(10rem, 1fr)'),
      cell,
    }),
    helper.display({
      id: 'status',
      header: $localize`:@@admin.dashboards.column.status:Status`,
      enableSorting: false,
      meta: meta('minmax(6rem, 0.6fr)'),
      cell,
    }),
    helper.display({
      id: 'rows',
      header: realmName
        ? $localize`:@@admin.dashboards.column.rows:Rows on ${realmName}:realm:`
        : $localize`:@@admin.dashboards.column.rowsNoRealm:Rows`,
      enableSorting: false,
      meta: meta('minmax(7rem, 0.7fr)', 'right'),
      cell,
    }),
    helper.display({
      id: 'actions',
      header: $localize`:@@admin.dashboards.column.actions:Actions`,
      enableSorting: false,
      meta: meta('minmax(16rem, 1.2fr)', 'right'),
      cell,
    }),
  ] as ColumnDef<Dashboard, unknown>[];
}
