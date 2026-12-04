import type { AuctionMarketItemDetailResponse } from '@api/generated';

/** A jump link of the item detail; `short` is the phone label, where the links share one row. */
export type ItemDetailSection = { id: string; label: string; short?: string };

/** The item detail's jump links, in page order; destroy and sources links come from their own sections. */
export function itemDetailSections(
  detail: AuctionMarketItemDetailResponse | null,
  destroy: readonly ItemDetailSection[],
  sources: readonly ItemDetailSection[],
): readonly ItemDetailSection[] {
  const sections: ItemDetailSection[] = [
    { id: 'overview', label: $localize`:@@itemDetail.section.overview:Overview` },
  ];
  if (detail?.factionComparison?.length) {
    sections.push({
      id: 'factions',
      label: $localize`:@@itemDetail.section.factions:Across factions`,
      short: $localize`:@@itemDetail.section.factionsShort:Factions`,
    });
  }
  sections.push({
    id: 'history',
    label: $localize`:@@itemDetail.section.history:Price history`,
    short: $localize`:@@itemDetail.section.historyShort:History`,
  });
  if (detail?.craftings.length) {
    const count = detail.craftings.length;
    sections.push({
      id: 'crafting',
      label: $localize`:@@itemDetail.section.crafting:Crafting · ${count}:count:`,
    });
  }
  sections.push(...destroy);
  if (detail?.reagentInRecipeCount) {
    const count = detail.reagentInRecipeCount;
    sections.push({
      id: 'used-in',
      label: $localize`:@@itemDetail.section.usedIn:Used in · ${count}:count:`,
      short: $localize`:@@itemDetail.section.usedInShort:Used in ${count}:count:`,
    });
  }
  const listings = detail?.currentListings.length ?? 0;
  sections.push({
    id: 'listings',
    label: $localize`:@@itemDetail.section.listings:Listings · ${listings}:count:`,
    short: $localize`:@@itemDetail.section.listingsShort:Listings ${listings}:count:`,
  });
  return [...sections, ...sources];
}
