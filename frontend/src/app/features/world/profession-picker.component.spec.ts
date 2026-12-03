import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { AddonDataApiService, type WorldProfession } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { ProfessionPickerComponent } from './profession-picker.component';
import { WorldProfessionsService } from './world-professions';

function render(signedIn: object | null, applied: WorldProfession[] = ['skinning']) {
  const user = signal(signedIn);
  const api = {
    getAddonSettings: vi.fn(() => of({ preferOwnSaleRates: true })),
    putAddonSettings: vi.fn(() => of({ preferOwnSaleRates: true })),
  };
  TestBed.configureTestingModule({
    providers: [
      { provide: AuthService, useValue: { user, loaded: signal(true) } },
      { provide: AddonDataApiService, useValue: api },
    ],
  });
  const fixture = TestBed.createComponent(ProfessionPickerComponent);
  fixture.componentRef.setInput('applied', applied);
  fixture.detectChanges();
  const element = fixture.nativeElement as HTMLElement;
  const button = (label: string) =>
    [...element.querySelectorAll('button')].find((each) => each.textContent?.includes(label))!;
  const click = (label: string) => {
    button(label).click();
    fixture.detectChanges();
  };
  return { api, user, element, button, click, service: TestBed.inject(WorldProfessionsService) };
}

describe('ProfessionPickerComponent', () => {
  afterEach(() => {
    localStorage.clear();
    vi.useRealTimers();
  });

  it('starts from the applied professions as a labelled group of toggles', () => {
    const { element, button, service } = render(null);

    expect(element.querySelector('[role="group"]')?.getAttribute('aria-labelledby')).toBe(
      'profession-picker-label',
    );
    expect(button('Skinning').getAttribute('aria-pressed')).toBe('true');
    expect(button('Pickpocket').getAttribute('aria-pressed')).toBe('false');
    expect(service.request()).toEqual({ professions: undefined });
  });

  it('asks for the picked professions and keeps them in this browser when anonymous', () => {
    const { api, button, click, service } = render(null);

    click('Pickpocket');
    click('Skinning');

    expect(button('Pickpocket').getAttribute('aria-pressed')).toBe('true');
    expect(service.request()).toEqual({ professions: ['pickpocket'] });
    expect(JSON.parse(localStorage.getItem('tw.world.professions')!)).toEqual(['pickpocket']);
    expect(api.putAddonSettings).not.toHaveBeenCalled();
  });

  it('remembers an anonymous choice from this browser', () => {
    localStorage.setItem('tw.world.professions', '["mining","bogus","herbalism"]');
    const { button, service } = render(null);

    expect(service.request()).toEqual({ professions: ['herbalism', 'mining'] });
    expect(button('Mining').getAttribute('aria-pressed')).toBe('true');
    expect(button('Skinning').getAttribute('aria-pressed')).toBe('false');
  });

  it('saves the choice to the profile once toggling stops when signed in', () => {
    vi.useFakeTimers();
    const { api, click, service } = render({ email: 'a@b.c', roles: [] });

    click('Mining');
    click('Enchanting');
    vi.advanceTimersByTime(1000);

    expect(service.request()).toEqual({ professions: ['skinning', 'mining', 'enchanting'] });
    expect(api.putAddonSettings).toHaveBeenCalledTimes(1);
    expect(api.putAddonSettings).toHaveBeenCalledWith({
      preferOwnSaleRates: true,
      worldProfessions: ['skinning', 'mining', 'enchanting'],
    });
    expect(localStorage.getItem('tw.world.professions')).toBeNull();
  });

  it('starts again from the account or this browser when the signed-in user changes', () => {
    localStorage.setItem('tw.world.professions', '["mining"]');
    const { click, service, user } = render(null);

    click('Herbalism');
    expect(service.request()).toEqual({ professions: ['herbalism', 'mining'] });

    user.set({ email: 'a@b.c', roles: [] });
    expect(service.request()).toEqual({ professions: undefined });

    click('Pickpocket');
    user.set(null);
    expect(service.request()).toEqual({ professions: ['herbalism', 'mining'] });
  });
});
