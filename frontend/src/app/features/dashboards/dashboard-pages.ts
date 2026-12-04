import { DOCUMENT } from '@angular/common';
import { afterNextRender, inject } from '@angular/core';

import { Dashboard, Realm } from '@api/generated';

/** Router link to the dashboards page of `realm`, plus extra segments. */
export function dashboardsLink(realm: Realm | null, ...segments: (string | number)[]): string[] {
  return realm
    ? ['/', realm.region, realm.slug, 'dashboards', ...segments.map(String)]
    : ['/realms'];
}

/** The editor link for viewers who may change the dashboard: their own ones, and defaults for admins. */
export function dashboardEditLink(
  realm: Realm | null,
  dashboard: Dashboard,
  own: boolean,
  admin: boolean,
): string[] | null {
  if (own) return dashboardsLink(realm, dashboard.id, 'edit');
  return admin && dashboard.kind === 'default'
    ? ['/admin/dashboards', String(dashboard.id), 'edit']
    : null;
}

/** After the first render, moves focus to the page's main region so screen readers start at the new page. */
export function focusMainAfterRender(): void {
  const document = inject(DOCUMENT);
  afterNextRender(() => document.getElementById('page-main')?.focus());
}
