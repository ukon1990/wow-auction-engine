import { placeTooltip, tooltipPointFromEvent } from './tooltip-position';

const viewport = { width: 1000, height: 800 };
const tooltip = { width: 200, height: 100 };

describe('tooltip position', () => {
  it('reads the pointer from mouse events', () => {
    const event = new MouseEvent('mousemove', { clientX: 10, clientY: 20 });

    expect(tooltipPointFromEvent(event)).toEqual({ x: 10, y: 20 });
  });

  it('places the tooltip below-right of the pointer', () => {
    expect(placeTooltip({ x: 100, y: 100 }, tooltip, viewport)).toEqual({
      leftPx: 116,
      topPx: 116,
    });
  });

  it('flips to the left near the right edge', () => {
    expect(placeTooltip({ x: 900, y: 100 }, tooltip, viewport)).toEqual({
      leftPx: 684,
      topPx: 116,
    });
  });

  it('flips above near the bottom edge', () => {
    expect(placeTooltip({ x: 100, y: 750 }, tooltip, viewport)).toEqual({
      leftPx: 116,
      topPx: 634,
    });
  });

  it('clamps into the viewport when flipping is not enough', () => {
    expect(placeTooltip({ x: 500, y: 100 }, { width: 900, height: 100 }, viewport)).toEqual({
      leftPx: 8,
      topPx: 116,
    });
  });

  it('keeps the start edge visible when the tooltip is larger than the viewport', () => {
    expect(placeTooltip({ x: 500, y: 400 }, { width: 1200, height: 900 }, viewport)).toEqual({
      leftPx: 8,
      topPx: 8,
    });
  });
});
