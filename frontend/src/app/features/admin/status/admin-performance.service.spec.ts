import { PLATFORM_ID } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { AdminApiService } from '@api/generated';
import { AdminPerformanceService } from './admin-performance.service';
import { performanceReport, performanceSample } from './admin-performance-test-fixtures';

describe('AdminPerformanceService', () => {
  let api: { getAdminPerformanceReport: ReturnType<typeof vitest.fn> };

  function setup(platform = 'browser'): AdminPerformanceService {
    TestBed.configureTestingModule({
      providers: [
        { provide: AdminApiService, useValue: api },
        { provide: PLATFORM_ID, useValue: platform },
      ],
    });
    return TestBed.inject(AdminPerformanceService);
  }

  beforeEach(() => {
    vitest.useFakeTimers();
    api = { getAdminPerformanceReport: vitest.fn().mockReturnValue(of(performanceReport())) };
  });

  afterEach(() => vitest.useRealTimers());

  it('loads the range once, then replaces the newest point with what the server has from it on', () => {
    const service = setup();
    const stop = service.start();

    expect(api.getAdminPerformanceReport).toHaveBeenCalledWith(undefined, '1h');
    expect(service.samples()).toHaveLength(2);

    api.getAdminPerformanceReport.mockReturnValue(
      of(
        performanceReport({
          samples: [
            performanceSample('2026-06-23T06:00:05Z', { heapUsedMb: 222 }),
            performanceSample('2026-06-23T06:00:10Z'),
          ],
        }),
      ),
    );
    vitest.advanceTimersByTime(5_000);

    expect(api.getAdminPerformanceReport).toHaveBeenLastCalledWith('2026-06-23T06:00:05Z', '1h');
    expect(service.samples().map((sample) => sample.at)).toEqual([
      '2026-06-23T06:00:00Z',
      '2026-06-23T06:00:05Z',
      '2026-06-23T06:00:10Z',
    ]);
    expect(service.samples()[1].heapUsedMb).toBe(222);
    stop();
  });

  it('drops points older than the range', () => {
    api.getAdminPerformanceReport.mockReturnValue(
      of(
        performanceReport({
          samples: [
            performanceSample('2026-06-23T04:00:00Z'),
            performanceSample('2026-06-23T06:00:00Z'),
          ],
        }),
      ),
    );
    const service = setup();
    const stop = service.start();

    expect(service.samples().map((sample) => sample.at)).toEqual(['2026-06-23T06:00:00Z']);
    stop();
  });

  it('reloads the whole history when the range changes', () => {
    const service = setup();
    const stop = service.start();

    service.setRange('24h');

    expect(api.getAdminPerformanceReport).toHaveBeenLastCalledWith(undefined, '24h');
    stop();
  });

  it('stops fetching when the last caller leaves', () => {
    const service = setup();
    service.start()();

    vitest.advanceTimersByTime(20_000);

    expect(api.getAdminPerformanceReport).toHaveBeenCalledOnce();
  });

  it('does not fetch during server rendering', () => {
    setup('server').start();

    expect(api.getAdminPerformanceReport).not.toHaveBeenCalled();
  });
});
