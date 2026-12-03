import { signal, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import {
  AddonDataApiService,
  AddonImport,
  AddonInventory,
  AddonLedgerPage,
  AddonProfit,
} from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { provideHighchartsTheme } from '@ui';
import { AddonInventoryPage } from './addon-inventory.page';
import { AddonSalesPage } from './addon-sales.page';
import { AddonProfitPage } from './addon-profit.page';

function completeImport(gameVersion: AddonImport['gameVersion'] = 'retail'): AddonImport {
  return {
    id: 1,
    gameVersion,
    region: 'eu',
    addonVersion: '1.0',
    personal: true,
    contribute: false,
    status: 'complete',
    characterCount: 1,
    counts: {},
    createdAt: '2026-12-01T20:00:00Z',
  };
}

function inventory(): AddonInventory {
  return {
    characters: [{ key: 'Ane-Draenor', name: 'Ane', realm: 'Draenor', money: 50_000 }],
    items: [
      {
        itemId: 210930,
        name: 'Bismuth',
        quality: 'RARE',
        mediaUrl: 'https://render.example/bismuth.jpg',
        bags: 2,
        bank: 8,
        warband: 0,
        total: 10,
        unitPrice: 112_000,
        value: 1_120_000,
      },
      {
        itemId: 222,
        name: 'Weavercloth Bolt',
        bags: 1,
        bank: 0,
        warband: 0,
        total: 1,
        unitPrice: null,
        value: null,
      },
    ],
    totalValue: 1_120_000,
    money: 50_000,
    itemCount: 11,
    unpricedCount: 1,
    importedAt: '2026-12-01T20:00:00Z',
  };
}

function ledgerPage(): AddonLedgerPage {
  return {
    events: [
      {
        ts: '2026-12-01T20:14:00Z',
        kind: 'sell',
        itemId: 210930,
        name: 'Bismuth',
        quantity: 20,
        unitCopper: 1_520_000,
        totalCopper: 30_400_000,
        netCopper: 28_880_000,
        character: 'Ane-Draenor',
      },
      {
        ts: '2026-11-30T23:40:00Z',
        kind: 'expired',
        itemId: 222,
        quantity: 5,
        unitCopper: 880_000,
        depositCopper: 30_000,
        character: 'Ane-Draenor',
      },
    ],
    total: 2,
    kindCounts: { sell: 1204, buy: 388 },
    characters: ['Ane-Draenor'],
  };
}

function profit(): AddonProfit {
  return {
    income: 1_824_000_000,
    spent: 971_500_000,
    profit: 852_500_000,
    incomeBySource: { auction: 1_510_000_000, vendor: 180_000_000 },
    spentBySource: { auction: 920_000_000 },
    days: [
      { day: '2026-11-30', income: 10_000_000, spent: 0 },
      { day: '2026-12-01', income: 20_000_000, spent: 5_000_000 },
    ],
    items: [
      {
        itemId: 210930,
        name: 'Bismuth',
        sold: 420,
        avgSale: 1_490_000,
        bought: 0,
        posted: 600,
        saleRate: 0.7,
        profit: 594_800_000,
      },
    ],
  };
}

async function setup<T>(page: Type<T>, imports = [completeImport()]) {
  const api = {
    listAddonImports: vi.fn(() => of(imports)),
    getAddonInventory: vi.fn(() => of(inventory())),
    getAddonLedger: vi.fn(() => of(ledgerPage())),
    getAddonProfit: vi.fn(() => of(profit())),
  };
  TestBed.configureTestingModule({
    imports: [page],
    providers: [
      provideRouter([]),
      provideHighchartsTheme(),
      { provide: AddonDataApiService, useValue: api },
      { provide: RealmSelectionService, useValue: { selected: signal(null) } },
    ],
  });
  const fixture = TestBed.createComponent(page);
  await fixture.whenStable();
  const element = fixture.nativeElement as HTMLElement;
  const select = async (label: string, value: string) => {
    const field = [...element.querySelectorAll('select')].find((candidate) =>
      candidate.labels?.[0]?.textContent?.includes(label),
    )!;
    field.value = value;
    field.dispatchEvent(new Event('change'));
    await fixture.whenStable();
  };
  const click = async (text: string) => {
    [...element.querySelectorAll('button')]
      .find((button) => button.textContent?.includes(text))!
      .click();
    await fixture.whenStable();
  };
  const sortBy = async (label: string) => {
    const header = [...element.querySelectorAll('th')].find(
      (th) => th.textContent?.replace(/[↑↓↕]/, '').trim() === label,
    )!;
    header.querySelector('button')!.click();
    await fixture.whenStable();
    return header;
  };
  const firstColumn = (index = 0) =>
    [...element.querySelectorAll('tbody tr')].map((row) =>
      row.children[index]?.textContent?.trim(),
    );
  return { api, element, select, click, sortBy, firstColumn };
}

describe('addon data tabs', () => {
  it('shows an upload link instead of data when there is no import of the game version', async () => {
    const { element } = await setup(AddonInventoryPage, [completeImport('forever')]);

    expect(element.textContent).toContain('No addon data for this game version yet.');
    expect(element.querySelector('p a[href="/profile/addon-data"]')?.textContent).toContain(
      'Upload your SavedVariables folder',
    );
    expect(element.querySelector('table')).toBeNull();
  });

  it('lists holdings with their value and filters by character', async () => {
    const { api, element, select } = await setup(AddonInventoryPage);

    expect(element.textContent).toContain('Without a price: 1');
    expect(element.textContent).toContain('Bismuth');
    expect(element.querySelector('img[alt="Bismuth icon"]')?.getAttribute('src')).toBe(
      'https://render.example/bismuth.jpg',
    );
    expect(element.textContent).toContain('No price');

    await select('Where', 'bank');
    expect(element.querySelectorAll('tbody tr')).toHaveLength(1);
    expect(element.querySelector('tbody')?.textContent).not.toContain('Weavercloth');

    await select('Character', 'Ane-Draenor');
    expect(api.getAddonInventory).toHaveBeenLastCalledWith('retail', 'Ane-Draenor');
  });

  it('lists sales with kind counts and asks again for other kinds and periods', async () => {
    const { api, element, select, click } = await setup(AddonSalesPage);

    expect(element.textContent).toContain('Sold 1,204');
    expect(element.querySelector('tbody')?.textContent).toContain('Ane-Draenor');
    expect(element.querySelector('tbody')?.textContent).toContain('deposit');
    expect(api.getAddonInventory).not.toHaveBeenCalled();
    await select('Character', 'Ane-Draenor');
    expect(api.getAddonLedger).toHaveBeenLastCalledWith(
      'retail',
      30,
      ['sell', 'buy', 'expired', 'cancel', 'vendor'],
      'Ane-Draenor',
      undefined,
      0,
      50,
    );
    await select('Character', '');
    expect(api.getAddonLedger).toHaveBeenCalledWith(
      'retail',
      30,
      ['sell', 'buy', 'expired', 'cancel', 'vendor'],
      undefined,
      undefined,
      0,
      50,
    );

    await click('Bought');
    await select('Period', '7');
    expect(api.getAddonLedger).toHaveBeenLastCalledWith(
      'retail',
      7,
      ['sell', 'expired', 'cancel', 'vendor'],
      undefined,
      undefined,
      0,
      50,
    );
  });

  it('sorts holdings, sales and profit by the clicked header', async () => {
    const holdings = await setup(AddonInventoryPage);
    expect(holdings.firstColumn()).toEqual(['Bismuth', 'Weavercloth Bolt']);
    await holdings.sortBy('Total');
    const total = await holdings.sortBy('Total');
    expect(holdings.firstColumn()).toEqual(['Weavercloth Bolt', 'Bismuth']);
    expect(total.getAttribute('aria-sort')).toBe('ascending');
    TestBed.resetTestingModule();

    const sales = await setup(AddonSalesPage);
    expect(sales.firstColumn(1)).toEqual(['Sold', 'Expired']);
    const kind = await sales.sortBy('Kind');
    expect(sales.firstColumn(1)).toEqual(['Expired', 'Sold']);
    expect(kind.getAttribute('aria-sort')).toBe('ascending');
    TestBed.resetTestingModule();

    const profitPage = await setup(AddonProfitPage);
    const item = await profitPage.sortBy('Item');
    expect(item.getAttribute('aria-sort')).toBe('ascending');
    expect(profitPage.element.querySelector('th[aria-sort="descending"]')).toBeNull();
  });

  it('asks for nothing when no kind is chosen', async () => {
    const { api, element, click } = await setup(AddonSalesPage);
    for (const kind of ['Sold', 'Bought', 'Expired', 'Cancelled', 'Vendor']) await click(kind);

    expect(api.getAddonLedger).toHaveBeenCalledTimes(5);
    expect(element.querySelector('tbody')?.textContent).toContain('Choose at least one kind.');
  });

  it('shows income, spending and profit by source and item for the chosen period', async () => {
    const { api, element, click } = await setup(AddonProfitPage);

    expect(element.textContent).toContain('Auction 151,000 g · Vendor 18,000 g');
    expect(element.textContent).toContain('Gold per day');
    expect(element.textContent).toContain('70%');
    expect(element.textContent).toContain('2,842 g per day');

    await click('90 days');
    expect(api.getAddonProfit).toHaveBeenLastCalledWith('retail', 90);
  });
});
