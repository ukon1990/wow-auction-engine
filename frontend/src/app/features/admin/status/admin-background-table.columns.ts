import { ColumnDef, createColumnHelper, flexRenderComponent } from '@tanstack/angular-table';
import { CheckboxColumn } from '@ui';
import {
  AdminMapBuild,
  AdminMapFailure,
  AdminMediaFailure,
  AdminStoragePrefix,
} from '@api/generated';
import { formatBytes, formatNumber } from './admin-status-charts';
import { dateTime, left, right, truncated } from './admin-status-table.columns';

export function createMapBuildColumns() {
  const helper = createColumnHelper<AdminMapBuild>();
  return [
    helper.accessor('key', { header: 'Map', meta: left() }),
    helper.accessor('startedAt', {
      header: 'State',
      meta: left('minmax(6rem, 0.6fr)'),
      cell: (cell) => (cell.getValue() ? 'Running' : 'Queued'),
    }),
    helper.accessor('done', {
      header: 'Tiles',
      meta: right('minmax(10rem, 1fr)'),
      cell: ({ row: { original: build } }) =>
        `${formatNumber(build.done)} / ${build.total ? formatNumber(build.total) : '?'}` +
        (build.total ? ` (${Math.min(100, Math.round((build.done / build.total) * 100))}%)` : '') +
        (build.kept ? `, ${formatNumber(build.kept)} kept` : ''),
    }),
    helper.accessor('etaSeconds', {
      header: 'ETA',
      meta: right(),
      cell: (cell) => (cell.getValue() == null ? '-' : `${cell.getValue()} s`),
    }),
  ] as ColumnDef<AdminMapBuild, unknown>[];
}

export function createMapFailureColumns() {
  const helper = createColumnHelper<AdminMapFailure>();
  return [
    helper.accessor('key', { header: 'Map', meta: left() }),
    helper.accessor('failedAt', {
      header: 'Failed',
      meta: left('minmax(11rem, 1fr)'),
      cell: (cell) => dateTime(cell.getValue()),
    }),
    helper.accessor('message', { header: 'Error', meta: left(), cell: truncated }),
    helper.display({ id: 'retry', header: '', meta: right(), cell: () => 'Retry ›' }),
  ] as ColumnDef<AdminMapFailure, unknown>[];
}

/** A failed fetch with whether it is picked for "Retry selected" (row click toggles it). */
export type MediaFailureRow = AdminMediaFailure & { selected: boolean };

export function createMediaFailureColumns() {
  const helper = createColumnHelper<MediaFailureRow>();
  return [
    helper.accessor('selected', {
      header: 'Select',
      meta: left('minmax(6.5rem, 0.5fr)'),
      cell: () => flexRenderComponent(CheckboxColumn),
    }),
    helper.accessor('kind', { header: 'Kind', meta: left('minmax(10rem, 1fr)') }),
    helper.accessor('entityId', { header: 'Id', meta: right() }),
    helper.accessor('gameVersion', { header: 'Version', meta: left('minmax(6rem, 0.6fr)') }),
    helper.accessor('failureCount', { header: 'Failures', meta: right() }),
    helper.accessor('lastErrorMessage', {
      header: 'Last error',
      meta: left(),
      cell: truncated,
    }),
    helper.accessor('lastFailedAt', {
      header: 'Last failed',
      meta: left('minmax(11rem, 1fr)'),
      cell: (cell) => dateTime(cell.getValue()),
    }),
    helper.accessor('nextRetryAt', {
      header: 'Next retry',
      meta: left('minmax(11rem, 1fr)'),
      cell: ({ row: { original } }) =>
        original.disabled ? 'Disabled' : dateTime(original.nextRetryAt),
    }),
  ] as ColumnDef<MediaFailureRow, unknown>[];
}

export function createStoragePrefixColumns(
  share: (bytes: number) => string,
  cost: (bytes: number) => string,
) {
  const helper = createColumnHelper<AdminStoragePrefix>();
  return [
    helper.accessor('prefix', { header: 'Prefix', meta: left() }),
    helper.accessor('objects', {
      header: 'Objects',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('bytes', {
      header: 'Size',
      meta: right(),
      cell: (cell) => formatBytes(cell.getValue()),
    }),
    helper.display({
      id: 'share',
      header: 'Share',
      meta: right(),
      cell: ({ row }) => share(row.original.bytes),
    }),
    helper.display({
      id: 'cost',
      header: '$/month',
      meta: right(),
      cell: ({ row }) => cost(row.original.bytes),
    }),
  ] as ColumnDef<AdminStoragePrefix, unknown>[];
}
