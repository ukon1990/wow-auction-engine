import { isPlatformBrowser } from '@angular/common';
import { computed, inject, linkedSignal, PLATFORM_ID, type Signal, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  GameDataApiService,
  type MapPoint,
  type MapRect,
  type WorldRoutesRoutesInner,
  type WorldRoutesRoutesInnerOnTheWayInner,
  type WorldRoutesRoutesInnerStopsInner,
  type WorldRoutesRoutesInnerStopsInnerTargetsInner,
} from '@api/generated';
import { type MapPin, npcName, objectName } from '@shared/map-picture/map.helpers';
import { WorldProfessionsService } from './world-professions';
import { injectWorldQuery } from './world.helpers';

export type WorldRoute = WorldRoutesRoutesInner;
export type WorldRouteStop = WorldRoutesRoutesInnerStopsInner;
export type WorldRouteTarget = WorldRoutesRoutesInnerStopsInnerTargetsInner;
export type WorldRouteWayTarget = WorldRoutesRoutesInnerOnTheWayInner;
export type RouteGoal = 'gold' | 'item';

const LEVEL_KEY = 'tw.world.level';
/** Stop pins are keyed by their index in the walk: `route:0` is stop 1. */
const STOP_KEY_PREFIX = 'route:';
/** On-the-way pins: `way:<target index>:<spot index>`. */
const WAY_KEY_PREFIX = 'way:';

export const targetName = (target: Pick<WorldRouteTarget, 'kind' | 'refId' | 'name'>): string =>
  (target.kind === 'npc' ? npcName : objectName)(target.refId, target.name);

/** The route's stops as numbered pins in walk order, placed by `position` (the flat map's or the map's own 0..1). */
export const routeStopPins = (
  route: WorldRoute,
  position: (spot: MapPoint) => MapPoint,
): MapPin[] =>
  route.stops.map((stop, index) => ({
    key: STOP_KEY_PREFIX + index,
    kind: stop.targets[0]?.kind === 'object' ? 'node' : 'mob',
    ...position(stop),
    size: 24,
    order: index + 1,
    label: $localize`:@@world.routes.stopLabel:Stop ${index + 1}:number:: ${stop.targets.map(targetName).join(', ')}:targets:`,
  }));

/** The on-the-way targets' spots as plain pins: shown, but not part of the loop or its figures. */
export const onTheWayPins = (route: WorldRoute, position: (spot: MapPoint) => MapPoint): MapPin[] =>
  route.onTheWay.flatMap((target, targetIndex) =>
    target.spots.map((spot, spotIndex) => ({
      key: `${WAY_KEY_PREFIX}${targetIndex}:${spotIndex}`,
      kind: target.kind === 'object' ? 'node' : 'mob',
      ...position(spot),
      size: 14,
      label: $localize`:@@world.routes.onTheWayLabel:${targetName(target)}:name: (on the way)`,
    })),
  );

/** The on-the-way target a pin key names, or undefined for other keys. */
export const wayTargetOf = (
  route: WorldRoute | undefined,
  key: string | null,
): WorldRouteWayTarget | undefined =>
  key?.startsWith(WAY_KEY_PREFIX)
    ? route?.onTheWay[Number(key.slice(WAY_KEY_PREFIX.length).split(':')[0])]
    : undefined;

/** The stop a pin key names, or undefined for other keys. */
export const stopOf = (
  route: WorldRoute | undefined,
  key: string | null,
): { stop: WorldRouteStop; number: number } | undefined => {
  const index = key?.startsWith(STOP_KEY_PREFIX) ? Number(key.slice(STOP_KEY_PREFIX.length)) : -1;
  const stop = route?.stops[index];
  return stop && { stop, number: index + 1 };
};

/** The box around a route's spots (0..1 of its map), with a quarter of its size, at least 5% of the map, around it. */
export function routeBounds(spots: readonly MapPoint[]): MapRect {
  const xs = spots.map((spot) => spot.x);
  const ys = spots.map((spot) => spot.y);
  const [x0, x1, y0, y1] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
  const margin = Math.max(x1 - x0, y1 - y0, 0.2) / 4;
  return { x0: x0 - margin, y0: y0 - margin, x1: x1 + margin, y1: y1 + margin };
}

export const stopKey = (index: number): string => STOP_KEY_PREFIX + index;

/**
 * Farming routes for the World page: the goal (gold, or the picked item), the character level (kept in this browser),
 * the ranked routes for the applied professions, and the selected one (`?route=<mapId>`). Fetched only while
 * `active` (the panel is open or a route is selected).
 */
export function injectWorldRoutes(
  itemId: Signal<number | null>,
  selectedMapId: Signal<number | null>,
  active: Signal<boolean>,
) {
  const api = inject(GameDataApiService);
  const query = injectWorldQuery();
  const professions = inject(WorldProfessionsService);
  const browser = isPlatformBrowser(inject(PLATFORM_ID));

  const goal = linkedSignal<RouteGoal>(() => (itemId() ? 'item' : 'gold'));
  const level = signal<number | null>(browser ? readLevel() : null);
  const resource = rxResource({
    params: () => {
      const params = query.params();
      const request = professions.request();
      const item = goal() === 'item' ? itemId() : null;
      const { region, realmSlug } = params ?? {};
      if (!active() || !params || !region || !realmSlug || !request) return undefined;
      if (goal() === 'item' && !item) return undefined;
      return { ...params, region, realmSlug, item, goal: goal(), level: level(), ...request };
    },
    stream: ({ params }) =>
      api.listWorldRoutes(
        params.gameVersion,
        params.region,
        params.realmSlug,
        params.locale,
        params.goal,
        params.item ?? undefined,
        undefined,
        params.professions,
        params.level ?? undefined,
      ),
  });
  const routes = computed(() => (resource.hasValue() ? resource.value() : undefined));
  return {
    goal,
    level,
    routes,
    loading: resource.isLoading,
    failed: computed(() => !!resource.error()),
    /** Waiting for an item to be picked before an item route can be asked for. */
    needsItem: computed(() => goal() === 'item' && !itemId()),
    selected: computed(() => routes()?.routes.find((route) => route.mapId === selectedMapId())),
    /** Sets the level, clamped to 1..100 (empty or invalid clears it). */
    setLevel(input: number | null): void {
      const value = clampLevel(input);
      level.set(value);
      try {
        if (value) localStorage.setItem(LEVEL_KEY, String(value));
        else localStorage.removeItem(LEVEL_KEY);
      } catch {
        // Storage may be disabled; the level still lasts for this visit.
      }
    },
  };
}

export type WorldRoutesState = ReturnType<typeof injectWorldRoutes>;

function readLevel(): number | null {
  try {
    return clampLevel(Number(localStorage.getItem(LEVEL_KEY)));
  } catch {
    return null;
  }
}

function clampLevel(value: number | null): number | null {
  const level = Math.min(Math.round(value ?? 0), 100);
  return level > 0 ? level : null;
}
