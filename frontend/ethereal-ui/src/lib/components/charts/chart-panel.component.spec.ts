import { Component, input, output } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { ChartComponent, type ChartCategoryHoverContext } from './chart.component';
import { ChartPanelComponent, type ChartSeries } from './chart-panel.component';

@Component({ selector: 'ee-chart', template: '' })
class ChartStubComponent {
  readonly series = input<readonly ChartSeries[]>([]);
  readonly options = input<unknown>(null);
  readonly minHeightPx = input(256);
  readonly bandWidthFraction = input(0.65);
  readonly categoryHover = output<ChartCategoryHoverContext>();
  readonly chartLeave = output<void>();
}

describe('ChartPanelComponent', () => {
  let fixture: ComponentFixture<ChartPanelComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChartPanelComponent],
    })
      .overrideComponent(ChartPanelComponent, {
        remove: { imports: [ChartComponent] },
        add: { imports: [ChartStubComponent] },
      })
      .compileComponents();

    fixture = TestBed.createComponent(ChartPanelComponent);
    fixture.componentRef.setInput('title', 'Daily market');
  });

  it('shows the empty message when no series has two points', () => {
    fixture.componentRef.setInput('emptyMessage', 'Not enough price history yet');
    fixture.componentRef.setInput('series', [series(1)]);
    fixture.detectChanges();

    const status = fixture.nativeElement.querySelector('[role="status"]') as HTMLElement | null;
    expect(status?.textContent?.trim()).toBe('Not enough price history yet');
    expect(fixture.nativeElement.querySelector('ee-chart')).toBeNull();
  });

  it('renders the chart once a series has two points', () => {
    fixture.componentRef.setInput('emptyMessage', 'Not enough price history yet');
    fixture.componentRef.setInput('series', [series(1), series(2)]);
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[role="status"]')).toBeNull();
    expect(fixture.nativeElement.querySelector('ee-chart')).not.toBeNull();
  });

  it('keeps rendering the chart without an empty message', () => {
    fixture.componentRef.setInput('series', []);
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('ee-chart')).not.toBeNull();
  });
});

describe('ChartPanelComponent tooltip', () => {
  it('renders the hover tooltip in the root tooltip layer, outside the panel', async () => {
    await TestBed.configureTestingModule({ imports: [ChartPanelComponent] })
      .overrideComponent(ChartPanelComponent, {
        remove: { imports: [ChartComponent] },
        add: { imports: [ChartStubComponent] },
      })
      .compileComponents();
    const fixture = TestBed.createComponent(ChartPanelComponent);
    fixture.componentRef.setInput('title', 'Daily market');
    fixture.componentRef.setInput('series', [series(2)]);
    fixture.componentRef.setInput('seriesLabels', { 'series-2': 'Average price' });
    fixture.detectChanges();
    const chart = fixture.debugElement.query(By.directive(ChartStubComponent))
      .componentInstance as ChartStubComponent;

    chart.categoryHover.emit({
      categoryIndex: 1,
      x: 2,
      valuesBySeriesId: { 'series-2': 2 },
      event: new MouseEvent('pointermove', { clientX: 20, clientY: 30 }) as PointerEvent,
    });
    await fixture.whenStable();

    const layer = document.body.querySelector('ee-tooltip-layer');
    expect(layer?.textContent).toContain('Daily market · 2');
    expect(layer?.textContent).toContain('Average price');
    expect(fixture.nativeElement.querySelector('ee-tooltip-card')).toBeNull();

    chart.chartLeave.emit();
    await fixture.whenStable();
    expect(layer?.querySelector('ee-tooltip-card')).toBeNull();
  });
});

function series(pointCount: number): ChartSeries {
  return {
    id: `series-${pointCount}`,
    kind: 'line',
    yScaleKey: 'price',
    color: 'primary',
    points: Array.from({ length: pointCount }, (_, index) => ({ x: index, y: index + 1 })),
  };
}
