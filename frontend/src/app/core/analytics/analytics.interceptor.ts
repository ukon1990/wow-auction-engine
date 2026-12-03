import { HttpErrorResponse, HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { tap } from 'rxjs';

import { CORRELATION_ID_HEADER } from '../../../request-identifiers';
import { AnalyticsService } from './analytics.service';

/** Times every `/api` call in the browser as a round trip, and reports server and network failures. */
export const analyticsInterceptor: HttpInterceptorFn = (request, next) => {
  if (!request.url.startsWith('/api/') || typeof performance === 'undefined') return next(request);
  const analytics = inject(AnalyticsService);
  const start = performance.now();
  const correlationId = request.headers.get(CORRELATION_ID_HEADER) ?? undefined;
  const report = (status: number) =>
    analytics.trackApi(request.url, Math.round(performance.now() - start), status, correlationId);
  return next(request).pipe(
    tap({
      next: (event) => {
        if (event instanceof HttpResponse) report(event.status);
      },
      error: (error: unknown) => report(error instanceof HttpErrorResponse ? error.status : 0),
    }),
  );
};
