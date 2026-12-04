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

  it('says older patches are included, with the reason as title', async () => {
    const element = await render({ scope: 'mixed', build: '1.60.1' });
    expect(text(element)).toBe('Data: Includes older patches');
    expect(element.querySelector('[title]')?.getAttribute('title')).toBe(
      'Not enough data from patch 1.60.1 yet, so older patches are included',
    );
  });

  it('warns when only older patches have data', async () => {
    const element = await render({ scope: 'olderOnly', build: '1.59.2' });
    expect(text(element)).toBe('Data: Only from an older patch (1.59.2)');
    expect(element.querySelector('.text-error')).not.toBeNull();
    expect(text(await render({ scope: 'olderOnly', build: null }))).toBe(
      'Data: Only from older patches',
    );
  });

  it('shows only the warning in compact rows and nothing without data', async () => {
    expect(text(await render({ scope: 'current', build: '1.60.1' }, true))).toBe('');
    expect(text(await render({ scope: 'olderOnly', build: null }, true))).toBe(
      'Data: Only from older patches',
    );
    expect(text(await render(null))).toBe('');
  });
});
