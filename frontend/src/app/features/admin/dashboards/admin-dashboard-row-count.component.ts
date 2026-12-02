import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { Dashboard, Realm } from '@api/generated';
import { DashboardService } from '@features/dashboards/dashboard.service';

/**
 * Matching rows of one default on `realm`. Rendered inside `@defer`, so it loads in the browser only. Drafts are not
 * visible through the rows endpoint, so they run as a preview of their definition.
 */
@Component({
  selector: 'app-admin-dashboard-row-count',
  template: `
    @if (rows.isLoading()) {
      <span class="ee-data text-outline" i18n="@@admin.dashboards.rows.loading">Loading…</span>
    } @else if (count() === null) {
      <span class="ee-data text-outline" aria-hidden="true">—</span>
      <span class="sr-only" i18n="@@admin.dashboards.rows.unavailable">Not available</span>
    } @else {
      <span class="ee-data">{{ count() }}</span>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminDashboardRowCountComponent {
  readonly dashboard = input.required<Dashboard>();
  readonly realm = input.required<Realm>();

  private readonly service = inject(DashboardService);
  protected readonly rows = rxResource({
    params: () => ({ dashboard: this.dashboard(), realm: this.realm() }),
    stream: ({ params: { dashboard, realm } }) =>
      dashboard.isPublic
        ? this.service.rows(dashboard.id, realm)
        : this.service.preview(dashboard.definition, realm),
  });
  protected readonly count = computed(() =>
    this.rows.hasValue() ? this.rows.value().page.totalItems : null,
  );
}
