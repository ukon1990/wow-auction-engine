import { ChangeDetectionStrategy, Component } from '@angular/core';
import { AdminItem } from '@api/generated';
import { toQuality } from '@core/utils/quality-order';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

@Component({
  selector: 'app-admin-item-name-cell',
  imports: [ItemLinkComponent],
  template: `
    <app-item-link
      [itemId]="item().id"
      [name]="item().effective.name || 'Unnamed item'"
      [iconUrl]="item().effective.mediaUrl"
      [quality]="quality()"
      [showIcon]="true"
      [itemClass]="item().effective.itemClass?.name"
      [itemSubclass]="item().effective.itemSubclass?.name"
    >
      @for (recipe of item().effective.recipes ?? []; track recipe.recipeId) {
        <span class="min-w-0 text-xs leading-snug text-outline">
          <span class="text-on-surface/80">{{ recipe.name }}</span>
          <span> · {{ recipe.professionName }}</span>
        </span>
      }
    </app-item-link>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminItemNameCellComponent {
  private readonly ctx = injectFlexRenderContext<CellContext<AdminItem, unknown>>();

  protected item(): AdminItem {
    return this.ctx.row.original;
  }

  protected quality() {
    return toQuality(this.item().effective.quality?.type ?? undefined);
  }
}
