import type Highcharts from 'highcharts/esm/highcharts';
import {
  AdminAnalyticsPoint,
  AdminAnalyticsReport,
  AdminAnalyticsResponsePoint,
  AdminServerMinute,
} from '@api/generated';

import { browserTimeZone } from '../status/admin-status-charts';

type Point = readonly [number, number | null];

interface Series {
  readonly name: string;
  readonly color: string;
  readonly data: readonly Point[];
  readonly dashed?: boolean;
}

const GAME_VERSION_COLORS: Record<string, string> = {
  retail: 'var(--color-primary)',
  classic: 'var(--color-tertiary-container)',
  forever: 'var(--color-secondary)',
  '': 'var(--color-outline-variant)',
};

export const GAME_VERSION_LABELS: Record<string, string> = {
  retail: 'Retail',
  classic: 'MoP Classic',
  forever: 'Forever',
  '': 'No realm yet',
};

function timeAxis(bucket: AdminAnalyticsReport.BucketEnum): Highcharts.XAxisOptions {
  const hourly = bucket === 'hour';
  return {
    type: 'datetime',
    // No ticks finer than a bucket, or a two-day range repeats the same day label many times.
    minTickInterval: hourly ? 3_600_000 : 86_400_000,
    title: { text: hourly ? 'Time' : 'Day', style: { color: 'var(--color-outline)' } },
    labels: {
      format: hourly ? '{value:%H:%M}' : '{value:%e %b}',
      style: { color: 'var(--color-outline)' },
    },
  };
}

function lineChart(config: {
  readonly bucket: AdminAnalyticsReport.BucketEnum;
  readonly yTitle: string;
  readonly suffix: string;
  readonly series: readonly Series[];
  readonly max?: number;
  readonly plotBands?: Highcharts.XAxisPlotBandsOptions[];
}): Highcharts.Options {
  return {
    chart: { type: 'line' },
    time: { timezone: browserTimeZone() },
    legend: {
      enabled: true,
      itemStyle: { color: 'var(--color-outline)' },
      itemHoverStyle: { color: 'var(--color-on-surface)' },
    },
    tooltip: {
      enabled: true,
      shared: true,
      valueSuffix: config.suffix,
      valueDecimals: config.suffix === '%' ? 1 : 0,
      xDateFormat: config.bucket === 'hour' ? '%e %b %H:%M' : '%e %b %Y',
    },
    xAxis: { ...timeAxis(config.bucket), plotBands: config.plotBands },
    yAxis: {
      min: 0,
      max: config.max,
      title: { text: config.yTitle, style: { color: 'var(--color-outline)' } },
      labels: { style: { color: 'var(--color-outline)' } },
    },
    series: config.series.map((series) => ({
      type: 'line',
      name: series.name,
      color: series.color,
      dashStyle: series.dashed ? 'Dash' : 'Solid',
      data: series.data.map(([at, value]) => [at, value]),
      connectNulls: false,
      // A line needs two points; with fewer, show the points themselves.
      marker: { enabled: series.data.filter(([, value]) => value !== null).length < 3 },
    })),
  };
}

export function trafficOptions(
  points: readonly AdminAnalyticsPoint[],
  bucket: AdminAnalyticsReport.BucketEnum,
): Highcharts.Options {
  const at = (point: AdminAnalyticsPoint) => Date.parse(point.at);
  return lineChart({
    bucket,
    yTitle: 'Count',
    suffix: '',
    series: [
      {
        name: 'Visitors',
        color: 'var(--color-primary)',
        data: points.map((point) => [at(point), point.visitors]),
      },
      {
        name: 'Page views',
        color: 'var(--color-secondary)',
        data: points.map((point) => [at(point), point.pageViews]),
      },
    ],
  });
}

/** Share of visitors per game version and bucket, as stacked columns. */
export function gameVersionOptions(
  points: readonly AdminAnalyticsPoint[],
  bucket: AdminAnalyticsReport.BucketEnum,
  from: string,
  to: string,
): Highcharts.Options {
  const keys = [...new Set(points.map((point) => point.key ?? ''))];
  return {
    chart: { type: 'column' },
    time: { timezone: browserTimeZone() },
    legend: { enabled: true, itemStyle: { color: 'var(--color-outline)' } },
    tooltip: { enabled: true, shared: true, valueSuffix: ' visitors' },
    // The whole range, so a few days of data do not stretch into page-wide columns.
    xAxis: { ...timeAxis(bucket), min: Date.parse(from), max: Date.parse(to) },
    yAxis: {
      min: 0,
      max: 100,
      title: { text: 'Share of visitors (%)', style: { color: 'var(--color-outline)' } },
      labels: { style: { color: 'var(--color-outline)' } },
    },
    plotOptions: {
      column: {
        stacking: 'percent',
        borderWidth: 0,
        // Sparse series would otherwise size their columns from their own few points, down to hairlines.
        pointRange: bucket === 'hour' ? 3_600_000 : 86_400_000,
        groupPadding: 0.05,
        pointPadding: 0,
      },
    },
    series: keys.map((key) => ({
      type: 'column',
      name: GAME_VERSION_LABELS[key] ?? key,
      color: GAME_VERSION_COLORS[key] ?? 'var(--color-outline)',
      data: points
        .filter((point) => (point.key ?? '') === key)
        .map((point) => [Date.parse(point.at), point.visitors]),
    })),
  };
}

export function responseTimeOptions(
  points: readonly AdminAnalyticsResponsePoint[],
  bucket: AdminAnalyticsReport.BucketEnum,
): Highcharts.Options {
  const series = (
    name: string,
    color: string,
    value: (point: AdminAnalyticsResponsePoint) => number | undefined,
    dashed = false,
  ) => ({
    name,
    color,
    dashed,
    data: points.map((point): Point => [Date.parse(point.at), value(point) ?? null]),
  });
  return lineChart({
    bucket,
    yTitle: 'Response time (ms)',
    suffix: ' ms',
    series: [
      series(
        'Round trip in the browser, p75',
        'var(--color-tertiary-container)',
        (point) => point.roundTripP75Ms,
      ),
      series('Server, p95', 'var(--color-primary)', (point) => point.serverP95Ms),
      series('Server, p50', 'var(--color-primary)', (point) => point.serverP50Ms, true),
    ],
  });
}

const percent = (part: number, whole: number) =>
  whole > 0 ? Math.round((part / whole) * 1000) / 10 : null;

/** CPU, heap and pool use in percent; red bands where requests had to wait for a database connection. */
export function serverLoadOptions(
  minutes: readonly AdminServerMinute[],
  bucket: AdminAnalyticsReport.BucketEnum,
): Highcharts.Options {
  const at = (minute: AdminServerMinute) => Date.parse(minute.at);
  const width = bucket === 'hour' ? 30 * 60_000 : 12 * 3_600_000;
  return lineChart({
    bucket,
    yTitle: 'Load (%)',
    suffix: '%',
    max: 100,
    series: [
      {
        name: 'CPU',
        color: 'var(--color-primary)',
        data: minutes.map((minute) => [at(minute), minute.cpuMaxPercent]),
      },
      {
        name: 'Heap used',
        color: 'var(--color-secondary)',
        data: minutes.map((minute) => [at(minute), percent(minute.heapUsedMb, minute.heapMaxMb)]),
      },
      {
        name: 'DB connections busy',
        color: 'var(--color-tertiary-container)',
        dashed: true,
        data: minutes.map((minute) => [at(minute), percent(minute.poolActiveMax, minute.poolMax)]),
      },
    ],
    plotBands: minutes
      .filter((minute) => minute.poolPendingMax > 0)
      .map((minute) => ({
        from: at(minute) - width,
        to: at(minute) + width,
        color: 'rgba(255, 180, 171, 0.18)',
      })),
  });
}
