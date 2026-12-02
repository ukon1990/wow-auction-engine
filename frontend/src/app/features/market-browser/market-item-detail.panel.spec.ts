import { TestBed } from '@angular/core/testing';
import { NEVER, of } from 'rxjs';
import { provideHighchartsTheme } from '@ui';
import type { AuctionMarketItemDetailResponse } from '@api/generated';

import { MarketItemDetailService } from '@core/services/market-item-detail.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import type { CraftingTableRow } from '@features/crafting/crafting-browser.models';
import { MarketItemDetailPanelComponent } from './market-item-detail.panel';

describe('MarketItemDetailPanelComponent', () => {
  function renderPanel(
    realmSlug: string,
    service: Partial<MarketItemDetailService> = { loadItemDetail: () => NEVER },
  ): HTMLElement {
    TestBed.configureTestingModule({
      providers: [
        provideHighchartsTheme(),
        { provide: MarketItemDetailService, useValue: service },
      ],
    });
    TestBed.inject(RealmSelectionService).selectPlaceholderFromUrl('eu', realmSlug);
    const fixture = TestBed.createComponent(MarketItemDetailPanelComponent);
    fixture.componentRef.setInput('region', 'eu');
    fixture.componentRef.setInput('realmSlug', realmSlug);
    fixture.componentRef.setInput('itemId', 19019);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the TSM stat cards on a retail realm', () => {
    expect(renderPanel('stormrage').textContent).toContain('Sold per day');
  });

  it('hides the TSM stat cards on a Forever realm', () => {
    expect(renderPanel('forever-normal-horde').textContent).not.toContain('Sold per day');
  });

  it('loads once with an automatic scope and names the market it came from', () => {
    const loadItemDetail = vi.fn(() => of(detail({ resolvedScope: 'commodity' })));
    const text = renderPanel('stormrage', { loadItemDetail }).textContent;

    expect(loadItemDetail).toHaveBeenCalledTimes(1);
    expect(loadItemDetail.mock.calls[0]).toContain('auto');
    expect(text).toContain('Commodity · EU region');
    expect(text).not.toContain('Used in');
    expect(text).not.toContain('Crafting');
  });

  it('lists the recipes that use a reagent', () => {
    const loadUsedIn = vi.fn(() => of([usedInRow()]));
    const text = renderPanel('stormrage', {
      loadItemDetail: () => of(detail({ reagentInRecipeCount: 1 })),
      loadUsedIn,
    }).textContent;

    expect(loadUsedIn).toHaveBeenCalledWith('eu', 'stormrage', 19019);
    expect(text).toContain('Used in · 1');
    expect(text).toContain('Phial of Truesight');
  });
});

function detail(
  overrides: Partial<AuctionMarketItemDetailResponse>,
): AuctionMarketItemDetailResponse {
  return {
    item: { id: 19019, name: 'Mycobloom' },
    listingKey: { bonusKey: '', modifierKey: '', petSpeciesId: 0 },
    rollupListing: true,
    regionalMetricsRedundant: false,
    resolvedScope: 'realm',
    marketDataSources: [],
    selectedRealm: {},
    commodity: {},
    summary: {},
    dailySeriesRealm: [],
    dailySeriesCommodity: [],
    hourlySeriesRealm: [],
    hourlySeriesCommodity: [],
    quantityPieRealm: [],
    quantityPieCommodity: [],
    currentListings: [],
    craftings: [],
    craftedByRecipeCount: 0,
    reagentInRecipeCount: 0,
    ...overrides,
  } as AuctionMarketItemDetailResponse;
}

function usedInRow(): CraftingTableRow {
  return {
    rowId: '1',
    recipeId: 7,
    recipeName: 'Phial of Truesight',
    recipeRank: null,
    professionName: 'Alchemy',
    craftedItemId: 5,
    craftedItemName: 'Phial of Truesight',
    quality: 'rare',
    reagentCostCopper: 100,
    outputPriceCopper: 300,
    profitCopper: 200,
    roiPercent: 200,
  } as CraftingTableRow;
}
