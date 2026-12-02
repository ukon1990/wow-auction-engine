import { ActivatedRoute, ParamMap } from '@angular/router';
import {
  copperToCurrencyAmount,
  formatCopperCurrency,
  type ChartPoint,
  type ChartSeries,
  type HeatmapCell,
} from '@ui';
import type {
  AuctionMarketItemCraftingAnalyticsResponse,
  AuctionMarketItemCraftingHeatmapCell,
  AuctionMarketItemDetailPoint,
  AuctionMarketItemHourlyPoint,
} from '@api/generated';
import type {
  ItemDetailScope,
  ItemDetailVariantParams,
} from '@core/services/market-item-detail.service';

export type RegionCode = 'us' | 'eu' | 'kr' | 'tw';

export function realmAncestorRoute(route: ActivatedRoute): ActivatedRoute {
  let ancestorRoute: ActivatedRoute | null = route;
  while (ancestorRoute) {
    const parameters = ancestorRoute.snapshot.paramMap;
    if (parameters.has('region') && parameters.has('realm')) {
      return ancestorRoute;
    }
    ancestorRoute = ancestorRoute.parent;
  }
  return route;
}

export function variantFromQuery(queryParameters: ParamMap): ItemDetailVariantParams {
  return {
    bonusKey: queryParameters.get('bonusKey') ?? '',
    modifierKey: queryParameters.get('modifierKey') ?? '',
    petSpeciesId: Number(queryParameters.get('petSpeciesId') ?? 0) || 0,
  };
}

export function variantEqual(
  firstVariant: ItemDetailVariantParams,
  secondVariant: ItemDetailVariantParams,
): boolean {
  return (
    firstVariant.bonusKey === secondVariant.bonusKey &&
    firstVariant.modifierKey === secondVariant.modifierKey &&
    firstVariant.petSpeciesId === secondVariant.petSpeciesId
  );
}

export function scopeFromQuery(queryParameters: ParamMap): ItemDetailScope {
  const scope = queryParameters.get('scope');
  return scope === 'commodity' || scope === 'realm' ? scope : 'auto';
}

export function isRegion(value: string | null | undefined): value is RegionCode {
  return value === 'us' || value === 'eu' || value === 'kr' || value === 'tw';
}

export function formatRealmLabel(slug: string): string {
  const label = slug.replace(/-/g, ' ');
  return label.length ? label.charAt(0).toUpperCase() + label.slice(1) : slug;
}

export function priceChangeCaptionStatic(pct: number | null | undefined): string {
  if (pct == null || !Number.isFinite(pct)) return '';
  const sign = pct > 0 ? '+' : '';
  return $localize`:@@itemDetail.vsPriorDay:${sign}${pct.toFixed(1)}% vs prior day`;
}

export function dayOfMonthLabel(value: string | null | undefined): string {
  if (!value) return '';
  const dateOnly = /^(\d{4})-(\d{2})-(\d{2})/.exec(value);
  if (dateOnly?.[3]) {
    return String(Number(dateOnly[3]));
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '' : String(date.getUTCDate());
}

export function hourOfDayLabel(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return '';
  return `${String(Math.max(0, Math.min(23, Math.round(value)))).padStart(2, '0')}:00`;
}

export function quantityAxisLabel(value: number | null | undefined, locale = 'en-US'): string {
  if (value == null || !Number.isFinite(value)) return '—';
  const notation = Math.abs(value) >= 10_000 ? 'compact' : 'standard';
  return new Intl.NumberFormat(locale, {
    maximumFractionDigits: notation === 'compact' || !Number.isInteger(value) ? 1 : 0,
    notation,
  }).format(value);
}

export function dailyPointsToChartSeries(
  rows: readonly AuctionMarketItemDetailPoint[],
): ChartSeries[] {
  if (rows.length === 0) return [];

  const quantityPoints: ChartPoint[] = [];
  const lowerPoints: ChartPoint[] = [];
  const middlePoints: ChartPoint[] = [];
  const upperPoints: ChartPoint[] = [];

  rows.forEach((row, index) => {
    const points = dailyChartPoints(row, index);
    quantityPoints.push(points.quantity);
    if (points.lower) lowerPoints.push(points.lower);
    if (points.middle) middlePoints.push(points.middle);
    if (points.upper) upperPoints.push(points.upper);
  });

  // Quantity is zero-filled across the date spine, so judge "enough history" on real values only;
  // otherwise empty days count as points and the panel never shows its empty state.
  const realQuantityDays = rows.filter(
    (row) => row.avgQuantity != null && Number.isFinite(row.avgQuantity),
  ).length;
  const mostRealPoints = Math.max(
    realQuantityDays,
    lowerPoints.length,
    middlePoints.length,
    upperPoints.length,
  );
  if (mostRealPoints < 2) return [];

  if (lowerPoints.length === 0 && middlePoints.length === 0 && upperPoints.length === 0) {
    return quantitySeries(quantityPoints);
  }

  const series = quantitySeries(quantityPoints);

  if (lowerPoints.length > 0) {
    series.push({
      id: 'low',
      kind: 'line',
      yScaleKey: 'price',
      color: 'secondary',
      points: lowerPoints,
    });
  }
  if (middlePoints.length > 0 && !sameChartLine(middlePoints, lowerPoints)) {
    series.push({
      id: 'mid',
      kind: 'line',
      yScaleKey: 'price',
      color: 'primary-container',
      points: middlePoints,
    });
  }
  if (
    upperPoints.length > 0 &&
    !sameChartLine(upperPoints, lowerPoints) &&
    !sameChartLine(upperPoints, middlePoints)
  ) {
    series.push({
      id: 'high',
      kind: 'line',
      yScaleKey: 'price',
      color: 'error',
      points: upperPoints,
    });
  }
  return series;
}

function dailyChartPoints(
  row: AuctionMarketItemDetailPoint,
  index: number,
): {
  quantity: ChartPoint;
  lower?: ChartPoint;
  middle?: ChartPoint;
  upper?: ChartPoint;
} {
  const quantity = row.avgQuantity;
  const hasPercentiles =
    row.p25Price != null &&
    row.p75Price != null &&
    Number.isFinite(row.p25Price) &&
    Number.isFinite(row.p75Price);
  return {
    quantity: {
      x: index,
      y: quantity != null && Number.isFinite(quantity) && quantity >= 0 ? quantity : 0,
    },
    lower: finiteChartPoint(hasPercentiles ? row.p25Price : row.minPrice, index),
    middle: finiteChartPoint(row.avgPrice, index),
    upper: finiteChartPoint(hasPercentiles ? row.p75Price : row.maxPrice, index),
  };
}

function finiteChartPoint(value: number | null | undefined, index: number): ChartPoint | undefined {
  return value != null && Number.isFinite(value) ? { x: index, y: value } : undefined;
}

function quantitySeries(points: readonly ChartPoint[]): ChartSeries[] {
  return points.length
    ? [
        {
          id: 'quantity',
          kind: 'column',
          yScaleKey: 'quantity',
          color: 'tertiary-container',
          points,
        },
      ]
    : [];
}

function sameChartLine(
  firstLine: readonly ChartPoint[],
  secondLine: readonly ChartPoint[],
): boolean {
  return (
    firstLine.length === secondLine.length &&
    firstLine.every(
      (point, index) => point.x === secondLine[index]?.x && point.y === secondLine[index]?.y,
    )
  );
}

export function craftingAnalyticsToChartSeries(
  analytics: AuctionMarketItemCraftingAnalyticsResponse,
): ChartSeries[] {
  const profitPts: ChartPoint[] = [];
  const roiPts: ChartPoint[] = [];
  analytics.dailySeries.forEach((point, index) => {
    if (point.profit != null && Number.isFinite(point.profit))
      profitPts.push({ x: index, y: point.profit });
    if (point.roiPercent != null && Number.isFinite(point.roiPercent))
      roiPts.push({ x: index, y: point.roiPercent });
  });
  const series: ChartSeries[] = [];
  if (profitPts.length) {
    series.push({
      id: 'profit',
      kind: 'column',
      yScaleKey: 'profit',
      color: 'primary-container',
      points: profitPts,
    });
  }
  if (roiPts.length) {
    series.push({ id: 'roi', kind: 'line', yScaleKey: 'roi', color: 'secondary', points: roiPts });
  }
  return series;
}

export function sortHourlyPoints(
  rows: readonly AuctionMarketItemHourlyPoint[],
): AuctionMarketItemHourlyPoint[] {
  return [...rows].sort((firstPoint, secondPoint) => {
    const firstTimestamp = Date.parse(firstPoint.timestamp ?? '');
    const secondTimestamp = Date.parse(secondPoint.timestamp ?? '');
    if (Number.isFinite(firstTimestamp) && Number.isFinite(secondTimestamp)) {
      return firstTimestamp - secondTimestamp;
    }
    if (Number.isFinite(firstTimestamp)) return -1;
    if (Number.isFinite(secondTimestamp)) return 1;
    return firstPoint.hourOfDay - secondPoint.hourOfDay;
  });
}

export function hourlyPointsToChartSeries(
  rows: readonly AuctionMarketItemHourlyPoint[],
): ChartSeries[] {
  if (rows.length === 0) return [];

  const sorted = sortHourlyPoints(rows);
  const quantityPoints: ChartPoint[] = [];
  const middlePoints: ChartPoint[] = [];

  for (let index = 0; index < sorted.length; index++) {
    const point = sorted[index]!;

    const quantity = point.totalQuantity;
    quantityPoints.push({
      x: index,
      y: quantity != null && Number.isFinite(quantity) && quantity >= 0 ? quantity : 0,
    });

    const middle = point.avgPrice;
    if (middle != null && Number.isFinite(middle)) {
      middlePoints.push({ x: index, y: middle });
    }
  }

  if (middlePoints.length === 0) {
    return quantitySeries(quantityPoints);
  }

  const series = quantitySeries(quantityPoints);
  series.push({
    id: 'mid',
    kind: 'line',
    yScaleKey: 'price',
    color: 'primary-container',
    points: middlePoints,
  });
  return series;
}

/**
 * Weekday × hour cells of the hourly series. Each cell's tooltip says how that hour compares with the whole
 * window, its price range and how much was listed.
 */
export function hourlyPriceHeatmapCellsFromPoints(
  points: readonly AuctionMarketItemHourlyPoint[],
): HeatmapCell[] {
  type Bucket = { sum: number; count: number; min: number; max: number; quantity: number };
  const buckets = new Map<string, Bucket>();
  let windowSum = 0;
  let windowCount = 0;
  for (const point of points) {
    if (point.avgPrice == null || !Number.isFinite(point.avgPrice)) continue;
    const dayOfWeek = dayOfWeekFromTimestamp(point.timestamp);
    const hour = point.hourOfDay;
    if (dayOfWeek == null || !Number.isFinite(hour) || hour < 0 || hour > 23) continue;
    const key = `${dayOfWeek}-${hour}`;
    const bucket = buckets.get(key) ?? {
      sum: 0,
      count: 0,
      min: Infinity,
      max: -Infinity,
      quantity: 0,
    };
    bucket.sum += point.avgPrice;
    bucket.count += 1;
    bucket.min = Math.min(bucket.min, point.minPrice ?? point.avgPrice);
    bucket.max = Math.max(bucket.max, point.maxPrice ?? point.avgPrice);
    bucket.quantity += point.totalQuantity ?? 0;
    buckets.set(key, bucket);
    windowSum += point.avgPrice;
    windowCount += 1;
  }
  const windowAvg = windowCount ? windowSum / windowCount : 0;
  return [...buckets].map(([key, bucket]) => {
    const [row, col] = key.split('-').map(Number) as [number, number];
    const avgPrice = bucket.sum / bucket.count;
    const vsAverage = windowAvg ? (100 * (avgPrice - windowAvg)) / windowAvg : 0;
    const sign = vsAverage > 0 ? '+' : '';
    return {
      row,
      col,
      value: avgPrice,
      label: $localize`:@@itemDetail.heatmapAvgPrice:avg price ${formatCopperCurrency(avgPrice)} · n=${bucket.count}`,
      rows: [
        {
          label: $localize`:@@itemDetail.tooltip.avgPrice:avg price`,
          amount: copperToCurrencyAmount(avgPrice),
        },
        {
          label: $localize`:@@itemDetail.tooltip.vsAverage:vs 14-day average`,
          value: `${sign}${vsAverage.toFixed(1)}%`,
        },
        {
          label: $localize`:@@itemDetail.tooltip.minPrice:min price`,
          amount: copperToCurrencyAmount(bucket.min),
        },
        {
          label: $localize`:@@itemDetail.tooltip.maxPrice:max price`,
          amount: copperToCurrencyAmount(bucket.max),
        },
        {
          label: $localize`:@@itemDetail.tooltip.avgListed:avg listed`,
          value: Math.round(bucket.quantity / bucket.count).toLocaleString(),
        },
        { label: $localize`:@@itemDetail.tooltip.samples:samples`, value: bucket.count },
      ],
    };
  });
}

export function dayOfWeekFromTimestamp(timestamp: string | null | undefined): number | null {
  if (!timestamp) return null;
  const date = new Date(timestamp);
  if (Number.isNaN(date.getTime())) return null;
  return (date.getUTCDay() + 6) % 7;
}

/** Reagent cost per crafted item on each day of [points], dashed against the market price. */
export function craftCostSeries(
  points: readonly AuctionMarketItemDetailPoint[],
  analytics: AuctionMarketItemCraftingAnalyticsResponse,
  craftedQuantity: number,
): ChartSeries[] {
  const costByDate = new Map(
    analytics.dailySeries.map((point) => [point.statDate, point.reagentCost]),
  );
  const perItem = Math.max(1, craftedQuantity);
  const costPoints = points.flatMap((point, index) => {
    const cost = costByDate.get(point.statDate);
    return cost != null && Number.isFinite(cost) ? [{ x: index, y: cost / perItem }] : [];
  });
  return costPoints.length
    ? [{ id: 'craftCost', kind: 'line', yScaleKey: 'price', color: 'tertiary', points: costPoints }]
    : [];
}

/** The two most profitable weekday hours and the least profitable one, from the crafting heatmap. */
export function bestAndWorstProfitCells(
  cells: readonly AuctionMarketItemCraftingHeatmapCell[],
): (AuctionMarketItemCraftingHeatmapCell & { profit: number })[] {
  const priced = cells
    .filter(
      (cell): cell is AuctionMarketItemCraftingHeatmapCell & { profit: number } =>
        cell.profit != null && Number.isFinite(cell.profit),
    )
    .sort((first, second) => second.profit - first.profit);
  return priced.length > 2 ? [priced[0]!, priced[1]!, priced[priced.length - 1]!] : priced;
}
