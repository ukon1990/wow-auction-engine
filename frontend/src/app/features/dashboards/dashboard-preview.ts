import {
  catchError,
  concat,
  debounceTime,
  distinctUntilChanged,
  map,
  merge,
  Observable,
  of,
  share,
  startWith,
  switchMap,
  timer,
  withLatestFrom,
} from 'rxjs';

import { DashboardRows } from '@api/generated';

import { httpStatus } from './dashboard.service';

export const PREVIEW_DEBOUNCE_MS = 600;
export const PREVIEW_RETRY_MS = 10_000;

export type PreviewState =
  | { readonly status: 'loading' }
  | { readonly status: 'ready'; readonly rows: DashboardRows }
  | { readonly status: 'rateLimited' }
  | { readonly status: 'error' };

/**
 * Runs `load` for each request after edits settle: debounced, skipping requests equal to the last one, and
 * cancelling a running load when a newer request comes. A 429 retries once after {@link PREVIEW_RETRY_MS};
 * `retry$` runs the last request again (the Retry button).
 */
export function dashboardPreview<T>(
  requests$: Observable<T>,
  load: (request: T) => Observable<DashboardRows>,
  retry$: Observable<unknown>,
): Observable<PreviewState> {
  const settled$ = requests$.pipe(
    debounceTime(PREVIEW_DEBOUNCE_MS),
    distinctUntilChanged((previous, next) => JSON.stringify(previous) === JSON.stringify(next)),
    share(),
  );
  const retried$ = retry$.pipe(
    withLatestFrom(settled$),
    map(([, request]) => request),
  );
  const run = (request: T, retryWhenLimited: boolean): Observable<PreviewState> =>
    load(request).pipe(
      map((rows): PreviewState => ({ status: 'ready', rows })),
      catchError((error: unknown) => {
        if (httpStatus(error) !== 429) return of<PreviewState>({ status: 'error' });
        const limited = of<PreviewState>({ status: 'rateLimited' });
        return retryWhenLimited
          ? concat(limited, timer(PREVIEW_RETRY_MS).pipe(switchMap(() => run(request, false))))
          : limited;
      }),
      startWith<PreviewState>({ status: 'loading' }),
    );
  return merge(settled$, retried$).pipe(switchMap((request) => run(request, true)));
}
