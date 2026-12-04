import type { SymbolIconName } from '../components/primitives/symbol-icon.component';

export type CurrencyKind = 'gold' | 'silver' | 'copper';

export interface CurrencyAmount {
  readonly gold?: number;
  readonly silver?: number;
  readonly copper?: number;
  readonly negative?: boolean;
}

export type ItemQuality = 'common' | 'uncommon' | 'rare' | 'epic' | 'legendary' | 'artifact';

export interface NavItem {
  readonly id: string;
  readonly label: string;
  readonly icon: SymbolIconName;
  /** When set, the entry renders as a router link instead of a button. */
  readonly routerLink?: string | readonly (string | number)[];
  readonly children?: readonly NavItem[];
  /** Shows a "Beta" badge beside the label. */
  readonly beta?: boolean;
}

export interface LocaleOption {
  readonly id: string;
  readonly label: string;
}

export interface CharacterSummary {
  readonly name: string;
  readonly realm: string;
  readonly level: number;
  readonly profession: string;
  readonly skill: string;
  readonly avatarUrl?: string;
}

export interface FilterOption {
  readonly id: string;
  readonly label: string;
  readonly selected: boolean;
  readonly quality?: ItemQuality;
  readonly parentId?: string;
}

export interface FilterSection {
  readonly id: string;
  readonly label: string;
  readonly type?: 'text' | 'select' | 'multiSelect' | 'boolean' | 'range';
  readonly options: readonly FilterOption[];
  readonly min?: number;
  readonly max?: number;
  readonly selectedMin?: number;
  readonly selectedMax?: number;
}

export interface TableColumn {
  readonly id: string;
  readonly label: string;
  readonly align?: 'left' | 'right';
}

export interface MarketListingKey {
  readonly bonusKey: string;
  readonly modifierKey: string;
  readonly petSpeciesId: number;
}

/** Lowest price of a row's variant on another WoW Forever house of the same ruleset. */
export interface MarketFactionPrice {
  readonly faction: 'alliance' | 'horde' | 'blackwater';
  readonly priceCopper: number | null;
}

/** What destroying (disenchanting, milling or prospecting) one item brings on the house; see docs/destroy-value.md. */
export interface DestroyFields {
  readonly destroyAction?: 'disenchant' | 'mill' | 'prospect' | null;
  /** Copper per destroyed item; null below 20 casts or without priced results. */
  readonly destroyValue?: number | null;
  /** Value minus the listing price (auctions) or, per craft, minus the reagent cost (crafting). */
  readonly destroyMargin?: number | null;
  /** The margin in percent of that price or cost. */
  readonly destroyMarginPercent?: number | null;
  readonly destroySource?: 'own' | 'community' | 'researched' | null;
  readonly destroyCasts?: number | null;
}

export interface MarketItemRow extends DestroyFields {
  readonly id: string;
  readonly name: string;
  readonly preferredScope?: 'realm' | 'commodity';
  /** True when listing price/quantity come from regional commodity only (same as API `isCommodity`). */
  readonly isCommodity?: boolean;
  readonly listingKey?: MarketListingKey;
  readonly itemClassName?: string;
  readonly itemSubclassName?: string;
  readonly recipeRank?: number;
  /** Position among items with the same name (2, 3, ...); absent for the first or only one. */
  readonly itemRank?: number;
  readonly quality: ItemQuality;
  /** Raw copper for server-aligned sort; mirrors unified listing price. */
  readonly listingPriceCopper?: number;
  readonly p25PriceCopper?: number;
  readonly p75PriceCopper?: number;
  readonly minBuyout: CurrencyAmount;
  readonly marketValue: CurrencyAmount;
  readonly regionalAverage: CurrencyAmount;
  /** Sale rate as a fraction in [0, 1]; null when no metric. */
  readonly saleRate: number | null;
  /** Where saleRate comes from: TSM, players' contributed sales, or the player's own sales. */
  readonly saleRateSource?: 'tsm' | 'community' | 'own' | null;
  /** TSM regional average units sold per day; null when no metric. */
  readonly soldPerDay: number | null;
  readonly selectedQuantity?: number;
  /** Change against the same hour one day earlier, in percent; null when unknown. */
  readonly priceChangePercent?: number | null;
  readonly quantityChangePercent?: number | null;
  /** WoW Forever only: the other houses of the ruleset. */
  readonly factionPrices?: readonly MarketFactionPrice[];
  /** How much cheaper (positive) or dearer (negative) the cheapest other house is, in percent. */
  readonly factionGapPercent?: number | null;
  readonly commodityQuantity?: number;
  readonly iconUrl?: string;
  readonly selected?: boolean;
}
