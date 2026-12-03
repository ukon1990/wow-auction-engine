import { TestBed } from '@angular/core/testing';

import type { NpcFacts } from '@api/generated';
import { NpcFactsComponent } from './npc-facts.component';

function render(facts: NpcFacts | null) {
  const fixture = TestBed.createComponent(NpcFactsComponent);
  fixture.componentRef.setInput('facts', facts);
  fixture.detectChanges();
  const element = fixture.nativeElement as HTMLElement;
  const parts = Array.from(element.querySelectorAll('p > span'), (part) =>
    part.textContent!.replace(/\s+/g, ' ').trim(),
  );
  return { element, parts };
}

describe('NpcFactsComponent', () => {
  it('shows every known fact, with the reactions coloured', () => {
    const { element, parts } = render({
      title: 'Den Mother',
      levelMin: 10,
      levelMax: 12,
      classification: 'rareElite',
      creatureTypeId: 1,
      family: 'Wolf',
      race: 'Tauren',
      skin: 'leather',
      reactionAlliance: 'hostile',
      reactionHorde: 'friendly',
    });

    expect(element.querySelector('p')?.textContent).toBe('<Den Mother>');
    expect(parts).toEqual([
      'Level 10–12',
      'Rare elite',
      'Beast (Wolf)',
      'Tauren',
      'Skinnable',
      'Alliance: hostile',
      'Horde: friendly',
    ]);
    const [alliance, horde] = element.querySelectorAll('.rounded-full');
    expect(alliance.className).toContain('text-error');
    expect(horde.className).toContain('text-green-300');
  });

  it('hides missing facts and shows ?? for a boss level', () => {
    const { element, parts } = render({ levelMin: -1, creatureType: 'Bestie' });

    expect(parts).toEqual(['Level ??', 'Bestie']);
    expect(element.querySelector('.rounded-full')).toBeNull();
  });

  it('shows nothing without facts', () => {
    expect(render(null).element.textContent?.trim()).toBe('');
  });
});
