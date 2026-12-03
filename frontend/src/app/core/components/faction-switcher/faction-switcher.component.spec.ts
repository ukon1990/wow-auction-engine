import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { FactionSwitcherComponent } from './faction-switcher.component';

const hordeHouse: Realm = {
  region: Realm.RegionEnum.Eu,
  name: 'Normal – Horde',
  slug: 'forever-normal-horde',
  gameVersion: 'forever',
  ruleset: 'normal',
  faction: 'horde',
  category: '',
  locale: 'en_GB',
  timezone: 'UTC',
};

describe('FactionSwitcherComponent', () => {
  function render(realm: Realm, variant: 'menu' | 'toggle'): HTMLElement {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const selection = TestBed.inject(RealmSelectionService);
    selection.select(realm);
    vitest.spyOn(selection, 'switchFaction').mockResolvedValue(true);
    const fixture = TestBed.createComponent(FactionSwitcherComponent);
    fixture.componentRef.setInput('variant', variant);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('shows the current faction as a menu trigger in the realm line', () => {
    const element = render(hordeHouse, 'menu');

    const trigger = element.querySelector('button')!;
    expect(trigger.textContent).toContain('Horde');
    expect(trigger.getAttribute('aria-label')).toBe('Faction: Horde. Switch faction');
  });

  it('switches the house from the drawer buttons', () => {
    const element = render(hordeHouse, 'toggle');

    Array.from<HTMLButtonElement>(element.querySelectorAll('button'))
      .find((button) => button.textContent?.trim() === 'Blackwater')!
      .click();

    expect(TestBed.inject(RealmSelectionService).switchFaction).toHaveBeenCalledWith('blackwater');
  });

  it('renders nothing for a retail realm', () => {
    const element = render(
      { ...hordeHouse, slug: 'stormrage', gameVersion: 'retail', faction: undefined },
      'menu',
    );

    expect(element.querySelector('button')).toBeNull();
  });
});
