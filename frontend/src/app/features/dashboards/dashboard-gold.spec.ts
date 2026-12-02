import { goldText, parseGold } from './dashboard-gold';

describe('dashboard gold values', () => {
  it('reads coins and decimal gold as copper', () => {
    expect(parseGold('12g 50s 3c')).toBe('125003');
    expect(parseGold('1,234g')).toBe('12340000');
    expect(parseGold('75s')).toBe('7500');
    expect(parseGold('12.5')).toBe('125000');
    expect(parseGold('12,5')).toBe('125000');
    expect(parseGold('-3g')).toBe('-30000');
  });

  it('does not parse other text', () => {
    expect(parseGold('')).toBeNull();
    expect(parseGold('cheap')).toBeNull();
  });

  it('shows copper as coins and keeps unparsed text', () => {
    expect(goldText('125003')).toBe('12g 50s 3c');
    expect(goldText('cheap')).toBe('cheap');
  });
});
