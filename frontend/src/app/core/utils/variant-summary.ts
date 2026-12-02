/** Short label that tells the variants of one item apart: bonus ids, modifiers and pet species. */
export function variantSummary(listingKey: {
  bonusKey: string;
  modifierKey: string;
  petSpeciesId: number;
}): string {
  const parts: string[] = [];
  if (listingKey.bonusKey?.trim()) parts.push(`B:${truncate(listingKey.bonusKey, 24)}`);
  if (listingKey.modifierKey?.trim()) parts.push(`M:${truncate(listingKey.modifierKey, 12)}`);
  if (listingKey.petSpeciesId > 0) parts.push(`Pet ${listingKey.petSpeciesId}`);
  return parts.join(' · ');
}

function truncate(value: string, max: number): string {
  return value.length <= max ? value : `${value.slice(0, max - 1)}…`;
}
