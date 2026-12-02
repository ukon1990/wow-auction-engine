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

  it('reads one or two digits after a separator as decimals and three as thousands', () => {
    expect(parseGold('12.5g')).toBe('125000');
    expect(parseGold('1,5g')).toBe('15000');
    expect(parseGold('1.250g')).toBe('12500000');
    expect(parseGold('1,250g')).toBe('12500000');
    expect(parseGold('12.5')).toBe('125000');
    expect(parseGold('1,234.56g 10s')).toBe('12346600');
  });

  it('does not parse other text', () => {
    expect(parseGold('')).toBeNull();
    expect(parseGold('cheap')).toBeNull();
    expect(parseGold('1.2345g')).toBeNull();
  });

  it('shows copper as coins and keeps unparsed text', () => {
    expect(goldText('125003')).toBe('12g 50s 3c');
    expect(goldText('cheap')).toBe('cheap');
  });
});
