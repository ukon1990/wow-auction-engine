import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AdminApiService } from '@api/generated';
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
          provide: AdminApiService,
          useValue: {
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
});
