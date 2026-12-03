import { TestBed } from '@angular/core/testing';

import { PriceSourceComponent, priceSourceSummary } from './price-source.component';

describe('PriceSourceComponent', () => {
  function render(capped?: boolean): HTMLElement {
    const fixture = TestBed.createComponent(PriceSourceComponent);
    fixture.componentRef.setInput('source', 'ah');
    if (capped !== undefined) fixture.componentRef.setInput('capped', capped);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('marks an AH price capped at its usual price', () => {
    const hint = render(true).querySelector('[title]');
    expect(hint?.textContent).toContain('capped');
    expect(hint?.getAttribute('title')).toContain('3× the usual price');
  });

  it('shows no hint for an uncapped price', () => {
    expect(render().textContent).not.toContain('capped');
    expect(render(false).textContent).not.toContain('capped');
  });
});

describe('priceSourceSummary', () => {
  it('summarises the sources when any price is not from the auction house', () => {
    expect(priceSourceSummary({ ah: 2, scan: 1, vendor: 1 })).toBe('2 AH · 1 vendor · 1 scan');
    expect(priceSourceSummary({ vendor: 3 })).toBe('3 vendor');
  });

  it('is empty when every price is from the auction house', () => {
    expect(priceSourceSummary({ ah: 4 })).toBeNull();
    expect(priceSourceSummary(undefined)).toBeNull();
  });
});
