import { DOCUMENT } from '@angular/common';
import { afterNextRender, inject } from '@angular/core';

import { Realm } from '@api/generated';

/** Router link to the dashboards page of `realm`, plus extra segments. */
export function dashboardsLink(realm: Realm | null, ...segments: (string | number)[]): string[] {
  return realm ? ['/', realm.region, realm.slug, 'dashboards', ...segments.map(String)] : ['/'];
}

/** After the first render, moves focus to the page's main region so screen readers start at the new page. */
export function focusMainAfterRender(): void {
  const document = inject(DOCUMENT);
  afterNextRender(() => document.getElementById('page-main')?.focus());
}
