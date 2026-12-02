import { browserTimeZone, formatBytes, lineOptions, sampleSeries } from './admin-status-charts';
import { performanceSample } from './admin-performance-test-fixtures';

describe('admin status charts', () => {
  it('plots in the browser time zone and draws the threshold', () => {
    const options = lineOptions({ suffix: ' ms', series: [], threshold: 1_000 });
    const yAxis = options.yAxis as { plotLines: { value: number }[] };

    expect(options.time?.timezone).toBe(browserTimeZone());
    expect(yAxis.plotLines[0].value).toBe(1_000);
  });

  it('leaves gaps for missing sample values', () => {
    const series = sampleSeries(
      [performanceSample('2026-06-23T06:00:00Z', { processCpuPercent: undefined })],
      'CPU',
      'red',
      (sample) => sample.processCpuPercent,
    );

    expect(series.data).toEqual([[Date.parse('2026-06-23T06:00:00Z'), null]]);
  });

  it('formats bytes with binary units', () => {
    expect(formatBytes(512)).toBe('512 B');
    expect(formatBytes(1_572_864)).toBe('1.5 MB');
  });
});
