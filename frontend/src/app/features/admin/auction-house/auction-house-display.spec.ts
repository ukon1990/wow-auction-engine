import { delayLabel, isNextUpdateFarOff } from './auction-house-display';

describe('auction house display helpers', () => {
  it('shows min, average and max delay in minutes', () => {
    expect(delayLabel({ lowestDelay: 30, avgDelay: 45, highestDelay: 120 })).toBe(
      '30 / 45 / 120 min',
    );
  });

  it('shows a dash for missing delay values', () => {
    expect(delayLabel({ lowestDelay: 30, avgDelay: undefined, highestDelay: undefined })).toBe(
      '30 / — / — min',
    );
  });

  describe('isNextUpdateFarOff', () => {
    const now = Date.parse('2026-11-30T12:00:00Z');

    it('flags a next update more than 2 hours away', () => {
      expect(isNextUpdateFarOff('2026-11-30T14:01:00Z', now)).toBe(true);
    });

    it('does not flag a next update within 2 hours or in the past', () => {
      expect(isNextUpdateFarOff('2026-11-30T14:00:00Z', now)).toBe(false);
      expect(isNextUpdateFarOff('2026-11-30T11:00:00Z', now)).toBe(false);
    });

    it('does not flag missing or invalid values', () => {
      expect(isNextUpdateFarOff(undefined, now)).toBe(false);
      expect(isNextUpdateFarOff('not a date', now)).toBe(false);
    });
  });
});
