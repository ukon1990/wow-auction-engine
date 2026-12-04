import { CraftingMarketSearchRow } from '@api/generated';
import { CraftingTableRow } from '@features/crafting/crafting-browser.models';
import { toOptionalFiniteNumber, toQuality } from '@core/utils/filter';
import { variantSummary } from '@core/utils/variant-summary';
import { toDestroyFields } from '@shared/destroy-source/destroy-source.component';
import { priceSourceSummary } from '@shared/price-source/price-source.component';

export function toCraftingRow(row: CraftingMarketSearchRow): CraftingTableRow {
  const listingKey = row.listingKey;
  const outputPrice = toOptionalFiniteNumber(row.outputPriceCopper) ?? null;
  return {
    ...craftingItemIdentity(row),
    ...craftingRecipeIdentity(row),
    ...craftingPrices(row, outputPrice),
    ...craftingMarketStats(row),
    ...toDestroyFields(row, toOptionalFiniteNumber(row.reagentCostCopper)),
    rowId: row.rowId,
    recipeId: row.recipeId,
    variantSummary: variantSummary(listingKey),
    listingKey: {
      bonusKey: listingKey.bonusKey,
      modifierKey: listingKey.modifierKey,
      petSpeciesId: listingKey.petSpeciesId,
    },
  };
}

function craftingItemIdentity(row: CraftingMarketSearchRow) {
  return {
    craftedItemId: row.item?.id ?? 0,
    craftedItemName: row.item?.name ?? '',
    quality: toQuality(row.item?.quality?.type ?? row.item?.quality?.name),
    iconUrl: row.item?.mediaUrl ?? undefined,
  };
}

function craftingRecipeIdentity(row: CraftingMarketSearchRow) {
  return {
    recipeName: row.recipe?.name ?? '',
    recipeRank: row.recipe?.rank ?? null,
    professionName: row.professionName ?? '—',
  };
}

function craftingPrices(row: CraftingMarketSearchRow, outputPrice: number | null) {
  return {
    outputPriceCopper: outputPrice,
    outputP25PriceCopper: toOptionalFiniteNumber(row.outputP25PriceCopper) ?? null,
    outputP75PriceCopper: toOptionalFiniteNumber(row.outputP75PriceCopper) ?? null,
    outputListingAgeHours: row.outputListingAgeHours ?? null,
    outputNotSelling: row.outputNotSelling ?? false,
    reagentCostCopper: toOptionalFiniteNumber(row.reagentCostCopper) ?? null,
    reagentPriceSummary: priceSourceSummary(row.reagentPriceSources),
    profitCopper: toOptionalFiniteNumber(row.profitCopper) ?? null,
    depositLoss: row.depositLoss,
    minBuyoutCopper: outputPrice,
  };
}

function craftingMarketStats(row: CraftingMarketSearchRow) {
  return {
    roiPercent: row.roiPercent ?? null,
    outputPriceChangePercent: row.outputPriceChangePercent ?? null,
    listingQuantity: row.listingQuantity != null ? Number(row.listingQuantity) : null,
    listingQuantityChangePercent: row.listingQuantityChangePercent ?? null,
    profileFit: row.profileFit ?? null,
    saleRate: toOptionalFiniteNumber(row.saleRate) ?? null,
    saleRateSource: row.saleRateSource ?? null,
    soldPerDay: toOptionalFiniteNumber(row.soldPerDay) ?? null,
  };
}
