import { AddonImportRequestFormats } from '@api/generated';

import { detectGameVersion } from './auction-helper-file-processor';
import { LuaValue } from './lua-assignment-processor';
import { SavedVariablesPath, parseSavedVariables } from './saved-variables-parser';

type LuaTable = { readonly [key: string]: LuaValue };
/** Which parts of each saved global are read: `true` keeps everything below, `*` matches any key. */
type Keep = true | { readonly [key: string]: Keep };

/**
 * The Tradewright files that are read, with the saved globals and the formatVersions each may have.
 * AuctionDB format 5 keys Forever scans by auction house ("<region>:ah<id>:<item>").
 */
export const TRADEWRIGHT_FILES = {
  'tradewright_auctiondata.lua': { auctionData: ['TradewrightAuctionDB', [4, 5]] },
  'tradewright_inventory.lua': { inventory: ['TradewrightInventoryDB', [1]] },
  'tradewright_professions.lua': { professions: ['TradewrightProfessionsDB', [1]] },
  'tradewright.lua': { core: ['TradewrightDB', [2]], sources: ['TradewrightSourcesDB', [1, 2]] },
} as const satisfies Record<string, Record<string, readonly [string, readonly number[]]>>;

/** Ledger event fields that are read; buyer and item names are not. */
const LEDGER_EVENT_FIELDS: Keep = Object.fromEntries(
  [
    'characterKey',
    'ts',
    'kind',
    'itemID',
    'quantity',
    'unitCopper',
    'totalCopper',
    'netCopper',
    'depositCopper',
    'consignmentCopper',
    'source',
  ].map((field) => [field, true]),
);
/** Salvage log fields that are read (see the addon's Tradewright_SalvageLogLogic.lua). */
const SALVAGE_FIELDS: Keep = Object.fromEntries(
  ['t', 'a', 'id', 'n', 'c', 'r', 'w', 'p', 'pt', 'who'].map((field) => [field, true]),
);
const FACTIONS = new Set(['alliance', 'horde']);
/** The addon's `meta.ruleset.id` of Forever characters, as ruleset slugs. */
export const RULESETS: Readonly<Record<number, string>> = {
  1: 'pvp',
  2: 'normal',
  3: 'rp',
  4: 'hardcore',
  15: 'rp-pvp',
};

/** Only these parts are converted; settings, indexes, caches and names of other players are never read. */
const KEEP: Keep = {
  TradewrightAuctionDB: {
    formatVersion: true,
    addonVersion: true,
    auction: { snapshot: true, itemDepositPerUnit: true },
  },
  TradewrightInventoryDB: {
    formatVersion: true,
    addonVersion: true,
    holdings: true,
    warbandBank: true,
    walletHistory: true,
    ledger: { events: { '*': LEDGER_EVENT_FIELDS }, income: true },
    salvageLog: { '*': SALVAGE_FIELDS },
  },
  TradewrightProfessionsDB: {
    formatVersion: true,
    addonVersion: true,
    characters: {
      '*': { meta: { faction: true, build: true, ruleset: { id: true } }, professions: true },
    },
  },
  TradewrightDB: { formatVersion: true, addonVersion: true, meta: { lastLoad: { build: true } } },
  TradewrightSourcesDB: {
    formatVersion: true,
    collectorID: true,
    epoch: true,
    npcs: true,
    profiles: true,
    texts: true,
    objects: true,
    sold: true,
    taught: true,
    ranks: true,
    recipeItems: true,
    tallies: true,
    yields: true,
    builds: true,
    epochBuilds: true,
    dungeons: true,
    instances: true,
  },
};
const SALE_OUTCOMES = new Set(['sell', 'expired', 'cancelled']);

export const TRADEWRIGHT_ERRORS = {
  noFiles: 'TRADEWRIGHT_NO_FILES',
  professionsMissing: 'TRADEWRIGHT_PROFESSIONS_MISSING',
  duplicateFile: 'TRADEWRIGHT_DUPLICATE_FILE',
  unsupportedFormat: 'TRADEWRIGHT_UNSUPPORTED_FORMAT',
} as const;

/** An error code (the message) and the file it is about; game version errors use `GAME_VERSION_ERRORS`. */
export class TradewrightUploadError extends Error {
  constructor(
    code: string,
    readonly fileName: string | null = null,
  ) {
    super(code);
    this.name = 'TradewrightUploadError';
  }
}

/**
 * `ruleset` is the Forever ruleset slug when the addon saved it (newer versions); `professions` the skill line ids of
 * the character's professions when it has any.
 */
export type TradewrightCharacter = Readonly<{
  name: string;
  realm: string;
  faction: string;
  ruleset?: string;
  professions?: number[];
}>;

export type TradewrightCounts = Readonly<{
  characters: number;
  itemsHeld: number;
  ledgerEvents: number;
  vendorItems: number;
  lootCounts: number;
  yields: number;
  saleOutcomes: number;
  recipes: number;
}>;

/** Parsed and stripped sections the section uploads map (#141 personal, #142 contributions). */
export type TradewrightSections = Readonly<{
  holdings: LuaTable;
  warbandBank: LuaTable | null;
  ledgerEvents: readonly LuaTable[];
  income: LuaTable;
  salvageLog: readonly LuaTable[];
  walletHistory: LuaTable;
  sources: LuaTable | null;
  scans: LuaTable | null;
  /** Auction deposit per unit by item id (`TradewrightAuctionDB.auction.itemDepositPerUnit`). */
  itemDeposits?: LuaTable;
  professionsByCharacter: LuaTable;
}>;

export type TradewrightFile = Readonly<{ name: string; size: number; format: number }>;

export type TradewrightUpload = Readonly<{
  gameVersion: 'retail' | 'forever';
  addonVersion: string;
  formats: AddonImportRequestFormats;
  collectorId: string | null;
  characters: readonly TradewrightCharacter[];
  files: readonly TradewrightFile[];
  counts: TradewrightCounts;
  sections: TradewrightSections;
}>;

/** Whether `fileName` is one of the Tradewright files that are read (backups and other addons are not). */
export function isTradewrightFile(fileName: string): boolean {
  return Object.hasOwn(TRADEWRIGHT_FILES, fileName.toLowerCase());
}

/** Reads the Tradewright files of a SavedVariables folder; throws a `TradewrightUploadError` on refusal. */
export async function readTradewrightFiles(files: readonly File[]): Promise<TradewrightUpload> {
  const sources: { name: string; size: number; text: string }[] = [];
  for (const file of files.filter((candidate) => isTradewrightFile(candidate.name))) {
    if (sources.some((source) => source.name.toLowerCase() === file.name.toLowerCase())) {
      throw new TradewrightUploadError(TRADEWRIGHT_ERRORS.duplicateFile, file.name);
    }
    sources.push({ name: file.name, size: file.size, text: await file.text() });
  }
  return buildTradewrightUpload(sources);
}

export function buildTradewrightUpload(
  sources: readonly Readonly<{ name: string; size: number; text: string }>[],
): TradewrightUpload {
  const saved: Record<string, LuaTable | undefined> = {};
  const formats: Record<string, number> = {};
  const files = sources.map(({ name, size, text }) => {
    const globals = parseSavedVariables(text, skipUnread);
    let format = 0;
    for (const [section, [global, accepted]] of Object.entries(
      TRADEWRIGHT_FILES[name.toLowerCase() as keyof typeof TRADEWRIGHT_FILES],
    )) {
      const table = globals[global] as LuaTable | undefined;
      if (!table) continue;
      const version = table['formatVersion'];
      if (typeof version !== 'number' || !(accepted as readonly number[]).includes(version)) {
        throw new TradewrightUploadError(TRADEWRIGHT_ERRORS.unsupportedFormat, name);
      }
      saved[global] = table;
      format = version;
      if (section !== 'core') formats[section] = version;
    }
    return { name, size, format };
  });
  const professions = saved['TradewrightProfessionsDB'];
  if (!professions) throw new TradewrightUploadError(TRADEWRIGHT_ERRORS.professionsMissing);
  const professionCharacters = table(professions['characters']);
  const gameVersion = detectGameVersion([
    ...Object.values(professionCharacters).map((character) =>
      interfaceVersion(table(table(character)['meta'])['build']),
    ),
    ...(saved['TradewrightDB'] ? [interfaceVersion(lastLoadBuild(saved['TradewrightDB']))] : []),
  ]);
  const inventory = saved['TradewrightInventoryDB'] ?? {};
  const ledger = table(inventory['ledger']);
  const sourcesDb = saved['TradewrightSourcesDB'] ?? null;
  const sections: TradewrightSections = {
    holdings: table(inventory['holdings']),
    warbandBank: (inventory['warbandBank'] as LuaTable | undefined) ?? null,
    ledgerEvents: list(ledger['events']) as LuaTable[],
    income: table(ledger['income']),
    salvageLog: list(inventory['salvageLog']) as LuaTable[],
    walletHistory: table(inventory['walletHistory']),
    sources: sourcesDb,
    scans: (table(saved['TradewrightAuctionDB']?.['auction'])['snapshot'] as LuaTable) ?? null,
    itemDeposits: table(table(saved['TradewrightAuctionDB']?.['auction'])['itemDepositPerUnit']),
    professionsByCharacter: Object.fromEntries(
      Object.entries(professionCharacters).map(([key, character]) => [
        key,
        table(character)['professions'] ?? {},
      ]),
    ),
  };
  // Keys are `characterKey(name, realm)`: the name has no dash, the realm may.
  const characters = Object.entries(professionCharacters).flatMap(([key, character]) => {
    const separator = key.indexOf('-');
    if (separator < 1) return [];
    const meta = table(table(character)['meta']);
    const faction = String(meta['faction']).toLowerCase();
    const ruleset = RULESETS[Number(table(meta['ruleset'])['id'])];
    const professions = Object.keys(table(table(character)['professions']))
      .map(Number)
      .filter((id) => Number.isInteger(id) && id > 0);
    return [
      {
        name: key.slice(0, separator),
        realm: key.slice(separator + 1),
        faction: FACTIONS.has(faction) ? faction : 'neutral',
        ...(ruleset ? { ruleset } : {}),
        ...(professions.length ? { professions } : {}),
      },
    ];
  });
  return {
    gameVersion,
    addonVersion: addonVersion(saved),
    formats,
    collectorId: typeof sourcesDb?.['collectorID'] === 'string' ? sourcesDb['collectorID'] : null,
    characters,
    files,
    counts: countSections(sections, characters.length),
    sections,
  };
}

/** The addon's character key (`TradewrightProfessionsDB.characters`, holdings, ledger): "Name-Realm". */
export function characterKey(name: string, realm: string): string {
  return `${name}-${realm}`;
}

function skipUnread(path: SavedVariablesPath): boolean {
  let keep: Keep = KEEP;
  for (const key of path) {
    if (keep === true) return false;
    const next: Keep | undefined = Object.hasOwn(keep, key) ? keep[key] : keep['*'];
    if (next === undefined) return true;
    keep = next;
  }
  return false;
}

function countSections(sections: TradewrightSections, characters: number): TradewrightCounts {
  const sources = sections.sources ?? {};
  const holdings = [...Object.values(sections.holdings), sections.warbandBank ?? {}].map(table);
  return {
    characters,
    itemsHeld: sum(holdings, (holding) =>
      sum(['bags', 'bank', 'boundInBank'], (place) => size(holding[place])),
    ),
    ledgerEvents: sections.ledgerEvents.length,
    vendorItems: sum(Object.values(table(sources['sold'])), size),
    lootCounts: sum(list(sources['tallies']), (epoch) =>
      sum(Object.values(table(epoch)), (tally) => size(table(tally)['items'])),
    ),
    yields: sum(list(sources['yields']), size),
    saleOutcomes: sections.ledgerEvents.filter(
      (event) => event['source'] === 'mail' && SALE_OUTCOMES.has(String(event['kind'])),
    ).length,
    recipes: sum(Object.values(sections.professionsByCharacter), (professions) =>
      sum(Object.values(table(professions)), (profession) => size(table(profession)['recipes'])),
    ),
  };
}

function addonVersion(saved: Record<string, LuaTable | undefined>): string {
  const version = Object.values(saved).find(
    (global) => typeof global?.['addonVersion'] === 'string',
  );
  return String(version?.['addonVersion'] ?? 'unknown').slice(0, 32);
}

function lastLoadBuild(core: LuaTable): LuaValue | undefined {
  return table(table(core['meta'])['lastLoad'])['build'];
}

function interfaceVersion(build: LuaValue | undefined): number | null {
  const version = table(build)['interfaceVersion'];
  return typeof version === 'number' ? version : null;
}

/** A Lua table as an object; empty Lua tables are read as `[]`, so arrays and other values become `{}`. */
function table(value: LuaValue | undefined): LuaTable {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? value : {};
}

function list(value: LuaValue | undefined): readonly LuaValue[] {
  if (Array.isArray(value)) return value;
  return Object.values(table(value));
}

function size(value: LuaValue | undefined): number {
  return list(value).length;
}

function sum<T>(values: readonly T[], count: (value: T) => number): number {
  return values.reduce((total, value) => total + count(value), 0);
}
