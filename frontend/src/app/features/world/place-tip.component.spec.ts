import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';

import {
  AddonDataApiService,
  GameDataApiService,
  type WorldPlace,
  type WorldSource,
} from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { PlaceTipComponent } from './place-tip.component';
import { WorldProfessionsService } from './world-professions';

const item = (itemId: number, held: number, amount: number, value: number | null) => ({
  itemId,
  name: `Item ${itemId}`,
  held,
  amount,
  value,
});

const mystic: WorldSource = {
  kind: 'npc',
  id: 7,
  name: 'Redridge Mystic',
  players: 3,
  professions: [],
  sells: [],
  trains: [],
  places: [],
  facts: { levelMin: 20, levelMax: 21 },
  worthByProfession: {
    base: 900,
    skinning: 0,
    herbalism: 0,
    mining: 0,
    enchanting: 0,
    pickpocket: 0,
  },
  worthWithProfessions: 1_200,
  dataBuild: { scope: 'current', build: '1.60.1' },
  drops: [
    { sourceKind: 'pickpocket', opened: 4, items: [item(99, 4, 4, 10_000)] },
    {
      sourceKind: 'kill',
      opened: 10,
      items: [
        item(1, 5, 5, 100),
        item(2, 1, 2, 5_000),
        item(3, 10, 10, null),
        item(4, 2, 2, 200),
        item(5, 3, 3, 300),
        item(6, 4, 4, 400),
      ],
    },
  ],
};

function setup(getWorldNpc = vi.fn(() => of(mystic))) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: GameDataApiService, useValue: { getWorldNpc } },
      { provide: AuthService, useValue: { user: signal(null), loaded: signal(true) } },
      { provide: AddonDataApiService, useValue: {} },
      {
        provide: RealmSelectionService,
        useValue: { selected: signal({ gameVersion: 'forever', region: 'eu', slug: 'forever' }) },
      },
    ],
  });
  return getWorldNpc;
}

function render(row?: { place: WorldPlace; name: string; professions: [] }) {
  const fixture = TestBed.createComponent(PlaceTipComponent);
  fixture.componentRef.setInput('target', { kind: 'npc', refId: 7, name: 'Redridge Mystic' });
  fixture.componentRef.setInput('row', row);
  fixture.detectChanges();
  const element = fixture.nativeElement as HTMLElement;
  return { fixture, element, text: () => element.textContent!.replace(/\s+/g, ' ') };
}

describe('PlaceTipComponent', () => {
  afterEach(() => localStorage.clear());

  it('lists the top five kill drops by worth per kill, with drop chance', () => {
    setup();
    const { element, text } = render();

    const rows = [...element.querySelectorAll('tbody tr')].map((row) =>
      [...row.children].map((cell) => cell.textContent!.trim()).join(' | '),
    );
    expect(rows).toEqual([
      'Item 2 | 10% | 10s',
      'Item 6 | 40% | 1s 60c',
      'Item 5 | 30% | 90c',
      'Item 1 | 50% | 50c',
      'Item 4 | 20% | 40c',
    ]);
    expect(text()).toContain('Top drops');
    expect(text()).toContain('Value per kill 12s');
    expect(text()).toContain('Level 20–21');
    expect(text()).toContain('Patch 1.60.1');
  });

  it('adds the pickpocket and skinning loot and their worth parts when those professions apply', () => {
    setup(
      vi.fn(() =>
        of({
          ...mystic,
          professions: ['pickpocket', 'skinning'],
          facts: { skin: 'leather' },
          worthByProfession: { ...mystic.worthByProfession!, pickpocket: 300 },
          drops: [
            ...mystic.drops,
            { sourceKind: 'gather', opened: 5, items: [item(77, 5, 10, 50)] },
            { sourceKind: 'fishing', opened: 5, items: [item(88, 5, 5, 50)] },
          ],
        } satisfies WorldSource),
      ),
    );
    const { element, text } = render();

    const captions = [...element.querySelectorAll('caption')].map((caption) =>
      caption.textContent!.trim(),
    );
    expect(captions).toEqual(['Top drops', 'Pickpocket', 'Skinning']);
    const lastHead = [...element.querySelectorAll('thead')].at(-1)!.textContent!;
    expect(lastHead).toContain('Per gather');
    expect(element.querySelectorAll('thead')[1].textContent).toContain('Per pickpocket');
    expect(text()).toContain('Item 99');
    expect(text()).toContain('Item 77');
    expect(text()).not.toContain('Item 88');
    expect(text()).toContain('Base 9s');
    expect(text()).toContain('+ Pickpocket 3s');
  });

  it('leads with the list row when given and shows a loading line until the drops arrive', () => {
    const response = new Subject<WorldSource>();
    setup(vi.fn(() => response));
    const place = { kind: 'npc', refId: 7, role: 'mob', x: 0.5, y: 0.5, players: 2 } as WorldPlace;
    const { fixture, element, text } = render({ place, name: 'Redridge Mystic', professions: [] });

    expect(element.querySelector('app-place-summary')).not.toBeNull();
    expect(text()).toContain('seen by 2 players');
    expect(text()).toContain('Loading drops…');

    response.next(mystic);
    fixture.detectChanges();
    expect(text()).not.toContain('Loading drops…');
    expect(element.querySelectorAll('tbody tr')).toHaveLength(5);
    expect(text()).not.toContain('Value per kill');
  });

  it('fetches a source once per house and professions, and again when they change', () => {
    const getWorldNpc = setup();
    render();
    render();
    expect(getWorldNpc).toHaveBeenCalledTimes(1);
    expect(getWorldNpc).toHaveBeenCalledWith('forever', 7, undefined, 'eu', 'forever', undefined);

    TestBed.inject(WorldProfessionsService).set(['skinning']);
    render();
    expect(getWorldNpc).toHaveBeenCalledTimes(2);
    expect(getWorldNpc).toHaveBeenLastCalledWith('forever', 7, undefined, 'eu', 'forever', [
      'skinning',
    ]);
  });

  it('hides the drops when the source failed to load', () => {
    setup(vi.fn(() => throwError(() => new Error('down'))));
    const { element, text } = render();

    expect(text()).not.toContain('Loading');
    expect(element.querySelector('table')).toBeNull();
    expect(text()).toContain('Redridge Mystic');
  });
});
