import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { expect } from 'vitest';

import { AuthService } from '@core/services/auth.service';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { DesktopViewService, isAppUrl } from './desktop-view.service';

@Component({ template: '' })
class BlankPage {}

async function setup({ signedIn = true, recent = [] as { region: string; slug: string }[] } = {}) {
  sessionStorage.clear();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: BlankPage }]),
      { provide: DesktopBridgeService, useValue: { available: signal(true) } },
      {
        provide: AuthService,
        useValue: { user: signal(signedIn ? { email: 'a@b.test', roles: [] } : null) },
      },
      { provide: RealmSelectionService, useValue: { recent: signal(recent) } },
    ],
  });
  const router = TestBed.inject(Router);
  const view = TestBed.inject(DesktopViewService);
  return { router, view };
}

function press(key: string, target: EventTarget = window) {
  const event = new KeyboardEvent('keydown', { key, ctrlKey: true, bubbles: true });
  target.dispatchEvent(event);
}

describe('DesktopViewService', () => {
  it('tells App URLs from the website', () => {
    expect(isAppUrl('/app')).toBe(true);
    expect(isAppUrl('/app/sync?x=1')).toBe(true);
    expect(isAppUrl('/apples')).toBe(false);
    expect(isAppUrl('/eu/draenor/auctions')).toBe(false);
  });

  it('returns to the last website page, never to login or an App page', async () => {
    const { router, view } = await setup();

    await router.navigateByUrl('/eu/draenor/auctions?search=ore');
    await router.navigateByUrl('/login');
    await router.navigateByUrl('/app/sync');

    expect(view.view()).toBe('app');
    expect(view.websiteUrl()).toBe('/eu/draenor/auctions?search=ore');
    view.open('website');
    await TestBed.inject(Router).navigated;
    await new Promise((resolve) => setTimeout(resolve));
    expect(router.url).toBe('/eu/draenor/auctions?search=ore');
  });

  it('falls back to the last realm’s dashboards, then the realm picker', async () => {
    expect((await setup()).view.websiteUrl()).toBe('/realms');
    TestBed.resetTestingModule();
    const { view } = await setup({ recent: [{ region: 'eu', slug: 'draenor' }] });
    expect(view.websiteUrl()).toBe('/eu/draenor/dashboards');
  });

  it('switches with Ctrl+1 and Ctrl+2, but not while typing', async () => {
    const { router } = await setup();
    await router.navigateByUrl('/realms');

    press('1');
    await new Promise((resolve) => setTimeout(resolve));
    expect(router.url).toBe('/app');

    const input = document.createElement('input');
    document.body.append(input);
    press('2', input);
    await new Promise((resolve) => setTimeout(resolve));
    expect(router.url).toBe('/app');
    input.remove();

    press('2');
    await new Promise((resolve) => setTimeout(resolve));
    expect(router.url).toBe('/realms');
  });

  it('does not switch while signed out', async () => {
    const { router, view } = await setup({ signedIn: false });
    await router.navigateByUrl('/login');

    press('1');
    view.open('app');
    await new Promise((resolve) => setTimeout(resolve));

    expect(view.enabled()).toBe(false);
    expect(router.url).toBe('/login');
  });
});
