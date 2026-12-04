import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { NEVER, type Observable, of } from 'rxjs';
import { provideHighchartsTheme } from '@ui';
import { type AuctionMarketItemDetailResponse, GameDataApiService } from '@api/generated';

import { MarketItemDetailService } from '@core/services/market-item-detail.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import type { CraftingTableRow } from '@features/crafting/crafting-browser.models';
import { MarketItemDetailPanelComponent } from './market-item-detail.panel';

describe('MarketItemDetailPanelComponent', () => {
  const getItemSources = vi.fn(() => NEVER);
  const getItemDestroy = vi.fn((): Observable<unknown> => NEVER);
  let fixture: ComponentFixture<MarketItemDetailPanelComponent>;

  async function renderPanel(
    realmSlug: string,
    service: Partial<MarketItemDetailService> = { loadItemDetail: () => NEVER },
  ): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [MarketItemDetailPanelComponent],
      providers: [
        provideHighchartsTheme(),
        provideRouter([]),
        { provide: MarketItemDetailService, useValue: service },
        { provide: GameDataApiService, useValue: { getItemSources, getItemDestroy } },
      ],
    });
    await TestBed.compileComponents();
    TestBed.inject(RealmSelectionService).selectPlaceholderFromUrl('eu', realmSlug);
    fixture = TestBed.createComponent(MarketItemDetailPanelComponent);
    fixture.componentRef.setInput('region', 'eu');
    fixture.componentRef.setInput('realmSlug', realmSlug);
    fixture.componentRef.setInput('itemId', 19019);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it.each(['stormrage', 'forever-normal-horde'])(
    'shows the sale stat card on %s',
    async (realmSlug) => {
      expect((await renderPanel(realmSlug)).textContent).toContain('Sold per day');
    },
  );

  it('loads contributed sources on retail and Forever realms but not on MoP Classic', async () => {
    getItemSources.mockClear();
    await renderPanel('forever-normal-horde');
    expect(getItemSources).toHaveBeenCalledWith(19019, 'forever', undefined);

    TestBed.resetTestingModule();
    getItemSources.mockClear();
    await renderPanel('classic-mirage-raceway');
    expect(getItemSources).not.toHaveBeenCalled();
  });

  it('loads once with an automatic scope and names the market it came from', async () => {
    const loadItemDetail = vi.fn(() => of(detail({ resolvedScope: 'commodity' })));
    const text = (await renderPanel('stormrage', { loadItemDetail })).textContent;

    expect(loadItemDetail).toHaveBeenCalledTimes(1);
    expect(loadItemDetail.mock.calls[0]).toContain('auto');
    expect(text).toContain('Commodity · EU region');
    expect(text).not.toContain('Used in');
    expect(text).not.toContain('Crafting');
  });

  it('lists the recipes that use a reagent', async () => {
    const loadUsedIn = vi.fn(() => of([usedInRow()]));
    const element = await renderPanel('stormrage', {
      loadItemDetail: () => of(detail({ reagentInRecipeCount: 1 })),
      loadUsedIn,
    });
    const text = element.textContent;

    expect(loadUsedIn).toHaveBeenCalledWith('eu', 'stormrage', 19019);
    expect(text).toContain('Used in · 1');
    expect(text).toContain('Used in 1');
    expect(text).toContain('Phial of Truesight');
    // Narrow panels list the recipes as rows instead of the wide table.
    expect(element.querySelector('[id$="-used-in"] ul li')?.textContent).toContain(
      'Phial of Truesight',
    );
  });

  it('links the destroy section with its casts when the item has destroy yields', async () => {
    getItemDestroy.mockReturnValueOnce(
      of({ action: 'mill', groupKey: 'm:19019', minCasts: 20, yields: [destroyYield()] }),
    );
    const element = await renderPanel('stormrage', { loadItemDetail: () => of(detail({})) });
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();

    expect(getItemDestroy).toHaveBeenCalledWith(19019, 'eu', 'stormrage', undefined);
    const link = [...element.querySelectorAll('nav button')].find((button) =>
      button.textContent?.includes('Destroy'),
    );
    // The first label is the full one; phones show the short one, the same text when there is none.
    expect(link?.querySelector('span')?.textContent?.trim()).toBe('Destroy · casts: 412');
    expect(element.querySelector('[id$="-destroy"]')?.textContent).toContain('Milling Mycobloom');
  });

  it('shows where each reagent price comes from, with a legend', async () => {
    const reagent = (name: string, priceSource: 'ah' | 'scan' | 'vendor' | null) => ({
      itemId: name.length,
      name,
      quantity: 1,
      unitPrice: priceSource ? 100 : null,
      priced: !!priceSource,
      priceSource,
    });
    const element = await renderPanel('stormrage', {
      loadItemDetail: () =>
        of(
          detail({
            craftings: [
              {
                recipeId: 7,
                recipeName: 'Weavercloth Bolt',
                craftedQuantity: 1,
                reagentsFullyPriced: false,
                reagents: [
                  reagent('Weavercloth', 'ah'),
                  reagent('Bottled Spirit Dye', 'vendor'),
                  reagent('Ironclaw Thread', 'scan'),
                  reagent('Spool of Silk', null),
                ],
              },
            ],
          }),
        ),
      loadCraftingAnalytics: () => NEVER,
    });
    const rows = [...element.querySelectorAll('tbody tr')].map((row) => row.textContent ?? '');

    expect(rows[0]).toContain('Price source: AH');
    expect(rows[1]).toContain('Price source: Vendor');
    expect(rows[2]).toContain('Price source: Scan');
    expect(rows[3]).toContain('missing price');
    expect(element.querySelector('app-price-source-legend')?.textContent).toContain(
      'vendor price, used when cheaper than the AH',
    );
  });
});

function destroyYield() {
  return {
    source: 'community' as const,
    trusted: true,
    casts: 412,
    inputsPerCast: 5,
    valuePerItem: 2710,
    results: [],
  };
}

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
