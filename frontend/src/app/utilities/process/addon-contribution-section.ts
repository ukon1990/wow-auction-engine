import {
  AddonContributionSection,
  AddonContributionSectionDungeonsInnerNpcsInner,
  AddonContributionSectionLootInner,
  AddonContributionSectionSalesInner,
  AddonContributionSectionScansRowsInner,
  AddonPlace,
  NormalizedAuctionHelperRecipe,
  NpcFacts,
  NpcReaction,
} from '@api/generated';

import { toApiRecipe } from './auction-helper-file-processor';
import { professionRecipes } from './auction-helper-lua-adapters';
import { LuaValue } from './lua-assignment-processor';
import { TradewrightCharacter, TradewrightSections } from './tradewright-upload';

type LuaTable = { readonly [key: string]: LuaValue };
type Section = AddonContributionSection;

/** The `maxItems` of `AddonContributionSection`. */
const LIMITS = {
  rows: 50_000,
  vendorItems: 100_000,
  loot: 200_000,
  yields: 100_000,
  sales: 200_000,
  scans: 200_000,
  recipes: 20_000,
  places: 500,
  lootItems: 500,
  yieldItems: 200,
  epochBuilds: 10_000,
  dungeons: 20_000,
  dungeonNpcs: 1000,
  /** The server's cap on mob rows over all dungeon runs. */
  dungeonNpcsTotal: 200_000,
  instances: 5000,
  itemDeposits: 100_000,
};
const MAX_NAME = 128;
const LOOT_KINDS: Readonly<Record<string, AddonContributionSectionLootInner.SourceKindEnum>> = {
  n: 'kill',
  g: 'gather',
  p: 'pickpocket',
  o: 'object',
  f: 'fishing',
};
const SALE_KINDS: Readonly<Record<string, AddonContributionSectionSalesInner.KindEnum>> = {
  sell: 'sell',
  expired: 'expired',
  cancelled: 'cancel',
};
/** The addon's `NpcInfoLogic.CLASS_CODES` and `SKIN_CODES`. */
const CLASSIFICATIONS: readonly NpcFacts.ClassificationEnum[] = [
  'elite',
  'rare',
  'rareElite',
  'worldBoss',
];
const SKINS: readonly NpcFacts.SkinEnum[] = ['leather', 'herb', 'ore', 'engineering'];
/** `UnitReaction` 1 hated … 8 exalted, by index. */
const REACTIONS: readonly (NpcReaction | undefined)[] = [
  undefined,
  ...([
    'hostile',
    'hostile',
    'hostile',
    'neutral',
    'friendly',
    'friendly',
    'friendly',
    'friendly',
  ] as const),
];
const MAX_LEVEL = 255;
/** The schema's `maximum` of a deposit, copper. */
const MAX_DEPOSIT = 1_000_000_000;
const MAX_SEEN = 1000;
const MAX_KIND = 64;
const MAX_YIELD_KEY = 48;
const HOUR_MS = 3_600_000;
const DAY_SECONDS = 24 * 3600;
const SCAN_MAX_AGE_SECONDS = 14 * DAY_SECONDS;
/** The addon's `GetCurrentRegion()` number per region, the first part of a scan key. */
const REGION_NUMBERS: Readonly<Record<string, number>> = { us: 1, kr: 2, eu: 3, tw: 4 };
const YIELD_KEY = /^(p|m):\d+$|^d:\d+:\d+:[WA]:\d+$/;
/** A patch as `GetBuildInfo` gives it, "1.60.1". */
const VERSION = /^\d{1,3}\.\d{1,3}\.\d{1,3}$/;

/**
 * The anonymous part of an upload: the sightings store, mailed sale outcomes and the latest auction scan.
 * Sightings kept under "name:<npc>" keys are skipped (they wait for the NPC's id); sales carry no
 * character, realm or buyer; scans are kept for the upload's [region], and Forever scans need the
 * house they come from ([foreverHouse]). Rows seen more than a day after [nowMs] are dropped.
 */
export function contributionSection(
  sections: TradewrightSections,
  { region, foreverHouse }: Readonly<{ region?: string; foreverHouse?: string | null }> = {},
  nowMs = Date.now(),
): Section {
  const sources = sections.sources ?? {};
  const now = nowMs / 1000;
  const seen = <T extends { seenAt: number }>(row: T) => row.seenAt <= now + DAY_SECONDS;
  let npcTotal = 0;
  return {
    ...(sections.scans
      ? {
          scans: {
            ...(foreverHouse ? { foreverHouse } : {}),
            rows: scans(
              sections.scans,
              now - SCAN_MAX_AGE_SECONDS,
              region && REGION_NUMBERS[region],
            ).filter(seen),
          },
        }
      : {}),
    npcs: ids(sources['npcs'])
      .map(([npcId, npc]) => ({
        npcId,
        ...text('name', npc['name']),
        ...text('faction', npc['faction'], 16),
        ...npcFacts(npc, list(sources['profiles']), list(sources['texts'])),
        places: places(npc['places']),
        ...(npc['seenPlaces'] ? { seenPlaces: places(npc['seenPlaces']) } : {}),
      }))
      .slice(0, LIMITS.rows),
    objects: ids(sources['objects'])
      .map(([objectId, object]) => ({
        objectId,
        ...text('name', object['name']),
        places: places(object['places']),
      }))
      .slice(0, LIMITS.rows),
    vendorItems: ids(sources['sold'])
      .flatMap(([itemId, npcs]) =>
        ids(npcs).map(([npcId, sold]) => ({
          npcId,
          itemId,
          price: Math.max(0, number(sold['price'])),
          ...(typeof sold['limited'] === 'number' ? { limited: whole(sold['limited']) } : {}),
          seenAt: whole(sold['seenAt']),
        })),
      )
      .filter(seen)
      .slice(0, LIMITS.vendorItems),
    trainers: [...trainers(sources['taught'], 'taught'), ...trainers(sources['ranks'], 'rank')]
      .filter(seen)
      .slice(0, LIMITS.rows),
    recipeItems: Object.entries(table(sources['recipeItems']))
      .filter(([recipeName, itemId]) => validName(recipeName) && whole(itemId) > 0)
      .map(([recipeName, itemId]) => ({ recipeName, itemId: whole(itemId) }))
      .slice(0, LIMITS.rows),
    loot: mergeLoot(
      epochs(sources['tallies']).flatMap(([epoch, tallies]) =>
        Object.entries(table(tallies)).flatMap(([sourceKey, value]) =>
          loot(epoch, sourceKey, table(value)),
        ),
      ),
    ).slice(0, LIMITS.loot),
    yields: epochs(sources['yields'])
      .flatMap(([epoch, yields]) =>
        Object.entries(table(yields))
          .filter(([key]) => key.length <= MAX_YIELD_KEY && YIELD_KEY.test(key))
          .map(([key, value]) => yieldRow(epoch, key, table(value))),
      )
      .slice(0, LIMITS.yields),
    epochBuilds: epochBuilds(sources),
    dungeons: epochs(sources['dungeons'])
      .flatMap(([epoch, dungeons]) =>
        ids(dungeons).map(([instanceId, run]) => ({
          epoch,
          instanceId,
          runs: whole(run['runs']),
          npcs: dungeonNpcs(table(run['seen']), table(run['looted'])),
        })),
      )
      .filter((run) => run.runs > 0 && (npcTotal += run.npcs.length) <= LIMITS.dungeonNpcsTotal)
      .slice(0, LIMITS.dungeons),
    instances: ids(sources['instances'], true)
      .flatMap(([instanceId, name]) =>
        typeof name === 'string' && name ? [{ instanceId, name: name.slice(0, MAX_NAME) }] : [],
      )
      .slice(0, LIMITS.instances),
    sales: sections.ledgerEvents
      .flatMap((event): AddonContributionSectionSalesInner[] => {
        const kind = SALE_KINDS[String(event['kind'])];
        const itemId = whole(event['itemID']);
        const quantity = whole(event['quantity']);
        if (event['source'] !== 'mail' || !kind || itemId < 1 || quantity < 1) return [];
        return [
          {
            // Epoch milliseconds at the start of the hour: the exact second could identify the seller.
            ts: Math.floor((number(event['ts']) * 1000) / HOUR_MS) * HOUR_MS,
            itemId,
            kind,
            quantity,
            ...(typeof event['unitCopper'] === 'number'
              ? { unitCopper: whole(event['unitCopper']) }
              : {}),
          },
        ];
      })
      .slice(-LIMITS.sales),
    itemDeposits: ids(sections.itemDeposits, true)
      .flatMap(([itemId, deposit]) => {
        const value = number(deposit);
        return value > 0 && value <= MAX_DEPOSIT ? [{ itemId, deposit: value }] : [];
      })
      .slice(0, LIMITS.itemDeposits),
    recipes: recipes(sections.professionsByCharacter),
  };
}

/** Each recipe once, the most complete copy across characters (as the profession import picks it). */
function recipes(professionsByCharacter: LuaTable): NormalizedAuctionHelperRecipe[] {
  const best = new Map<number, NormalizedAuctionHelperRecipe>();
  for (const recipe of Object.values(professionsByCharacter)
    .flatMap(professionRecipes)
    .map(toApiRecipe)) {
    const current = best.get(recipe.recipeId);
    if (!current || completeness(recipe) > completeness(current)) best.set(recipe.recipeId, recipe);
  }
  return [...best.values()].slice(0, LIMITS.recipes);
}

/** `recipeCompletenessScore` of the backend profession import. */
function completeness(recipe: NormalizedAuctionHelperRecipe): number {
  return (
    (recipe.craftedItemId != null ? 4 : 0) +
    recipe.qualityOutputItemIds.length * 3 +
    recipe.reagentSlots.reduce(
      (score, slot) => score + (slot.reagents.length > 0 ? 2 : 0) + slot.reagents.length,
      0,
    ) +
    (recipe.baseSkill != null ? 1 : 0) +
    (recipe.qualityThresholds.length > 0 ? 1 : 0)
  );
}

/**
 * The Forever house the scans come from, "<ruleset>-<faction>", when every character shares one ruleset
 * ([rulesets] by realm) and one faction; otherwise null and the player is asked.
 */
export function foreverScanHouse(
  characters: readonly TradewrightCharacter[],
  rulesets: Readonly<Partial<Record<string, string>>>,
): string | null {
  const houses = new Set(
    characters.map(({ realm, faction }) =>
      rulesets[realm] && faction !== 'neutral' ? `${rulesets[realm]}-${faction}` : null,
    ),
  );
  const [house] = houses;
  return houses.size === 1 ? (house ?? null) : null;
}

/**
 * Plain items ("<region>:<realm>:<item>", Forever "<region>:ah<house>:<item>") and commodities
 * ("<region>:<item>") seen since [since], in region [regionNumber] when it is known. Variants
 * ("…:<item>:<ilvl>:<suffix>:<pet>") are skipped. Forever commodities carry no house; they get the
 * house of the item rows when those all come from one.
 */
function scans(
  snapshot: LuaTable,
  since: number,
  regionNumber: number | undefined | '',
): AddonContributionSectionScansRowsInner[] {
  const keyed = (value: LuaValue | undefined, parts: number) =>
    Object.entries(table(value)).flatMap(([key, entry]) => {
      const house = /^ah(\d+)$/.exec(key.split(':')[1] ?? '')?.[1];
      const ids = key.split(':').map((part, index) => (index === 1 && house ? 0 : Number(part)));
      const scan = table(entry);
      const itemId = ids[parts - 1];
      if (ids.length !== parts || ids.some(Number.isNaN) || !validId(itemId)) return [];
      if (whole(scan['p']) < 1) return [];
      if (number(scan['t']) < since || (regionNumber && ids[0] !== regionNumber)) return [];
      return [
        {
          ...(parts === 3 ? { realmId: whole(ids[1]) } : {}),
          ...(house ? { foreverAuctionHouseId: Number(house) } : {}),
          itemId,
          price: whole(scan['p']),
          quantity: whole(scan['q']),
          seenAt: whole(scan['t']),
        },
      ];
    });
  const items = keyed(snapshot['items'], 3);
  const houses = new Set(items.map((row) => row.foreverAuctionHouseId));
  const [house] = houses;
  const commodities = keyed(snapshot['commodities'], 2).map((row) =>
    houses.size === 1 && house ? { ...row, foreverAuctionHouseId: house } : row,
  );
  return [...commodities, ...items].slice(0, LIMITS.scans);
}

function trainers(value: LuaValue | undefined, kind: 'taught' | 'rank'): Section['trainers'] {
  return ids(value).flatMap(([skillLineId, services]) =>
    Object.entries(services)
      .filter(([service]) => validName(service))
      .flatMap(([service, terms]) => {
        const row = table(terms);
        return ids(row['npcs']).map(([npcId]) => ({
          npcId,
          skillLineId,
          service,
          kind,
          ...(typeof row['skillRequired'] === 'number'
            ? { skillRequired: whole(row['skillRequired']) }
            : {}),
          ...(typeof row['cost'] === 'number' ? { cost: whole(row['cost']) } : {}),
          seenAt: whole(row['seenAt']),
        }));
      }),
  );
}

function loot(
  epoch: number,
  sourceKey: string,
  tally: LuaTable,
): AddonContributionSectionLootInner[] {
  // A difficulty suffix ("@<difficulty>", "@8:<keystone>", "@208:<tier>") is merged into the source;
  // drop rates per difficulty could be a later feature.
  const match = /^([ngpof])(\d+)(?:@\d+(?::\d+)?)?$/.exec(sourceKey);
  const sourceId = Number(match?.[2]);
  if (!match || !validId(sourceId)) return [];
  return [
    {
      epoch,
      sourceKind: LOOT_KINDS[match[1]],
      sourceId,
      opened: whole(tally['opened']),
      ...(typeof tally['coin'] === 'number' ? { coin: whole(tally['coin']) } : {}),
      items: ids(tally['items'], true)
        .map(([itemId, count]) => {
          // A number counts loots that each held one; a table is `{ held, amount }`.
          const counted = typeof count === 'number' ? { held: count, amount: count } : table(count);
          return { itemId, held: whole(counted['held']), amount: whole(counted['amount']) };
        })
        .slice(0, LIMITS.lootItems),
    },
  ];
}

/** One row per epoch and source: tallies of the same source under several difficulties are summed. */
function mergeLoot(rows: AddonContributionSectionLootInner[]): AddonContributionSectionLootInner[] {
  const merged = new Map<string, AddonContributionSectionLootInner>();
  for (const row of rows) {
    const key = `${row.epoch}:${row.sourceKind}:${row.sourceId}`;
    const current = merged.get(key);
    if (!current) {
      merged.set(key, row);
      continue;
    }
    const items = new Map(current.items.map((item) => [item.itemId, item]));
    for (const { itemId, held, amount } of row.items) {
      const known = items.get(itemId);
      items.set(itemId, {
        itemId,
        held: held + (known?.held ?? 0),
        amount: amount + (known?.amount ?? 0),
      });
    }
    const coin =
      current.coin === undefined && row.coin === undefined
        ? {}
        : { coin: (current.coin ?? 0) + (row.coin ?? 0) };
    merged.set(key, {
      ...current,
      ...coin,
      opened: current.opened + row.opened,
      items: [...items.values()].slice(0, LIMITS.lootItems),
    });
  }
  return [...merged.values()];
}

function yieldRow(epoch: number, key: string, record: LuaTable): Section['yields'][number] {
  const hits = table(record['hits']);
  return {
    epoch,
    key,
    casts: whole(record['casts']),
    ...(typeof record['inputs'] === 'number' ? { inputs: whole(record['inputs']) } : {}),
    ...(typeof record['single'] === 'number' ? { single: whole(record['single']) } : {}),
    items: ids(record['items'], true)
      .map(([itemId, amount]) => ({
        itemId,
        amount: whole(amount),
        ...(typeof hits[itemId] === 'number' ? { hits: whole(hits[itemId]) } : {}),
      }))
      .slice(0, LIMITS.yieldItems),
  };
}

/** Mobs met and looted in a dungeon's runs, keyed by NPC id. */
function dungeonNpcs(
  seen: LuaTable,
  looted: LuaTable,
): AddonContributionSectionDungeonsInnerNpcsInner[] {
  const npcIds = new Set([...ids(seen, true), ...ids(looted, true)].map(([npcId]) => npcId));
  return [...npcIds]
    .map((npcId) => ({ npcId, seen: whole(seen[npcId]), looted: whole(looted[npcId]) }))
    .slice(0, LIMITS.dungeonNpcs);
}

/** The game build of each epoch: `epochBuilds[epoch]` is the 1-based index of `{ build, version }` in `builds`. */
function epochBuilds(sources: LuaTable): Section['epochBuilds'] {
  const builds = list(sources['builds']);
  return epochs(sources['epochBuilds'])
    .flatMap(([epoch, index]) => {
      const [build, version] = list(builds[whole(index) - 1]);
      return validId(build) && typeof version === 'string' && VERSION.test(version)
        ? [{ epoch, build: build as number, version }]
        : [];
    })
    .slice(0, LIMITS.epochBuilds);
}

/**
 * What the addon read about an NPC (`Tradewright_NpcInfoLogic.lua`): its level range, its profile with texts
 * resolved, and the most seen at once and within ten minutes over its maps. Unknown or invalid values are left out.
 */
function npcFacts(
  npc: LuaTable,
  profiles: readonly LuaValue[],
  texts: readonly LuaValue[],
): { facts?: NpcFacts } {
  const profile = table(profiles[whole(npc['profile']) - 1]);
  const textOf = (key: string, max = MAX_KIND) => {
    const value = texts[whole(profile[key]) - 1];
    return typeof value === 'string' && value ? value.slice(0, max) : undefined;
  };
  const level = (value: LuaValue | undefined) =>
    Number.isInteger(value) && (value as number) >= -1 && (value as number) <= MAX_LEVEL
      ? (value as number)
      : undefined;
  const most = (value: LuaValue | undefined) =>
    Math.min(MAX_SEEN, Math.max(0, ...Object.values(table(value)).map(whole))) || undefined;
  const reaction = whole(profile['reaction']);
  const typeId = whole(profile['type']);
  const facts: NpcFacts = {
    title: textOf('title', MAX_NAME),
    levelMin: level(npc['levelMin'] ?? npc['level']),
    levelMax: level(npc['levelMax'] ?? npc['level']),
    classification: CLASSIFICATIONS[whole(profile['class']) - 1],
    creatureTypeId: typeId >= 1 && typeId <= MAX_LEVEL ? typeId : undefined,
    creatureType: textOf('typeText'),
    family: textOf('familyText'),
    race: textOf('race'),
    skin: SKINS[whole(profile['skin']) - 1],
    reactionAlliance: REACTIONS[Math.floor(reaction / 10) % 10],
    reactionHorde: REACTIONS[reaction % 10],
    seenAtOnce: most(npc['seenAtOnce']),
    seenInWindow: most(npc['seenInWindow']),
  };
  const known = Object.entries(facts).filter(([, value]) => value !== undefined);
  return known.length ? { facts: Object.fromEntries(known) } : {};
}

function places(value: LuaValue | undefined): AddonPlace[] {
  return list(value)
    .flatMap((place) => {
      const [mapId, across, down] = list(place);
      const inMap = (share: LuaValue | undefined) =>
        typeof share === 'number' && share >= 0 && share <= 1;
      return validId(mapId) && inMap(across) && inMap(down)
        ? [{ mapId: mapId as number, x: across as number, y: down as number }]
        : [];
    })
    .slice(0, LIMITS.places);
}

/** Entries under numeric id keys; "name:<npc>" and other keys are skipped. */
function ids(value: LuaValue | undefined, raw: true): [number, LuaValue][];
function ids(value: LuaValue | undefined): [number, LuaTable][];
function ids(value: LuaValue | undefined, raw = false): [number, LuaValue][] {
  return Object.entries(table(value)).flatMap(([key, entry]) =>
    validId(Number(key)) && /^\d+$/.test(key) ? [[Number(key), raw ? entry : table(entry)]] : [],
  );
}

/** Epoch tables are Lua lists: the epoch is the 1-based index, or the key once epochs are pruned. */
function epochs(value: LuaValue | undefined): [number, LuaValue][] {
  if (Array.isArray(value)) return value.map((entry, index) => [index + 1, entry]);
  return Object.entries(table(value)).flatMap(([key, entry]) =>
    /^\d+$/.test(key) && Number(key) >= 1 ? [[Number(key), entry]] : [],
  );
}

function text<K extends string>(key: K, value: LuaValue | undefined, max = MAX_NAME) {
  return typeof value === 'string' && value
    ? ({ [key]: value.slice(0, max) } as Record<K, string>)
    : {};
}

function validName(name: string): boolean {
  return name.length > 0 && name.length <= MAX_NAME;
}

function validId(id: LuaValue | undefined): boolean {
  return typeof id === 'number' && Number.isInteger(id) && id >= 1 && id <= 2_147_483_647;
}

function number(value: LuaValue | undefined): number {
  return typeof value === 'number' && Number.isFinite(value) ? value : 0;
}

function whole(value: LuaValue | undefined): number {
  return Math.max(0, Math.floor(number(value)));
}

function table(value: LuaValue | undefined): LuaTable {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? value : {};
}

function list(value: LuaValue | undefined): readonly LuaValue[] {
  return Array.isArray(value) ? value : Object.values(table(value));
}
