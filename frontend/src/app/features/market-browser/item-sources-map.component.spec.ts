import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import type { GameMap, ItemSources } from '@api/generated';
import { MapPictureComponent } from '@shared/map-picture/map-picture.component';
import { ItemSourcesMapComponent } from './item-sources-map.component';

const continent: GameMap = { id: 2274, name: 'Khaz Algar', type: 'continent', hasPicture: true };
const zone: GameMap = {
  id: 2248,
  name: 'Isle of Dorn',
  parentId: 2274,
  type: 'zone',
  hasPicture: true,
};
const cave: GameMap = {
  id: 2300,
  name: 'Earthen Cave',
  parentId: 2248,
  type: 'micro',
  hasPicture: false,
  inParent: { x0: 0.6, y0: 0.4, x1: 0.7, y1: 0.5 },
};

function sources(): ItemSources {
  return {
    contributors: 2,
    soldBy: [{ npcId: 7, npcName: 'Grim', price: 125_000, players: 2 }],
    droppedBy: [
      {
        sourceKind: 'object',
        sourceId: 5,
        sourceName: 'Bismuth deposit',
        opened: 90,
        held: 90,
        amount: 300,
        players: 2,
      },
    ],
    salvage: [],
    taughtBy: [],
    places: [
      { kind: 'object', refId: 5, mapId: 2248, x: 0.24, y: 0.31 },
      { kind: 'object', refId: 5, mapId: 2248, x: 0.3, y: 0.4 },
      { kind: 'npc', refId: 7, mapId: 2300, x: 0.5, y: 0.5 },
    ],
  };
}

async function render(maps: GameMap[] = [continent, zone, cave], data = sources()) {
  TestBed.configureTestingModule({ imports: [ItemSourcesMapComponent] });
  await TestBed.compileComponents();
  const fixture = TestBed.createComponent(ItemSourcesMapComponent);
  fixture.componentRef.setInput('sources', data);
  fixture.componentRef.setInput('gameVersion', 'retail');
  fixture.componentRef.setInput('maps', maps);
  await fixture.whenStable();
  return { fixture, element: fixture.nativeElement as HTMLElement };
}

/** The map shown; Leaflet does not run in jsdom, so its inputs stand for the pins drawn. */
function shownMap(fixture: ComponentFixture<unknown>): MapPictureComponent {
  return fixture.debugElement.query(By.directive(MapPictureComponent)).componentInstance;
}

describe('ItemSourcesMapComponent', () => {
  it('opens the map with most places and pins each place', async () => {
    const { fixture, element } = await render();
    const map = shownMap(fixture);

    expect(map.map().name).toBe('Isle of Dorn');
    const pins = map.pins().filter((pin) => pin.label.startsWith('Bismuth deposit'));
    expect(pins).toHaveLength(2);
    expect(pins[0].label).toBe('Bismuth deposit, 100%, 24.0, 31.0');
    expect(element.textContent).toContain('Places on Isle of Dorn');
    expect(element.textContent).toContain('2 places');
  });

  it('nests child maps under their zone in the picker', async () => {
    const { element } = await render();
    const options = [...element.querySelectorAll('option')].map((option) => option.textContent);

    expect(options.map((option) => option?.replace(/^[ \n]+|[ \n]+$/g, ''))).toEqual([
      'Isle of Dorn (2)',
      '\u00a0\u00a0\u00a0› Earthen Cave · cave or building (1)',
    ]);
  });

  it('marks a child map with places on the zone and opens it, listing places without a picture', async () => {
    const { fixture, element } = await render();
    const marker = [...element.querySelectorAll('button')].find((button) =>
      button.textContent?.includes('Earthen Cave · 1 place'),
    );

    marker!.click();
    await fixture.whenStable();

    expect(element.textContent).toContain('There is no picture of this map yet');
    expect(element.textContent).toContain('Places on Earthen Cave');
    expect(element.textContent).toContain('Grim');
  });

  it('switches maps from the picker', async () => {
    const { fixture, element } = await render();
    const select = element.querySelector('select')!;

    select.value = '2300';
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();

    expect(element.textContent).toContain('Places on Earthen Cave');
  });

  it('pins creatures gathered from (skinning) as mobs', async () => {
    const data = {
      ...sources(),
      droppedBy: [
        {
          sourceKind: 'gather' as const,
          sourceId: 8,
          sourceName: 'Thunderhide',
          opened: 10,
          held: 5,
          amount: 5,
          players: 1,
        },
      ],
      places: [{ kind: 'npc' as const, refId: 8, mapId: 2248, x: 0.5, y: 0.5 }],
    };
    const { fixture, element } = await render([continent, zone], data);

    expect(shownMap(fixture).pins()[0].label).toBe('Thunderhide, 50%, 50.0, 50.0');
    expect(element.textContent).toContain('Mobs 1');
  });
});
