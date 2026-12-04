import { relativeTime } from './relative-time';

describe('relativeTime', () => {
  const now = Date.parse('2026-11-04T10:00:00Z');

  it('says how long ago an ISO time was', () => {
    expect(relativeTime('2026-11-01T10:00:00Z', now, 'en')).toBe('3 days ago');
    expect(relativeTime('2026-11-04T09:59:50Z', now, 'en')).toBe('10 seconds ago');
  });

  it('takes epoch milliseconds and dates', () => {
    expect(relativeTime(now - 2 * 3_600_000, now, 'en')).toBe('2 hours ago');
    expect(relativeTime(new Date(now - 5 * 60_000), now, 'en')).toBe('5 minutes ago');
  });

  it('is empty for an unreadable time', () => {
    expect(relativeTime('not a date', now, 'en')).toBe('');
  });
});
