import { Injectable, signal } from '@angular/core';

import type { ItemDetailOpenParams } from '@core/services/item-detail-url.helpers';
import type { ItemDetailScope } from '@core/services/market-item-detail.service';

export type ItemDetailModalState = ItemDetailOpenParams & {
  readonly scope: ItemDetailScope;
};

@Injectable({
  providedIn: 'root',
})
export class ItemDetailModalService {
  private readonly stateSignal = signal<ItemDetailModalState | null>(null);

  readonly state = this.stateSignal.asReadonly();

  open(params: ItemDetailOpenParams): void {
    this.stateSignal.set({
      itemId: params.itemId,
      bonusKey: params.bonusKey ?? '',
      modifierKey: params.modifierKey ?? '',
      petSpeciesId: params.petSpeciesId ?? 0,
      scope: params.scope ?? 'auto',
      recipeId: params.recipeId ?? null,
    });
  }

  close(): void {
    this.stateSignal.set(null);
  }
}
