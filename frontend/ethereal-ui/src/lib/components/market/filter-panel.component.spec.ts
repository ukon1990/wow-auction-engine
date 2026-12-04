import { ComponentFixture, TestBed } from '@angular/core/testing';

import { FilterPanelComponent } from './filter-panel.component';

describe('FilterPanelComponent', () => {
  let fixture: ComponentFixture<FilterPanelComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(FilterPanelComponent);
    fixture.componentRef.setInput('sections', []);
  });

  function buttonNamed(name: string): HTMLButtonElement | undefined {
    const element = fixture.nativeElement as HTMLElement;
    return [...element.querySelectorAll('button')].find(
      (button) => button.textContent?.trim() === name,
    );
  }

  it('closes from the apply button beside reset ("Show 1,284 items")', () => {
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);
    fixture.componentRef.setInput('applyLabel', 'Show 1,284 items');
    fixture.detectChanges();

    buttonNamed('Show 1,284 items')?.click();

    expect(closed).toHaveBeenCalledTimes(1);
    expect(buttonNamed('Reset Filters')).toBeTruthy();
  });

  it('has only the reset button without an apply label', () => {
    fixture.detectChanges();

    expect(buttonNamed('Reset Filters')).toBeTruthy();
    expect(fixture.nativeElement.querySelectorAll('button').length).toBe(2);
  });
});
