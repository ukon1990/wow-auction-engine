import { authenticatedGuard } from '@core/guards/authenticated.guard';
import { desktopSignInGuard } from '@core/guards/desktop-sign-in.guard';
import { pendingDashboardChangesGuard } from '@features/dashboards/dashboard-pending-changes.guard';

import { routes, TitledRoutes } from './app.routes';

describe('routes', () => {
  it('redirects admin to status and exposes status as an admin child route', () => {
    const adminRoute = routes.find((route) => route.path === 'admin');
    const children = (adminRoute?.children ?? []) as TitledRoutes;
    const redirectRoute = children.find((route) => route.path === '');
    const statusRoute = children.find((route) => route.path === 'status');

    expect(redirectRoute?.redirectTo).toBe('status');
    expect(statusRoute?.title).toBe('Status');
    expect(statusRoute?.icon).toBe('query_stats');
    expect(statusRoute?.loadComponent).toBeTruthy();
  });

  it('exposes expansions as an admin child route', () => {
    const adminRoute = routes.find((route) => route.path === 'admin');
    const children = (adminRoute?.children ?? []) as TitledRoutes;
    const expansionsRoute = children.find((route) => route.path === 'expansions');

    expect(expansionsRoute?.title).toContain('Expansions');
    expect(expansionsRoute?.icon).toBe('category');
    expect(expansionsRoute?.loadComponent).toBeTruthy();
  });

  it('lists default dashboards last in the admin menu, with guarded editor routes', () => {
    const adminRoute = routes.find((route) => route.path === 'admin');
    const children = (adminRoute?.children ?? []) as TitledRoutes;
    const navPaths = children.filter((route) => route.title && route.icon).map(({ path }) => path);
    const editRoute = children.find((route) => route.path === 'dashboards/:id/edit');

    expect(navPaths.at(-1)).toBe('dashboards');
    expect(children.find((route) => route.path === 'dashboards/new')?.icon).toBeUndefined();
    expect(editRoute?.canDeactivate).toContain(pendingDashboardChangesGuard);
    expect(adminRoute?.canActivate).toHaveLength(2);
  });

  it('lists dashboards first under the realm, with guarded editor routes before the dashboard id', () => {
    const realmRoute = routes.find((route) => route.path === ':region/:realm');
    const children = (realmRoute?.children ?? []) as TitledRoutes;
    const paths = children.map((route) => route.path);
    const editRoute = children.find((route) => route.path === 'dashboards/:id/edit');

    expect(children[0].path).toBe('dashboards');
    expect(children[0].icon).toBe('dashboard');
    expect(paths.indexOf('dashboards/public')).toBeLessThan(paths.indexOf('dashboards/:id'));
    expect(paths.indexOf('dashboards/new')).toBeLessThan(paths.indexOf('dashboards/:id'));
    expect(editRoute?.canActivate).toContain(authenticatedGuard);
    expect(editRoute?.canDeactivate).toContain(pendingDashboardChangesGuard);
  });

  it('requires sign-in inside the desktop app everywhere but login and privacy', () => {
    const open = routes.filter((route) => !route.canActivate?.includes(desktopSignInGuard));

    expect(open.map(({ path }) => path)).toEqual(['login', 'privacy']);
    expect(routes.find((route) => route.path === '')?.canActivate?.[0]).toBe(desktopSignInGuard);
  });
});
