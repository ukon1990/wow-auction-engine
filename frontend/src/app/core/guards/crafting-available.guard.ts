import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { hasCrafting } from '@core/utils/forever-realm';
import { RealmSelectionService } from '../services/realm-selection.service';

/**
 * Crafting needs Blizzard recipe data and World needs Tradewright data, which MoP Classic lacks; those realms go
 * to their auctions instead.
 */
export const craftingAvailableGuard: CanActivateFn = () => {
  const selected = inject(RealmSelectionService).selected();
  const router = inject(Router);
  if (hasCrafting(selected)) return true;
  return router.createUrlTree(
    selected ? ['/', selected.region, selected.slug, 'auctions'] : ['/realms'],
  );
};
