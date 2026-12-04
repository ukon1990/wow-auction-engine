import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { restoreErrorMessage } from './desktop-errors';

const http = (status: number) => new HttpErrorResponse({ status });
const bridge = (code: number) => Object.assign(new Error('refused'), { code });

describe('restoreErrorMessage', () => {
  it.each([
    [http(401), 'Your session ended'],
    [http(404), 'nothing to restore yet'],
    [http(429), 'Too many restores'],
    [http(500), 'could not be loaded'],
    [bridge(409), 'Install or update the Tradewright addons first'],
    [bridge(500), 'restart Tradewright'],
  ])('explains %o', (cause, text) => {
    expect(restoreErrorMessage(cause)).toContain(text);
  });
});
