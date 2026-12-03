import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

export interface RankedRow {
  readonly label: string;
  readonly value: number;
  readonly display: string;
  /** Shown when the row is expanded, such as the paths and link tags of a referrer. */
  readonly children?: readonly RankedRow[];
}

/** A titled list of rows with a bar scaled to the largest value. */
@Component({
  selector: 'app-admin-analytics-ranked-list',
  template: `
    <section class="ee-glass min-w-0 rounded-lg" [attr.aria-label]="title()">
      <header class="flex items-center justify-between gap-2 border-b border-white/10 px-4 py-3">
        <h3 class="font-cinzel text-lg font-bold text-primary-container">{{ title() }}</h3>
        <span class="ee-label text-outline">{{ unit() }}</span>
      </header>
      @if (bars().length === 0) {
        <p class="px-4 py-3 text-sm text-on-surface-variant">No data in this range.</p>
      } @else {
        <ul class="grid gap-2.5 px-4 py-3">
          @for (row of bars(); track row.label) {
            <li class="grid gap-1">
              @if (row.children?.length) {
                <details>
                  <summary class="flex cursor-pointer justify-between gap-2 text-sm">
                    <span class="truncate">{{ row.label }} ▾</span>
                    <span class="ee-data">{{ row.display }}</span>
                  </summary>
                  <ul
                    class="mt-1 grid gap-1 border-l border-white/10 pl-3 text-xs text-on-surface-variant"
                  >
                    @for (child of row.children; track child.label) {
                      <li class="flex justify-between gap-2">
                        <span class="truncate" [title]="child.label">{{ child.label }}</span>
                        <span class="ee-data">{{ child.display }}</span>
                      </li>
                    }
                  </ul>
                </details>
              } @else {
                <div class="flex justify-between gap-2 text-sm">
                  <span class="truncate">{{ row.label }}</span>
                  <span class="ee-data">{{ row.display }}</span>
                </div>
              }
              <div class="h-1.5 rounded-full bg-surface-container-high" aria-hidden="true">
                <div class="h-1.5 rounded-full bg-primary" [style.width.%]="row.width"></div>
              </div>
            </li>
          }
        </ul>
      }
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAnalyticsRankedListComponent {
  readonly title = input.required<string>();
  readonly unit = input('Visitors');
  readonly rows = input.required<readonly RankedRow[]>();

  protected readonly bars = computed(() => {
    const rows = this.rows().slice(0, 8);
    const max = Math.max(...rows.map((row) => row.value), 1);
    return rows.map((row) => ({ ...row, width: Math.max(2, (row.value / max) * 100) }));
  });
}
