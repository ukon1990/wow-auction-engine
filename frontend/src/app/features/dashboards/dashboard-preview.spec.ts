import { HttpErrorResponse } from '@angular/common/http';
import { Observable, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { DashboardRows } from '@api/generated';

import {
  dashboardPreview,
  PREVIEW_DEBOUNCE_MS,
  PREVIEW_RETRY_MS,
  PreviewState,
} from './dashboard-preview';

function rows(totalItems = 1): DashboardRows {
  return {
    source: 'market',
    marketRows: [],
    page: { page: 0, pageSize: 25, totalItems, totalPages: 1 },
    problems: [],
  };
}

const tooManyRequests = () => throwError(() => new HttpErrorResponse({ status: 429 }));

describe('dashboardPreview', () => {
  let requests: Subject<string>;
  let retry: Subject<void>;
  let states: PreviewState[];
  let load: ReturnType<typeof vi.fn<(request: string) => Observable<DashboardRows>>>;

  beforeEach(() => {
    vi.useFakeTimers();
    requests = new Subject();
    retry = new Subject();
    states = [];
    load = vi.fn<(request: string) => Observable<DashboardRows>>();
  });

  afterEach(() => vi.useRealTimers());

  const start = () =>
    dashboardPreview(requests, load, retry).subscribe((state) => states.push(state));

  it('loads once after the edits settle', () => {
    load.mockReturnValue(new Subject<DashboardRows>());
    start();

    requests.next('a');
    requests.next('ab');
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS - 1);
    expect(load).not.toHaveBeenCalled();

    vi.advanceTimersByTime(1);
    expect(load).toHaveBeenCalledExactlyOnceWith('ab');
    expect(states).toEqual([{ status: 'loading' }]);
  });

  it('skips a request equal to the last one', () => {
    load.mockReturnValue(new Subject<DashboardRows>());
    start();

    requests.next('a');
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS);
    requests.next('a');
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS);

    expect(load).toHaveBeenCalledTimes(1);
  });

  it('cancels a running load when a newer request comes', () => {
    const first = new Subject<DashboardRows>();
    const second = new Subject<DashboardRows>();
    load.mockReturnValueOnce(first).mockReturnValueOnce(second);
    start();

    requests.next('a');
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS);
    requests.next('b');
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS);
    first.next(rows(1));
    second.next(rows(2));

    expect(first.observed).toBe(false);
    expect(states.at(-1)).toEqual({ status: 'ready', rows: rows(2) });
  });

  it('retries once after a 429 and then waits for the Retry button', () => {
    load.mockImplementation(tooManyRequests);
    start();

    requests.next('a');
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS);
    expect(states.at(-1)).toEqual({ status: 'rateLimited' });

    vi.advanceTimersByTime(PREVIEW_RETRY_MS);
    expect(load).toHaveBeenCalledTimes(2);
    expect(states.at(-1)).toEqual({ status: 'rateLimited' });

    vi.advanceTimersByTime(PREVIEW_RETRY_MS * 5);
    expect(load).toHaveBeenCalledTimes(2);

    retry.next();
    expect(load).toHaveBeenCalledTimes(3);
  });

  it('reports other failures as errors without retrying', () => {
    load.mockImplementation(() => throwError(() => new HttpErrorResponse({ status: 500 })));
    start();

    requests.next('a');
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS + PREVIEW_RETRY_MS);

    expect(load).toHaveBeenCalledTimes(1);
    expect(states.at(-1)).toEqual({ status: 'error' });
  });
});
