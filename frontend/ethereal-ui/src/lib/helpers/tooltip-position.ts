export interface TooltipPoint {
  readonly x: number;
  readonly y: number;
}

export interface TooltipSize {
  readonly width: number;
  readonly height: number;
}

export interface TooltipPlacementOptions {
  /** Gap between the pointer and the tooltip. */
  readonly offsetPx?: number;
  /** Minimum distance kept to the viewport edges. */
  readonly marginPx?: number;
}

export interface TooltipPlacement {
  readonly leftPx: number;
  readonly topPx: number;
}

/** Viewport point a tooltip follows: the pointer for mouse events, the right edge of the target for focus. */
export function tooltipPointFromEvent(event: MouseEvent | FocusEvent): TooltipPoint {
  if (event instanceof MouseEvent) {
    return { x: event.clientX, y: event.clientY };
  }
  if (event.target instanceof Element) {
    const rect = event.target.getBoundingClientRect();
    return { x: rect.right, y: rect.top };
  }
  return { x: 0, y: 0 };
}

/**
 * Places a tooltip of the given size below-right of the point, flips it to the left or above when it would
 * overflow the viewport, and finally clamps it inside the viewport.
 */
export function placeTooltip(
  point: TooltipPoint,
  size: TooltipSize,
  viewport: TooltipSize,
  { offsetPx = 16, marginPx = 8 }: TooltipPlacementOptions = {},
): TooltipPlacement {
  return {
    leftPx: placeOnAxis(point.x, size.width, viewport.width, offsetPx, marginPx),
    topPx: placeOnAxis(point.y, size.height, viewport.height, offsetPx, marginPx),
  };
}

function placeOnAxis(
  pointer: number,
  size: number,
  viewport: number,
  offset: number,
  margin: number,
): number {
  const after = pointer + offset;
  const preferred = after + size > viewport - margin ? pointer - offset - size : after;
  return Math.max(margin, Math.min(preferred, viewport - margin - size));
}
