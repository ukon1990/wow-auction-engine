import type { ItemQuality, MarketListingKey } from '@ui';
import type { CraftingProfileFit } from '@api/generated';

export interface CraftingTableRow {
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
  readonly profitCopper: number | null;
  readonly roiPercent: number | null;
  readonly outputPriceChangePercent: number | null;
  readonly listingQuantity: number | null;
  /** Change against the same hour one day earlier, in percent; null when unknown. */
  readonly listingQuantityChangePercent: number | null;
  readonly minBuyoutCopper: number | null;
  readonly profileFit: CraftingProfileFit | null;
  /** Sale rate (TSM, else our snapshot estimate) as a fraction in [0, 1]; null when unknown. */
  readonly saleRate: number | null;
  /** Average units sold per day (TSM, else our snapshot estimate); null when unknown. */
  readonly soldPerDay: number | null;
}
