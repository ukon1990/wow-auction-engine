import {
  AddonCharacterRequest,
  AddonDataExport,
  AddonPersonalSection,
  AddonPersonalSectionSalvageLogInner,
} from '@api/generated';
import { LEDGER_KINDS, RULESETS, characterKey } from '../../utilities/process';

/**
 * `Data_Personal.lua`'s table (docs/desktop-app.md, "Personal file"), in the addon's own saved shapes: the inverse of
 * `personalSection` and of the character list the upload sends. Lua keys are strings here; the app writes them.
 */
export type PersonalPayload = Readonly<{
  characters: Record<string, CharacterEntry>;
  holdings: Record<string, HoldingEntry>;
  warbandBank: Readonly<{ bank: Record<string, number> }>;
  ledger: Readonly<{
    events: LedgerEventEntry[];
    income: Record<string, Record<string, Record<string, { gain: number; spend: number }>>>;
  }>;
  salvageLog: SalvageEntry[];
}>;

type CharacterEntry = Readonly<{
  meta: Readonly<{ faction: string; ruleset?: Readonly<{ id: number }> }>;
  professions: Record<string, Record<string, never>>;
}>;

type HoldingEntry = Readonly<{
  money: number;
  seenAt?: number;
  bags: Record<string, number>;
  bank: Record<string, number>;
}>;

type LedgerEventEntry = Readonly<Record<string, string | number>>;
type SalvageEntry = Readonly<Record<string, string | number | Record<string, number>>>;

/** The addon's `meta.ruleset.id` per ruleset slug (the inverse of the upload parser's table). */
const RULESET_IDS: Readonly<Record<string, string>> = invert(RULESETS);
/** `UnitFactionGroup` names, as the addon saves them. */
const FACTIONS: Readonly<Record<AddonCharacterRequest.FactionEnum, string>> = {
  alliance: 'Alliance',
  horde: 'Horde',
  neutral: 'Neutral',
};
/** The API's ledger kinds and the addon's (the inverse of the upload's table). */
const KINDS: Readonly<Record<string, string>> = invert(LEDGER_KINDS);

/**
 * The personal file's table for an export. `characters` uses the professions database's own keys, so the addon can
 * check that the logged-in character is among them before it merges anything.
 */
export function restorePayload(exported: AddonDataExport): PersonalPayload {
  const personal = exported.personal;
  return {
    characters: Object.fromEntries(
      exported.characters.map((character) => [
        characterKey(character.name, character.realm),
        characterEntry(character),
      ]),
    ),
    holdings: Object.fromEntries(
      personal.holdings.map((holding) => [holding.character, holdingEntry(holding)]),
    ),
    warbandBank: {
      bank: Object.fromEntries(personal.warbandBank.map(({ itemId, count }) => [itemId, count])),
    },
    ledger: { events: personal.ledgerEvents.map(ledgerEvent), income: income(personal.income) },
    salvageLog: (personal.salvageLog ?? []).map(salvageEntry),
  };
}

/** Epoch seconds of the export, for the file's `updatedAt`. */
export function exportedAtSeconds(exported: AddonDataExport): number {
  return Math.floor(Date.parse(exported.exportedAt) / 1000);
}

function characterEntry(character: AddonCharacterRequest): CharacterEntry {
  const rulesetId = character.foreverRuleset && Number(RULESET_IDS[character.foreverRuleset]);
  return {
    meta: {
      faction: FACTIONS[character.faction],
      ...(rulesetId ? { ruleset: { id: rulesetId } } : {}),
    },
    professions: Object.fromEntries((character.professions ?? []).map((id) => [id, {}])),
  };
}

function holdingEntry(holding: AddonPersonalSection['holdings'][number]): HoldingEntry {
  const placed = (place: 'bags' | 'bank') =>
    Object.fromEntries(
      holding.items.filter((item) => item[place] > 0).map((item) => [item.itemId, item[place]]),
    );
  return {
    money: holding.money ?? 0,
    ...(holding.seenAt !== undefined ? { seenAt: holding.seenAt } : {}),
    bags: placed('bags'),
    bank: placed('bank'),
  };
}

function ledgerEvent(event: AddonPersonalSection['ledgerEvents'][number]): LedgerEventEntry {
  return withoutUndefined({
    characterKey: event.character,
    // Epoch milliseconds back to the addon's seconds with up to 3 decimals, as uploaded.
    ts: event.ts / 1000,
    kind: KINDS[event.kind] ?? event.kind,
    itemID: event.itemId,
    quantity: event.quantity,
    unitCopper: event.unitCopper,
    totalCopper: event.totalCopper,
    netCopper: event.netCopper,
    depositCopper: event.depositCopper,
    source: event.source,
  });
}

function income(rows: AddonPersonalSection['income']): PersonalPayload['ledger']['income'] {
  const byCharacter: PersonalPayload['ledger']['income'] = {};
  for (const { character, day, source, gain, spend } of rows) {
    const days = (byCharacter[character] ??= {});
    const sources = (days[day] ??= {});
    sources[source] = { gain, spend };
  }
  return byCharacter;
}

function salvageEntry(entry: AddonPersonalSectionSalvageLogInner): SalvageEntry {
  const worths = entry.results.filter((result) => result.worth !== undefined);
  return withoutUndefined({
    t: entry.ts / 1000,
    a: entry.action,
    id: entry.itemId,
    n: entry.inputs,
    c: entry.casts,
    w: entry.itemWorth,
    pt: entry.scanAt,
    who: entry.character,
    r: Object.fromEntries(entry.results.map((result) => [result.itemId, result.quantity])),
    ...(worths.length
      ? { p: Object.fromEntries(worths.map((result) => [result.itemId, result.worth!])) }
      : {}),
  });
}

function invert(table: Readonly<Record<string | number, string>>): Record<string, string> {
  return Object.fromEntries(Object.entries(table).map(([from, to]) => [to, from]));
}

function withoutUndefined<T extends Record<string, unknown>>(
  value: T,
): { [K in keyof T]: Exclude<T[K], undefined> } {
  return Object.fromEntries(Object.entries(value).filter(([, field]) => field !== undefined)) as {
    [K in keyof T]: Exclude<T[K], undefined>;
  };
}
