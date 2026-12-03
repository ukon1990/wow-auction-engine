import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AuctionMarketFactionPrice, AuctionMarketItemDetailResponse, Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { FactionComparisonComponent } from './faction-comparison.component';

function price(overrides: Partial<AuctionMarketFactionPrice>): AuctionMarketFactionPrice {
  return {
    faction: 'alliance',
    realmSlug: 'forever-normal-alliance',
    selected: false,
    price: null,
    quantity: null,
    ...overrides,
  };
}

function detail(factionComparison: AuctionMarketFactionPrice[]): AuctionMarketItemDetailResponse {
  return {
    item: { id: 12360, name: 'Arcanite Bar' },
    listingKey: { bonusKey: '', modifierKey: '', petSpeciesId: 0 },
    factionComparison,
  } as unknown as AuctionMarketItemDetailResponse;
}

describe('FactionComparisonComponent', () => {
  function render(prices: AuctionMarketFactionPrice[]): HTMLElement {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    TestBed.inject(RealmSelectionService).select({
      region: Realm.RegionEnum.Eu,
      name: 'Normal – Horde',
      slug: 'forever-normal-horde',
      gameVersion: 'forever',
      ruleset: 'normal',
      faction: 'horde',
      category: '',
      locale: 'en_GB',
      timezone: 'UTC',
    });
    const fixture = TestBed.createComponent(FactionComparisonComponent);
    fixture.componentRef.setInput('detail', detail(prices));
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('compares every house against the selected one and links to the others', () => {
    const element = render([
      price({ faction: 'alliance', price: 300_000, quantity: 12, priceChangePercent: -4 }),
      price({
        faction: 'horde',
        realmSlug: 'forever-normal-horde',
        selected: true,
        price: 420_000,
      }),
      price({ faction: 'blackwater', realmSlug: 'forever-normal-blackwater' }),
    ]);
    const rows = Array.from(element.querySelectorAll('tbody tr')).map(
      (row) => row.textContent ?? '',
    );

    expect(rows[0]).toContain('Alliance');
    expect(rows[0]).toContain('cheapest');
    expect(rows[0]).toContain('−29%');
    expect(rows[1]).toContain('this house');
    expect(rows[2]).toContain('not listed');

    const links = Array.from<HTMLAnchorElement>(element.querySelectorAll('a'));
    expect(links.map((link) => link.getAttribute('aria-label'))).toEqual([
      'Open on Alliance',
      'Open on Blackwater',
    ]);
    expect(links[0].getAttribute('href')).toContain('/eu/forever-normal-alliance/item/12360');
  });
});
