import { ChangeDetectionStrategy, Component } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';
import { variantSummary } from '@core/utils/variant-summary';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { BadgeComponent, MarketItemRow } from '@ui';

@Component({
  selector: 'app-market-item-cell',
  imports: [BadgeComponent, ItemLinkComponent],
  template: `
    <app-item-link
      [itemId]="itemId()"
      [name]="row().name"
      [iconUrl]="row().iconUrl"
      [quality]="row().quality"
      [bonusKey]="row().listingKey?.bonusKey ?? ''"
      [modifierKey]="row().listingKey?.modifierKey ?? ''"
      [petSpeciesId]="row().listingKey?.petSpeciesId ?? 0"
      [scope]="row().preferredScope"
      [buyout]="row().minBuyout"
      [showIcon]="true"
    >
      @if (row().itemRank; as rank) {
        <ee-badge quality="common">{{ itemRankLabel(rank) }}</ee-badge>
      } @else if (row().recipeRank; as rank) {
        <span class="ee-label text-outline">{{ rankLabel(rank) }}</span>
      }
      @if (variantSummary(); as summary) {
        <span class="truncate text-xs text-outline">{{ summary }}</span>
      }
      @if (category(); as category) {
        <span class="truncate text-xs text-outline">{{ category }}</span>
      }
    </app-item-link>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketItemCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<MarketItemRow, unknown>>();

  protected row(): MarketItemRow {
    return this.ctx.row.original;
  }

  protected itemId(): number {
    const itemId = Number.parseInt(this.row().id, 10);
    return Number.isFinite(itemId) ? itemId : 0;
  }

  protected variantSummary(): string {
    const listingKey = this.row().listingKey;
    return listingKey ? variantSummary(listingKey) : '';
  }

  /** "Tradeskill · Cooking": the class and subclass columns folded into the item cell. */
  protected category(): string {
    const { itemClassName, itemSubclassName } = this.row();
    return [...new Set([itemClassName, itemSubclassName])].filter(Boolean).join(' · ');
  }

  protected itemRankLabel(rank: number): string {
    return $localize`:@@market.item.itemRank:Rank ${rank}:INTERPOLATION:`;
  }

  protected rankLabel(rank: number): string {
    return $localize`:@@admin.recipes.form.rankNumber:Rank ${rank}:INTERPOLATION:`;
  }
}
