import { formatCopperCurrency } from '@ui';

const COINS = /^(?:([\d,.\s]+)g)?\s*(?:(\d+)s)?\s*(?:(\d+)c)?$/;

/** Copper (as the API stores gold values) from "12g 50s 3c" or decimal gold ("12.5"); null when it does not parse. */
export function parseGold(text: string): string | null {
  const trimmed = text.trim().toLowerCase();
  const negative = trimmed.startsWith('-');
  const unsigned = negative ? trimmed.slice(1).trim() : trimmed;
  const copper = coinsToCopper(unsigned) ?? decimalGoldToCopper(unsigned);
  if (copper === null) return null;
  return String(negative && copper > 0 ? -copper : copper);
}

/** The text a gold rule value shows: copper as "12g 50s", anything else (an unparsed entry) as it is. */
export function goldText(value: string): string {
  return /^-?\d+$/.test(value) ? formatCopperCurrency(Number(value)) : value;
}

function coinsToCopper(text: string): number | null {
  const match = COINS.exec(text);
  if (!match || !(match[1] || match[2] || match[3])) return null;
  const whole = (part: string | undefined) => Number((part ?? '0').replace(/[,.\s]/g, '') || 0);
  return whole(match[1]) * 10_000 + whole(match[2]) * 100 + whole(match[3]);
}

function decimalGoldToCopper(text: string): number | null {
  if (!/^\d+([.,]\d+)?$/.test(text)) return null;
  return Math.round(Number(text.replace(',', '.')) * 10_000);
}
