import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { tap } from 'rxjs';

import { Dashboard, Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';

import { DashboardProblemsNoticeComponent } from './dashboard-problems-notice.component';
import { DashboardRowsTableComponent } from './dashboard-rows-table.component';
import { DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** A card's first rows; rendered inside `@defer`, so rows load in the browser once the card is visible. */
@Component({
  selector: 'app-dashboard-card-body',
  host: { class: 'flex min-w-0 flex-col gap-3' },
  imports: [DashboardProblemsNoticeComponent, DashboardRowsTableComponent, RouterLink],
  template: `
    @if (needsSignIn()) {
      <div class="flex flex-col items-start gap-3 rounded-lg border border-white/10 p-4">
        <p class="text-sm" i18n="@@dashboard.card.signInToSee">Sign in to see this dashboard.</p>
        <a
          [class]="buttonClass"
          routerLink="/login"
          [queryParams]="{ returnTo: returnTo }"
          i18n="@@dashboard.signIn"
          >Sign in</a
        >
      </div>
    } @else {
      @if (problems().length > 0) {
        <app-dashboard-problems-notice [problems]="problems()" [editLink]="editLink()" />
      }
      @if (!onlyProblems()) {
        <app-dashboard-rows-table
          [definition]="dashboard().definition"
          [rows]="current()"
          [loading]="rows.isLoading()"
          [skeletonRowCount]="5"
          [limit]="5"
          [compact]="true"
          [previewValues]="2"
          [label]="dashboard().title"
          [failed]="!!rows.error()"
          (retry)="rows.reload()"
        />
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardCardBodyComponent {
  readonly dashboard = input.required<Dashboard>();
  readonly realm = input.required<Realm>();
  readonly signedIn = input(false);
  /** The editor link shown with rule problems, for viewers who may edit the dashboard. */
  readonly editLink = input<readonly (string | number)[] | null>(null);
  /** The number of matching rows, once they loaded. */
  readonly total = output<number>();
  /** Whether the loaded rows came back with no rows and no rule problems. */
  readonly empty = output<boolean>();

  private readonly service = inject(DashboardService);
  private readonly realmSelection = inject(RealmSelectionService);
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly returnTo = inject(Router).url;
  protected readonly rows = rxResource({
    params: () => ({
      dashboard: this.dashboard(),
      realm: this.realm(),
      // Reloads when the house gets new auction data.
      version: this.realmSelection.marketDataVersion(),
    }),
    stream: ({ params }) =>
      this.service.rows(params.dashboard.id, params.realm).pipe(
        tap((rows) => {
          this.total.emit(rows.page.totalItems);
          this.empty.emit(rows.page.totalItems === 0 && rows.problems.length === 0);
        }),
      ),
  });
  protected readonly current = computed(() => (this.rows.hasValue() ? this.rows.value() : null));
  protected readonly needsSignIn = computed(
    () =>
      !this.signedIn() &&
      (this.current()?.problems ?? []).some((problem) => problem.code === 'fieldUnavailable'),
  );
  protected readonly problems = computed(() => this.current()?.problems ?? []);
  /** Problems and no rows: the notice explains it, so no empty table. */
  protected readonly onlyProblems = computed(
    () => this.problems().length > 0 && this.current()?.page.totalItems === 0,
  );
}
