import { Realm, RealmDetail } from '@api/generated';
import { realmDisplayName } from '@core/utils/forever-realm';

import { TradewrightUpload } from '../../utilities/process';
import { DesktopHouse } from '@core/services/desktop-bridge.service';

/** A market file the app keeps current, with the name shown in the house list. */
export type HouseEntry = DesktopHouse & Readonly<{ label: string; slug?: string }>;

/** A realm of the synced account's characters: a Retail realm name, or the slug of a Forever house. */
export type CharacterRealm =
  | Readonly<{ gameVersion: 'retail'; realmName: string }>
  | Readonly<{ gameVersion: 'forever'; slug: string }>;

/** The game's `GetCurrentRegion()` numbers, the first part of the addon's scan keys. */
const REGION_BY_NUMBER: Readonly<Record<string, string>> = {
  '1': 'us',
  '2': 'kr',
  '3': 'eu',
  '4': 'tw',
};

export function houseKey(house: DesktopHouse): string {
  return `${house.region}:${house.auctionHouseId}`;
}

/** The region most of the account's auction scans come from, or null without scans. */
export function scanRegion(upload: TradewrightUpload): string | null {
  const scans = upload.sections.scans ?? {};
  const counts = new Map<string, number>();
  for (const group of ['items', 'commodities']) {
    const keyed = scans[group];
    if (!keyed || typeof keyed !== 'object' || Array.isArray(keyed)) continue;
    for (const key of Object.keys(keyed)) {
      const region = REGION_BY_NUMBER[key.split(':')[0]];
      if (region) counts.set(region, (counts.get(region) ?? 0) + 1);
    }
  }
  return [...counts].sort((first, second) => second[1] - first[1])[0]?.[0] ?? null;
}

/**
 * The realms of the upload's characters, once each. Forever characters need their realm's ruleset ([rulesets],
 * from the files or the player) and a faction; neutral characters (no auction house) are left out.
 */
export function characterRealms(
  upload: TradewrightUpload,
  rulesets: Readonly<Partial<Record<string, string>>>,
): CharacterRealm[] {
  const realms = new Map<string, CharacterRealm>();
  for (const { realm, faction } of upload.characters) {
    if (upload.gameVersion === 'retail') {
      realms.set(realm, { gameVersion: 'retail', realmName: realm });
      continue;
    }
    const ruleset = rulesets[realm];
    if (!ruleset || (faction !== 'alliance' && faction !== 'horde')) continue;
    const slug = `forever-${ruleset}-${faction}`;
    realms.set(slug, { gameVersion: 'forever', slug });
  }
  return [...realms.values()];
}

/** The catalogue realm a character realm stands for in [region]; the addon saves names without spaces. */
export function findRealm(
  ref: CharacterRealm,
  region: string,
  catalogue: readonly Realm[],
): Realm | null {
  const candidates = catalogue.filter(
    (realm) => realm.region === region && realm.gameVersion === ref.gameVersion,
  );
  if (ref.gameVersion === 'forever')
    return candidates.find((realm) => realm.slug === ref.slug) ?? null;
  const wanted = normalized(ref.realmName);
  return (
    candidates.find(
      (realm) => normalized(realm.name) === wanted || normalized(realm.slug) === wanted,
    ) ?? null
  );
}

/** The realm's own house and, when it has a separate one, its commodity house. */
export function housesOfRealm(detail: RealmDetail): HouseEntry[] {
  const region = detail.realm.region;
  const houses: HouseEntry[] = [
    {
      region,
      auctionHouseId: detail.auctionHouse.connectedRealmId,
      label: realmDisplayName(detail.realm),
      slug: detail.realm.slug,
    },
  ];
  const commodityId = detail.commodity?.connectedRealmId;
  if (commodityId && commodityId !== detail.auctionHouse.connectedRealmId) {
    houses.push({
      region,
      auctionHouseId: commodityId,
      label: commodityLabel(detail.realm),
      slug: detail.realm.slug,
    });
  }
  return houses;
}

/** Houses without duplicates, in first-seen order. */
export function uniqueHouses(houses: readonly HouseEntry[]): HouseEntry[] {
  const byKey = new Map<string, HouseEntry>();
  for (const house of houses) if (!byKey.has(houseKey(house))) byKey.set(houseKey(house), house);
  return [...byKey.values()];
}

function commodityLabel(realm: Realm): string {
  const region = realm.region.toUpperCase();
  return realm.gameVersion === 'forever'
    ? $localize`:@@desktopApp.houses.foreverCommodities:${realmDisplayName(realm)}:house: commodities`
    : $localize`:@@desktopApp.houses.commodities:Commodities ${region}:region:`;
}

function normalized(name: string): string {
  return name.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
}
