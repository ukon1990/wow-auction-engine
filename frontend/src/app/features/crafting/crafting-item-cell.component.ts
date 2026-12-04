import { ChangeDetectionStrategy, Component } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { BadgeComponent } from '@ui';
import type { CraftingTableRow } from './crafting-browser.models';
import { profileFitSummary } from './crafting-profile-fit';

@Component({
  selector: 'app-crafting-item-cell',
  imports: [BadgeComponent, ItemLinkComponent],
  template: `
    <app-item-link
      [itemId]="itemId()"
      [name]="row().craftedItemName"
      [iconUrl]="row().iconUrl"
      [quality]="row().quality"
      [bonusKey]="row().listingKey.bonusKey"
      [modifierKey]="row().listingKey.modifierKey"
      [petSpeciesId]="row().listingKey.petSpeciesId"
      [recipeId]="recipeId()"
      [buyoutCopper]="row().minBuyoutCopper"
      [showIcon]="true"
    >
      @if (recipeSubtext(); as recipeSubtext) {
        <span class="truncate text-xs text-outline">{{ recipeSubtext }}</span>
      }
      @if (row().variantSummary) {
        <span class="truncate text-xs text-outline">{{ row().variantSummary }}</span>
      }
      @if (row().outputNotSelling) {
        <span [title]="notSellingTitle()">
          <ee-badge quality="legendary" i18n="@@crafting.output.notSelling">Not selling</ee-badge>
          <!-- The title tooltip is mouse-only: screen readers and keyboard users get the age as text. -->
          <span class="sr-only">{{ notSellingTitle() }}</span>
        </span>
      }
      @if (personalFit(); as profileFit) {
        <span class="text-xs text-primary-container">{{ profileFitText(profileFit) }}</span>
      }
    </app-item-link>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CraftingItemCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<CraftingTableRow, unknown>>();

  protected row(): CraftingTableRow {
    return this.ctx.row.original;
  }

  protected itemId(): number {
    return this.row().craftedItemId;
  }

  protected recipeId(): number {
    return this.row().recipeId;
  }

  protected profileFitText = profileFitSummary;

  /** Only a fit that names one of the user's characters; the generic notices would repeat on every row. */
  protected personalFit() {
    const profileFit = this.row().profileFit;
    return profileFit?.bestCandidate ? profileFit : null;
  }

  protected notSellingTitle(): string {
    const hours = this.row().outputListingAgeHours ?? 0;
    return $localize`:@@crafting.output.notSellingTitle:Cheapest listing has been up for ${hours}:INTERPOLATION: h without selling`;
  }

  protected recipeSubtext(): string | null {
    const row = this.row();
    const itemName = (row.craftedItemName ?? '').trim();
    const recipeName = (row.recipeName ?? '').trim();
    const rank = row.recipeRank;
    const rankLabel =
      rank == null ? null : $localize`:@@admin.recipes.form.rankNumber:Rank ${rank}:INTERPOLATION:`;

    const recipe = recipeName && recipeName !== itemName ? recipeName : null;
    const profession = row.professionName === '—' ? null : row.professionName;
    return [profession, recipe, rankLabel].filter(Boolean).join(' · ') || null;
  }
}
