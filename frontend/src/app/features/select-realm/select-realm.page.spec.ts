import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { Realm, RealmApiService } from '@api/generated';
import { RealmSelectionService } from '../../core/services/realm-selection.service';
import { SelectRealmPage } from './select-realm.page';

const realmsFixture: readonly Realm[] = [
  {
    region: Realm.RegionEnum.Eu,
    name: 'Stormrage',
    slug: 'stormrage',
    category: 'PvP',
    gameVersion: 'retail',
    locale: 'en_GB',
    timezone: 'Europe/Paris',
  },
  {
    region: Realm.RegionEnum.Eu,
    name: 'Aerie Peak',
    slug: 'aerie-peak',
    category: 'PvE',
    gameVersion: 'retail',
    locale: 'en_GB',
    timezone: 'Europe/Paris',
  },
  {
    region: Realm.RegionEnum.Us,
    name: 'Illidan',
    slug: 'illidan',
    category: 'PvE',
    gameVersion: 'retail',
    locale: 'en_US',
    timezone: 'America/Chicago',
  },
  ...(['blackwater', 'horde'] as const).map((faction): Realm => ({
    region: Realm.RegionEnum.Eu,
    name: `Forever ${faction}`,
    slug: `forever-normal-${faction}`,
    gameVersion: 'forever',
    ruleset: 'normal',
    faction,
    category: '',
    locale: 'en_GB',
    timezone: '',
  })),
];

const PICKER_LINKS = 'ul[aria-label="Available realms"] li a';

describe('SelectRealmPage', () => {
  let fixture: ComponentFixture<SelectRealmPage>;
  let component: SelectRealmPage;
  let realmApi: {
    listRealms: ReturnType<typeof vitest.fn>;
    getRealm: ReturnType<typeof vitest.fn>;
  };

  beforeEach(async () => {
    realmApi = {
      listRealms: vitest.fn().mockReturnValue(of(realmsFixture)),
      getRealm: vitest.fn().mockReturnValue(
        of({
          realm: realmsFixture[0],
          auctionHouse: { connectedRealmId: 1 },
          commodity: { connectedRealmId: -2 },
        }),
      ),
    };

    localStorage.clear();

    await TestBed.configureTestingModule({
      imports: [SelectRealmPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: RealmApiService, useValue: realmApi },
      ],
    }).compileComponents();

    await TestBed.inject(RealmSelectionService).ensureCatalogLoaded();
    fixture = TestBed.createComponent(SelectRealmPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  });

  it('names each realm link by realm and region', () => {
    const links: HTMLAnchorElement[] = Array.from(
      fixture.nativeElement.querySelectorAll(PICKER_LINKS),
    );

    expect(links.map((link) => link.getAttribute('aria-label'))).toContain('Stormrage, EU');
  });

  it('renders all realms after the API resolves', () => {
    const links = fixture.nativeElement.querySelectorAll(PICKER_LINKS);
    expect(links.length).toBe(3);
    expect(links[0].getAttribute('href')).toContain('/eu/stormrage');
  });

  it('filters realms by name, slug, or region (case-insensitive)', async () => {
    component['onQueryChanged']('storm');
    fixture.detectChanges();
    let links = fixture.nativeElement.querySelectorAll(PICKER_LINKS);
    expect(links.length).toBe(1);
    expect(links[0].textContent).toContain('Stormrage');

    component['onQueryChanged']('US');
    fixture.detectChanges();
    links = fixture.nativeElement.querySelectorAll(PICKER_LINKS);
    expect(links.length).toBe(1);
    expect(links[0].textContent).toContain('Illidan');
  });

  it('lists one Forever house per ruleset for the chosen faction', () => {
    clickButton('Forever');
    expect(realmLinkLabels()).toEqual([]);

    clickButton('Horde');
    expect(realmLinkLabels()).toEqual(['Normal · Horde, EU']);

    clickButton('Blackwater');
    expect(realmLinkLabels()).toEqual(['Normal · Blackwater, EU']);
    expect(fixture.nativeElement.querySelector(PICKER_LINKS).textContent).toContain(
      'Neutral, cross-faction',
    );
    expect(fixture.nativeElement.textContent).toContain('Blackwater is neutral');
    expect(localStorage.getItem('wae.preferredFaction')).toBe('blackwater');
  });

  it('defaults the game version and faction to the selected realm', () => {
    TestBed.inject(RealmSelectionService).select(realmsFixture[4]);
    fixture.detectChanges();

    expect(realmLinkLabels()).toEqual(['Normal · Horde, EU']);
  });

  function clickButton(text: string): void {
    Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('button'))
      .find((button) => button.textContent?.trim() === text)!
      .click();
    fixture.detectChanges();
  }

  function realmLinkLabels(): (string | null)[] {
    return Array.from<HTMLAnchorElement>(fixture.nativeElement.querySelectorAll(PICKER_LINKS)).map(
      (link) => link.getAttribute('aria-label'),
    );
  }

  it('persists the selection when a realm link is activated', () => {
    component['rememberSelection'](realmsFixture[0]);

    expect(localStorage.getItem('wae.selectedRealm')).toBe(
      JSON.stringify({ region: 'eu', slug: 'stormrage' }),
    );
  });

  it('lists recent realms, highlights the current one and removes them', () => {
    const selection = TestBed.inject(RealmSelectionService);
    expect(fixture.nativeElement.textContent).not.toContain('Recent realms');

    selection.select(realmsFixture[2]);
    selection.select(realmsFixture[0]);
    fixture.detectChanges();

    const section: HTMLElement = fixture.nativeElement.querySelector('section');
    expect(fixture.nativeElement.querySelector('h1').textContent).toContain('Welcome back');
    const cards = Array.from<HTMLAnchorElement>(section.querySelectorAll('li a'));
    expect(cards.map((card) => card.textContent?.replace(/\s+/g, ''))).toEqual([
      'StormrageEU',
      'IllidanUS',
    ]);
    expect(cards[0].getAttribute('aria-current')).toBe('true');

    section
      .querySelector<HTMLButtonElement>('[aria-label="Remove Illidan from recent realms"]')!
      .click();
    fixture.detectChanges();
    expect(selection.recent().map((realm) => realm.slug)).toEqual(['stormrage']);

    clickButton('Clear list');
    expect(selection.recent()).toEqual([]);
    expect(fixture.nativeElement.querySelector('section')).toBeNull();
  });
});
