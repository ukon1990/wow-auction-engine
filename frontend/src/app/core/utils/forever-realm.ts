import { Realm } from '@api/generated';

export type GameVersion = Realm.GameVersionEnum;

export const gameVersionOptions = (): { readonly id: GameVersion; readonly label: string }[] => [
  { id: Realm.GameVersionEnum.Retail, label: $localize`:@@gameVersion.retail:Retail` },
  { id: Realm.GameVersionEnum.Classic, label: $localize`:@@gameVersion.classic:MoP Classic` },
  { id: Realm.GameVersionEnum.Forever, label: $localize`:@@gameVersion.forever:Forever` },
];

/** The translated name of a game version ("Retail", "MoP Classic", "Forever"); unknown ids as they are. */
export function gameVersionLabel(version: string): string {
  return gameVersionOptions().find((option) => option.id === version)?.label ?? version;
}

/** The realm's game version, or retail when no realm is selected. */
export function gameVersionOf(realm: Realm | null | undefined): GameVersion {
  return realm?.gameVersion ?? Realm.GameVersionEnum.Retail;
}

/** A `gameVersion` query param value, or `fallback` when it is missing or unknown. */
export function readGameVersion<T extends GameVersion | undefined>(
  value: string | null,
  fallback: T,
): GameVersion | T {
  return Object.values(Realm.GameVersionEnum).find((version) => version === value) ?? fallback;
}

/** WoW Forever has no expansion data, so expansion filters are hidden there. */
export function hasExpansions(gameVersion: GameVersion): boolean {
  return gameVersion !== Realm.GameVersionEnum.Forever;
}

export function isForeverRealm(realm: Realm | null | undefined): boolean {
  return realm?.gameVersion === Realm.GameVersionEnum.Forever;
}

export function isClassicRealm(realm: Realm | null | undefined): boolean {
  return realm?.gameVersion === Realm.GameVersionEnum.Classic;
}

/** Blizzard publishes no profession or recipe data for MoP Classic. */
export function hasCrafting(realm: Realm | null | undefined): boolean {
  return !isClassicRealm(realm);
}

/** Retail: the realm name. MoP Classic: "MoP Classic · Everlook". Forever: "Forever · Normal · Horde". */
export function realmDisplayName(realm: Realm): string {
  if (isClassicRealm(realm)) {
    const name = realm.name;
    return $localize`:@@realm.classicLabel:MoP Classic · ${name}:name:`;
  }
  if (!isForeverRealm(realm)) return realm.name;
  const ruleset = rulesetLabel(realm.ruleset);
  const faction = factionLabel(realm.faction);
  return $localize`:@@realm.foreverLabel:Forever · ${ruleset}:ruleset: · ${faction}:faction:`;
}

/** Header name: as [realmDisplayName], but Forever leaves out the faction, which the header shows as its switch. */
export function realmHeaderName(realm: Realm): string {
  if (!isForeverRealm(realm)) return realmDisplayName(realm);
  const ruleset = rulesetLabel(realm.ruleset);
  return $localize`:@@realm.foreverRulesetLabel:Forever · ${ruleset}:ruleset:`;
}

/** Header realm label, "Stormrage-EU". */
export function realmHeaderLabel(realm: Realm): string {
  return `${realmHeaderName(realm)}-${realm.region.toUpperCase()}`;
}

export const factionOptions = (): { readonly id: Realm.FactionEnum; readonly label: string }[] =>
  Object.values(Realm.FactionEnum).map((id) => ({ id, label: factionLabel(id) }));

/** Slug of the same Forever ruleset's house for [faction], mirroring backend `ForeverHouses.House.slug`. */
export function foreverSiblingSlug(realm: Realm, faction: Realm.FactionEnum): string {
  return `forever-${realm.ruleset}-${faction}`;
}

/** Realm picker row name: the picker already filters by version, so no version prefix ("Normal · Horde" on Forever). */
export function realmListName(realm: Realm): string {
  return isForeverRealm(realm)
    ? `${rulesetLabel(realm.ruleset)} · ${factionLabel(realm.faction)}`
    : realm.name;
}

/** Secondary picker line for Forever houses; Blackwater is the neutral cross-faction house. */
export function realmFactionNote(realm: Realm): string {
  return realm.faction === Realm.FactionEnum.Blackwater
    ? $localize`:@@faction.neutralNote:Neutral, cross-faction`
    : factionLabel(realm.faction);
}

/** Every WoW Forever auction house as a select option, "pvp-horde" labelled "PvP · Horde". */
export function foreverHouseOptions(): { readonly id: string; readonly label: string }[] {
  return Object.values(Realm.RulesetEnum).flatMap((ruleset) =>
    Object.values(Realm.FactionEnum).map((faction) => ({
      id: `${ruleset}-${faction}`,
      label: `${rulesetLabel(ruleset)} · ${factionLabel(faction)}`,
    })),
  );
}

function rulesetLabel(ruleset: Realm.RulesetEnum | undefined): string {
  switch (ruleset) {
    case 'pvp':
      return $localize`:@@ruleset.pvp:PvP`;
    case 'rp':
      return $localize`:@@ruleset.rp:RP`;
    case 'rp-pvp':
      return $localize`:@@ruleset.rpPvp:RP-PvP`;
    case 'hardcore':
      return $localize`:@@ruleset.hardcore:Hardcore`;
    default:
      return $localize`:@@ruleset.normal:Normal`;
  }
}

export function factionLabel(faction: Realm.FactionEnum | undefined): string {
  switch (faction) {
    case 'alliance':
      return $localize`:@@faction.alliance:Alliance`;
    case 'horde':
      return $localize`:@@faction.horde:Horde`;
    default:
      return $localize`:@@faction.blackwater:Blackwater`;
  }
}
