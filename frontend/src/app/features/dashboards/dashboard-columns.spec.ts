import { DashboardRows } from '@api/generated';

import {
  createDashboardColumns,
  dashboardColumnId,
  dashboardGridTemplate,
  dashboardSorting,
  toDashboardRows,
} from './dashboard-columns';

describe('dashboard columns', () => {
  it('maps fields onto the browser column ids', () => {
    expect(dashboardColumnId('market', 'price')).toBe('selectedPrice');
    expect(dashboardColumnId('crafting', 'roi')).toBe('roiPercent');
    expect(dashboardColumnId('market', 'tsmMarketValue')).toBe('tsmMarketValue');
  });

  it('builds unsortable columns in definition order and skips unknown fields', () => {
    const columns = createDashboardColumns(
      { source: 'market', ruleGroups: [], columns: ['tsmMarketValue', 'item', 'nope'] },
      'en',
    );

    expect(columns.map((column) => column.id)).toEqual(['tsmMarketValue', 'itemName']);
    expect(columns.every((column) => column.enableSorting === false)).toBe(true);
    expect(dashboardGridTemplate(columns).split(' ').length).toBeGreaterThanOrEqual(2);
  });

  it('shows our and the TSM sale figures in the browser sale columns once', () => {
    const columns = createDashboardColumns(
      {
        source: 'market',
        ruleGroups: [],
        columns: ['saleRate', 'tsmSaleRate', 'soldPerDay', 'tsmSoldPerDay'],
      },
      'en',
    );

    expect(columns.map((column) => column.id)).toEqual(['saleRate', 'soldPerDay']);
    expect(dashboardColumnId('crafting', 'soldPerDay')).toBe('soldPerDay');
  });

  it('previews the item and the first two number or gold columns', () => {
    const columns = createDashboardColumns(
      {
        source: 'crafting',
        ruleGroups: [],
        columns: ['profession', 'reagentCost', 'item', 'profit', 'roi'],
      },
      'en',
      2,
    );

    expect(columns.map((column) => column.id)).toEqual(['itemName', 'reagentCost', 'profit']);
  });

  it('shows the market value, falling back to the listing price', () => {
    const [column] = createDashboardColumns(
      { source: 'market', ruleGroups: [], columns: ['marketValue'] },
      'en',
    );

    expect(column.header).toBe('Market value');
    const accessor = (column as unknown as { accessorFn: (row: unknown, index: number) => unknown })
      .accessorFn;
    expect(accessor({ p25PriceCopper: 950, listingPriceCopper: 900 }, 0)).toBe(950);
    expect(accessor({ listingPriceCopper: 900 }, 0)).toBe(900);
  });

  it('shows the definition sort on the matching column', () => {
    expect(
      dashboardSorting({
        source: 'crafting',
        ruleGroups: [],
        columns: [],
        sort: { field: 'profit', direction: 'desc' },
      }),
    ).toEqual([{ id: 'profit', desc: true }]);
    expect(dashboardSorting({ source: 'market', ruleGroups: [], columns: [] })).toEqual([]);
  });

  it('has no rows without a result', () => {
    expect(toDashboardRows(null)).toEqual([]);
    expect(
      toDashboardRows({
        source: 'crafting',
        page: { page: 0, pageSize: 25, totalItems: 0, totalPages: 0 },
        problems: [],
      } as DashboardRows),
    ).toEqual([]);
  });
});
