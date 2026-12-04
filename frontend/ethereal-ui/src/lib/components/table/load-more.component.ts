import { formatNumber } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  LOCALE_ID,
  output,
} from '@angular/core';

import { PaginationState } from './pagination.component';

/** A full-width "Load more" button with "25 / 1,284" under it: the phone list's replacement for the paginator. */
@Component({
  selector: 'ee-load-more',
  host: { class: 'flex w-full flex-col items-stretch gap-2' },
  template: `
    <button
      type="button"
      class="h-12 rounded-md border border-outline bg-surface-container font-inter text-[15px] font-semibold text-on-surface transition hover:bg-surface-container-highest focus-visible:ring-2 focus-visible:ring-primary/60 disabled:opacity-50"
      [disabled]="loading()"
      (click)="loadMore.emit()"
    >
      {{ loading() ? loadingLabel() : label() }}
    </button>
    <span class="text-center">{{ summary() }}</span>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoadMoreComponent {
  private readonly locale = inject(LOCALE_ID);

  readonly pageState = input<PaginationState | undefined>(undefined);
  readonly loading = input(false);
  readonly label = input('Load more');
  readonly loadingLabel = input('Loading rows...');
  readonly loadMore = output<void>();

  /** The rows shown so far out of all of them. */
  protected readonly summary = computed(() => {
    const state = this.pageState();
    if (!state) return '';
    const shown = Math.min((state.page + 1) * state.pageSize, state.totalItems);
    const format = (value: number) => formatNumber(value, this.locale, '1.0-0');
    return `${format(shown)} / ${format(state.totalItems)}`;
  });
}
