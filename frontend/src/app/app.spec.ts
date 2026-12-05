import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { App } from './app';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { HealthApiService, Realm, RealmApiService } from '@api/generated';

const apiStubs = {
  listRealms: () => of([]),
  getRealm: () =>
    of({
      realm: {
        region: Realm.RegionEnum.Eu,
        name: 'R',
        slug: 'r',
        category: '',
        locale: '',
        timezone: '',
      },
      auctionHouse: { connectedRealmId: 1 },
      commodity: { connectedRealmId: -2 },
    }),
};

describe('App', () => {
  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([]),
        { provide: RealmApiService, useValue: apiStubs },
        { provide: HealthApiService, useValue: { getBlizzardStatus: () => of([]) } },
      ],
    }).compileComponents();
  });

  it('should create the app', () => {
    const fixture = TestBed.createComponent(App);
    const app = fixture.componentInstance;
    expect(app).toBeTruthy();
  });

  describe('header', () => {
    beforeEach(() => {
      globalThis.ResizeObserver ??= class {
        observe(): void {}
        unobserve(): void {}
        disconnect(): void {}
      };
    });

    function selectStoredRealm(): void {
      localStorage.setItem('wae.selectedRealm', JSON.stringify({ region: 'eu', slug: 'r' }));
    }

    function renderHeader(lastModified?: { auctionHouse?: string; commodity?: string }): string {
      const realmSelection = TestBed.inject(RealmSelectionService);
      realmSelection.auctionHouseDetails.set(
        lastModified?.auctionHouse
          ? { connectedRealmId: 1, lastModified: lastModified.auctionHouse }
          : null,
      );
      realmSelection.commodityDetails.set(
        lastModified?.commodity
          ? { connectedRealmId: -2, lastModified: lastModified.commodity }
          : null,
      );
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();
      return (fixture.nativeElement as HTMLElement).querySelector('header')?.textContent ?? '';
    }

    it('hides the realm link and last-modified line when no realm is selected', () => {
      const header = renderHeader({ auctionHouse: '2026-01-01T10:00:00Z' });

      expect(header).not.toContain('Change realm');
      expect(header).not.toContain('Updated');
    });

    it('shows the selected realm as the realm switcher menu', () => {
      selectStoredRealm();
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const trigger = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('header button'),
      ).find((button) => button.textContent?.includes('Change realm'));
      expect(trigger?.getAttribute('aria-haspopup')).toBe('menu');
    });

    it('hides the last-modified line when no times are known', () => {
      selectStoredRealm();

      expect(renderHeader()).not.toContain('Updated');
    });

    it('shows one time when realm and commodities were updated together', () => {
      selectStoredRealm();
      const header = renderHeader({
        auctionHouse: '2026-01-01T10:00:00Z',
        commodity: '2026-01-01T10:00:00Z',
      });

      expect(header).toContain('Updated');
      expect(header).not.toContain('Commodities');
    });

    it('labels realm and commodity ages when they differ', () => {
      selectStoredRealm();
      const header = renderHeader({
        auctionHouse: '2026-01-01T10:00:00Z',
        commodity: new Date(Date.now() - 5 * 60_000).toISOString(),
      });

      expect(header).toMatch(/Auctions .+ ago · Commodities .+ ago/);
    });

    it('offers Sign in to anonymous visitors', () => {
      const fixture = TestBed.createComponent(App);
      fixture.detectChanges();

      const accountLink = (fixture.nativeElement as HTMLElement).querySelector(
        'header a[aria-label="Sign in"]',
      );
      expect(accountLink?.getAttribute('href')).toBe('/login');
    });
  });
});
