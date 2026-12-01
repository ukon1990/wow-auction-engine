import { Component, input } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ChartComponent } from './chart.component';
import { ChartPanelComponent, type ChartSeries } from './chart-panel.component';

@Component({ selector: 'ee-chart', template: '' })
class ChartStubComponent {
  readonly series = input<readonly ChartSeries[]>([]);
  readonly options = input<unknown>(null);
  readonly minHeightPx = input(256);
  readonly bandWidthFraction = input(0.65);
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

function series(pointCount: number): ChartSeries {
  return {
    id: `series-${pointCount}`,
    kind: 'line',
    yScaleKey: 'price',
    color: 'primary',
    points: Array.from({ length: pointCount }, (_, index) => ({ x: index, y: index + 1 })),
  };
}
