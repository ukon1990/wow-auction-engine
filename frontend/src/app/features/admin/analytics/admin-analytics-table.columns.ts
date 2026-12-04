import { ChangeDetectionStrategy, Component, computed } from '@angular/core';
import {
  ColumnDef,
  createColumnHelper,
  flexRenderComponent,
  injectFlexRenderContext,
} from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

import { AdminAnalyticsApiRoute } from '@api/generated';
import { toQuality } from '@core/utils/quality-order';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { formatDuration, formatNumber } from '../status/admin-status-charts';
import { AdminCopyTextComponent } from '../shared/admin-copy-text.component';
import { left, right, truncated } from '../status/admin-status-table.columns';

/**
 * Flat rows for the analytics tables: the paged table sorts on `row[column.id]` and searches every field, so each
 * shown value is a plain field and formatting happens in the cell.
 */
export interface PageRow {
  readonly page: string;
  readonly views: number;
  readonly visitors: number;
  readonly engagedMs?: number;
}
export interface RealmRow {
  readonly name: string;
  readonly region: string;
  readonly gameVersion: string;
  readonly auctionHouse: string;
  readonly pageViews: number;
  readonly visitors: number;
  readonly signedIn: number;
}
export interface FeatureRow {
  readonly label: string;
  readonly event: string;
  readonly count: number;
  readonly visitors: number;
  readonly signedIn: number;
  readonly lastUsed: string;
}
export interface ItemRow {
  readonly itemId: number;
  readonly name: string;
  readonly quality?: string;
  readonly iconUrl?: string;
  readonly gameVersion: string;
  readonly opened: number;
  readonly visitors: number;
  readonly lastViewed: string;
}
export interface MinuteRow {
  /** The minute as sent by the server, for the drilldown request. */
  readonly at: string;
  readonly minute: string;
  readonly requests: number;
  readonly serverP95Ms?: number;
  readonly cpuMax: number;
  readonly heap: number;
  readonly gcMs?: number;
  readonly poolBusy: number;
  readonly poolMax: number;
  readonly waiting: number;
  readonly jobs: string;
}
export interface RouteRow {
  readonly route: string;
  readonly calls: number;
  readonly serverP50Ms?: number;
  readonly serverP95Ms?: number;
  readonly roundTripP75Ms?: number;
  readonly errors: number;
}
export const toRouteRow = (row: AdminAnalyticsApiRoute): RouteRow => ({
  route: `${row.method ?? ''} ${row.route}`.trim(),
  calls: row.calls,
  serverP50Ms: row.serverP50Ms,
  serverP95Ms: row.serverP95Ms,
  roundTripP75Ms: row.roundTripP75Ms,
  errors: row.errors,
});

export interface PageVitalRow {
  readonly page: string;
  readonly lcp?: number;
  readonly inp?: number;
  readonly cls?: number;
  readonly load?: number;
}
export interface ErrorRow {
  readonly error: string;
  readonly page: string;
  readonly count: number;
  readonly visitors: number;
  readonly lastSeen: string;
  readonly correlationId: string;
}

const count = (value: number) => formatNumber(value);
const ms = (value: number | undefined) =>
  value === undefined || value === null ? '–' : `${formatNumber(value)} ms`;
const percent = (value: number) => `${Math.round(value * 10) / 10}%`;
export const vitalMs = (value: number | undefined) =>
  value === undefined
    ? '–'
    : value >= 1000
      ? `${(value / 1000).toFixed(1)} s`
      : `${Math.round(value)} ms`;

/** One-line item link with icon, quality colour and Wowhead tooltip. */
@Component({
  selector: 'app-admin-analytics-item-cell',
  imports: [ItemLinkComponent],
  template: `<app-item-link
    size="small"
    [showIcon]="true"
    [itemId]="row().itemId"
    [name]="row().name"
    [iconUrl]="row().iconUrl"
    [quality]="quality()"
  />`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAnalyticsItemCellComponent {
  private readonly context = injectFlexRenderContext<CellContext<ItemRow, unknown>>();
  protected readonly row = computed(() => this.context.row.original);
  protected readonly quality = computed(() =>
    this.row().quality ? toQuality(this.row().quality) : undefined,
  );
}

export const pageColumns = () => {
  const helper = createColumnHelper<PageRow>();
  return [
    helper.accessor('page', { header: 'Page', meta: left(), cell: truncated }),
    helper.accessor('views', {
      header: 'Views',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('visitors', {
      header: 'Visitors',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('engagedMs', {
      header: 'Engaged',
      meta: right(),
      cell: (cell) => (cell.getValue() === undefined ? '–' : formatDuration(cell.getValue()!)),
    }),
  ] as ColumnDef<PageRow, unknown>[];
};

export const realmColumns = () => {
  const helper = createColumnHelper<RealmRow>();
  return [
    helper.accessor('name', { header: 'Realm', meta: left('minmax(10rem, 2fr)'), cell: truncated }),
    helper.accessor('region', { header: 'Region', meta: left('minmax(5rem, 0.5fr)') }),
    helper.accessor('gameVersion', { header: 'Game version', meta: left('minmax(8rem, 1fr)') }),
    helper.accessor('auctionHouse', { header: 'Auction house', meta: left(), cell: truncated }),
    helper.accessor('pageViews', {
      header: 'Page views',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('visitors', {
      header: 'Visitors',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('signedIn', {
      header: 'Signed in',
      meta: right(),
      cell: (cell) => percent(cell.getValue()),
    }),
  ] as ColumnDef<RealmRow, unknown>[];
};

export const featureColumns = () => {
  const helper = createColumnHelper<FeatureRow>();
  return [
    helper.accessor('label', {
      header: 'Event',
      meta: left('minmax(10rem, 2fr)'),
      cell: truncated,
    }),
    helper.accessor('event', { header: 'Key', meta: left('minmax(8rem, 1.5fr)'), cell: truncated }),
    helper.accessor('count', {
      header: 'Count',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('visitors', {
      header: 'Visitors',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('signedIn', {
      header: 'Signed in',
      meta: right(),
      cell: (cell) => percent(cell.getValue()),
    }),
    helper.accessor('lastUsed', { header: 'Last used', meta: right('minmax(9rem, 1fr)') }),
  ] as ColumnDef<FeatureRow, unknown>[];
};

export const itemColumns = () => {
  const helper = createColumnHelper<ItemRow>();
  return [
    helper.accessor('name', {
      header: 'Item',
      meta: left(),
      cell: () => flexRenderComponent(AdminAnalyticsItemCellComponent),
    }),
    helper.accessor('itemId', { header: 'Id', meta: right('minmax(5rem, 0.6fr)') }),
    helper.accessor('gameVersion', { header: 'Game version', meta: left('minmax(8rem, 1fr)') }),
    helper.accessor('opened', {
      header: 'Opened',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('visitors', {
      header: 'Visitors',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('lastViewed', { header: 'Last viewed', meta: right('minmax(9rem, 1fr)') }),
  ] as ColumnDef<ItemRow, unknown>[];
};

export const minuteColumns = () => {
  const helper = createColumnHelper<MinuteRow>();
  return [
    helper.accessor('minute', { header: 'Minute', meta: left('minmax(9rem, 1fr)') }),
    helper.accessor('requests', {
      header: 'Requests',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('serverP95Ms', {
      header: 'Server p95',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('cpuMax', {
      header: 'CPU max',
      meta: right(),
      cell: (cell) => `${cell.getValue().toFixed(0)}%`,
    }),
    helper.accessor('heap', {
      header: 'Heap',
      meta: right(),
      cell: (cell) => percent(cell.getValue()),
    }),
    helper.accessor('gcMs', { header: 'GC', meta: right(), cell: (cell) => ms(cell.getValue()) }),
    helper.accessor('poolBusy', {
      header: 'DB conn. busy',
      meta: right('minmax(7rem, 1fr)'),
      cell: (cell) => `${cell.getValue()} / ${cell.row.original.poolMax}`,
    }),
    helper.accessor('waiting', { header: 'Waiting', meta: right() }),
    helper.accessor('jobs', { header: 'Also running', meta: left(), cell: truncated }),
  ] as ColumnDef<MinuteRow, unknown>[];
};

export const routeColumns = () => {
  const helper = createColumnHelper<RouteRow>();
  return [
    helper.accessor('route', { header: 'Route', meta: left(), cell: truncated }),
    helper.accessor('calls', {
      header: 'Calls',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('serverP50Ms', {
      header: 'Server p50',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('serverP95Ms', {
      header: 'Server p95',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('roundTripP75Ms', {
      header: 'Round trip p75',
      meta: right('minmax(8rem, 1fr)'),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('errors', {
      header: 'Errors',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
  ] as ColumnDef<RouteRow, unknown>[];
};

export const pageVitalColumns = () => {
  const helper = createColumnHelper<PageVitalRow>();
  return [
    helper.accessor('page', { header: 'Page', meta: left(), cell: truncated }),
    helper.accessor('lcp', {
      header: 'LCP',
      meta: right(),
      cell: (cell) => vitalMs(cell.getValue()),
    }),
    helper.accessor('inp', {
      header: 'INP',
      meta: right(),
      cell: (cell) => vitalMs(cell.getValue()),
    }),
    helper.accessor('cls', {
      header: 'CLS',
      meta: right(),
      cell: (cell) => (cell.getValue() === undefined ? '–' : cell.getValue()!.toFixed(2)),
    }),
    helper.accessor('load', {
      header: 'Load',
      meta: right(),
      cell: (cell) => vitalMs(cell.getValue()),
    }),
  ] as ColumnDef<PageVitalRow, unknown>[];
};

export const errorColumns = () => {
  const helper = createColumnHelper<ErrorRow>();
  return [
    helper.accessor('error', {
      header: 'Error',
      meta: left('minmax(16rem, 3fr)'),
      cell: (cell) =>
        flexRenderComponent(AdminCopyTextComponent, { inputs: { text: cell.getValue() } }),
    }),
    helper.accessor('page', {
      header: 'Page',
      meta: left('minmax(10rem, 1.5fr)'),
      cell: truncated,
    }),
    helper.accessor('count', {
      header: 'Count',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('visitors', {
      header: 'Visitors',
      meta: right(),
      cell: (cell) => count(cell.getValue()),
    }),
    helper.accessor('lastSeen', { header: 'Last seen', meta: right('minmax(9rem, 1fr)') }),
    helper.accessor('correlationId', {
      header: 'Correlation id',
      meta: left('minmax(10rem, 1.5fr)'),
      cell: (cell) =>
        flexRenderComponent(AdminCopyTextComponent, { inputs: { text: cell.getValue() } }),
    }),
  ] as ColumnDef<ErrorRow, unknown>[];
};
