import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Changes smaller than this many percent count as stable. */
const STABLE_BELOW_PERCENT = 1;
/** Larger changes come from broken prices; they show as ">999%". */
const MAX_SHOWN_PERCENT = 999;

/** DecimalPipe digits for a per-day volume: one decimal only while the number is small. */
export function perDayDigits(value: number | null | undefined): string {
  return Math.abs(value ?? 0) < 100 ? '1.0-1' : '1.0-0';
}

/** A percentage change as an arrow and a value: green up, red down, muted when stable or unknown. */
@Component({
  selector: 'ee-trend',
  imports: [DecimalPipe],
  template: `
    @if (value(); as percent) {
      <span class="ee-data inline-flex items-baseline gap-1 whitespace-nowrap" [class]="tone()">
        <span aria-hidden="true" class="text-[0.7em]">{{ glyph() }}</span>
        <span class="sr-only">{{ percent > 0 ? '+' : '−' }}</span>
        {{ capped() ? '>' : '' }}{{ magnitude() | number: digits() : locale() }}%
      </span>
    } @else {
      <span class="ee-data text-outline">{{ value() === 0 ? '0%' : '—' }}</span>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TrendComponent {
  /** Change in percent; null or undefined when unknown. */
  readonly value = input<number | null | undefined>();
  readonly locale = input<string | undefined>();

  protected readonly capped = computed(() => Math.abs(this.value() ?? 0) > MAX_SHOWN_PERCENT);
  protected readonly magnitude = computed(() =>
    Math.min(Math.abs(this.value() ?? 0), MAX_SHOWN_PERCENT),
  );
  protected readonly digits = computed(() => (this.magnitude() < 10 ? '1.1-1' : '1.0-0'));
  private readonly stable = computed(() => this.magnitude() < STABLE_BELOW_PERCENT);

  protected readonly glyph = computed(() => {
    if (this.stable()) return '●';
    return (this.value() ?? 0) > 0 ? '▲' : '▼';
  });

  protected readonly tone = computed(() => {
    if (this.stable()) return 'text-outline';
    return (this.value() ?? 0) > 0 ? 'text-green-300' : 'text-error';
  });
}
