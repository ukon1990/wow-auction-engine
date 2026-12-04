import { inject } from '@angular/core';
import { CanActivateFn, Router, Routes } from '@angular/router';

import { DesktopActionsService } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';

/** True when the app still needs a WoW folder or a supported install without the addons. */
export function needsSetup(sync: DesktopSyncService): boolean {
  const supported = sync.supportedInstalls();
  return (
    !sync.status()?.wowFolder ||
    !supported.length ||
    supported.every((install) => !install.addon.installedVersion)
  );
}

/** `/app` opens the setup until a WoW folder is chosen and an install has the addons. */
export const desktopSetupGuard: CanActivateFn = async () => {
  const sync = inject(DesktopSyncService);
  const router = inject(Router);
  await inject(DesktopActionsService).load();
  return needsSetup(sync) ? router.createUrlTree(['/app/setup']) : true;
};

export const DESKTOP_APP_ROUTES: Routes = [
  {
    path: 'setup',
    title: $localize`:@@desktopApp.setup.route:Set up the app`,
    loadComponent: () => import('./desktop-setup.page').then((module) => module.DesktopSetupPage),
  },
  {
    path: '',
    loadComponent: () =>
      import('./desktop-app-shell.component').then((module) => module.DesktopAppShellComponent),
    children: [
      {
        path: '',
        pathMatch: 'full',
        title: $localize`:@@desktopApp.overview.route:Overview`,
        canActivate: [desktopSetupGuard],
        loadComponent: () =>
          import('./desktop-overview.page').then((module) => module.DesktopOverviewPage),
      },
      {
        path: 'sync',
        title: $localize`:@@desktopApp.sync.route:Sync`,
        loadComponent: () => import('./desktop-sync.page').then((module) => module.DesktopSyncPage),
      },
      {
        path: 'market-data',
        title: $localize`:@@desktopApp.market.route:Market data`,
        loadComponent: () =>
          import('./desktop-market.page').then((module) => module.DesktopMarketPage),
      },
      {
        path: 'addons',
        title: $localize`:@@desktopApp.addons.route:Addons`,
        loadComponent: () =>
          import('./desktop-addons.page').then((module) => module.DesktopAddonsPage),
      },
      {
        path: 'settings',
        title: $localize`:@@desktopApp.settings.route:Settings`,
        loadComponent: () =>
          import('./desktop-settings.page').then((module) => module.DesktopSettingsPage),
      },
    ],
  },
];
