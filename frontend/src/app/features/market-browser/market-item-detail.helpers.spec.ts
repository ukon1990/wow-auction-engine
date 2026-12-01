import {
  dailyPointsToChartSeries,
  dayOfMonthLabel,
  dayOfWeekFromTimestamp,
  hourOfDayLabel,
  hourlyPriceHeatmapCellsFromPoints,
  quantityAxisLabel,
  shouldFallbackToCommodityFetch,
  shouldUseCommodityScopeByDefault,
} from './market-item-detail.helpers';

describe('market-item-detail helpers', () => {
  it('falls back to commodity fetch when both scopes are empty', () => {
    const detail = {
      regionalMetricsRedundant: false,
      summary: {
        selectedRealmPrice: null,
        selectedRealmQuantity: null,
        commodityPrice: null,
        commodityQuantity: null,
      },
    } as never;

    expect(shouldFallbackToCommodityFetch(detail)).toBe(true);
  });

  it('defaults to commodity scope when realm metrics are redundant', () => {
    const detail = {
      regionalMetricsRedundant: true,
      summary: {
        selectedRealmPrice: 55,
        selectedRealmQuantity: 100,
        commodityPrice: 55,
        commodityQuantity: 100,
      },
    } as never;

    expect(shouldUseCommodityScopeByDefault(detail)).toBe(true);
  });

  it('defaults to commodity scope when realm metrics are missing', () => {
    const detail = {
      regionalMetricsRedundant: false,
      summary: {
        selectedRealmPrice: null,
        selectedRealmQuantity: null,
        commodityPrice: 55,
        commodityQuantity: 100,
      },
    } as never;

    expect(shouldUseCommodityScopeByDefault(detail)).toBe(true);
  });

  it('keeps realm scope when realm metrics exist and are not redundant', () => {
    const detail = {
      regionalMetricsRedundant: false,
      summary: {
        selectedRealmPrice: 40,
        selectedRealmQuantity: 10,
        commodityPrice: 55,
        commodityQuantity: 100,
      },
    } as never;

    expect(shouldUseCommodityScopeByDefault(detail)).toBe(false);
  });

  it('does not duplicate overlapping daily price lines', () => {
    const day = {
      avgQuantity: 10,
      minPrice: 100,
      avgPrice: 100,
      maxPrice: 100,
      p25Price: null,
      p75Price: null,
    };
    const series = dailyPointsToChartSeries([day, day] as never);

    expect(series.map((entry) => entry.id)).toEqual(['quantity', 'low']);
  });

  it('returns no daily series when every day of the spine is empty', () => {
    const emptyDay = {
      avgQuantity: null,
      minPrice: null,
      avgPrice: null,
      maxPrice: null,
      p25Price: null,
      p75Price: null,
    };

    expect(dailyPointsToChartSeries([emptyDay, emptyDay] as never)).toEqual([]);
  });

  it('returns no daily series when only one day has stats', () => {
    const emptyDay = {
      avgQuantity: null,
      minPrice: null,
      avgPrice: null,
      maxPrice: null,
      p25Price: null,
      p75Price: null,
    };
    const today = { ...emptyDay, avgQuantity: 40, minPrice: 900, avgPrice: 950, maxPrice: 1000 };

    expect(dailyPointsToChartSeries([emptyDay, emptyDay, today] as never)).toEqual([]);
  });

  it('aggregates hourly price heatmap cells by weekday/hour', () => {
    const cells = hourlyPriceHeatmapCellsFromPoints([
      { timestamp: '2026-05-04T10:00:00Z', hourOfDay: 10, avgPrice: 100 },
      { timestamp: '2026-05-04T10:30:00Z', hourOfDay: 10, avgPrice: 200 },
      { timestamp: '2026-05-04T11:00:00Z', hourOfDay: 11, avgPrice: 300 },
    ] as never);

    const mondayTen = cells.find((cell) => cell.row === 0 && cell.col === 10);
    expect(mondayTen?.value).toBe(150);
    expect(cells.length).toBe(2);
  });

  it('maps UTC sunday to row 6', () => {
    expect(dayOfWeekFromTimestamp('2026-05-10T00:00:00Z')).toBe(6);
  });

  it('formats chart axis date and hour labels', () => {
    expect(dayOfMonthLabel('2026-05-19')).toBe('19');
    expect(dayOfMonthLabel('2026-05-09T22:00:00Z')).toBe('9');
    expect(hourOfDayLabel(7)).toBe('07:00');
    expect(hourOfDayLabel(23)).toBe('23:00');
  });

  it('formats quantity axis labels as readable counts', () => {
    expect(quantityAxisLabel(1234)).toBe('1,234');
    expect(quantityAxisLabel(0.5)).toBe('0.5');
    expect(quantityAxisLabel(12500)).toBe('12.5K');
  });
});
