import { Realm } from '@api/generated';

/** Column, sort and filter ids backed by TSM data, which WoW Forever auction houses do not have. */
const TSM_FIELD_IDS: ReadonlySet<string> = new Set(['saleRate', 'saleRatePercent', 'soldPerDay']);

export type GameVersion = Realm.GameVersionEnum;

export const gameVersionOptions = (): { readonly id: GameVersion; readonly label: string }[] => [
  { id: Realm.GameVersionEnum.Retail, label: $localize`:@@gameVersion.retail:Retail` },
  { id: Realm.GameVersionEnum.Forever, label: $localize`:@@gameVersion.forever:Forever` },
];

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

export function withoutTsmFields<T extends { readonly id?: string }>(
  items: readonly T[],
  isForever: boolean,
): T[] {
  return items.filter((item) => !isForever || !TSM_FIELD_IDS.has(item.id ?? ''));
}

/** Retail: the realm name. Forever: "Forever · Normal · Horde". */
export function realmDisplayName(realm: Realm): string {
  if (!isForeverRealm(realm)) return realm.name;
  const ruleset = rulesetLabel(realm.ruleset);
  const faction = factionLabel(realm.faction);
  return $localize`:@@realm.foreverLabel:Forever · ${ruleset}:ruleset: · ${faction}:faction:`;
}

/** Secondary picker line for Forever houses; Blackwater is the neutral cross-faction house. */
export function realmFactionNote(realm: Realm): string {
  return realm.faction === Realm.FactionEnum.Blackwater
    ? $localize`:@@faction.neutralNote:Neutral, cross-faction`
    : factionLabel(realm.faction);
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

function factionLabel(faction: Realm.FactionEnum | undefined): string {
  switch (faction) {
    case 'alliance':
      return $localize`:@@faction.alliance:Alliance`;
    case 'horde':
      return $localize`:@@faction.horde:Horde`;
    default:
      return $localize`:@@faction.blackwater:Blackwater`;
  }
}
