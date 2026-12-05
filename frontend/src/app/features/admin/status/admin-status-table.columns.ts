import { ColumnDef, createColumnHelper, flexRenderComponent } from '@tanstack/angular-table';
import {
  AdminDatabaseIndex,
  AdminDatabaseTable,
  AdminPerformanceQuery,
  AdminPerformanceRoute,
  AdminPerformanceSlowQuery,
  AdminPerformanceSlowRequest,
  AdminRunningQuery,
} from '@api/generated';
import { formatBytes, formatNumber } from './admin-status-charts';
import { AdminTruncatedCellComponent } from './admin-truncated-cell.component';

type AdminStatusColumnMeta = {
  readonly align: 'left' | 'right';
  readonly gridTrack: string;
};

export const left = (gridTrack = 'minmax(14rem, 3fr)'): AdminStatusColumnMeta => ({
  align: 'left',
  gridTrack,
});
export const right = (gridTrack = 'minmax(6rem, 1fr)'): AdminStatusColumnMeta => ({
  align: 'right',
  gridTrack,
});
/** One line with an ellipsis and the full text on hover. */
export const truncated = () => flexRenderComponent(AdminTruncatedCellComponent);
/** Local date and time, or `-`. */
export const dateTime = (value: string | null | undefined) =>
  value ? new Date(value).toLocaleString() : '-';
const ms = (value: number) => `${formatNumber(Math.round(value * 10) / 10)} ms`;
const time = (value: string) => new Date(value).toLocaleTimeString();
const percent = (value: number | null | undefined) =>
  value === null || value === undefined ? '-' : `${value.toFixed(1)}%`;

export const createRunningQueryColumns = () => {
  const helper = createColumnHelper<AdminRunningQuery>();
  return [
    helper.accessor('startedAt', {
      header: 'Started',
      meta: left('minmax(7rem, 0.7fr)'),
      cell: (cell) => time(cell.getValue()),
    }),
    helper.accessor('command', { header: 'Command', meta: left('minmax(6rem, 0.6fr)') }),
    helper.accessor('state', {
      header: 'State',
      meta: left('minmax(8rem, 0.8fr)'),
      cell: truncated,
    }),
    helper.accessor('timeMs', {
      header: 'Duration',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('memoryUsed', {
      header: 'Memory MB',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('examinedRows', {
      header: 'Rows examined',
      meta: right('minmax(8rem, 1fr)'),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('info', { header: 'SQL', meta: left('minmax(24rem, 4fr)'), cell: truncated }),
  ] as ColumnDef<AdminRunningQuery, unknown>[];
};

export const createRouteColumns = () => {
  const helper = createColumnHelper<AdminPerformanceRoute>();
  return [
    helper.accessor('method', { header: 'Method', meta: left('minmax(5rem, 0.5fr)') }),
    helper.accessor('route', { header: 'Route', meta: left(), cell: truncated }),
    helper.accessor('count', {
      header: 'Requests',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('errorCount', {
      header: '5xx',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('averageMs', {
      header: 'Avg',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('p95Ms', { header: 'p95', meta: right(), cell: (cell) => ms(cell.getValue()) }),
    helper.accessor('maxMs', { header: 'Max', meta: right(), cell: (cell) => ms(cell.getValue()) }),
    helper.accessor('totalMs', {
      header: 'Total',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
  ] as ColumnDef<AdminPerformanceRoute, unknown>[];
};

export const createSlowRequestColumns = () => {
  const helper = createColumnHelper<AdminPerformanceSlowRequest>();
  return [
    helper.accessor('at', {
      header: 'At',
      meta: left('minmax(7rem, 0.7fr)'),
      cell: (cell) => time(cell.getValue()),
    }),
    helper.accessor('method', { header: 'Method', meta: left('minmax(5rem, 0.5fr)') }),
    helper.accessor('route', { header: 'Route', meta: left(), cell: truncated }),
    helper.accessor('status', { header: 'Status', meta: right() }),
    helper.accessor('durationMs', {
      header: 'Duration',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('correlationId', {
      header: 'Correlation id',
      meta: left('minmax(18rem, 1.5fr)'),
      cell: truncated,
    }),
  ] as ColumnDef<AdminPerformanceSlowRequest, unknown>[];
};

export const createQueryColumns = () => {
  const helper = createColumnHelper<AdminPerformanceQuery>();
  return [
    helper.accessor('sql', { header: 'SQL', meta: left('minmax(24rem, 4fr)'), cell: truncated }),
    helper.accessor('count', {
      header: 'Calls',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('averageMs', {
      header: 'Avg',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('p95Ms', { header: 'p95', meta: right(), cell: (cell) => ms(cell.getValue()) }),
    helper.accessor('maxMs', { header: 'Max', meta: right(), cell: (cell) => ms(cell.getValue()) }),
    helper.accessor('totalMs', {
      header: 'Total',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('slowCount', {
      header: 'Slow',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('errorCount', {
      header: 'Errors',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('lastRoute', {
      header: 'Last route',
      meta: left('minmax(12rem, 1.5fr)'),
      cell: truncated,
    }),
  ] as ColumnDef<AdminPerformanceQuery, unknown>[];
};

export const createSlowQueryColumns = () => {
  const helper = createColumnHelper<AdminPerformanceSlowQuery>();
  return [
    helper.accessor('at', {
      header: 'At',
      meta: left('minmax(7rem, 0.7fr)'),
      cell: (cell) => time(cell.getValue()),
    }),
    helper.accessor('sql', { header: 'SQL', meta: left('minmax(24rem, 4fr)'), cell: truncated }),
    helper.accessor('durationMs', {
      header: 'Duration',
      meta: right(),
      cell: (cell) => ms(cell.getValue()),
    }),
    helper.accessor('route', {
      header: 'Route',
      meta: left('minmax(12rem, 1.5fr)'),
      cell: truncated,
    }),
    helper.accessor('fullSql', {
      header: 'Explainable',
      meta: left('minmax(7rem, 0.6fr)'),
      cell: (cell) => (cell.getValue() ? 'Yes' : '-'),
    }),
  ] as ColumnDef<AdminPerformanceSlowQuery, unknown>[];
};

export const createDatabaseTableColumns = () => {
  const helper = createColumnHelper<AdminDatabaseTable>();
  const bytes = (cell: { getValue: () => unknown }) => formatBytes(cell.getValue() as number);
  return [
    helper.accessor('name', { header: 'Table', meta: left('minmax(14rem, 2fr)'), cell: truncated }),
    helper.accessor('engine', { header: 'Engine', meta: left('minmax(6rem, 0.6fr)') }),
    helper.accessor('rows', {
      header: 'Rows (est.)',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('dataBytes', { header: 'Data', meta: right(), cell: bytes }),
    helper.accessor('indexBytes', { header: 'Index', meta: right(), cell: bytes }),
    helper.accessor('freeBytes', { header: 'Free', meta: right(), cell: bytes }),
    helper.accessor('fragmentationPercent', {
      header: 'Fragmented',
      meta: right(),
      cell: (cell) => percent(cell.getValue()),
    }),
    helper.accessor('averageRowBytes', { header: 'Avg row', meta: right(), cell: bytes }),
    helper.accessor('partitions', {
      header: 'Partitions',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('rowsRead', {
      header: 'Reads',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('rowsWritten', {
      header: 'Writes',
      meta: right(),
      cell: (cell) => formatNumber(cell.getValue()),
    }),
    helper.accessor('ioWaitMs', {
      header: 'I/O wait',
      meta: right(),
      cell: (cell) =>
        cell.getValue() === null || cell.getValue() === undefined ? '-' : ms(cell.getValue()!),
    }),
  ] as ColumnDef<AdminDatabaseTable, unknown>[];
};

export const createDatabaseIndexColumns = () => {
  const helper = createColumnHelper<AdminDatabaseIndex>();
  return [
    helper.accessor('table', {
      header: 'Table',
      meta: left('minmax(14rem, 2fr)'),
      cell: truncated,
    }),
    helper.accessor('name', { header: 'Index', meta: left('minmax(14rem, 2fr)'), cell: truncated }),
    helper.accessor('sizeBytes', {
      header: 'Size',
      meta: right(),
      cell: (cell) => formatBytes(cell.getValue()),
    }),
  ] as ColumnDef<AdminDatabaseIndex, unknown>[];
};
