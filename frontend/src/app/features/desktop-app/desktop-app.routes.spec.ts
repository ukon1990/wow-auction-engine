import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  provideRouter,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';
import { expect, vi } from 'vitest';

import { DesktopInstall, DesktopStatus } from '@core/services/desktop-bridge.service';
import { DesktopActionsService } from './desktop-actions.service';
import { desktopSetupGuard } from './desktop-app.routes';
import { DesktopSyncService } from './desktop-sync.service';

function install(installedVersion: string | null): DesktopInstall {
  return {
    id: 'retail',
    gameVersion: 'retail',
    path: 'C:/WoW/_retail_',
    supported: true,
    gameRunning: false,
    accounts: [],
    addon: { installedVersion, latestVersion: '1.3.0', dataAddon: !!installedVersion },
  };
}

async function guard(wowFolder: string | null, installs: DesktopInstall[]) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: DesktopActionsService, useValue: { load: vi.fn(() => Promise.resolve()) } },
      {
        provide: DesktopSyncService,
        useValue: {
          status: signal({ wowFolder } as DesktopStatus),
          supportedInstalls: signal(installs),
        },
      },
    ],
  });
  const result = await TestBed.runInInjectionContext(() =>
    desktopSetupGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot),
  );
  return result instanceof UrlTree ? result.toString() : result;
}

describe('desktopSetupGuard', () => {
  it('opens the setup without a WoW folder', async () => {
    expect(await guard(null, [])).toBe('/app/setup');
  });

  it('opens the setup while no supported install has the addons', async () => {
    expect(await guard('C:/WoW', [install(null)])).toBe('/app/setup');
  });

  it('opens the overview once an install has the addons', async () => {
    expect(await guard('C:/WoW', [install('1.3.0')])).toBe(true);
  });
});
