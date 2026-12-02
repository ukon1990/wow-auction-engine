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
