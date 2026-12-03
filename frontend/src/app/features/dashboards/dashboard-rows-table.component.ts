import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  input,
  output,
  PLATFORM_ID,
  signal,
} from '@angular/core';

import { DashboardDefinition, DashboardRows } from '@api/generated';
import { LocaleService } from '@core/services/locale.service';
import { TableComponent } from '@ui';

import {
  createDashboardColumns,
  dashboardGridTemplate,
  dashboardSorting,
  toDashboardRows,
} from './dashboard-columns';
import { noRowsMessage } from './dashboard-labels';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** Dashboard rows with the market or crafting browser cells, in the definition's column order. */
@Component({
  selector: 'app-dashboard-rows-table',
  host: { class: 'flex min-w-0' },
  imports: [TableComponent],
  template: `
    @if (failed()) {
      <div
        class="flex flex-1 flex-wrap items-center gap-3 rounded-lg border border-error/40 p-4 text-sm"
        role="alert"
      >
        <span i18n="@@dashboard.card.error">The rows could not be loaded.</span>
        <button
          type="button"
          [class]="buttonClass"
          (click)="retry.emit()"
          i18n="@@dashboard.result.retry"
        >
          Retry
        </button>
      </div>
    } @else {
      <ee-table
        [cardView]="compact() ? narrowCard() : cardView()"
        [compactCards]="compact()"
        [columns]="columns()"
        [data]="data()"
        [rowGridTemplateColumns]="gridTemplate()"
        [manualSorting]="true"
        [sorting]="sorting()"
        [loading]="loading()"
        [skeletonRowCount]="skeletonRowCount()"
        [emptyMessage]="emptyMessage"
        [sectionAriaLabel]="label()"
        [showFooter]="paged()"
        [showPagination]="paged()"
        [paginationState]="rows()?.page"
        (pageChange)="pageChange.emit($event)"
      />
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardRowsTableComponent {
  readonly definition = input.required<DashboardDefinition>();
  readonly rows = input<DashboardRows | null>(null);
  readonly label = input.required<string>();
  /** Shows an alert with Retry instead of the table. */
  readonly failed = input(false);
  readonly retry = output<void>();
  readonly loading = input(false);
  readonly skeletonRowCount = input(5);
  /** Shows only the first rows (cards); without it all rows of the page show. */
  readonly limit = input<number | undefined>(undefined);
  /**
   * Card previews: a small table when this component is at least 640 px wide, else two-line row cards (as the
   * browsers show on phones). Without it the page width decides (900 px, like the market and crafting tables).
   */
  readonly compact = input(false);
  /** Cards: only the item and this many number or gold columns. */
  readonly previewValues = input<number | undefined>(undefined);
  readonly paged = input(false);
  readonly pageChange = output<number>();

  private readonly locale = inject(LocaleService);
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly emptyMessage = noRowsMessage();
  /** Phones get the browsers' card layout (same breakpoint as the market and crafting tables). */
  protected readonly cardView = signal(false);
  /** Compact only: narrower than {@link CARD_TABLE_MIN_WIDTH}; row cards on the server and before measuring. */
  protected readonly narrowCard = signal(true);
  protected readonly columns = computed(() =>
    createDashboardColumns(this.definition(), this.locale.formatLocale(), this.previewValues()),
  );
  protected readonly gridTemplate = computed(() => dashboardGridTemplate(this.columns()));
  protected readonly sorting = computed(() => dashboardSorting(this.definition()));
  protected readonly data = computed(() => {
    const current = this.rows();
    // Rows of the previous source (editor switched source, preview still loading) don't fit these columns.
    const rows = current?.source === this.definition().source ? toDashboardRows(current) : [];
    const limit = this.limit();
    return limit === undefined ? rows : rows.slice(0, limit);
  });

  constructor() {
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    const destroyRef = inject(DestroyRef);
    if (typeof ResizeObserver === 'function') {
      const observer = new ResizeObserver(([entry]) =>
        this.narrowCard.set(entry.contentRect.width < CARD_TABLE_MIN_WIDTH),
      );
      observer.observe(inject<ElementRef<HTMLElement>>(ElementRef).nativeElement);
      destroyRef.onDestroy(() => observer.disconnect());
    }
    if (typeof window.matchMedia !== 'function') return;
    const query = window.matchMedia(CARD_VIEW_QUERY);
    const update = () => this.cardView.set(query.matches);
    update();
    query.addEventListener('change', update);
    destroyRef.onDestroy(() => query.removeEventListener('change', update));
  }
}

const CARD_VIEW_QUERY = '(max-width: 899px)';
const CARD_TABLE_MIN_WIDTH = 640;
