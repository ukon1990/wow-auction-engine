import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import type { ColumnDef, SortingState } from '@tanstack/angular-table';
import { PaginationState, TableComponent } from '@ui';

const DEFAULT_PAGE_SIZE = 25;

/** Case-insensitive match against every field of a row; an empty filter matches everything. */
export function matchesFilter(row: object, filter: string): boolean {
  const needle = filter.trim().toLowerCase();
  return (
    !needle ||
    Object.values(row).some((value) =>
      String(value ?? '')
        .toLowerCase()
        .includes(needle),
    )
  );
}

/** Client-side filter, sort and pagination around `ee-table` for the admin statistics lists. */
@Component({
  selector: 'app-admin-paged-table',
  imports: [TableComponent],
  template: `
    <div class="grid gap-3">
      @if (filter() === null) {
        <label class="w-full max-w-sm">
          <span class="sr-only">Filter {{ label() }}</span>
          <input
            type="search"
            class="h-10 w-full rounded-md border border-white/10 bg-surface-container px-3 text-sm text-on-surface outline-none transition placeholder:text-outline focus:border-primary-container focus:ring-2 focus:ring-primary-container/40"
            [placeholder]="'Filter ' + label().toLowerCase()"
            [value]="query()"
            (input)="query.set($any($event.target).value)"
          />
        </label>
      }
      <ee-table
        [columns]="columns()"
        [data]="pageRows()"
        [loading]="loading()"
        [skeletonRowCount]="loading() ? 5 : 0"
        [manualSorting]="true"
        [sorting]="sorting()"
        (sortingChange)="sorting.set($event)"
        [showFooter]="true"
        [showPagination]="true"
        [paginationState]="pagination()"
        (pageChange)="page.set($event)"
        [getRowId]="rowId"
        [clickableRows]="clickableRows()"
        (rowClick)="rowClick.emit($event)"
        [emptyMessage]="effectiveQuery().trim() ? 'No rows match the search.' : emptyMessage()"
        [sectionAriaLabel]="label()"
      />
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminPagedTableComponent<TData extends object> {
  readonly data = input<readonly TData[]>([]);
  readonly columns = input.required<ColumnDef<TData, unknown>[]>();
  readonly label = input.required<string>();
  readonly emptyMessage = input('No rows.');
  readonly loading = input(false);
  readonly pageSize = input(DEFAULT_PAGE_SIZE);
  /** A search owned by the parent; hides the table's own filter box when set. */
  readonly filter = input<string | null>(null);
  readonly clickableRows = input(false);
  readonly rowClick = output<TData>();

  /**
   * Rows are keyed by object, not position, so a filtered or re-sorted list never reuses another row's cells.
   * New data objects get new ids.
   */
  private readonly ids = new WeakMap<object, string>();
  private nextId = 0;
  protected readonly rowId = (row: TData): string => {
    let id = this.ids.get(row);
    if (!id) {
      id = String(this.nextId++);
      this.ids.set(row, id);
    }
    return id;
  };

  protected readonly query = signal('');
  protected readonly effectiveQuery = computed(() => this.filter() ?? this.query());
  protected readonly sorting = signal<SortingState>([]);
  /** Back to the first page whenever the search or sorting changes. */
  protected readonly page = linkedSignal({
    source: () => [this.effectiveQuery(), this.sorting()],
    computation: () => 0,
  });

  private readonly filtered = computed(() =>
    this.data().filter((row) => matchesFilter(row, this.effectiveQuery())),
  );
  private readonly sorted = computed(() => {
    const [sort] = this.sorting();
    const rows = this.filtered();
    if (!sort) return rows;
    const key = sort.id as keyof TData;
    const direction = sort.desc ? -1 : 1;
    return [...rows].sort((left, right) => compare(left[key], right[key]) * direction);
  });
  private readonly pageCount = computed(() =>
    Math.max(1, Math.ceil(this.sorted().length / this.pageSize())),
  );
  private readonly currentPage = computed(() => Math.min(this.page(), this.pageCount() - 1));

  protected readonly pageRows = computed(() => {
    const start = this.currentPage() * this.pageSize();
    return this.sorted().slice(start, start + this.pageSize());
  });
  protected readonly pagination = computed<PaginationState>(() => ({
    page: this.currentPage(),
    pageSize: this.pageSize(),
    totalItems: this.sorted().length,
    totalPages: this.pageCount(),
  }));
}

function compare(left: unknown, right: unknown): number {
  if (left === right) return 0;
  if (left === null || left === undefined) return 1;
  if (right === null || right === undefined) return -1;
  if (typeof left === 'number' && typeof right === 'number') return left - right;
  return String(left).localeCompare(String(right));
}
