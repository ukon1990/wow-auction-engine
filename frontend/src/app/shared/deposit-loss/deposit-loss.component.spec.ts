import { TestBed } from '@angular/core/testing';

import { DepositLossComponent } from './deposit-loss.component';

async function render(loss: number | undefined, source?: string) {
  const fixture = TestBed.createComponent(DepositLossComponent);
  fixture.componentRef.setInput('loss', loss);
  fixture.componentRef.setInput('source', source);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('DepositLossComponent', () => {
  it('shows the expected deposit loss taken off the profit with the sale rate source', async () => {
    const element = await render(1250, 'own');

    expect(element.classList).not.toContain('hidden');
    expect(element.textContent).toContain('Deposit loss (expected)');
    expect(element.textContent).toContain('12');
    expect(element.textContent).toContain('50');
    expect(
      element.querySelector('[title="Deposit × unsold postings per sale, from the sale rate"]'),
    ).not.toBeNull();
    expect(element.querySelector('[title="From your own sales"]')).not.toBeNull();
  });

  it('is hidden without a loss', async () => {
    expect((await render(0)).classList).toContain('hidden');
    expect((await render(undefined)).classList).toContain('hidden');
  });
});
