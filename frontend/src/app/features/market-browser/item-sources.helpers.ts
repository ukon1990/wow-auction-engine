import { isPlatformBrowser } from '@angular/common';
import { computed, inject, PLATFORM_ID, type Signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  GameDataApiService,
  type ItemSources,
  type ItemSourcesDroppedByInner,
  type ItemSourcesPlacesInner,
} from '@api/generated';
import { LocaleService } from '@core/services/locale.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { gameVersionOf } from '@core/utils/forever-realm';
import { formatCopperCurrency, formatQuality, type ItemQuality } from '@ui';

import { npcName, objectName, type PlaceKind } from '@shared/map-picture/map.helpers';

export { npcName, objectName };

/** The contributed sources of an item for the selected realm's game version; none for MoP Classic, none during SSR. */
export function injectItemSources(itemId: () => number): Signal<ItemSources | null> {
  const api = inject(GameDataApiService);
  const realm = inject(RealmSelectionService).selected;
  const locale = inject(LocaleService);
  const browser = isPlatformBrowser(inject(PLATFORM_ID));
  const resource = rxResource({
    params: () => {
      const gameVersion = gameVersionOf(realm());
      if (!browser || gameVersion === 'classic') return undefined;
      return { gameVersion, itemId: itemId(), locale: locale.apiLocaleOverride() };
    },
    stream: ({ params }) => api.getItemSources(params.itemId, params.gameVersion, params.locale),
  });
  return computed(() => (resource.hasValue() ? resource.value() : null));
}

/** One source (NPC or object) on one map: every place it was seen there, with what it gives. */
export interface MapSource {
  readonly key: string;
  readonly kind: PlaceKind;
  readonly name: string;
  readonly detail: string;
  /** Loots seen, for pin size; 0 for vendors and trainers. */
  readonly loots: number;
  readonly places: readonly ItemSourcesPlacesInner[];
}

const QUALITIES: readonly ItemQuality[] = [
  'common',
  'common',
  'uncommon',
  'rare',
  'epic',
  'legendary',
  'artifact',
];
const LOOTED_FROM_NPC = new Set(['kill', 'pickpocket', 'gather']);

export const hasAnySource = (sources: ItemSources): boolean =>
  sources.soldBy.length +
    sources.droppedBy.length +
    sources.salvage.length +
    sources.taughtBy.length >
  0;

export const dropSourceName = (drop: ItemSourcesDroppedByInner): string =>
  (LOOTED_FROM_NPC.has(drop.sourceKind) ? npcName : objectName)(drop.sourceId, drop.sourceName);

export const ratio = (part: number, whole: number): number | null =>
  whole > 0 ? part / whole : null;

/** The jump links for the sections that have data. */
export function itemSourceSections(sources: ItemSources | null): { id: string; label: string }[] {
  if (!sources) return [];
  const sections = [
    {
      id: 'sold-by',
      count: sources.soldBy.length,
      label: $localize`:@@itemSources.section.soldBy:Sold by`,
    },
    {
      id: 'dropped-by',
      count: sources.droppedBy.length,
      label: $localize`:@@itemSources.section.droppedBy:Dropped by`,
    },
    {
      id: 'salvage',
      count: sources.salvage.length,
      label: $localize`:@@itemSources.section.salvage:From salvage`,
    },
    {
      id: 'taught-by',
      count: sources.taughtBy.length,
      label: $localize`:@@itemSources.section.taughtBy:Taught by`,
    },
    { id: 'map', count: sources.places.length, label: $localize`:@@itemMap.title:Where to get it` },
  ];
  return sections.filter((section) => section.count > 0);
}

/** "d:<expansion>:<quality>:<W|A>:<item level>" as "Rare armor, item level 580"; other keys as they are. */
export function salvageInputLabel(key: string, inputName?: string | null): string {
  const [action, , quality, slot, itemLevel] = key.split(':');
  if (action !== 'd') return inputName || key;
  const qualityName = formatQuality(QUALITIES[Number(quality)] ?? 'common');
  return slot === 'W'
    ? $localize`:@@itemSources.disenchant.weapon:${qualityName}:quality: weapon, item level ${itemLevel}:itemLevel:`
    : $localize`:@@itemSources.disenchant.armor:${qualityName}:quality: armor, item level ${itemLevel}:itemLevel:`;
}

/** Places grouped by map and by source, each source with its kind, name and a one-line summary. */
export function sourcesByMap(sources: ItemSources, locale: string): Map<number, MapSource[]> {
  const percent = new Intl.NumberFormat(locale, { style: 'percent', maximumFractionDigits: 1 });
  const byMap = new Map<number, Map<string, MapSource>>();
  for (const place of sources.places) {
    const source = describePlace(sources, place, (chance) =>
      chance == null ? '' : percent.format(chance),
    );
    const onMap = byMap.get(place.mapId) ?? new Map<string, MapSource>();
    onMap.set(source.key, { ...source, places: [...(onMap.get(source.key)?.places ?? []), place] });
    byMap.set(place.mapId, onMap);
  }
  return new Map([...byMap].map(([mapId, onMap]) => [mapId, [...onMap.values()]]));
}

function describePlace(
  sources: ItemSources,
  place: ItemSourcesPlacesInner,
  percent: (chance: number | null) => string,
): Omit<MapSource, 'places'> {
  const key = `${place.kind}:${place.refId}`;
  const lootedFromNpc = place.kind === 'npc';
  const drop = sources.droppedBy.find(
    (source) =>
      LOOTED_FROM_NPC.has(source.sourceKind) === lootedFromNpc && source.sourceId === place.refId,
  );
  const dropSource = (kind: PlaceKind, name: string) => ({
    key,
    kind,
    name,
    detail: drop ? percent(ratio(drop.held, drop.opened)) : '',
    loots: drop?.opened ?? 0,
  });
  if (!lootedFromNpc) {
    return dropSource('node', objectName(place.refId, drop?.sourceName));
  }
  const sale = sources.soldBy.find((vendor) => vendor.npcId === place.refId);
  if (sale) {
    const detail = formatCopperCurrency(sale.price);
    return { key, kind: 'vendor', name: npcName(sale.npcId, sale.npcName), detail, loots: 0 };
  }
  const teacher = sources.taughtBy.find((trainer) => trainer.npcId === place.refId);
  if (teacher) {
    const detail = teacher.cost ? formatCopperCurrency(teacher.cost) : '';
    return {
      key,
      kind: 'trainer',
      name: npcName(teacher.npcId, teacher.npcName),
      detail,
      loots: 0,
    };
  }
  return dropSource('mob', npcName(place.refId, drop?.sourceName));
}
