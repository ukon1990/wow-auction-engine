import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { AdminAnalyticsApiService } from '@api/generated';
import { AdminAnalyticsDetailComponent } from './admin-analytics-detail.component';

describe('AdminAnalyticsDetailComponent', () => {
  it("shows an error's server log chain by its correlation id", async () => {
    const getAdminRequestLog = vi.fn().mockReturnValue(
      of([
        {
          loggedAt: '2026-12-04T07:28:15.123Z',
          level: 'ERROR',
          logger: 'net.jonasmf.Prices',
          message: 'Price lookup failed\njava.lang.IllegalStateException: boom',
          correlationId: 'abc',
        },
      ]),
    );
    TestBed.configureTestingModule({
      providers: [{ provide: AdminAnalyticsApiService, useValue: { getAdminRequestLog } }],
    });
    const fixture = TestBed.createComponent(AdminAnalyticsDetailComponent);
    fixture.componentRef.setInput('error', {
      error: 'api_500',
      page: '/admin/status',
      count: 2,
      visitors: 1,
      lastSeen: '2026-12-04 07:28',
      correlationId: 'abc',
    });
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(getAdminRequestLog).toHaveBeenCalledWith('abc');
    const text: string = document.body.textContent ?? '';
    expect(text).toContain('IllegalStateException: boom');
    expect(text).toContain('07:28:15.123');
  });
});
