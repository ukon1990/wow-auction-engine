import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { AdminAnalyticsApiService } from '@api/generated';
import { AdminAnalyticsDetailComponent } from './admin-analytics-detail.component';

describe('AdminAnalyticsDetailComponent', () => {
  it("shows an error's trace waterfall and server log chain by its correlation id", async () => {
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
    const span = { correlationId: 'abc', traceId: 't', attributes: '' };
    const getAdminTrace = vi.fn().mockReturnValue(
      of([
        {
          ...span,
          spanId: 'b',
          parentId: 'a',
          name: 'sql',
          startedAt: '2026-12-04T07:28:15.200Z',
          durationMicros: 50_000,
        },
        {
          ...span,
          spanId: 'a',
          name: 'http get /auctions',
          startedAt: '2026-12-04T07:28:15.100Z',
          durationMicros: 200_000,
        },
      ]),
    );
    TestBed.configureTestingModule({
      providers: [
        { provide: AdminAnalyticsApiService, useValue: { getAdminRequestLog, getAdminTrace } },
      ],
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
    const logged = new Date('2026-12-04T07:28:15.123Z');
    const pad = (value: number) => String(value).padStart(2, '0');
    expect(text).toContain(`${pad(logged.getHours())}:${pad(logged.getMinutes())}:15.123`);
    const rows = [...document.querySelectorAll('[role="listitem"]')].map((row) => row.textContent);
    expect(rows[0]).toContain('http get /auctions');
    expect(rows[0]).toContain('200.0 ms');
    expect(rows[1]).toContain('sql');
  });
});
