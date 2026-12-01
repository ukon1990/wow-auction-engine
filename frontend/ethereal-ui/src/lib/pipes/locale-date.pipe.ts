import { formatDate } from '@angular/common';
import { inject, InjectionToken, LOCALE_ID, Pipe, PipeTransform } from '@angular/core';

export type LocaleDateValue = string | number | Date | null | undefined;

/**
 * Returns the locale used to format dates and times. Defaults to `LOCALE_ID`; the app overrides it
 * so every date (header, tables, admin pages) follows the same locale.
 */
export const EE_FORMAT_LOCALE = new InjectionToken<() => string>('EE_FORMAT_LOCALE', {
  providedIn: 'root',
  factory: () => {
    const localeId = inject(LOCALE_ID);
    return () => localeId;
  },
});

/** `formatDate` that returns '' for missing values. */
export function formatLocaleDate(value: LocaleDateValue, format: string, locale: string): string {
  if (value === null || value === undefined || value === '') return '';
  return formatDate(value, format, locale);
}

/**
 * `{{ value | eeDate: 'short' }}`: like `date`, but formatted with {@link EE_FORMAT_LOCALE}. Impure
 * so it follows locale changes; the last result is cached.
 */
@Pipe({ name: 'eeDate', pure: false })
export class LocaleDatePipe implements PipeTransform {
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  private lastKey = '';
  private lastResult = '';

  transform(value: LocaleDateValue, format = 'mediumDate'): string {
    const locale = this.formatLocale();
    const key = `${String(value instanceof Date ? value.getTime() : value)}|${format}|${locale}`;
    if (key !== this.lastKey) {
      this.lastKey = key;
      this.lastResult = formatLocaleDate(value, format, locale);
    }
    return this.lastResult;
  }
}
