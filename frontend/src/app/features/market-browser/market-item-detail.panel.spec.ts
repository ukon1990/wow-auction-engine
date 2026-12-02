import { TestBed } from '@angular/core/testing';
import { NEVER } from 'rxjs';
import { provideHighchartsTheme } from '@ui';

import { MarketItemDetailService } from '@core/services/market-item-detail.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { MarketItemDetailPanelComponent } from './market-item-detail.panel';

describe('MarketItemDetailPanelComponent', () => {
  function renderPanel(realmSlug: string): HTMLElement {
    TestBed.configureTestingModule({
      providers: [
        provideHighchartsTheme(),
        { provide: MarketItemDetailService, useValue: { loadItemDetail: () => NEVER } },
      ],
    });
    TestBed.inject(RealmSelectionService).selectPlaceholderFromUrl('eu', realmSlug);
    const fixture = TestBed.createComponent(MarketItemDetailPanelComponent);
    fixture.componentRef.setInput('region', 'eu');
    fixture.componentRef.setInput('realmSlug', realmSlug);
    fixture.componentRef.setInput('itemId', 19019);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the TSM stat cards on a retail realm', () => {
    expect(renderPanel('stormrage').textContent).toContain('Sale rate');
  });

  it('hides the TSM stat cards on a Forever realm', () => {
    const text = renderPanel('forever-normal-horde').textContent;

    expect(text).not.toContain('Sale rate');
    expect(text).not.toContain('Avg sold/day');
  });
});
