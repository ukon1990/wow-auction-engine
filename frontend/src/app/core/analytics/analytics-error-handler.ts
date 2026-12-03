import { ErrorHandler, inject, Injectable } from '@angular/core';

import { AnalyticsService } from './analytics.service';

/** Reports the error's name and the first line of its message (never the stack), then logs it as usual. */
@Injectable()
export class AnalyticsErrorHandler extends ErrorHandler {
  private readonly analytics = inject(AnalyticsService);

  override handleError(error: unknown): void {
    this.analytics.trackError(error);
    super.handleError(error);
  }
}
