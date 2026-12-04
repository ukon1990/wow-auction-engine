import { convexHull, groupSpots, paddedHull } from './spawn-areas';

describe('spawn areas', () => {
  it('groups spots linked through close neighbours and keeps far ones apart', () => {
    const groups = groupSpots(
      [
        { x: 0, y: 0 },
        { x: 0.5, y: 0.5 },
        { x: 0.015, y: 0 },
        { x: 0.03, y: 0 },
      ],
      0.02,
    );

    expect(groups).toEqual([
      [
        { x: 0, y: 0 },
        { x: 0.015, y: 0 },
        { x: 0.03, y: 0 },
      ],
      [{ x: 0.5, y: 0.5 }],
    ]);
  });

  it('takes the corners of the spots as their hull', () => {
    const hull = convexHull([
      { x: 0, y: 0 },
      { x: 1, y: 0 },
      { x: 0.5, y: 0.2 },
      { x: 1, y: 1 },
      { x: 0, y: 1 },
      { x: 0.5, y: 0 },
    ]);

    expect(hull).toEqual([
      { x: 0, y: 0 },
      { x: 1, y: 0 },
      { x: 1, y: 1 },
      { x: 0, y: 1 },
    ]);
  });

  it('keeps the padded hull the padding away from the spots', () => {
    const hull = paddedHull(
      [
        { x: 0, y: 0 },
        { x: 1, y: 0 },
      ],
      0.1,
    );

    expect(Math.min(...hull.map((spot) => spot.x))).toBeCloseTo(-0.1);
    expect(Math.max(...hull.map((spot) => spot.x))).toBeCloseTo(1.1);
    expect(Math.max(...hull.map((spot) => spot.y))).toBeCloseTo(0.1);
  });

  it('draws an octagon around a single spot', () => {
    const hull = paddedHull([{ x: 0.5, y: 0.5 }], 0.1);

    expect(hull).toHaveLength(8);
    for (const spot of hull) expect(Math.hypot(spot.x - 0.5, spot.y - 0.5)).toBeCloseTo(0.1);
  });
});
