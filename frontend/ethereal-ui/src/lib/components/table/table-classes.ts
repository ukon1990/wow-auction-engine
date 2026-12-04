/** Class names of the table's body and cards, kept apart from the component to keep it small. */

/** The rows' (or cards') scroll area. On phones the cards grow with the page (the document scrolls). */
export function tableScrollAreaClass(cardView: boolean, compactCards: boolean): string {
  if (!cardView) {
    return 'min-h-0 flex-1 overflow-y-auto divide-y divide-white/5 [scrollbar-gutter:stable]';
  }
  const scroll = 'min-h-0 flex-1 overflow-y-auto phone:flex-auto phone:overflow-visible';
  return compactCards
    ? `${scroll} grid content-start gap-2 p-2 sm:grid-cols-2`
    : `${scroll} space-y-3 p-3`;
}

/** One card: `selected` when its row class marks it, `clickable` when the whole card is a button. */
export function tableCardClass(selected: boolean, clickable: boolean, compact: boolean): string {
  const selection = selected ? 'border-l-2 border-primary bg-primary/10' : '';
  const interactive = clickable
    ? 'w-full cursor-pointer text-left transition hover:bg-surface-container-highest focus-visible:ring-2 focus-visible:ring-primary/60'
    : '';
  const padding = compact ? '@container p-3' : 'p-4';
  return `block min-w-0 rounded-lg border border-white/10 bg-surface-container/70 ${padding} ${interactive} ${selection}`;
}

/** Skeleton bars: the first cell fills its column, the others stay short. */
export function tableSkeletonBarClass(index: number): string {
  return index === 0 ? 'w-full' : 'w-full max-w-[5rem]';
}
