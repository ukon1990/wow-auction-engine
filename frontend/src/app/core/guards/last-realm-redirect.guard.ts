import { isPlatformBrowser } from '@angular/common';
import { inject, PLATFORM_ID } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { RealmSelectionService } from '../services/realm-selection.service';

/**
 * `/`: the browser opens the dashboards of the last realm used, else the realm picker. The server renders a blank
 * page, since the recent realms live in the browser's storage.
 */
export const lastRealmRedirectGuard: CanActivateFn = () => {
  if (!isPlatformBrowser(inject(PLATFORM_ID))) return true;
  const [last] = inject(RealmSelectionService).recent();
  return inject(Router).createUrlTree(
    last ? ['/', last.region, last.slug, 'dashboards'] : ['/realms'],
  );
};
