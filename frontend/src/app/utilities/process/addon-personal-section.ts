import {
  AddonPersonalSection,
  AddonPersonalSectionIncomeInner,
  AddonPersonalSectionLedgerEventsInner,
  AddonPersonalSectionSalvageLogInner,
} from '@api/generated';

import { LuaValue } from './lua-assignment-processor';
import { TradewrightCharacter, TradewrightSections } from './tradewright-upload';

type LuaTable = { readonly [key: string]: LuaValue };
type Kind = AddonPersonalSectionLedgerEventsInner.KindEnum;
type Source = AddonPersonalSectionIncomeInner.SourceEnum;
type Action = AddonPersonalSectionSalvageLogInner.ActionEnum;

/** The addon's ledger kinds and the API's; other kinds are not sent. */
export const LEDGER_KINDS: Readonly<Record<string, Kind>> = {
  sell: 'sell',
  buy: 'buy',
  expired: 'expired',
  cancelled: 'cancel',
  vendor: 'vendor',
};
const SOURCES = new Set<string>(Object.values(AddonPersonalSectionIncomeInner.SourceEnum));
const ACTIONS = new Set<string>(Object.values(AddonPersonalSectionSalvageLogInner.ActionEnum));
/** The `maxItems` of `AddonPersonalSection`. */
const LIMITS = {
  holdings: 100,
  items: 20_000,
  ledgerEvents: 200_000,
  income: 100_000,
  salvageLog: 2_000,
  salvageResults: 50,
};

/** The private part of an upload, for the characters in the import only. */
export function personalSection(
  sections: TradewrightSections,
  characters: readonly TradewrightCharacter[],
): AddonPersonalSection {
  const included = new Set(characters.map(({ name, realm }) => `${name}-${realm}`));
  const ofIncluded = (value: LuaValue | undefined) =>
    Object.entries(table(value)).filter(([character]) => included.has(character));
  return {
    holdings: ofIncluded(sections.holdings)
      .slice(0, LIMITS.holdings)
      .map(([character, value]) => holding(character, table(value))),
    warbandBank: [...itemCounts(table(sections.warbandBank), 'bags', 'bank', 'boundInBank')]
      .slice(0, LIMITS.items)
      .map(([itemId, count]) => ({ itemId, count })),
    ledgerEvents: sections.ledgerEvents
      .flatMap((event) => ledgerEvent(event, included))
      .slice(-LIMITS.ledgerEvents),
    income: ofIncluded(sections.income)
      .flatMap(([character, days]) =>
        Object.entries(table(days)).flatMap(([day, sources]) =>
          incomeRows(character, Number(day), table(sources)),
        ),
      )
      .slice(0, LIMITS.income),
    // The addon keeps the log oldest first: the newest entries are sent.
    salvageLog: sections.salvageLog
      .flatMap((entry) => salvageEntry(entry, included))
      .slice(-LIMITS.salvageLog),
  };
}

function holding(character: string, value: LuaTable): AddonPersonalSection['holdings'][number] {
  const bags = itemCounts(value, 'bags');
  const bank = itemCounts(value, 'bank', 'boundInBank');
  return {
    character,
    money: whole(value['money']),
    ...optional('seenAt', value['seenAt'] ?? value['bankSeenAt']),
    items: [...new Set([...bags.keys(), ...bank.keys()])]
      .slice(0, LIMITS.items)
      .map((itemId) => ({ itemId, bags: bags.get(itemId) ?? 0, bank: bank.get(itemId) ?? 0 })),
  };
}

function ledgerEvent(
  event: LuaTable,
  included: ReadonlySet<string>,
): AddonPersonalSectionLedgerEventsInner[] {
  const character = String(event['characterKey']);
  const kind = LEDGER_KINDS[String(event['kind'])];
  const itemId = whole(event['itemID']);
  if (!included.has(character) || !kind || itemId < 1) return [];
  return [
    {
      character,
      // Epoch milliseconds keep the addon's sub-second order of events.
      ts: typeof event['ts'] === 'number' ? Math.round(event['ts'] * 1000) : 0,
      kind,
      itemId,
      quantity: whole(event['quantity']),
      ...optional('unitCopper', event['unitCopper']),
      ...optional('totalCopper', event['totalCopper']),
      ...optional('depositCopper', event['depositCopper']),
      ...(typeof event['netCopper'] === 'number'
        ? { netCopper: Math.floor(event['netCopper']) }
        : {}),
      ...(typeof event['source'] === 'string' ? { source: event['source'].slice(0, 16) } : {}),
    },
  ];
}

/** A disenchant, mill or prospect; `who` becomes the private character key and is never contributed. */
function salvageEntry(
  entry: LuaTable,
  included: ReadonlySet<string>,
): AddonPersonalSectionSalvageLogInner[] {
  const character = String(entry['who']);
  const action = String(entry['a']);
  const [itemId, inputs, casts] = [whole(entry['id']), whole(entry['n']), whole(entry['c'])];
  const worths = table(entry['p']);
  const results = Object.entries(table(entry['r']))
    .map(([id, quantity]) => ({
      itemId: Number(id),
      quantity: whole(quantity),
      ...optional('worth', worths[id]),
    }))
    .filter(({ itemId: id, quantity }) => Number.isInteger(id) && id > 0 && quantity > 0)
    .slice(0, LIMITS.salvageResults);
  const valid = included.has(character) && ACTIONS.has(action) && typeof entry['t'] === 'number';
  if (!valid || itemId < 1 || inputs < 1 || casts < 1 || results.length === 0) return [];
  return [
    {
      character,
      ts: Math.round((entry['t'] as number) * 1000),
      action: action as Action,
      itemId,
      inputs,
      casts,
      ...optional('itemWorth', entry['w']),
      ...optional('scanAt', entry['pt']),
      results,
    },
  ];
}

/** One row per source; sources the API does not know are added to `other`. */
function incomeRows(
  character: string,
  day: number,
  sources: LuaTable,
): AddonPersonalSectionIncomeInner[] {
  const rows = new Map<Source, AddonPersonalSectionIncomeInner>();
  for (const [name, value] of Object.entries(sources)) {
    const source = (SOURCES.has(name) ? name : 'other') as Source;
    const row = rows.get(source) ?? { character, day, source, gain: 0, spend: 0 };
    row.gain += whole(table(value)['gain']);
    row.spend += whole(table(value)['spend']);
    rows.set(source, row);
  }
  return [...rows.values()];
}

/** Item id to count, summed over the given places (`bags`, `bank`, …) of a holding. */
function itemCounts(holding: LuaTable, ...places: string[]): Map<number, number> {
  const counts = new Map<number, number>();
  for (const place of places) {
    for (const [itemId, count] of Object.entries(table(holding[place]))) {
      const id = Number(itemId);
      if (Number.isInteger(id) && id > 0) counts.set(id, (counts.get(id) ?? 0) + whole(count));
    }
  }
  return counts;
}

function optional<K extends string>(
  key: K,
  value: LuaValue | undefined,
): Partial<Record<K, number>> {
  return typeof value === 'number' ? ({ [key]: whole(value) } as Record<K, number>) : {};
}

/** A non-negative integer; the addon saves fractional seconds and leaves values out. */
function whole(value: LuaValue | undefined): number {
  return typeof value === 'number' && Number.isFinite(value) ? Math.max(0, Math.floor(value)) : 0;
}

function table(value: LuaValue | undefined): LuaTable {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? value : {};
}
