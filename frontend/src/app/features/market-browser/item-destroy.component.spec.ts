import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import {
  AddonDataApiService,
  type AddonItemSummarySalvageInner,
  type ItemDestroy,
  type ItemDestroyYieldsInner,
} from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';

import { ItemDestroyComponent } from './item-destroy.component';

function yieldOf(overrides: Partial<ItemDestroyYieldsInner> = {}): ItemDestroyYieldsInner {
  return {
    source: 'community',
    trusted: true,
    casts: 412,
    players: 9,
    inputsPerCast: 5,
    valuePerItem: 2710,
    margin: 570,
    unpricedShare: 0,
    results: [
      {
        itemId: 222_615,
        name: 'Blossom Pigment',
        perInput: 0.82,
        perCast: 4.1,
        chance: 1,
        price: 4320,
        priceSource: 'ah',
        value: 2000,
      },
    ],
    ...overrides,
  };
}

function destroy(yields: ItemDestroyYieldsInner[]): ItemDestroy {
  return { action: 'mill', groupKey: 'm:1', buyPrice: 2140, minCasts: 20, yields };
}

function salvage(): AddonItemSummarySalvageInner {
  return {
    ts: '2026-12-02T20:14:00Z',
    action: 'mill',
    inputs: 200,
    casts: 40,
    itemWorth: 2105,
    resultsWorth: 536_000,
    results: [],
  };
}

async function render(
  data: ItemDestroy | null,
  { error = false, signedIn = false, entries = [] as AddonItemSummarySalvageInner[] } = {},
) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: AddonDataApiService,
        useValue: { getAddonItemSummary: vi.fn(() => of({ salvage: entries })) },
      },
      { provide: AuthService, useValue: { user: signal(signedIn ? { roles: [] } : null) } },
      {
        provide: RealmSelectionService,
        useValue: { selected: signal({ gameVersion: 'retail', locale: 'en_GB' }) },
      },
    ],
  });
  const fixture = TestBed.createComponent(ItemDestroyComponent);
  fixture.componentRef.setInput('sectionId', 'detail-destroy');
  fixture.componentRef.setInput('itemId', 1);
  fixture.componentRef.setInput('itemName', 'Argentleaf');
  fixture.componentRef.setInput('destroy', data);
  fixture.componentRef.setInput('error', error);
  await fixture.whenStable();
  return { fixture, element: fixture.nativeElement as HTMLElement };
}

const text = (element: HTMLElement) => element.textContent?.replace(/\s+/g, ' ') ?? '';

describe('ItemDestroyComponent', () => {
  it('shows the stats and the results of the best yield', async () => {
    const { element } = await render(
      destroy([yieldOf({ dataBuild: { scope: 'current', build: '1.60.1' } })]),
    );

    expect(text(element)).toContain('Milling Argentleaf');
    expect(text(element)).toContain('Patch 1.60.1');
    expect(text(element)).toContain('Value per item');
    expect(text(element)).toContain('5 herbs');
    expect(text(element)).toContain('vs. buying at 21s 40c');
    expect(element.querySelector('caption')?.className).toContain('sr-only');
    expect(text(element)).toContain('Blossom Pigment');
    expect(element.querySelector('[role="group"]')).toBeNull();
  });

  it('sorts the results by the clicked header', async () => {
    const pigment = yieldOf().results[0]!;
    const results = [
      pigment,
      { ...pigment, itemId: 2, name: 'Rare Pigment', chance: 0.2, value: 9000 },
    ];
    const { fixture, element } = await render(destroy([yieldOf({ results })]));
    const names = () =>
      [...element.querySelectorAll('tbody')[0]!.querySelectorAll('tr td:first-child')].map((cell) =>
        cell.textContent?.trim(),
      );
    const chance = [...element.querySelectorAll('th')].find(
      (th) => th.textContent?.replace(/[↑↓↕]/, '').trim() === 'Chance',
    )!;

    expect(names()).toEqual(['Rare Pigment', 'Blossom Pigment']);
    chance.querySelector('button')!.click();
    await fixture.whenStable();

    expect(names()).toEqual(['Blossom Pigment', 'Rare Pigment']);
    expect(chance.getAttribute('aria-sort')).toBe('descending');
  });

  it('switches between your own and the community yields', async () => {
    const { fixture, element } = await render(
      destroy([yieldOf({ source: 'own', casts: 61, valuePerItem: 3000 }), yieldOf()]),
    );

    const [own, community] = Array.from(
      element.querySelectorAll<HTMLButtonElement>('[role="group"] button'),
    );
    expect(own.textContent).toContain('Yours · casts: 61');
    expect(own.getAttribute('aria-pressed')).toBe('true');
    community.click();
    await fixture.whenStable();
    expect(community.getAttribute('aria-pressed')).toBe('true');
    expect(element.querySelector('[aria-label="27s 10c"]')).not.toBeNull();
  });

  it('disables your own yields below 20 casts and says why', async () => {
    const { element } = await render(
      destroy([yieldOf(), yieldOf({ source: 'own', trusted: false, casts: 12 })]),
    );

    const own = element.querySelectorAll<HTMLButtonElement>('[role="group"] button')[1];
    expect(own.disabled).toBe(true);
    const hint = element.querySelector('#detail-destroy-own-hint');
    expect(hint?.textContent).toContain('Your own yields show from 20 casts (12 so far).');
    expect(element.querySelector('[role="group"]')?.getAttribute('aria-describedby')).toBe(
      'detail-destroy-own-hint',
    );
  });

  it('shows the results without values for a small sample', async () => {
    const { element } = await render(destroy([yieldOf({ trusted: false, casts: 12 })]));

    expect(text(element)).toContain('Not enough casts for a value yet: 12 of 20.');
    expect(text(element)).not.toContain('Value per item');
    expect(text(element)).toContain('Blossom Pigment');
  });

  it('says when the values could not be loaded', async () => {
    const { element } = await render(null, { error: true });

    expect(text(element)).toContain('Destroy values could not be loaded.');
  });

  it('invites to upload addon data when there are no own yields', async () => {
    const { element } = await render(destroy([yieldOf()]));

    const link = element.querySelector<HTMLAnchorElement>('a[href="/profile/addon-data"]');
    expect(link?.textContent).toContain('Upload your addon data');
  });

  it('lists your own destroys privately when signed in', async () => {
    const { element } = await render(destroy([yieldOf({ source: 'own' })]), {
      signedIn: true,
      entries: [salvage()],
    });

    expect(text(element)).toContain('Your destroys');
    expect(text(element)).toContain('Only you see this');
    expect(text(element)).toContain('Herbs');
    expect(element.querySelector('[aria-label="42g 10s"]')).not.toBeNull();
    expect(element.querySelector('[aria-label="11g 50s"]')).not.toBeNull();
    expect(element.querySelector('a[href="/profile/addon-data"]')).toBeNull();
  });

  it('lists repeated destroys at the same time and skips the upload note with history', async () => {
    const { element } = await render(destroy([yieldOf()]), {
      signedIn: true,
      entries: [salvage(), salvage()],
    });

    expect(element.querySelectorAll('tbody')[1]?.querySelectorAll('tr').length).toBe(2);
    expect(element.querySelector('a[href="/profile/addon-data"]')).toBeNull();
  });
});
