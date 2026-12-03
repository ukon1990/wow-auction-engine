import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import type { WorldPlace, WorldProfession } from '@api/generated';
import { PlaceSummaryComponent } from './place-summary.component';

const mob = {
  kind: 'npc',
  role: 'mob',
  refId: 7,
  x: 0.847,
  y: 0.388,
  kills: 9,
  itemsDropped: 3,
  portraitUrl: 'https://s3/npc/7.jpg',
  worth: { total: 400, auction: 300, vendor: 100, coin: 0 },
} as WorldPlace;

function render(
  place: WorldPlace,
  link?: (string | number)[],
  professions: WorldProfession[] = [],
) {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(PlaceSummaryComponent);
  fixture.componentRef.setInput('place', place);
  fixture.componentRef.setInput('name', 'Redridge Mystic');
  fixture.componentRef.setInput('link', link);
  fixture.componentRef.setInput('professions', professions);
  fixture.detectChanges();
  const element = fixture.nativeElement as HTMLElement;
  return { element, text: element.textContent!.replace(/\s+/g, ' ') };
}

describe('PlaceSummaryComponent', () => {
  it('shows portrait, name, worth with its split and mix bar, and the quiet line', () => {
    const { element, text } = render(mob);

    expect(element.querySelector('img')?.getAttribute('src')).toBe('https://s3/npc/7.jpg');
    expect(text).toContain('Redridge Mystic');
    expect(element.querySelector('ee-currency-amount')).not.toBeNull();
    expect(text).toContain('AH 3s');
    expect(text).toContain('Vendor 1s');
    expect(text).not.toContain('Coin');
    expect(text).toContain('Mob · 9 kills · 3 items · 84.7, 38.8');
    expect(element.querySelectorAll('[aria-hidden="true"] > span')).toHaveLength(4);
    expect(text).not.toContain('Base');
    expect(element.querySelector('a')).toBeNull();
  });

  it('shows the worth with the applied professions first, the base small and the parts that add anything', () => {
    const { element, text } = render(
      {
        ...mob,
        worthByProfession: {
          base: 400,
          skinning: 210,
          herbalism: 0,
          mining: 0,
          enchanting: 105,
          pickpocket: 50,
        },
        worthWithProfessions: 715,
      },
      undefined,
      ['skinning', 'mining', 'enchanting'],
    );

    expect(text).toContain('Redridge Mystic715Base 4s');
    expect(text).toContain('Base 4s');
    expect(text).toContain('+ Skinning 2s 10c');
    expect(text).toContain('+ Disenchant 1s 5c');
    expect(text).not.toContain('Mining');
    expect(text).not.toContain('Pickpocket');
    const bar = element.querySelectorAll<HTMLElement>('[aria-hidden="true"] > span');
    expect(bar[3].style.width).toBe(`${(100 * 315) / 715}%`);
  });

  it('links the name when given a page, and shows what a vendor sells', () => {
    const { element, text } = render(
      { ...mob, role: 'vendor', worth: undefined, portraitUrl: undefined, itemsSold: 14 },
      ['/world/npc', 7],
    );

    expect(element.querySelector('a')?.getAttribute('href')).toBe('/world/npc/7');
    expect(text).toContain('Sells 14 items');
    expect(text).toContain('Vendor · 84.7, 38.8');
    expect(element.querySelector('img, ee-currency-amount')).toBeNull();
  });
});
