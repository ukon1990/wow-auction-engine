import { TestBed } from '@angular/core/testing';

import { SaleRateSourceComponent } from './sale-rate-source.component';

async function render(source: string | null) {
  const fixture = TestBed.createComponent(SaleRateSourceComponent);
  fixture.componentRef.setInput('source', source);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('SaleRateSourceComponent', () => {
  it('marks own and community sale rates and leaves TSM unmarked', async () => {
    const own = await render('own');
    expect(own.querySelector('[title="From your own sales"]')?.textContent).toContain('Yours');

    const community = await render('community');
    expect(
      community.querySelector('[title="From players\' contributed sales"]')?.textContent,
    ).toContain('Community');

    expect((await render('tsm')).textContent?.trim()).toBe('');
  });
});
