const PAGE_PADDING = 48;
/** Table widths from which the optional columns fit beside the six fixed ones, in drop-out order. */
const OPTIONAL_COLUMNS: readonly (readonly [id: string, minTableWidth: number])[] = [
  ['roiPercent', 976],
  ['destroyMargin', 1136],
  ['outputPriceChangePercent', 1232],
  ['listingQuantity', 1368],
  ['destroyValue', 1552],
];

const DOCK_GAP = 16;
const DOCK_MIN_WIDTH = 672;
const DOCK_MAX_WIDTH = 1152;
const DOCK_SHARE = 0.4;

/** Width the docked item detail and its gap take from the table: 40% of the page, within 42 to 72 rem. */
export function dockedDetailWidth(viewportWidth: number): number {
  const share = (viewportWidth - PAGE_PADDING) * DOCK_SHARE;
  return Math.min(Math.max(share, DOCK_MIN_WIDTH), DOCK_MAX_WIDTH) + DOCK_GAP;
}

/**
 * Columns that fit the table at this viewport width, less [reservedWidth] for a docked item detail;
 * destroy value, quantity, the 24h change, destroy profit and ROI drop out first.
 */
export function activeColumnIdsForViewport(width: number, reservedWidth = 0): Set<string> {
  const tableWidth = width - PAGE_PADDING - reservedWidth;
  const active = new Set<string>([
    'itemName',
    'reagentCost',
    'outputPrice',
    'profit',
    'saleRate',
    'soldPerDay',
  ]);
  for (const [id, minTableWidth] of OPTIONAL_COLUMNS) {
    if (tableWidth >= minTableWidth) active.add(id);
  }
  return active;
}
