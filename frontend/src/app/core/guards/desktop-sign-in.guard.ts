import { isPlatformBrowser } from '@angular/common';
import { inject, PLATFORM_ID } from '@angular/core';
import { CanActivateFn } from '@angular/router';

import { authenticatedGuard } from '@core/guards/authenticated.guard';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';

/** Top-level paths that stay open signed out inside the desktop app: the sign-in flows and the privacy notice. */
export const DESKTOP_PUBLIC_PATHS: ReadonlySet<string> = new Set(['login', 'privacy']);

/**
 * Inside the Tradewright desktop app signing in is mandatory: signed-out players go to `/login` and come back
 * afterwards. In a normal browser and on the server nothing changes.
 */
export const desktopSignInGuard: CanActivateFn = (route, state) => {
  if (!isPlatformBrowser(inject(PLATFORM_ID)) || !inject(DesktopBridgeService).available()) {
    return true;
  }
  return authenticatedGuard(route, state);
};
