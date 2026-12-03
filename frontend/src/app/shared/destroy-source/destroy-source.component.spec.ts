import { TestBed } from '@angular/core/testing';

import {
  DestroyActionComponent,
  DestroySourceComponent,
  toDestroyFields,
} from './destroy-source.component';

async function renderSource(source: 'own' | 'community' | 'researched') {
  const fixture = TestBed.createComponent(DestroySourceComponent);
  fixture.componentRef.setInput('source', source);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('DestroySourceComponent', () => {
  it('names each source with a hint and a screen reader prefix', async () => {
    const own = await renderSource('own');
    expect(own.querySelector('[title="From your own destroys"]')?.textContent).toContain('Yours');
    expect(own.querySelector('.sr-only')?.textContent).toBe('Destroy value from:');

    const community = await renderSource('community');
    expect(
      community.querySelector('[title="From players\' counted destroys"]')?.textContent,
    ).toContain('Community');

    const researched = await renderSource('researched');
    expect(
      researched.querySelector('[title="From the addon\'s researched disenchant table"]')
        ?.textContent,
    ).toContain('Researched');
  });
});

describe('DestroyActionComponent', () => {
  it('shows the letter to sighted users and the verb to screen readers', async () => {
    const fixture = TestBed.createComponent(DestroyActionComponent);
    fixture.componentRef.setInput('action', 'prospect');
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;

    expect(element.querySelector('[aria-hidden="true"]')?.textContent).toBe('P');
    expect(element.querySelector('.sr-only')?.textContent).toBe('Prospect');
  });
});

describe('toDestroyFields', () => {
  it('adds the margin in percent of the price', () => {
    const fields = toDestroyFields({ destroyAction: 'mill', destroyMargin: 500 }, 2000);
    expect(fields.destroyMarginPercent).toBe(25);
    expect(toDestroyFields({ destroyMargin: 500 }, null).destroyMarginPercent).toBeNull();
  });
});
