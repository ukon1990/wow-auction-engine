import { PLATFORM_ID, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot } from '@angular/router';
import { expect, vi } from 'vitest';

import { desktopAppGuard } from './desktop-app.guard';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';

describe('desktopAppGuard', () => {
  const redirect = { redirect: '/' };
  const router = { createUrlTree: vi.fn(() => redirect) };

  function setup(platform: 'browser' | 'server', available: boolean) {
    const bridge = {
      available: signal(available),
      whenAvailable: vi.fn(() => Promise.resolve(available)),
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: PLATFORM_ID, useValue: platform },
        { provide: Router, useValue: router },
        { provide: DesktopBridgeService, useValue: bridge },
      ],
    });
    const run = (url: string) =>
      TestBed.runInInjectionContext(() =>
        desktopAppGuard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
      );
    return { bridge, run };
  }

  it('opens the App page inside the desktop app', async () => {
    const { run } = setup('browser', true);

    await expect(run('/app')).resolves.toBe(true);
  });

  it('sends normal visitors to the start page after waiting for the bridge', async () => {
    const { bridge, run } = setup('browser', false);

    await expect(run('/app')).resolves.toBe(redirect);
    expect(bridge.whenAvailable).toHaveBeenCalled();
    expect(router.createUrlTree).toHaveBeenCalledWith(['/']);
  });

  it('hides the nav item without waiting when another page is open', async () => {
    const { bridge, run } = setup('browser', false);

    await expect(run('/eu/draenor/auctions')).resolves.toBe(false);
    expect(bridge.whenAvailable).not.toHaveBeenCalled();
  });

  it('renders the page frame on the server but hides the nav item there', async () => {
    const { run } = setup('server', false);

    await expect(run('/app')).resolves.toBe(true);
    await expect(run('/realms')).resolves.toBe(false);
  });
});
