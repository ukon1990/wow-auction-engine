import { ChangeDetectionStrategy, Component } from '@angular/core';
import { AuctionHouse } from '@api/generated';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';
import { DateTimeColumnComponent } from '@ui';

import { isNextUpdateFarOff } from './auction-house-display';

/** Next update time plus a warning tag when it is suspiciously far in the future. */
@Component({
  selector: 'app-auction-house-next-update-cell',
  imports: [DateTimeColumnComponent],
  template: `
    <span class="flex flex-col items-start gap-1">
      <ee-date-time-column />
      @if (farOff()) {
        <span
          class="inline-flex rounded border border-primary-container/50 bg-primary-container/10 px-1.5 py-0.5 ee-label text-primary-container"
          [attr.title]="farOffHint"
          i18n="@@admin.auction-house.nextUpdateFarOff"
          >Over 2 h away</span
        >
      }
    </span>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionHouseNextUpdateCellComponent {
  private readonly context = injectFlexRenderContext<CellContext<AuctionHouse, unknown>>();

  protected readonly farOffHint = $localize`:@@admin.auction-house.nextUpdateFarOffHint:The next update is more than 2 hours away. Check the delay values or use Update now.`;
  /** Captured once: the check is against when the row was rendered, not a ticking clock. */
  private readonly renderedAt = Date.now();

  /** Reads the current row on every check, so an updated row is re-evaluated. */
  protected farOff(): boolean {
    return isNextUpdateFarOff(this.context.row.original.nextUpdate, this.renderedAt);
  }
}
