import { registerLocaleData } from '@angular/common';
import localeDe from '@angular/common/locales/de';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { EE_FORMAT_LOCALE, formatLocaleDate, LocaleDatePipe } from './locale-date.pipe';

registerLocaleData(localeDe);

const timestamp = '2026-05-23T09:15:00.000Z';

describe('LocaleDatePipe', () => {
  it('formats with the provided format locale and follows its changes', () => {
    const locale = signal('en-US');
    TestBed.configureTestingModule({
      providers: [LocaleDatePipe, { provide: EE_FORMAT_LOCALE, useValue: () => locale() }],
    });
    const pipe = TestBed.inject(LocaleDatePipe);

    expect(pipe.transform(timestamp, 'yyyy MMMM')).toBe('2026 May');

    locale.set('de');
    expect(pipe.transform(timestamp, 'yyyy MMMM')).toBe('2026 Mai');
  });

  it('returns an empty string for missing values', () => {
    expect(formatLocaleDate(null, 'short', 'en-US')).toBe('');
    expect(formatLocaleDate('', 'short', 'en-US')).toBe('');
  });
});
