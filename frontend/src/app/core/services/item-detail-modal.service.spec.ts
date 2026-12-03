import { TestBed } from '@angular/core/testing';

import { AnalyticsService } from '@core/analytics/analytics.service';
import { ItemDetailModalService } from './item-detail-modal.service';

describe('ItemDetailModalService', () => {
  let service: ItemDetailModalService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [{ provide: AnalyticsService, useValue: { track: vi.fn() } }],
    });
    service = TestBed.inject(ItemDetailModalService);
  });

  it('opens and closes modal state', () => {
    expect(service.state()).toBeNull();
    service.open({
      itemId: 238197,
      bonusKey: '',
      modifierKey: '',
      petSpeciesId: -1,
      scope: 'commodity',
      recipeId: 52669,
    });
    expect(service.state()).toEqual({
      itemId: 238197,
      bonusKey: '',
      modifierKey: '',
      petSpeciesId: -1,
      scope: 'commodity',
      recipeId: 52669,
    });
    service.close();
    expect(service.state()).toBeNull();
  });

  it('lets the server pick the market when no scope is given', () => {
    service.open({ itemId: 1 });
    expect(service.state()?.scope).toBe('auto');
  });
});
