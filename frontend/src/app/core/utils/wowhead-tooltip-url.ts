export type WowheadTooltipType = 'item' | 'spell' | 'npc' | 'quest' | 'achievement';

/** Wowhead's section and tooltip data environment for each game version; retail is the root. */
const WOWHEAD_SECTIONS: Readonly<
  Record<string, { readonly path: string; readonly dataEnv?: string }>
> = {
  retail: { path: '', dataEnv: '1' },
  forever: { path: '/forever' },
  classic: { path: '/mop-classic', dataEnv: '15' },
};

function wowheadSection(gameVersion: string | null | undefined) {
  return WOWHEAD_SECTIONS[gameVersion ?? 'retail'] ?? WOWHEAD_SECTIONS['retail']!;
}

/** Wowhead page for an item, spell or NPC in the realm's game version. */
export function getWowheadPageUrl(
  gameVersion: string | null | undefined,
  id: number,
  type: WowheadTooltipType | string = 'item',
): string {
  return `https://www.wowhead.com${wowheadSection(gameVersion).path}/${type}=${id}`;
}

/**
 * Wowhead JSON tooltip endpoint (nether host) for the realm's game version.
 * @see https://www.wowhead.com/tooltips
 */
export function getWowheadTooltipUrl(
  gameVersion: string | null | undefined,
  id: number,
  type: WowheadTooltipType | string = 'item',
  localeId: string,
): string {
  const { path, dataEnv } = wowheadSection(gameVersion);
  const params = new URLSearchParams(
    dataEnv ? { dataEnv, locale: localeId } : { locale: localeId },
  );
  return `https://nether.wowhead.com${path}/tooltip/${type}/${id}?${params.toString()}`;
}

export function wowheadLocaleFromBlizzardLocale(blizzardLocale: string | undefined): string {
  if (!blizzardLocale) return 'en';
  const primary = blizzardLocale.split(/[-_]/)[0];
  return primary?.toLowerCase() || 'en';
}
