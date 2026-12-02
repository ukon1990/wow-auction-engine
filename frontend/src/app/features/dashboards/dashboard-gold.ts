import { formatCopperCurrency } from '@ui';

const COINS = /^(?:([\d,.\s]+)g)?\s*(?:(\d+)s)?\s*(?:(\d+)c)?$/;
/** Gold: a separator before exactly three digits groups thousands; one before one or two digits is the decimal point. */
const GOLD_AMOUNT = /^(\d+(?:[.,]\d{3})*)(?:[.,](\d{1,2}))?$/;

/** Copper (as the API stores gold values) from "12g 50s 3c" or gold ("12.5", "1,250g"); null when it does not parse. */
export function parseGold(text: string): string | null {
  const trimmed = text.trim().toLowerCase();
  const negative = trimmed.startsWith('-');
  const unsigned = negative ? trimmed.slice(1).trim() : trimmed;
  const copper = coinsToCopper(unsigned) ?? goldToCopper(unsigned);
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
  const gold = match[1] ? goldToCopper(match[1]) : 0;
  if (gold === null) return null;
  return gold + Number(match[2] ?? 0) * 100 + Number(match[3] ?? 0);
}

function goldToCopper(text: string): number | null {
  const match = GOLD_AMOUNT.exec(text.replace(/\s/g, ''));
  if (!match) return null;
  return Math.round(Number(`${match[1].replace(/[.,]/g, '')}.${match[2] ?? 0}`) * 10_000);
}
