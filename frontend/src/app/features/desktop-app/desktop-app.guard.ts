import { isPlatformBrowser } from '@angular/common';
import { inject, PLATFORM_ID } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { DesktopBridgeService } from '@core/services/desktop-bridge.service';

const APP_URL = /^\/app(?:[/?#]|$)/;

/**
 * The App page exists only inside the Tradewright desktop app. A navigation to it waits briefly for the bridge's
 * `ready` event, else goes to `/`; the nav (which runs this guard for other URLs) only checks the current state, so
 * normal visitors never wait. The server renders the page's loading frame and leaves the decision to the browser.
 */
export const desktopAppGuard: CanActivateFn = async (_route, state) => {
  const navigatingHere = APP_URL.test(state.url);
  if (!isPlatformBrowser(inject(PLATFORM_ID))) return navigatingHere;
  const bridge = inject(DesktopBridgeService);
  const router = inject(Router);
  if (!navigatingHere) return bridge.available();
  return (await bridge.whenAvailable()) || router.createUrlTree(['/']);
};
