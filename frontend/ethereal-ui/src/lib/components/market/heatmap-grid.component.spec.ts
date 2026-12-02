import { Component, input, output } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import type Highcharts from 'highcharts/esm/highcharts';

import { ChartComponent } from '../charts/chart.component';
import { HeatmapGridComponent } from './heatmap-grid.component';

@Component({ selector: 'ee-chart', template: '' })
class ChartStubComponent {
  readonly options = input<unknown>(null);
  readonly minHeightPx = input(256);
  readonly chartInstance = output<Highcharts.Chart>();
}

describe('HeatmapGridComponent', () => {
  it('renders the cell tooltip in the root tooltip layer, outside the panel', async () => {
    await TestBed.configureTestingModule({ imports: [HeatmapGridComponent] })
      .overrideComponent(HeatmapGridComponent, {
        remove: { imports: [ChartComponent] },
        add: { imports: [ChartStubComponent] },
      })
      .compileComponents();
    const fixture = TestBed.createComponent(HeatmapGridComponent);
    fixture.componentRef.setInput('title', 'Listings');
    fixture.componentRef.setInput('rowLabels', ['Monday']);
    fixture.componentRef.setInput('columnLabels', ['08:00']);
    fixture.componentRef.setInput('cells', [{ row: 0, col: 0, value: 12, label: '12 listings' }]);
    fixture.detectChanges();
    const chart = fixture.debugElement.query(By.directive(ChartStubComponent))
      .componentInstance as ChartStubComponent;
    chart.chartInstance.emit(chartAt(0, 0));
    fixture.detectChanges();

    const grid = fixture.nativeElement.querySelector('[role="img"]') as HTMLElement;
    grid.dispatchEvent(new MouseEvent('pointermove', { clientX: 5, clientY: 5 }));
    await fixture.whenStable();

    const layer = document.body.querySelector('ee-tooltip-layer');
    expect(layer?.textContent).toContain('Monday · 08:00');
    expect(layer?.textContent).toContain('12 listings');
    expect(fixture.nativeElement.querySelector('ee-tooltip-card')).toBeNull();

    grid.dispatchEvent(new MouseEvent('pointerleave'));
    await fixture.whenStable();
    expect(layer?.querySelector('ee-tooltip-card')).toBeNull();
  });
});

function chartAt(col: number, row: number): Highcharts.Chart {
  return {
    plotLeft: 0,
    plotTop: 0,
    xAxis: [{ toValue: () => col }],
    yAxis: [{ toValue: () => row }],
  } as unknown as Highcharts.Chart;
}
