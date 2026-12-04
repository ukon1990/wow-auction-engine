import { PLATFORM_ID, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot } from '@angular/router';
import { expect, vi } from 'vitest';

import { AuthService } from '@core/services/auth.service';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';

import { desktopSignInGuard } from './desktop-sign-in.guard';

function setup({
  bridge = true,
  signedIn = false,
  platform = 'browser',
}: { bridge?: boolean; signedIn?: boolean; platform?: string } = {}) {
  const redirect = {};
  const router = { createUrlTree: vi.fn(() => redirect) };
  TestBed.configureTestingModule({
    providers: [
      { provide: PLATFORM_ID, useValue: platform },
      { provide: Router, useValue: router },
      { provide: DesktopBridgeService, useValue: { available: signal(bridge) } },
      {
        provide: AuthService,
        useValue: {
          whenReady: () => Promise.resolve(signedIn ? { email: 'a@b.test', roles: [] } : null),
        },
      },
    ],
  });
  const state = { url: '/eu/draenor/auctions' } as RouterStateSnapshot;
  const run = () =>
    TestBed.runInInjectionContext(() => desktopSignInGuard({} as ActivatedRouteSnapshot, state)) as
      Promise<unknown> | boolean;
  return { router, redirect, run };
}

describe('desktopSignInGuard', () => {
  it('sends signed-out players in the app to the sign-in page and back', async () => {
    const { router, redirect, run } = setup();

    await expect(run()).resolves.toBe(redirect);
    expect(router.createUrlTree).toHaveBeenCalledWith(['/login'], {
      queryParams: { returnTo: '/eu/draenor/auctions' },
    });
  });

  it('lets signed-in players in the app through', async () => {
    const { run } = setup({ signedIn: true });

    await expect(run()).resolves.toBe(true);
  });

  it('changes nothing in a normal browser or on the server', () => {
    expect(setup({ bridge: false }).run()).toBe(true);
    TestBed.resetTestingModule();
    expect(setup({ platform: 'server' }).run()).toBe(true);
  });
});
