import { computed, inject, Injectable, signal } from '@angular/core';

import { AnalyticsService } from '@core/analytics/analytics.service';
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
  private readonly analytics = inject(AnalyticsService);

  readonly state = this.stateSignal.asReadonly();

  private readonly dockTargetSignal = signal<HTMLElement | null>(null);
  /** Element a page offers for showing the detail beside its content instead of as a modal. */
  readonly dockTarget = this.dockTargetSignal.asReadonly();
  /** True while the detail is open in a page's dock. */
  readonly docked = computed(() => this.state() != null && this.dockTarget() != null);

  setDockTarget(target: HTMLElement | null): void {
    this.dockTargetSignal.set(target);
  }

  open(params: ItemDetailOpenParams): void {
    this.analytics.track('item_opened', params.itemId);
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
