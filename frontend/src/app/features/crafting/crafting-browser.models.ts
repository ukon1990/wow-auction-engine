import type { DestroyFields, ItemQuality, MarketListingKey } from '@ui';
import type { CraftingProfileFit } from '@api/generated';

export interface CraftingTableRow extends DestroyFields {
  readonly rowId: string;
  readonly recipeId: number;
  readonly craftedItemId: number;
  readonly craftedItemName: string;
  readonly recipeName: string;
  readonly recipeRank?: number | null;
  readonly professionName: string;
  readonly variantSummary: string;
  readonly listingKey: MarketListingKey;
  readonly quality: ItemQuality;
  readonly iconUrl?: string;
  readonly outputPriceCopper: number | null;
  readonly outputP25PriceCopper: number | null;
  readonly outputP75PriceCopper: number | null;
  /** Hours the cheapest output listing has stayed the cheapest; null when unknown. */
  readonly outputListingAgeHours?: number | null;
  /** True when the cheapest output listing has not sold for a day (profit is likely not real). */
  readonly outputNotSelling?: boolean;
  readonly reagentCostCopper: number | null;
  /** "2 AH · 1 vendor" when a reagent price is not from the auction house; null otherwise. */
  readonly reagentPriceSummary?: string | null;
  readonly profitCopper: number | null;
  /** Expected auction deposit loss per craft at the sale rate, copper, already taken off profitCopper. */
  readonly depositLoss?: number;
  readonly roiPercent: number | null;
  readonly outputPriceChangePercent: number | null;
  readonly listingQuantity: number | null;
  /** Change against the same hour one day earlier, in percent; null when unknown. */
  readonly listingQuantityChangePercent: number | null;
  readonly minBuyoutCopper: number | null;
  readonly profileFit: CraftingProfileFit | null;
  /** Sale rate (own, community, TSM, else our snapshot estimate) as a fraction in [0, 1]; null when unknown. */
  readonly saleRate: number | null;
  /** Where saleRate comes from: the player's own sales, players' contributed sales or TSM; null for our estimate. */
  readonly saleRateSource?: 'tsm' | 'community' | 'own' | null;
  /** Average units sold per day (TSM, else our snapshot estimate); null when unknown. */
  readonly soldPerDay: number | null;
}
