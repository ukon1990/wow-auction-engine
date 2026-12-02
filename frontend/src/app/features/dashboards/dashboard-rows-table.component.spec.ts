import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { DashboardRowsTableComponent } from './dashboard-rows-table.component';

describe('DashboardRowsTableComponent', () => {
  let resize: (width: number) => void;

  beforeEach(() => {
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(callback: (entries: { contentRect: { width: number } }[]) => void) {
          resize = (width) => callback([{ contentRect: { width } }]);
        }
        observe = vi.fn();
        disconnect = vi.fn();
      },
    );
  });

  afterEach(() => vi.unstubAllGlobals());

  it('previews rows as cards in a narrow card and as a table in a wide one', () => {
    const fixture = TestBed.createComponent(DashboardRowsTableComponent);
    fixture.componentRef.setInput('definition', {
      source: 'market',
      ruleGroups: [],
      columns: ['item', 'price'],
    });
    fixture.componentRef.setInput('label', 'Cheap herbs');
    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('[role="columnheader"]')).toBeNull();

    resize(700);
    fixture.detectChanges();
    expect(page.querySelector('[role="columnheader"]')).toBeTruthy();

    resize(500);
    fixture.detectChanges();
    expect(page.querySelector('[role="columnheader"]')).toBeNull();
  });
});
