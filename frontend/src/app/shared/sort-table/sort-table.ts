import {
  ChangeDetectionStrategy,
  Component,
  computed,
  Directive,
  inject,
  input,
  linkedSignal,
  LOCALE_ID,
} from '@angular/core';

export type SortDirection = 'asc' | 'desc';
export type SortValue = string | number | null | undefined;
/** What each sortable column sorts by, keyed by the name its header uses. */
export type SortColumns<T> = Readonly<Record<string, (row: T) => SortValue>>;

/** A copy of the rows ordered by one value: numbers numerically, text with the collator, empty values last. */
export function sortRows<T>(
  rows: readonly T[],
  value: (row: T) => SortValue,
  direction: SortDirection,
  collator = new Intl.Collator(),
): T[] {
  const sign = direction === 'asc' ? 1 : -1;
  return [...rows].sort((first, second) => {
    const left = value(first);
    const right = value(second);
    if (left == null || right == null) return (left == null ? 1 : 0) - (right == null ? 1 : 0);
    return typeof left === 'number' && typeof right === 'number'
      ? sign * (left - right)
      : sign * collator.compare(String(left), String(right));
  });
}

/**
 * Sorts a table's rows by the clicked `th[appSortHeader]`; the template loops over `rows()`:
 * `<table [appSortTable]="items" [sortColumns]="columns" sortBy="value" #table="sortTable">`.
 */
@Directive({ selector: 'table[appSortTable]', exportAs: 'sortTable' })
export class SortTableDirective<T> {
  readonly source = input.required<readonly T[]>({ alias: 'appSortTable' });
  readonly sortColumns = input.required<SortColumns<T>>();
  readonly sortBy = input<string>();
  readonly sortDirection = input<SortDirection>('desc');

  private readonly collator = new Intl.Collator(inject(LOCALE_ID), { numeric: true });
  readonly sort = linkedSignal(() => ({ column: this.sortBy(), direction: this.sortDirection() }));
  readonly rows = computed(() => {
    const { column, direction } = this.sort();
    const value = column ? this.sortColumns()[column] : undefined;
    return value ? sortRows(this.source(), value, direction, this.collator) : this.source();
  });

  /** A new column starts high to low for numbers and A to Z for text; the same column flips. */
  toggle(column: string): void {
    const { column: current, direction } = this.sort();
    if (current === column) {
      this.sort.set({ column, direction: direction === 'asc' ? 'desc' : 'asc' });
      return;
    }
    const sample = this.source()
      .map(this.sortColumns()[column] ?? (() => null))
      .find((value) => value != null);
    this.sort.set({ column, direction: typeof sample === 'number' ? 'desc' : 'asc' });
  }

  direction(column: string): SortDirection | null {
    const sort = this.sort();
    return sort.column === column ? sort.direction : null;
  }
}

/** A header cell of a `table[appSortTable]` that sorts by its column on click, Enter or Space. */
@Component({
  selector: 'th[appSortHeader]',
  template: `<button
    type="button"
    class="inline-flex cursor-pointer items-center gap-1 rounded [text-align:inherit] [text-transform:inherit] hover:text-on-surface focus:outline-none focus-visible:ring-2 focus-visible:ring-primary/60"
    (click)="table.toggle(column())"
  >
    <ng-content /><span aria-hidden="true" [class.opacity-40]="!direction()">{{
      direction() === 'asc' ? '↑' : direction() === 'desc' ? '↓' : '↕'
    }}</span>
  </button>`,
  host: {
    scope: 'col',
    '[attr.aria-sort]':
      "direction() === 'asc' ? 'ascending' : direction() === 'desc' ? 'descending' : 'none'",
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SortHeaderComponent {
  readonly column = input.required<string>({ alias: 'appSortHeader' });
  protected readonly table = inject<SortTableDirective<unknown>>(SortTableDirective);
  protected readonly direction = computed(() => this.table.direction(this.column()));
}

export const SORT_TABLE = [SortTableDirective, SortHeaderComponent] as const;
