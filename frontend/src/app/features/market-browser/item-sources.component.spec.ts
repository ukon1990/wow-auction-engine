import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { GameDataApiService, type ItemSources } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { TRADEWRIGHT_CURSEFORGE_URL } from '@shared/curseforge-link/curseforge-link.component';
import { ItemSourcesComponent } from './item-sources.component';

function itemSources(overrides: Partial<ItemSources> = {}): ItemSources {
  return {
    contributors: 0,
    soldBy: [],
    droppedBy: [],
    salvage: [],
    taughtBy: [],
    places: [],
    ...overrides,
  };
}

const listGameMaps = vi.fn(() =>
  of([{ id: 2339, name: 'Dornogal', type: 'zone' as const, hasPicture: false }]),
);

async function render(sources: ItemSources) {
  TestBed.configureTestingModule({
    imports: [ItemSourcesComponent],
    providers: [
      provideRouter([]),
      { provide: GameDataApiService, useValue: { listGameMaps } },
      { provide: RealmSelectionService, useValue: { selected: signal({ gameVersion: 'retail' }) } },
    ],
  });
  const fixture = TestBed.createComponent(ItemSourcesComponent);
  fixture.componentRef.setInput('sources', sources);
  fixture.componentRef.setInput('sectionIdPrefix', 'item');
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

const headerOf = (element: HTMLElement, label: string) =>
  [...element.querySelectorAll('th')].find(
    (th) => th.textContent?.replace(/[↑↓↕]/, '').trim() === label,
  )!;

describe('ItemSourcesComponent', () => {
  it('sorts the vendors by the clicked header', async () => {
    const element = await render(
      itemSources({
        soldBy: [
          { npcId: 1, npcName: 'Cheap', price: 100, players: 5 },
          { npcId: 2, npcName: 'Dear', price: 900, players: 1 },
        ],
      }),
    );
    const vendors = () =>
      [...element.querySelectorAll('tbody tr td:first-child')].map((cell) =>
        cell.textContent?.trim(),
      );

    expect(vendors()).toEqual(['Cheap', 'Dear']);
    expect(headerOf(element, 'Price').getAttribute('aria-sort')).toBe('ascending');
    headerOf(element, 'Players').querySelector('button')!.click();
    await TestBed.inject(ApplicationRef).whenStable();

    expect(vendors()).toEqual(['Cheap', 'Dear']);
    headerOf(element, 'Players').querySelector('button')!.click();
    await TestBed.inject(ApplicationRef).whenStable();

    expect(vendors()).toEqual(['Dear', 'Cheap']);
    expect(headerOf(element, 'Players').getAttribute('aria-sort')).toBe('ascending');
    expect(headerOf(element, 'Price').getAttribute('aria-sort')).toBe('none');
  });

  it('shows only the sections that have data, each with its basis', async () => {
    const element = await render(
      itemSources({
        contributors: 3,
        soldBy: [
          {
            npcId: 7,
            npcName: 'Grim',
            price: 125_000,
            limited: 20,
            players: 2,
            seenAt: '2026-11-28T10:00:00Z',
          },
        ],
        places: [{ kind: 'npc', refId: 7, mapId: 2339, x: 0.472, y: 0.618 }],
        droppedBy: [
          {
            sourceKind: 'kill',
            sourceId: 9,
            opened: 400,
            held: 20,
            amount: 20,
            players: 1,
            dataBuild: { scope: 'current', build: '1.60.1' },
          },
        ],
      }),
    );
    const text = element.textContent ?? '';

    expect(text).toContain('From 3 players');
    expect(text).toContain('Sold by');
    expect(text).toContain('Limited · 20');
    expect(listGameMaps).toHaveBeenCalledWith('retail', [2339], undefined);
    expect(text).toContain('Dornogal (47.2, 61.8)');
    expect(text).toContain('Last seen Nov 28, 2026');
    expect(text).toContain('Dropped by');
    expect(text).toContain('NPC #9');
    expect(text).toContain('400 kills');
    expect(text).toContain('5%');
    expect(text).toContain('Patch 1.60.1');
    expect(text).not.toContain('From salvage');
    expect(text).not.toContain('Taught by');
    expect(text).not.toContain('No one has shared');
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/profile/addon-data');
  });

  it('shows disenchanting yields with a readable source', async () => {
    const text = (
      await render(
        itemSources({
          salvage: [
            {
              action: 'disenchant',
              key: 'd:10:3:A:580',
              casts: 40,
              amount: 30,
              players: 1,
              dataBuild: { scope: 'olderOnly', build: '1.59.2' },
            },
          ],
        }),
      )
    ).textContent;

    expect(text).toContain('Disenchanted');
    expect(text).toContain('Rare armor, item level 580');
    expect(text).toContain('0.75');
    expect(text).toContain('40 casts');
    expect(text).toContain('Only from an older patch (1.59.2)');
  });

  it('links the salvaged item with its icon', async () => {
    const element = await render(
      itemSources({
        salvage: [
          {
            action: 'prospect',
            key: 'p:210930',
            inputItemId: 210930,
            inputName: 'Bismuth',
            inputQuality: 'COMMON',
            inputMediaUrl: 'https://render.example/bismuth.jpg',
            casts: 10,
            amount: 5,
            players: 1,
          },
        ],
      }),
    );

    expect(element.querySelector('app-item-link')?.textContent).toContain('Bismuth');
    expect(element.querySelector('img[alt="Bismuth icon"]')?.getAttribute('src')).toBe(
      'https://render.example/bismuth.jpg',
    );
  });

  it('invites players to contribute when nothing is known', async () => {
    const element = await render(itemSources());
    const text = element.textContent;
    const curseforge = element.querySelector('a[target="_blank"]');

    expect(text).toContain('No one has shared where this item comes from yet.');
    expect(text).toContain('Contribute your addon data');
    expect(curseforge?.getAttribute('href')).toBe(TRADEWRIGHT_CURSEFORGE_URL);
    expect(curseforge?.getAttribute('rel')).toBe('noopener noreferrer');
    expect(curseforge?.textContent).toContain('(opens in a new tab)');
    expect(text).not.toContain('Sold by');
  });
});
