import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { AuctionMarketItemCraftingReagent } from '@api/generated';

export type PriceSource = AuctionMarketItemCraftingReagent.PriceSourceEnum;

const CHIP_CLASS: Record<PriceSource, string> = {
  ah: 'bg-surface-container-high text-on-surface',
  scan: 'bg-surface-container text-tertiary',
  vendor: 'bg-surface-container text-primary',
};

/**
 * Where a reagent price comes from: the auction house, a player's scan or a vendor. [capped] marks an AH price held at
 * 3× the item's usual price because only absurd listings are left.
 */
@Component({
  selector: 'app-price-source',
  template: `<span
    class="inline-block rounded border border-white/10 px-2 py-0.5 ee-label whitespace-nowrap"
    [class]="chipClass[source()]"
    ><span class="sr-only" i18n="@@priceSource.prefix">Price source:</span>&ngsp;
    @switch (source()) {
      @case ('scan') {
        <ng-container i18n="@@priceSource.scan">Scan</ng-container>
      }
      @case ('vendor') {
        <ng-container i18n="@@priceSource.vendor">Vendor</ng-container>
      }
      @default {
        <ng-container i18n="@@priceSource.ah">AH</ng-container>
      }
    }
    @if (capped()) {
      <span
        class="text-error"
        title="Only absurd listings left: capped at 3× the usual price"
        i18n-title="@@priceSource.capped.title"
        i18n="@@priceSource.capped"
        >· capped</span
      >
    }
  </span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PriceSourceComponent {
  readonly source = input.required<PriceSource>();
  readonly capped = input(false);
  protected readonly chipClass = CHIP_CLASS;
}

/** What each price source means, shown once below a list of reagents. */
@Component({
  selector: 'app-price-source-legend',
  imports: [PriceSourceComponent],
  host: { class: 'flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-outline' },
  template: `
    <span
      ><app-price-source source="ah" />
      <ng-container i18n="@@priceSource.legend.ah">current auction house</ng-container></span
    >
    <span
      ><app-price-source source="scan" />
      <ng-container i18n="@@priceSource.legend.scan"
        >a player's scan from the last 3 days</ng-container
      ></span
    >
    <span
      ><app-price-source source="vendor" />
      <ng-container i18n="@@priceSource.legend.vendor"
        >vendor price, used when cheaper than the AH</ng-container
      ></span
    >
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PriceSourceLegendComponent {}

/** "2 AH · 1 vendor · 1 scan" when any reagent price is not from the auction house; otherwise null. */
export function priceSourceSummary(
  counts: Readonly<Record<string, number>> | undefined,
): string | null {
  const { ah = 0, vendor = 0, scan = 0 } = counts ?? {};
  if (!vendor && !scan) return null;
  return [
    ah ? $localize`:@@priceSource.summary.ah:${ah}:count: AH` : '',
    vendor ? $localize`:@@priceSource.summary.vendor:${vendor}:count: vendor` : '',
    scan ? $localize`:@@priceSource.summary.scan:${scan}:count: scan` : '',
  ]
    .filter(Boolean)
    .join(' · ');
}
