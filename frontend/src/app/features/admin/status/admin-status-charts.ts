import type Highcharts from 'highcharts/esm/highcharts';
import { AdminPerformanceSample } from '@api/generated';

export interface LineSeries {
  readonly name: string;
  readonly data: readonly (readonly [number, number | null])[];
  readonly color: string;
}

/** One line from a field of the server samples; missing values leave a gap. */
export function sampleSeries(
  samples: readonly AdminPerformanceSample[],
  name: string,
  color: string,
  value: (sample: AdminPerformanceSample) => number | null | undefined,
): LineSeries {
  return {
    name,
    color,
    data: samples.map((sample) => {
      const point = value(sample);
      return [Date.parse(sample.at), point === null || point === undefined ? null : round(point)];
    }),
  };
}

export function lineOptions(config: {
  readonly suffix: string;
  readonly series: readonly LineSeries[];
  /** Draws a dashed line, for example the slow request limit. */
  readonly threshold?: number;
  readonly max?: number;
}): Highcharts.Options {
  return {
    chart: { type: 'line' },
    // Highcharts plots in UTC by default; use the browser's zone like "Last updated".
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
      xDateFormat: '%H:%M:%S',
    },
    xAxis: {
      type: 'datetime',
      labels: {
        format: '{value:%H:%M}',
        style: { color: 'var(--color-outline)' },
      },
    },
    yAxis: {
      min: 0,
      max: config.max,
      title: { text: undefined },
      labels: {
        format: `{value}${config.suffix}`,
        style: { color: 'var(--color-outline)' },
      },
      plotLines:
        config.threshold === undefined
          ? []
          : [
              {
                value: config.threshold,
                color: 'var(--color-error)',
                dashStyle: 'Dash',
                width: 1,
                zIndex: 3,
              },
            ],
    },
    series: config.series.map((series) => ({
      type: 'line',
      name: series.name,
      data: series.data.map(([timestamp, value]) => [timestamp, value]),
      color: series.color,
      connectNulls: false,
    })),
  };
}

export function browserTimeZone(): string | undefined {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || undefined;
  } catch {
    return undefined;
  }
}

export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined) return '-';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let value = bytes;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }
  return `${value.toFixed(unit === 0 ? 0 : 1)} ${units[unit]}`;
}

export function formatNumber(value: number | null | undefined): string {
  return value === null || value === undefined ? '-' : new Intl.NumberFormat().format(value);
}

export function formatDuration(ms: number): string {
  if (ms < 1000) return `${Math.round(ms)} ms`;
  const seconds = Math.floor(ms / 1000);
  const days = Math.floor(seconds / 86_400);
  const hours = Math.floor((seconds % 86_400) / 3_600);
  const minutes = Math.floor((seconds % 3_600) / 60);
  if (days > 0) return `${days}d ${hours}h`;
  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m`;
  return `${(ms / 1000).toFixed(1)} s`;
}

function round(value: number): number {
  return Math.round(value * 10) / 10;
}
