import { AuctionHouse } from '@api/generated';

const FAR_OFF_NEXT_UPDATE_MS = 2 * 60 * 60 * 1000;

/** "30 / 45 / 120 min"; missing values show as "—". */
export function delayLabel(
  house: Pick<AuctionHouse, 'lowestDelay' | 'avgDelay' | 'highestDelay'>,
): string {
  const lowest = house.lowestDelay ?? '—';
  const average = house.avgDelay ?? '—';
  const highest = house.highestDelay ?? '—';
  return $localize`:@@admin.auction-house.delayMinutes:${lowest}:LOWEST: / ${average}:AVERAGE: / ${highest}:HIGHEST: min`;
}

export function isNextUpdateFarOff(nextUpdate: string | null | undefined, nowMs: number): boolean {
  if (!nextUpdate) return false;
  const nextUpdateMs = Date.parse(nextUpdate);
  return Number.isFinite(nextUpdateMs) && nextUpdateMs - nowMs > FAR_OFF_NEXT_UPDATE_MS;
}
