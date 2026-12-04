import { TestBed } from '@angular/core/testing';

import type { DataBuild } from '@api/generated';
import { DataBuildComponent } from './data-build.component';

async function render(dataBuild: DataBuild | null, warningOnly = false) {
  const fixture = TestBed.createComponent(DataBuildComponent);
  fixture.componentRef.setInput('dataBuild', dataBuild);
  fixture.componentRef.setInput('warningOnly', warningOnly);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

const text = (element: HTMLElement) => element.textContent?.replace(/\s+/g, ' ').trim();

describe('DataBuildComponent', () => {
  it('names the current patch', async () => {
    expect(text(await render({ scope: 'current', build: '1.60.1' }))).toBe('Data: Patch 1.60.1');
  });

  it('says older patches are included, with the reason as title and for screen readers', async () => {
    const element = await render({ scope: 'mixed', build: '1.60.1' });
    const hint = 'Not enough data from patch 1.60.1 yet, so older patches are included';
    expect(text(element)).toBe(`Data: Includes older patches(${hint})`);
    expect(element.querySelector('[title]')?.getAttribute('title')).toBe(hint);
    expect(element.querySelector('.sr-only:last-child')?.textContent?.trim()).toBe(`(${hint})`);
  });

  it('warns in the warning tone when only older patches have data', async () => {
    const element = await render({ scope: 'olderOnly', build: '1.59.2' });
    expect(text(element)).toBe('Data: Only from an older patch (1.59.2)');
    expect(element.querySelector('.text-primary')).not.toBeNull();
    expect(element.querySelector('.text-error')).toBeNull();
  });

  it('shows only the warning in compact rows', async () => {
    expect(text(await render({ scope: 'current', build: '1.60.1' }, true))).toBe('');
    expect(text(await render({ scope: 'olderOnly', build: '1.59.2' }, true))).toBe(
      'Data: Only from an older patch (1.59.2)',
    );
  });

  it('shows nothing without data or without a build (data from before builds were uploaded)', async () => {
    expect(text(await render(null))).toBe('');
    expect(text(await render({ scope: 'olderOnly', build: null }))).toBe('');
    expect(text(await render({ scope: 'mixed', build: null }))).toBe('');
  });
});
