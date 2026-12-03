import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AdminAnalyticsApiService, AdminApiService } from '@api/generated';
import { UserRole } from '@api/auth/auth.model';
import { AuthService, AuthUser } from '@core/services/auth.service';
import {
  AdminMonitorWidgetComponent,
  AdminMonitorWidgetState,
} from './admin-monitor-widget.component';
import { performanceReport } from './admin-performance-test-fixtures';

describe('AdminMonitorWidgetComponent', () => {
  const user = signal<AuthUser | null>(null);
  const report = performanceReport();

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { user } },
        {
          provide: AdminAnalyticsApiService,
          useValue: {
            getAdminAnalyticsSummary: vitest.fn().mockReturnValue(
              of({
                liveVisitors: 3,
                visitorsToday: 42,
                pageViewsToday: 130,
                errorsToday: 0,
                livePages: [
                  { key: '/:region/:realm/auctions', count: 5, visitors: 2, signedIn: 0 },
                ],
                lastMinutes: [],
              }),
            ),
          },
        },
        {
          provide: AdminApiService,
          useValue: {
            getAdminPerformanceReport: vitest.fn().mockReturnValue(
              of({
                ...report,
                samples: report.samples.map((sample, index) => ({
                  ...sample,
                  at: new Date(Date.now() - (2 - index) * 60_000).toISOString(),
                })),
              }),
            ),
            getAdminPerformanceSummary: vitest.fn().mockReturnValue(
              of({
                uptimeMs: 1,
                warnings: [],
                thresholds: report.thresholds,
                latest: report.samples[1],
              }),
            ),
          },
        },
      ],
    });
  });

  function render(): HTMLElement {
    const fixture = TestBed.createComponent(AdminMonitorWidgetComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('stays hidden for non-admins even when switched on', () => {
    TestBed.inject(AdminMonitorWidgetState).set(true);
    user.set({ email: 'user@example.com', roles: [] });

    expect(render().textContent).not.toContain('Server');
  });

  it('shows the latest sample to admins who switched it on and remembers the choice', () => {
    user.set({ email: 'admin@example.com', roles: [UserRole.Admin] });
    TestBed.inject(AdminMonitorWidgetState).set(true);

    expect(render().textContent).toContain('Heap 100 / 500 MB');
    expect(localStorage.getItem('wae.admin.monitor-widget')).toBe('on');
  });

  it('shows live visitors alone, and both parts in one card when both are switched on', () => {
    user.set({ email: 'admin@example.com', roles: [UserRole.Admin] });
    const state = TestBed.inject(AdminMonitorWidgetState);
    state.setAnalytics(true);

    const visitorsOnly = render();
    expect(visitorsOnly.textContent).toContain('3 live · 42 today · 130 views');
    expect(visitorsOnly.textContent).not.toContain('Heap');

    state.set(true);
    const both = render();
    expect(both.querySelectorAll('aside')).toHaveLength(1);
    expect(both.textContent).toContain('Heap 100 / 500 MB');
    expect(both.textContent).toContain('visitors / min');
    const lines = [...both.querySelectorAll('polyline')].map(
      (line) => line.getAttribute('points') ?? '',
    );
    expect(lines).toHaveLength(2);
    expect(lines.every((points) => points.split(' ').length >= 2)).toBe(true);
    expect(localStorage.getItem('wae.admin.analytics-widget')).toBe('on');
  });
});
