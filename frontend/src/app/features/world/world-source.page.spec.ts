import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { type Observable, of, throwError } from 'rxjs';

import { AddonDataApiService, GameDataApiService, type WorldSource } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { TRADEWRIGHT_CURSEFORGE_URL } from '@shared/curseforge-link/curseforge-link.component';
import { WorldSourcePage } from './world-source.page';

function source(overrides: Partial<WorldSource> = {}): WorldSource {
  return {
    kind: 'npc',
    id: 7,
    name: 'Redridge Mystic',
    players: 3,
    professions: [],
    drops: [],
    sells: [],
    trains: [],
    places: [],
    ...overrides,
  };
}

async function render(answer: Observable<WorldSource>) {
  const api = {
    getWorldNpc: vi.fn(() => answer),
    getWorldObject: vi.fn(() => answer),
    listGameMaps: vi.fn(() =>
      of([{ id: 49, name: 'Redridge', type: 'zone' as const, hasPicture: false }]),
    ),
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'world/npc/:id', component: WorldSourcePage, data: { kind: 'npc' } }]),
      { provide: GameDataApiService, useValue: api },
      { provide: AuthService, useValue: { user: signal(null), loaded: signal(true) } },
      { provide: AddonDataApiService, useValue: {} },
      {
        provide: RealmSelectionService,
        useValue: { selected: signal({ gameVersion: 'retail', region: 'eu', slug: 'silvermoon' }) },
      },
    ],
  });
  const harness = await RouterTestingHarness.create('/world/npc/7');
  await harness.fixture.whenStable();
  return { api, harness, element: harness.routeNativeElement as HTMLElement };
}

describe('WorldSourcePage', () => {
  it('shows a table per way of looting, with gathering apart from kills, and the server values', async () => {
    const { api, element } = await render(
      of(
        source({
          drops: [
            {
              sourceKind: 'kill',
              opened: 400,
              coin: 92_400,
              dataBuild: { scope: 'olderOnly', build: '1.59.2' },
              valuePerLoot: { coin: 231, vendor: 50, auction: 10_123, total: 10_404 },
              items: [
                {
                  itemId: 4306,
                  name: 'Silk Cloth',
                  held: 150,
                  amount: 255,
                  unitPrice: 1420,
                  value: 1349,
                  valueKind: 'auction',
                },
              ],
            },
            {
              sourceKind: 'gather',
              opened: 20,
              items: [{ itemId: 2318, name: 'Light Leather', held: 20, amount: 30 }],
            },
          ],
          dataBuild: { scope: 'current', build: '1.60.1' },
          places: [
            { mapId: 49, x: 0.16, y: 0.73 },
            { mapId: 9999, x: 0.5, y: 0.25 },
          ],
        }),
      ),
    );
    const headings = [...element.querySelectorAll('h2')].map((heading) =>
      heading.textContent?.trim(),
    );
    const text = element.textContent ?? '';

    expect(api.getWorldNpc).toHaveBeenCalledWith(
      'retail',
      7,
      undefined,
      'eu',
      'silvermoon',
      undefined,
    );
    expect(headings).toEqual(['Drops', 'Skinning and gathering', 'Where']);
    expect(text).toContain('400 kills');
    expect(text).toContain('Patch 1.60.1');
    expect(text).toContain('Only from an older patch (1.59.2)');
    expect(text).toContain('Value per kill 1g 4s 4c');
    expect(text).toContain('(coin 2s 31c · vendor 50c · auction 1g 1s 23c)');
    expect(text).toContain('37.5%');
    expect(text).toContain('AH');
    expect(text).toContain('20 loots');
    expect(text).toContain('Mob · Redridge');
    expect(text).not.toContain('Sells');
    expect(text).toContain('Map 9999 (50.0, 25.0)');
    expect(element.querySelector('a[href*="wowhead.com/npc=7"]')).not.toBeNull();
  });

  it('shows the worth with the applied professions and their parts', async () => {
    const { element } = await render(
      of(
        source({
          professions: ['skinning', 'enchanting'],
          worthByProfession: {
            base: 10_000,
            skinning: 210,
            herbalism: 0,
            mining: 0,
            enchanting: 0,
            pickpocket: 500,
          },
          worthWithProfessions: 10_210,
        }),
      ),
    );
    const text = element.textContent!.replace(/\s+/g, ' ');

    expect(text).toContain('With your professions');
    expect(text).toContain('Base 1g');
    expect(text).toContain('+ Skinning 2s 10c');
    expect(text).not.toContain('Disenchant');
    expect(text).not.toContain('+ Pickpocket');
    expect(element.querySelector('[role="group"] [aria-pressed="true"]')?.textContent).toContain(
      'Skinning',
    );
  });

  it('shows wares and training for a vendor trainer', async () => {
    const { element } = await render(
      of(
        source({
          sells: [
            {
              itemId: 1,
              name: 'Dye',
              quality: 'UNCOMMON',
              mediaUrl: 'https://render.example/dye.jpg',
              price: 75_000,
              unitPrice: 81_000,
            },
          ],
          trains: [{ service: 'Journeyman Mining', kind: 'rank', skillRequired: 50, cost: 500 }],
        }),
      ),
    );
    const text = element.textContent ?? '';

    expect(text).toContain('Vendor');
    expect(text).toContain('Unlimited');
    expect(text).toContain('Journeyman Mining');
    expect(element.querySelector('img[alt="Dye icon"]')?.getAttribute('src')).toBe(
      'https://render.example/dye.jpg',
    );
    expect(text).not.toContain('No one has shared');
  });

  it('sorts a drops table by the clicked header', async () => {
    const { harness, element } = await render(
      of(
        source({
          drops: [
            {
              sourceKind: 'kill',
              opened: 100,
              items: [
                { itemId: 1, name: 'Silk Cloth', held: 50, amount: 60, value: 100 },
                { itemId: 2, name: 'Bolt', held: 10, amount: 10, value: 900 },
              ],
            },
          ],
        }),
      ),
    );
    const names = () =>
      [...element.querySelectorAll('tbody tr td:first-child')].map((cell) =>
        cell.textContent?.trim(),
      );
    const chance = [...element.querySelectorAll('th')].find((th) =>
      th.textContent?.includes('Drop chance'),
    )!;

    expect(names()).toEqual(['Bolt', 'Silk Cloth']);
    chance.querySelector('button')!.click();
    await harness.fixture.whenStable();

    expect(names()).toEqual(['Silk Cloth', 'Bolt']);
    expect(chance.getAttribute('aria-sort')).toBe('descending');
  });

  it('invites contributions when nothing is known', async () => {
    const { element } = await render(throwError(() => ({ status: 404 })));

    expect(element.textContent).toContain('No one has shared what this does yet.');
    expect(element.querySelector('a[href*="curseforge"]')?.getAttribute('href')).toBe(
      TRADEWRIGHT_CURSEFORGE_URL,
    );
  });

  it('says the page failed to load on other errors', async () => {
    const { element } = await render(throwError(() => ({ status: 500 })));

    expect(element.querySelector('[role="alert"]')?.textContent).toContain(
      'This page could not be loaded.',
    );
    expect(element.textContent).not.toContain('No one has shared');
  });

  it('links the dungeons the NPC was seen in', async () => {
    const { element } = await render(
      of(source({ dungeons: [{ instanceId: 1209, name: 'The Rookery' }, { instanceId: 1210 }] })),
    );
    const links = [...element.querySelectorAll('nav[aria-labelledby="seen-in-title"] a')];

    expect(links.map((link) => link.textContent)).toEqual(['The Rookery', 'Instance #1210']);
    expect(links[0]!.getAttribute('href')).toBe('/world/dungeon/1209');
  });
});
