import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, RouterStateSnapshot } from '@angular/router';
import { of } from 'rxjs';

import { Realm, RealmApiService } from '@api/generated';
import { routes } from '../../app.routes';
import { AuthService } from './auth.service';
import { adminLast, MenuService } from './menu.service';
import { RealmSelectionService } from './realm-selection.service';

const realmFixture: Realm = {
  region: Realm.RegionEnum.Eu,
  name: 'Stormrage',
  slug: 'stormrage',
  category: 'PvP',
  gameVersion: 'retail',
  locale: 'en_GB',
  timezone: 'Europe/Paris',
};

const loadComponent = () => Promise.resolve(class TestRouteComponent {});

describe('MenuService', () => {
  let service: MenuService;
  let routeSnapshot: ActivatedRouteSnapshot;
  let routerState: RouterStateSnapshot;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: RealmApiService,
          useValue: {
            listRealms: () => of([]),
            getRealm: () =>
              of({
                realm: realmFixture,
                auctionHouse: { connectedRealmId: 1 },
                commodity: { connectedRealmId: -2 },
              }),
          },
        },
      ],
    });
    service = TestBed.inject(MenuService);
    routeSnapshot = {} as ActivatedRouteSnapshot;
    routerState = { url: '/test' } as RouterStateSnapshot;
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  describe('getActiveRouteLinks', () => {
    it('returns nav items for routes with a title and icon, exposing absolute routerLinks', async () => {
      const links = await service.getActiveRouteLinks(
        [
          { title: 'First page', path: '', icon: 'query_stats', loadComponent },
          { title: 'Second page', path: 'second', icon: 'search', loadComponent },
        ],
        routeSnapshot,
        routerState,
      );

      expect(links.length).toBe(2);
      expect(links[0].label).toBe('First page');
      expect(links[0].icon).toBe('query_stats');
      expect(links[0].routerLink).toBe('/');
      expect(links[1].routerLink).toBe('/second');
      expect(links[0].children).toEqual([]);
    });

    it('puts Admin last although its route comes first', async () => {
      const links = await service.getActiveRouteLinks(
        [
          { title: 'Admin', path: 'admin', icon: 'admin_panel_settings', loadComponent },
          { title: 'Dashboards', path: 'dashboards', icon: 'dashboard', loadComponent },
          { title: 'Auctions', path: 'auctions', icon: 'travel_explore', loadComponent },
        ],
        routeSnapshot,
        routerState,
      );

      expect(adminLast(links).map((link) => link.label)).toEqual([
        'Dashboards',
        'Auctions',
        'Admin',
      ]);
    });

    it('includes link when canActivate returns true', async () => {
      const canActivate = vitest.fn().mockReturnValue(Promise.resolve(true));
      const links = await service.getActiveRouteLinks(
        [
          {
            title: 'Admin page',
            path: 'admin',
            icon: 'admin_panel_settings',
            canActivate: [canActivate],
          },
        ],
        routeSnapshot,
        routerState,
      );

      expect(links.length).toBe(1);
    });

    it('hides links if the user can not activate them', async () => {
      const canActivate = vitest.fn().mockReturnValue(Promise.resolve(false));
      const links = await service.getActiveRouteLinks(
        [
          {
            title: 'Admin page',
            path: 'admin',
            icon: 'admin_panel_settings',
            canActivate: [canActivate],
          },
        ],
        routeSnapshot,
        routerState,
      );

      expect(links.length).toBe(0);
    });

    it('skips routes that need a realm when none has been selected, but still descends through realm-less parents', async () => {
      const links = await service.getActiveRouteLinks(
        [
          {
            path: ':region/:realm',
            children: [
              { path: 'auctions', title: 'Auctions', icon: 'travel_explore', loadComponent },
            ],
          },
        ],
        routeSnapshot,
        routerState,
        '',
        null,
      );

      expect(links).toEqual([]);
    });

    it('substitutes :region and :realm with the selected realm to build absolute paths', async () => {
      const links = await service.getActiveRouteLinks(
        [
          {
            path: ':region/:realm',
            children: [
              { path: 'auctions', title: 'Auctions', icon: 'travel_explore', loadComponent },
            ],
          },
        ],
        routeSnapshot,
        routerState,
        '',
        realmFixture,
      );

      expect(links.length).toBe(1);
      expect(links[0].label).toBe('Auctions');
      expect(links[0].routerLink).toBe('/eu/stormrage/auctions');
    });

    it('includes direct children of :region/:realm in the nav together with future top-level routes', async () => {
      const links = await service.getActiveRouteLinks(
        [
          {
            path: ':region/:realm',
            children: [
              { path: 'auctions', title: 'Auctions', icon: 'travel_explore', loadComponent },
              { path: 'crafting', title: 'Crafting', icon: 'schema', loadComponent },
            ],
          },
          { path: 'settings', title: 'Settings', icon: 'settings', loadComponent },
        ],
        routeSnapshot,
        routerState,
        '',
        realmFixture,
      );

      expect(links.map((link) => link.label)).toEqual(['Auctions', 'Crafting', 'Settings']);
      expect(links.map((link) => link.routerLink)).toEqual([
        '/eu/stormrage/auctions',
        '/eu/stormrage/crafting',
        '/settings',
      ]);
    });

    it('shows top-level titled routes without a selected realm, but not realm-scoped children', async () => {
      const links = await service.getActiveRouteLinks(
        [
          {
            path: ':region/:realm',
            children: [
              { path: 'auctions', title: 'Auctions', icon: 'travel_explore', loadComponent },
            ],
          },
          { path: 'settings', title: 'Settings', icon: 'settings', loadComponent },
        ],
        routeSnapshot,
        routerState,
        '',
        null,
      );

      expect(links.length).toBe(1);
      expect(links[0].label).toBe('Settings');
      expect(links[0].routerLink).toBe('/settings');
    });

    it('keeps titled parents without loadComponent as non-links while exposing linked children', async () => {
      const links = await service.getActiveRouteLinks(
        [
          {
            path: 'admin',
            title: 'Admin',
            icon: 'admin_panel_settings',
            children: [
              {
                path: 'users',
                title: 'Users',
                icon: 'manage_accounts',
                loadComponent,
              },
            ],
          },
        ],
        routeSnapshot,
        routerState,
      );

      expect(links.length).toBe(1);
      expect(links[0].label).toBe('Admin');
      expect(links[0].routerLink).toBeUndefined();
      expect(links[0].children).toEqual([
        {
          id: 'admin/users',
          label: 'Users',
          icon: 'manage_accounts',
          routerLink: '/admin/users',
          children: [],
        },
      ]);
    });
  });
});

describe('MenuService with the app routes', () => {
  async function navLabels(realm: Realm, signedIn: boolean) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: RealmSelectionService, useValue: { selected: signal(realm) } },
        {
          provide: AuthService,
          useValue: { whenReady: () => Promise.resolve(signedIn ? { roles: [] } : null) },
        },
      ],
    });
    const links = await TestBed.inject(MenuService).getActiveRouteLinks(
      routes,
      {} as ActivatedRouteSnapshot,
      { url: '/' } as RouterStateSnapshot,
      '',
      realm,
    );
    return adminLast(links).map((link) => link.label);
  }

  it('shows World on retail and Addon data, before Admin, only to signed-in users', async () => {
    expect(await navLabels(realmFixture, false)).toEqual([
      'Dashboards',
      'Auctions',
      'Crafting',
      'World',
    ]);
    TestBed.resetTestingModule();
    expect(await navLabels(realmFixture, true)).toEqual([
      'Dashboards',
      'Auctions',
      'Crafting',
      'World',
      'Addon data',
    ]);
  });

  it('hides World and Crafting on MoP Classic', async () => {
    const labels = await navLabels({ ...realmFixture, gameVersion: 'classic' }, false);

    expect(labels).toEqual(['Dashboards', 'Auctions']);
  });
});
