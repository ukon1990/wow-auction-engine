import { PLATFORM_ID } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, UrlTree } from '@angular/router';

import { lastRealmRedirectGuard } from './last-realm-redirect.guard';

describe('lastRealmRedirectGuard', () => {
  function run(platform = 'browser'): boolean | UrlTree {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: PLATFORM_ID, useValue: platform }],
    });
    return TestBed.runInInjectionContext(() => lastRealmRedirectGuard({} as never, {} as never)) as
      boolean | UrlTree;
  }

  beforeEach(() => localStorage.clear());

  it('opens the realm picker without recent realms', () => {
    expect(run().toString()).toBe('/realms');
  });

  it("opens the last realm's dashboards", () => {
    localStorage.setItem(
      'wae.recentRealms',
      JSON.stringify([{ region: 'eu', slug: 'stormrage', name: 'Stormrage' }]),
    );

    expect(run().toString()).toBe('/eu/stormrage/dashboards');
  });

  it('renders a blank page on the server', () => {
    expect(run('server')).toBe(true);
  });
});
