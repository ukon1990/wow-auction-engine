import { inject, Injector } from '@angular/core';

import { DesktopBridgeService } from '@core/services/desktop-bridge.service';

/**
 * Starts the automatic sync once the desktop bridge is there, whichever page is open. The sync code loads only
 * inside the app.
 */
export function startDesktopSyncWhenAvailable(): void {
  const bridge = inject(DesktopBridgeService);
  const injector = inject(Injector);
  const start = () =>
    void import('./desktop-personal-sync.service').then(({ DesktopPersonalSyncService }) =>
      injector.get(DesktopPersonalSyncService).start(),
    );
  if (bridge.available()) {
    start();
    return;
  }
  const unsubscribe = bridge.onEvent((event) => {
    if (event.type !== 'ready' || !bridge.available()) return;
    unsubscribe();
    start();
  });
}
