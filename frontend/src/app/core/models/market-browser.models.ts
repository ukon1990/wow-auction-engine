export type DestroyFilter = 'destroyable' | 'profitable';

export interface MarketBrowserQueryState {
  readonly query: string;
  readonly qualityIds: readonly number[];
  readonly itemClassIds: readonly number[];
  readonly itemSubclassIds: readonly number[];
  readonly expansionIds: readonly number[];
  readonly recipeOnly: boolean | null;
  readonly minPrice: number | null;
  readonly maxPrice: number | null;
  readonly minQuantity: number | null;
  readonly maxQuantity: number | null;
  readonly minSaleRatePercent: number | null;
  readonly maxSaleRatePercent: number | null;
  readonly minSoldPerDay: number | null;
  readonly maxSoldPerDay: number | null;
  /** WoW Forever only: `buy` = cheaper on another house of the ruleset, `sell` = dearer there. */
  readonly factionDeal: 'buy' | 'sell' | null;
  /** Items that can be destroyed, or whose destroy value beats their price. */
  readonly destroy: DestroyFilter | null;
  readonly page: number;
  readonly pageSize: number;
  readonly sortBy:
    | 'itemName'
    | 'quality'
    | 'itemClass'
    | 'itemSubclass'
    | 'selectedPrice'
    | 'commodityPrice'
    | 'selectedQuantity'
    | 'commodityQuantity'
    | 'saleRate'
    | 'soldPerDay'
    | 'factionGap'
    | 'destroyMargin';
  readonly sortDirection: 'asc' | 'desc';
}
