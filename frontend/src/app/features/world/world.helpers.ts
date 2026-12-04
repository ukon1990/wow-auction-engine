import { isPlatformBrowser } from '@angular/common';
import { computed, inject, PLATFORM_ID } from '@angular/core';

import { LocaleService } from '@core/services/locale.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { gameVersionOf } from '@core/utils/forever-realm';
import type { WorldDungeon, WorldPlace } from '@api/generated';
import { npcName, objectName, type PlaceKind } from '@shared/map-picture/map.helpers';

export const WORLD_ROLE_LABELS: Record<PlaceKind, string> = {
  mob: $localize`:@@world.role.mob:Mob`,
  node: $localize`:@@world.role.node:Node`,
  vendor: $localize`:@@world.role.vendor:Vendor`,
  trainer: $localize`:@@world.role.trainer:Trainer`,
};

export const placeName = (place: WorldPlace) =>
  (place.kind === 'npc' ? npcName : objectName)(place.refId, place.name);

/**
 * What the World pages ask the API with: the realm's game version (World is hidden on MoP Classic), the house to
 * price items on, and the locale. Undefined during SSR: contributed data loads in the browser only.
 */
export function injectWorldQuery() {
  const realm = inject(RealmSelectionService).selected;
  const locale = inject(LocaleService);
  const browser = isPlatformBrowser(inject(PLATFORM_ID));
  const gameVersion = computed<'retail' | 'forever'>(() =>
    gameVersionOf(realm()) === 'forever' ? 'forever' : 'retail',
  );
  return {
    gameVersion,
    // Compared by value: the realm signal emits on every navigation, and a new object would refetch everything.
    params: computed(
      () =>
        browser
          ? {
              gameVersion: gameVersion(),
              locale: locale.apiLocaleOverride(),
              region: realm()?.region,
              realmSlug: realm()?.slug,
            }
          : undefined,
      { equal: (first, second) => JSON.stringify(first) === JSON.stringify(second) },
    ),
  };
}

export const dungeonName = (id: number, name?: string | null): string =>
  name || $localize`:@@world.dungeon.fallback:Instance #${id}:id:`;

/** A dungeon's level range from its mobs: "10" or "10–12". */
export const levelRange = ({ levelMin, levelMax }: Pick<WorldDungeon, 'levelMin' | 'levelMax'>) =>
  levelMax != null && levelMax !== levelMin ? `${levelMin}–${levelMax}` : `${levelMin ?? '?'}`;
