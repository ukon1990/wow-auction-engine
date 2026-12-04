import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { type Observable, of, throwError } from 'rxjs';

import {
  AddonDataApiService,
  GameDataApiService,
  type WorldDungeon,
  type WorldDungeons,
} from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { WorldDungeonsComponent } from './world-dungeons.component';

const dungeon = (overrides: Partial<WorldDungeon>): WorldDungeon => ({
  instanceId: 1,
  runs: 5,
  players: 1,
  mobsPerRun: 30,
  ...overrides,
});

async function render(answer: Observable<WorldDungeons>) {
  const listWorldDungeons = vi.fn(() => answer);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'world', component: WorldDungeonsComponent }]),
      { provide: GameDataApiService, useValue: { listWorldDungeons } },
      { provide: AuthService, useValue: { user: signal(null), loaded: signal(true) } },
      { provide: AddonDataApiService, useValue: {} },
      {
        provide: RealmSelectionService,
        useValue: { selected: signal({ gameVersion: 'retail', region: 'eu', slug: 'silvermoon' }) },
      },
    ],
  });
  const harness = await RouterTestingHarness.create('/world');
  await harness.fixture.whenStable();
  const element = harness.routeNativeElement as HTMLElement;
  const names = () => [...element.querySelectorAll('tbody a')].map((link) => link.textContent);
  return { listWorldDungeons, harness, element, names };
}

describe('WorldDungeonsComponent', () => {
  afterEach(() => localStorage.clear());

  it('lists dungeons most valuable per run first with their facts, sorts and searches by name', async () => {
    const { listWorldDungeons, harness, element, names } = await render(
      of({
        professions: ['skinning'],
        dungeons: [
          dungeon({
            instanceId: 1209,
            name: 'The Rookery',
            runs: 12,
            players: 3,
            mobsPerRun: 41.25,
            levelMin: 78,
            levelMax: 80,
            valuePerRun: 52_000,
            worthByProfession: {
              base: 50_000,
              skinning: 2000,
              herbalism: 0,
              mining: 0,
              enchanting: 0,
              pickpocket: 0,
            },
            dataBuild: { scope: 'current', build: '11.0.5' },
          }),
          dungeon({ instanceId: 1210, valuePerRun: 90_000 }),
          dungeon({ instanceId: 1211, name: 'Ara-Kara', runs: 40 }),
        ],
      }),
    );
    const text = element.textContent!.replace(/\s+/g, ' ');

    expect(listWorldDungeons).toHaveBeenCalledWith(
      'retail',
      undefined,
      'eu',
      'silvermoon',
      undefined,
    );
    expect(names()).toEqual(['Instance #1210', 'The Rookery', 'Ara-Kara']);
    expect(text).toContain('3 players');
    expect(text).toContain('41.3 mobs per run');
    expect(text).toContain('Level 78–80');
    expect(text).toContain('Patch 11.0.5');
    expect(text).toContain('Base 5g');
    expect(text).toContain('+ Skinning 20s');
    expect(element.querySelector('tbody a')?.getAttribute('href')).toBe('/world/dungeon/1210');

    element.querySelector<HTMLButtonElement>('th[appSortHeader="runs"] button')!.click();
    await harness.fixture.whenStable();
    expect(names()).toEqual(['Ara-Kara', 'The Rookery', 'Instance #1210']);

    const search = element.querySelector<HTMLInputElement>('input[type="search"]')!;
    search.value = 'rook';
    search.dispatchEvent(new Event('input'));
    await harness.fixture.whenStable();
    expect(names()).toEqual(['The Rookery']);
  });

  it('says when no one shared runs yet, and when loading failed', async () => {
    const empty = await render(of({ professions: [], dungeons: [] }));
    expect(empty.element.textContent).toContain('No one has shared dungeon runs');
    TestBed.resetTestingModule();

    const failed = await render(throwError(() => new Error('down')));
    expect(failed.element.querySelector('[role="alert"]')?.textContent).toContain(
      'Dungeons could not be loaded',
    );
  });
});
