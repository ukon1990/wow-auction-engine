import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  TemplateRef,
  computed,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import type Highcharts from 'highcharts/esm/highcharts';

import {
  ChartComponent,
  type ChartCategoryHoverContext,
  type ChartPoint,
  type ChartSeries,
  type EtherealColorToken,
} from './chart.component';
import { TooltipLayerService } from '../../services/tooltip-layer.service';
import { TooltipCardComponent, type TooltipRow } from '../primitives/tooltip-card.component';
import { SymbolIconComponent } from '../primitives/symbol-icon.component';

export type {
  ChartCategoryHoverContext,
  ChartPoint,
  ChartSeries,
  ChartSeriesKind,
  ChartXBandHoverContext,
  EtherealColorToken,
} from './chart.component';

const MIN_POINTS_FOR_CHART = 2;

@Component({
  selector: 'ee-chart-panel',
  imports: [ChartComponent, NgTemplateOutlet, SymbolIconComponent, TooltipCardComponent],
  template: `
    <section class="ee-glass relative w-full min-w-0 overflow-visible rounded-lg p-inner-padding">
      <div class="mb-6 flex items-center justify-between gap-4">
        <h2 class="ee-section-heading flex items-center gap-2 text-on-surface">
          <ee-symbol-icon class="text-outline" name="show_chart" />
          {{ title() }}
        </h2>
        <span class="ee-label text-outline">{{ rangeLabel() }}</span>
      </div>

      @if (showEmptyState()) {
        <p
          class="flex h-64 min-h-64 w-full items-center justify-center rounded-md border border-dashed border-white/10 px-4 text-sm text-center text-outline"
          role="status"
        >
          {{ emptyMessage() }}
        </p>
      } @else {
        <div class="relative w-full min-w-0 overflow-visible" [attr.aria-label]="chartAriaLabel()">
          <div class="h-64 min-h-64 w-full min-w-0">
            <ee-chart
              [series]="effectiveSeries()"
              [options]="options()"
              [minHeightPx]="256"
              [bandWidthFraction]="bandWidthFraction()"
              (categoryHover)="onCategoryHover($event)"
              (chartLeave)="onChartLeave()"
              (chartInstance)="chartInstance.emit($event)"
            />
          </div>
        </div>
      }
    </section>

    <ng-template #tooltipContent let-ctx>
      @if (tooltipTemplate(); as tpl) {
        <ng-container [ngTemplateOutlet]="tpl" [ngTemplateOutletContext]="{ $implicit: ctx }" />
      } @else {
        <ee-tooltip-card
          [title]="defaultTooltipTitle(ctx)"
          [rows]="defaultTooltipRows(ctx)"
          emptyMessage="No values for this category"
          [compact]="true"
        />
      }
    </ng-template>
  `,
  host: {
    class: 'relative block',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChartPanelComponent {
  private readonly tooltipLayer = inject(TooltipLayerService);
  private readonly tooltipContent =
    viewChild.required<TemplateRef<{ $implicit: ChartCategoryHoverContext }>>('tooltipContent');

  readonly title = input.required<string>();
  readonly rangeLabel = input('14 days');
  readonly series = input<readonly ChartSeries[]>([]);
  readonly options = input<Highcharts.Options | null>(null);
  readonly points = input<readonly ChartPoint[] | undefined>(undefined);
  readonly description = input<string | undefined>(undefined);
  readonly minPixelsPerCategory = input(12);
  readonly minChartWidthPx = input(320);
  readonly bandWidthFraction = input(0.65);
  readonly seriesLabels = input<Readonly<Record<string, string>>>({});
  /**
   * Shown instead of the chart when no series has at least two points (a single point draws no line).
   * Leave empty to always render the chart.
   */
  readonly emptyMessage = input<string | null | undefined>(null);
  readonly tooltipTemplate = input<TemplateRef<{ $implicit: ChartCategoryHoverContext }> | null>(
    null,
  );
  readonly chartInstance = output<Highcharts.Chart>();

  constructor() {
    inject(DestroyRef).onDestroy(() => this.tooltipLayer.hide(this));
  }

  protected readonly effectiveSeries = computed(() => {
    const series = this.series();
    if (series.length > 0) {
      return series;
    }
    const legacy = this.points();
    if (legacy && legacy.length > 0) {
      return [
        {
          id: 'default',
          kind: 'line' as const,
          yScaleKey: 'value',
          color: 'primary' as EtherealColorToken,
          points: legacy,
        },
      ];
    }
    return [];
  });

  protected readonly showEmptyState = computed(
    () =>
      !!this.emptyMessage() &&
      !this.effectiveSeries().some((series) => series.points.length >= MIN_POINTS_FOR_CHART),
  );

  protected readonly chartAriaLabel = computed(() => {
    const desc = this.description();
    if (desc) {
      return desc;
    }
    const seriesCount = this.effectiveSeries().length;
    if (seriesCount === 0) {
      return `${this.title()}: no data`;
    }
    return `${this.title()}: chart with ${seriesCount} series`;
  });

  protected onCategoryHover(ctx: ChartCategoryHoverContext): void {
    this.tooltipLayer.show(
      {
        owner: this,
        template: this.tooltipContent(),
        context: { $implicit: ctx },
        panelClass: 'max-w-[min(18rem,85vw)]',
      },
      ctx.event,
    );
  }

  protected onChartLeave(): void {
    this.tooltipLayer.hide(this);
  }

  protected defaultTooltipTitle(ctx: ChartCategoryHoverContext): string {
    return `${this.title()} · ${ctx.x}`;
  }

  protected defaultTooltipRows(ctx: ChartCategoryHoverContext): readonly TooltipRow[] {
    const labels = this.seriesLabels();
    return this.effectiveSeries()
      .map((series) => ({
        label: labels[series.id] ?? series.id,
        value: ctx.valuesBySeriesId[series.id],
      }))
      .filter((row) => row.value !== undefined);
  }
}
