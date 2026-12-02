import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { DashboardDefinition, DashboardRows } from '@api/generated';
import { EE_FORMAT_LOCALE, formatLocaleDate, SymbolIconComponent } from '@ui';

import type { PreviewState } from './dashboard-preview';
import { DashboardRowsTableComponent } from './dashboard-rows-table.component';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** The live result: status line, left-out and rate-limit notices, and the rows of the unsaved definition. */
@Component({
  selector: 'app-dashboard-result-panel',
  imports: [DashboardRowsTableComponent, SymbolIconComponent],
  template: `
    <section
      class="ee-glass flex min-w-0 flex-col gap-3 rounded-lg p-4"
      aria-labelledby="dashboard-result-heading"
      [attr.aria-busy]="loading()"
    >
      <div
        class="sticky top-0 z-20 -mx-4 -mt-4 flex flex-wrap items-baseline justify-between gap-2 rounded-t-lg bg-surface-container-low/95 px-4 pb-2 pt-4 backdrop-blur"
      >
        <h2
          id="dashboard-result-heading"
          class="ee-section-heading text-primary"
          i18n="@@dashboard.result.heading"
        >
          Live result
        </h2>
        <p class="ee-data text-outline" role="status">
          @if (rows(); as current) {
            @if (updatedTime(); as time) {
              <span i18n="@@dashboard.result.rows">{current.page.totalItems, plural,
                =1 {1 row}
                other {{{ current.page.totalItems }} rows}
              }</span>
              · <span i18n="@@dashboard.result.updated">updated {{ time }}</span>
            }
          }
        </p>
      </div>
      @if (paused()) {
        <p class="text-sm text-error" i18n="@@dashboard.result.paused">
          Fix the marked rules to update the result.
        </p>
      } @else if (dirty()) {
        <p class="text-sm text-on-surface-variant" i18n="@@dashboard.result.unsaved">
          Not saved yet. The table follows your edits.
        </p>
      }
      @if (groupCount() === 0) {
        <p class="text-sm text-on-surface-variant" i18n="@@dashboard.result.noRules">
          No rules: every item is shown.
        </p>
      }
      <div role="status">
        @if (allGroupsLeftOut()) {
          <p class="flex items-start gap-2 text-sm text-error" i18n="@@dashboard.result.allLeftOut">
            Every group is left out, so no rows are shown. Fix the problems next to the rules.
          </p>
        } @else if (leftOutGroups() > 0) {
          <p class="text-sm text-error">
            <ng-container i18n="@@dashboard.result.leftOut">{leftOutGroups(), plural,
              =1 {1 group is left out until its problems are fixed.}
              other {{{ leftOutGroups() }} groups are left out until their problems are fixed.}
            }</ng-container>
          </p>
        }
      </div>
      @if (status() === 'rateLimited' || status() === 'error') {
        <div
          class="flex flex-wrap items-center gap-3 rounded-lg border border-error/40 p-3 text-sm"
          role="alert"
        >
          <ee-symbol-icon class="text-error" name="info" />
          @if (status() === 'rateLimited') {
            <span i18n="@@dashboard.result.rateLimited"
              >Too many updates. The result will refresh in a moment.</span
            >
          } @else {
            <span i18n="@@dashboard.result.error">The result could not be loaded.</span>
          }
          <button
            type="button"
            [class]="buttonClass"
            (click)="retry.emit()"
            i18n="@@dashboard.result.retry"
          >
            Retry
          </button>
        </div>
      }
      <app-dashboard-rows-table
        [class.opacity-60]="loading() && rows() !== null"
        [definition]="definition()"
        [rows]="rows()"
        [loading]="loading() && rows() === null"
        [skeletonRowCount]="12"
        [paged]="true"
        [compact]="true"
        [label]="tableLabel"
        (pageChange)="pageChange.emit($event)"
      />
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardResultPanelComponent {
  readonly definition = input.required<DashboardDefinition>();
  readonly status = input.required<PreviewState['status']>();
  readonly rows = input<DashboardRows | null>(null);
  readonly updatedAt = input<number | null>(null);
  readonly dirty = input(false);
  /** The draft has rules that are not sent until they are fixed; the last result stays. */
  readonly paused = input(false);
  readonly retry = output<void>();
  readonly pageChange = output<number>();

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly tableLabel = $localize`:@@dashboard.result.table:Live result rows`;
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  protected readonly loading = computed(() => this.status() === 'loading');
  protected readonly groupCount = computed(() => this.definition().ruleGroups.length);
  protected readonly leftOutGroups = computed(
    () =>
      new Set(
        (this.rows()?.problems ?? [])
          .map((problem) => problem.group)
          .filter((group) => group != null),
      ).size,
  );
  protected readonly allGroupsLeftOut = computed(
    () => this.groupCount() > 0 && this.leftOutGroups() >= this.groupCount(),
  );
  protected readonly updatedTime = computed(() => {
    const updatedAt = this.updatedAt();
    return updatedAt === null ? '' : formatLocaleDate(updatedAt, 'shortTime', this.formatLocale());
  });
}
