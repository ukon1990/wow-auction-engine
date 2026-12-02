import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { tap } from 'rxjs';

import { Dashboard, Realm } from '@api/generated';

import { realmLabel } from './dashboard-labels';
import { DashboardRowsTableComponent } from './dashboard-rows-table.component';
import { DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** A card's first rows; rendered inside `@defer`, so rows load in the browser once the card is visible. */
@Component({
  selector: 'app-dashboard-card-body',
  host: { class: 'flex min-w-0 flex-col' },
  imports: [DashboardRowsTableComponent, RouterLink],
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
    } @else if (rows.error()) {
      <div
        class="flex flex-wrap items-center gap-3 rounded-lg border border-error/40 p-4 text-sm"
        role="alert"
      >
        <span i18n="@@dashboard.card.error">The rows could not be loaded.</span>
        <button
          type="button"
          [class]="buttonClass"
          (click)="rows.reload()"
          i18n="@@dashboard.result.retry"
        >
          Retry
        </button>
      </div>
    } @else {
      <app-dashboard-rows-table
        [definition]="dashboard().definition"
        [rows]="current()"
        [loading]="rows.isLoading()"
        [skeletonRowCount]="5"
        [limit]="5"
        [label]="dashboard().title"
        [emptyMessage]="emptyMessage()"
      />
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardCardBodyComponent {
  readonly dashboard = input.required<Dashboard>();
  readonly realm = input.required<Realm>();
  readonly signedIn = input(false);
  /** The number of matching rows, once they loaded. */
  readonly total = output<number>();

  private readonly service = inject(DashboardService);
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly returnTo = inject(Router).url;
  protected readonly rows = rxResource({
    params: () => ({ dashboard: this.dashboard(), realm: this.realm() }),
    stream: ({ params }) =>
      this.service
        .rows(params.dashboard.id, params.realm)
        .pipe(tap((rows) => this.total.emit(rows.page.totalItems))),
  });
  protected readonly current = computed(() => (this.rows.hasValue() ? this.rows.value() : null));
  protected readonly needsSignIn = computed(
    () =>
      !this.signedIn() &&
      (this.current()?.problems ?? []).some((problem) => problem.code === 'fieldUnavailable'),
  );
  protected readonly emptyMessage = computed(() => {
    const realm = realmLabel(this.realm());
    return $localize`:@@dashboard.card.noRows:No items match on ${realm}:realm: right now.`;
  });
}
