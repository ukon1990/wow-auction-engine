import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { AdminTraceSpan } from '@api/generated';

interface WaterfallRow {
  span: AdminTraceSpan;
  depth: number;
  offset: number;
  width: number;
}

interface Waterfall {
  correlationId: string;
  totalMs: number;
  rows: WaterfallRow[];
}

/** Trace spans as one waterfall per request: indented by parent, bar offset = start, bar width = duration. */
export function toWaterfalls(spans: AdminTraceSpan[]): Waterfall[] {
  const byTrace = new Map<string, AdminTraceSpan[]>();
  for (const span of spans)
    byTrace.set(span.correlationId, [...(byTrace.get(span.correlationId) ?? []), span]);
  return [...byTrace].map(([correlationId, trace]) => {
    const start = (span: AdminTraceSpan) => Date.parse(span.startedAt);
    const t0 = Math.min(...trace.map(start));
    const totalMs = Math.max(
      1,
      ...trace.map((span) => start(span) - t0 + span.durationMicros / 1000),
    );
    const ids = new Set(trace.map((span) => span.spanId));
    const children = new Map<string | undefined, AdminTraceSpan[]>();
    for (const span of [...trace].sort((first, second) => start(first) - start(second))) {
      const parent = span.parentId && ids.has(span.parentId) ? span.parentId : undefined;
      children.set(parent, [...(children.get(parent) ?? []), span]);
    }
    const rows: WaterfallRow[] = [];
    const visit = (span: AdminTraceSpan, depth: number) => {
      rows.push({
        span,
        depth,
        offset: ((start(span) - t0) / totalMs) * 100,
        width: Math.max(0.3, (span.durationMicros / 1000 / totalMs) * 100),
      });
      for (const child of children.get(span.spanId) ?? []) visit(child, depth + 1);
    };
    for (const root of children.get(undefined) ?? []) visit(root, 0);
    return { correlationId, totalMs, rows };
  });
}

@Component({
  selector: 'app-admin-trace-waterfall',
  template: `
    @for (trace of waterfalls(); track trace.correlationId) {
      <div
        class="grid gap-0.5 text-xs"
        role="list"
        [attr.aria-label]="'Trace ' + trace.correlationId"
      >
        @for (row of trace.rows; track row.span.spanId) {
          <div
            class="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)_4.5rem] items-center gap-2"
            role="listitem"
            [title]="row.span.attributes"
          >
            <span class="ee-data truncate" [style.padding-left.rem]="row.depth * 0.75">{{
              row.span.name
            }}</span>
            <span class="relative h-3 rounded bg-surface-container-high">
              <span
                class="absolute inset-y-0 rounded bg-primary"
                [style.left.%]="row.offset"
                [style.width.%]="row.width"
              ></span>
            </span>
            <span class="ee-data text-right text-on-surface-variant"
              >{{ (row.span.durationMicros / 1000).toFixed(1) }} ms</span
            >
          </div>
        }
      </div>
    } @empty {
      <p class="text-sm text-on-surface-variant">{{ emptyMessage() }}</p>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminTraceWaterfallComponent {
  readonly spans = input.required<AdminTraceSpan[]>();
  readonly emptyMessage = input('No trace.');
  protected readonly waterfalls = computed(() => toWaterfalls(this.spans()));
}
