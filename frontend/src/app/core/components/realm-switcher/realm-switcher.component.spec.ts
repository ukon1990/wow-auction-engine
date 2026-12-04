import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { RealmSwitcherComponent } from './realm-switcher.component';

const realm = (name: string, slug: string): Realm => ({
  region: Realm.RegionEnum.Eu,
  name,
  slug,
  gameVersion: 'retail',
  category: '',
  locale: 'en_GB',
  timezone: 'UTC',
});
const stormrage = realm('Stormrage', 'stormrage');
const draenor = realm('Draenor', 'draenor');

describe('RealmSwitcherComponent', () => {
  function render(variant: 'menu' | 'toggle') {
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const selection = TestBed.inject(RealmSelectionService);
    selection.select(draenor);
    selection.select(stormrage);
    vitest.spyOn(selection, 'switchTo').mockResolvedValue(true);
    const fixture = TestBed.createComponent(RealmSwitcherComponent);
    fixture.componentRef.setInput('variant', variant);
    fixture.detectChanges();
    return { fixture, element: fixture.nativeElement as HTMLElement, selection };
  }

  it('lists recent realms in a menu with the current one checked', () => {
    const { fixture, selection } = render('menu');
    const trigger: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    expect(trigger.getAttribute('aria-haspopup')).toBe('menu');
    expect(trigger.textContent).toContain('Stormrage-EU');

    trigger.click();
    fixture.detectChanges();
    const items = Array.from(document.querySelectorAll<HTMLElement>('[role="menuitemradio"]'));
    expect(items.map((item) => item.getAttribute('aria-checked'))).toEqual(['true', 'false']);
    expect(document.querySelector('a[href="/realms"]')?.textContent).toContain(
      'Choose another realm',
    );

    items[1].click();
    expect(selection.switchTo).toHaveBeenCalledWith(draenor);
  });

  it('keeps the drawer list collapsed until the row is tapped', () => {
    const { fixture, element, selection } = render('toggle');
    const switched = vitest.fn();
    fixture.componentInstance.switched.subscribe(switched);
    const toggle = element.querySelector('button')!;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(element.querySelector('ul')).toBeNull();

    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    Array.from(element.querySelectorAll<HTMLButtonElement>('ul button'))
      .find((button) => button.textContent?.includes('Draenor'))!
      .click();
    fixture.detectChanges();

    expect(selection.switchTo).toHaveBeenCalledWith(draenor);
    expect(switched).toHaveBeenCalled();
    expect(element.querySelector('ul')).toBeNull();
  });
});
