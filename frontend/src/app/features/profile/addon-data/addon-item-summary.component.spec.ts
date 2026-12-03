import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { AddonDataApiService, AddonItemSummary } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { AddonItemSummaryComponent } from './addon-item-summary.component';

function summary(overrides: Partial<AddonItemSummary> = {}): AddonItemSummary {
  return { inStock: 0, characters: 0, sold: 0, bought: 0, posted: 0, salvage: [], ...overrides };
}

async function render(answer: AddonItemSummary, gameVersion = 'forever') {
  const api = { getAddonItemSummary: vi.fn(() => of(answer)) };
  TestBed.configureTestingModule({
    imports: [AddonItemSummaryComponent],
    providers: [
      { provide: AddonDataApiService, useValue: api },
      { provide: AuthService, useValue: { user: signal({ email: null, roles: [] }) } },
      { provide: RealmSelectionService, useValue: { selected: signal({ gameVersion }) } },
    ],
  });
  const fixture = TestBed.createComponent(AddonItemSummaryComponent);
  fixture.componentRef.setInput('itemId', 210930);
  await fixture.whenStable();
  return { api, element: fixture.nativeElement as HTMLElement };
}

describe('AddonItemSummaryComponent', () => {
  it('shows the private stock and sales of the realm game version', async () => {
    const { api, element } = await render(
      summary({ inStock: 2000, characters: 2, bought: 6400, avgBuy: 107_000 }),
    );

    expect(api.getAddonItemSummary).toHaveBeenCalledWith('forever', 210930);
    expect(element.textContent).toContain('Only you see this');
    expect(element.textContent).toContain('2,000');
    expect(element.textContent).toContain('On 2 characters');
  });

  it('stays hidden when the player has no stock or trades of the item', async () => {
    const { element } = await render(summary());

    expect(element.textContent?.trim()).toBe('');
  });
});
