import type { MapPoint } from '@api/generated';

/**
 * Spots in groups: two spots closer than `distance` are in the same group, and so are spots linked through others
 * (single linkage).
 */
export function groupSpots(spots: readonly MapPoint[], distance: number): MapPoint[][] {
  const left = [...spots];
  const groups: MapPoint[][] = [];
  while (left.length) {
    const group = left.splice(0, 1);
    for (let index = 0; index < group.length; index++) {
      const { x, y } = group[index];
      for (let other = left.length - 1; other >= 0; other--) {
        if (Math.hypot(left[other].x - x, left[other].y - y) < distance)
          group.push(...left.splice(other, 1));
      }
    }
    groups.push(group);
  }
  return groups;
}

const cross = (origin: MapPoint, first: MapPoint, second: MapPoint) =>
  (first.x - origin.x) * (second.y - origin.y) - (first.y - origin.y) * (second.x - origin.x);

/** The convex hull of the spots, counter-clockwise without repeated or collinear corners (monotone chain). */
export function convexHull(spots: readonly MapPoint[]): MapPoint[] {
  const sorted = [...spots].sort((first, second) => first.x - second.x || first.y - second.y);
  if (sorted.length < 3) return sorted;
  const half = (points: MapPoint[]) =>
    points.reduce<MapPoint[]>((hull, point) => {
      while (hull.length >= 2 && cross(hull.at(-2)!, hull.at(-1)!, point) <= 0) hull.pop();
      return [...hull, point];
    }, []);
  return [...half(sorted).slice(0, -1), ...half(sorted.reverse()).slice(0, -1)];
}

/** The hull around the spots kept `padding` away from each of them (an octagon around one spot). */
export const paddedHull = (spots: readonly MapPoint[], padding: number): MapPoint[] =>
  convexHull(
    spots.flatMap(({ x, y }) =>
      Array.from({ length: 8 }, (_, step) => ({
        x: x + padding * Math.cos((step * Math.PI) / 4),
        y: y + padding * Math.sin((step * Math.PI) / 4),
      })),
    ),
  );
