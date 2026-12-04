import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { type Observable, of, throwError } from 'rxjs';

import { AddonDataApiService, GameDataApiService, type WorldDungeonDetail } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { WorldDungeonPage } from './world-dungeon.page';

const detail: WorldDungeonDetail = {
  dungeon: {
    instanceId: 1209,
    name: 'The Rookery',
    runs: 6,
    players: 2,
    mobsPerRun: 41,
    levelMin: 80,
    levelMax: 80,
    valuePerRun: 52_000,
  },
  professions: [],
  mobs: [
    {
      npcId: 7,
      name: 'Cursed Rooktender',
      observedPerRun: 12,
      lootedPerRun: 11.5,
      kills: 69,
      valuePerKill: 400,
      valuePerRun: 4600,
    },
    {
      npcId: 8,
      observedPerRun: 1,
      lootedPerRun: 1,
      kills: 6,
      valuePerKill: 40_000,
      valuePerRun: 40_000,
    },
    { npcId: 9, observedPerRun: 2, lootedPerRun: 0, kills: 0 },
  ],
  drops: [
    { itemId: 2589, sourceKind: 'kill', name: 'Linen Cloth', perRun: 3.25, valuePerRun: 900 },
    { itemId: 2318, sourceKind: 'gather', name: 'Light Leather', perRun: 2, valuePerRun: 1200 },
  ],
};

async function render(answer: Observable<WorldDungeonDetail>, instanceId = '1209') {
  const getWorldDungeon = vi.fn(() => answer);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'eu/silvermoon/world/dungeon/:instanceId', component: WorldDungeonPage },
      ]),
      { provide: GameDataApiService, useValue: { getWorldDungeon } },
      { provide: AuthService, useValue: { user: signal(null), loaded: signal(true) } },
      { provide: AddonDataApiService, useValue: {} },
      {
        provide: RealmSelectionService,
        useValue: { selected: signal({ gameVersion: 'retail', region: 'eu', slug: 'silvermoon' }) },
      },
    ],
  });
  const harness = await RouterTestingHarness.create(`/eu/silvermoon/world/dungeon/${instanceId}`);
  await harness.fixture.whenStable();
  return { getWorldDungeon, harness, element: harness.routeNativeElement as HTMLElement };
}

describe('WorldDungeonPage', () => {
  afterEach(() => localStorage.clear());

  it('shows the dungeon, its mobs most valuable per run first and its drops per run', async () => {
    const { getWorldDungeon, harness, element } = await render(of(detail));
    const text = element.textContent!.replace(/\s+/g, ' ');
    const firstCells = (table: number) =>
      [...element.querySelectorAll('table')[table]!.querySelectorAll('tbody tr')].map((row) =>
        row.querySelector('td')?.textContent?.trim(),
      );

    expect(getWorldDungeon).toHaveBeenCalledWith(
      'retail',
      1209,
      undefined,
      'eu',
      'silvermoon',
      undefined,
    );
    expect(text).toContain('6 runs');
    expect(text).toContain('From 2 players');
    expect(text).toContain('Level 80');
    expect(text).toContain('applied to every mob observed per run');
    expect(text).toContain('Observed per run');
    expect(firstCells(0)).toEqual(['NPC #8', 'Cursed Rooktender', 'NPC #9']);
    expect(element.querySelector('tbody a')?.getAttribute('href')).toBe(
      '/eu/silvermoon/world/npc/8',
    );
    expect(text).toContain('—');
    expect(firstCells(1)).toEqual(['Light Leather', 'Linen Cloth']);
    expect(text).toContain('Gather');
    expect(text).toContain('3.25');

    element.querySelector<HTMLButtonElement>('th[appSortHeader="observed"] button')!.click();
    await harness.fixture.whenStable();
    expect(firstCells(0)).toEqual(['Cursed Rooktender', 'NPC #9', 'NPC #8']);
    expect(element.querySelector('a[href="/eu/silvermoon/world?list=dungeons"]')).not.toBeNull();
  });

  it('says when no one ran the dungeon yet, and when loading failed', async () => {
    const missing = await render(throwError(() => new HttpErrorResponse({ status: 404 })));
    expect(missing.element.textContent).toContain('No one has shared runs of this dungeon yet.');
    TestBed.resetTestingModule();

    const failed = await render(throwError(() => new HttpErrorResponse({ status: 500 })));
    expect(failed.element.querySelector('[role="alert"]')?.textContent).toContain(
      'could not be loaded',
    );
  });

  it('says so for an id that is not a dungeon, without asking', async () => {
    for (const instanceId of ['abc', '0', '-3', '1.5']) {
      const { getWorldDungeon, element } = await render(of(detail), instanceId);
      expect(getWorldDungeon).not.toHaveBeenCalled();
      expect(element.textContent).toContain('No one has shared runs of this dungeon yet.');
      TestBed.resetTestingModule();
    }
  });
});
