import { ChangeDetectionStrategy, Component } from '@angular/core';
import { AdminItemFetchFailure } from '@api/generated';
import {
  ColumnDef,
  createColumnHelper,
  flexRenderComponent,
  injectFlexRenderContext,
} from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';
import { IconButtonComponent } from '@ui';
import { left, right, truncated } from '../status/admin-status-table.columns';

type RetryMeta = { readonly onRetry: (itemId: number) => void };

@Component({
  selector: 'app-admin-item-fetch-failure-retry-cell',
  imports: [IconButtonComponent],
  template: `
    <div class="flex justify-end">
      <ee-icon-button
        icon="refresh"
        [label]="'Retry item ' + ctx.row.original.itemId"
        tooltip="Forget this failure so the next discovery run fetches the item again."
        (pressed)="retry()"
      />
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminItemFetchFailureRetryCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<AdminItemFetchFailure, unknown>>();

  protected retry(): void {
    (this.ctx.column.columnDef.meta as RetryMeta).onRetry(this.ctx.row.original.itemId);
  }
}

const dateTime = (value: string | null | undefined) =>
  value ? new Date(value).toLocaleString() : '';

export const createItemFetchFailureColumns = (onRetry: (itemId: number) => void) => {
  const helper = createColumnHelper<AdminItemFetchFailure>();
  return [
    helper.accessor('itemId', { header: 'Item', meta: left('minmax(6rem, 0.6fr)') }),
    helper.accessor('failureCount', { header: 'Failures', meta: right('minmax(6rem, 0.5fr)') }),
    helper.accessor('lastErrorStatus', {
      header: 'Status',
      meta: left('minmax(5rem, 0.5fr)'),
      cell: (cell) => cell.getValue() ?? '–',
    }),
    helper.accessor('lastErrorMessage', {
      header: 'Last error',
      meta: left(),
      cell: truncated,
    }),
    helper.accessor('lastFailedAt', {
      header: 'Last failed',
      meta: left('minmax(10rem, 1fr)'),
      cell: (cell) => dateTime(cell.getValue()),
    }),
    helper.accessor('nextRetryAt', {
      header: 'Next retry',
      meta: left('minmax(10rem, 1fr)'),
      cell: (cell) => (cell.row.original.disabled ? 'Given up' : dateTime(cell.getValue())),
    }),
    helper.display({
      id: 'actions',
      header: 'Actions',
      meta: { ...right('minmax(5rem, 0.4fr)'), onRetry },
      cell: () => flexRenderComponent(AdminItemFetchFailureRetryCellComponent),
    }),
  ] as ColumnDef<AdminItemFetchFailure, unknown>[];
};
