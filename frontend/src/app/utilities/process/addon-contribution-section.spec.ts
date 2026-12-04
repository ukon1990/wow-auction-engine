import { contributionSection, foreverScanHouse } from './addon-contribution-section';
import { LuaValue } from './lua-assignment-processor';
import { TradewrightSections } from './tradewright-upload';

function sections(overrides: Partial<TradewrightSections> = {}): TradewrightSections {
  return {
    holdings: {},
    warbandBank: null,
    ledgerEvents: [],
    income: {},
    salvageLog: [],
    walletHistory: {},
    sources: null,
    scans: null,
    professionsByCharacter: {},
    ...overrides,
  };
}

describe('contributionSection', () => {
  it('sends nothing without a sightings store', () => {
    expect(contributionSection(sections())).toEqual({
      npcs: [],
      objects: [],
      vendorItems: [],
      trainers: [],
      recipeItems: [],
      loot: [],
      yields: [],
      epochBuilds: [],
      dungeons: [],
      instances: [],
      sales: [],
      itemDeposits: [],
      recipes: [],
    });
  });

  it('sends dungeon runs per epoch with mobs met or looted, and the named instances', () => {
    const { dungeons, instances } = contributionSection(
      sections({
        sources: {
          dungeons: [
            {
              '1209': {
                runs: 3.7,
                seen: { '1001': 9, '1002': 4 },
                looted: { '1001': 8, '1003': 2 },
              },
              'name:x': { runs: 1 },
            },
            { '1210': { runs: 1 }, '1211': { runs: 0, looted: { '1001': 1 } } },
          ],
          instances: { '1209': 'The Rookery', '1210': 'x'.repeat(200), '1211': 7, '1212': '' },
        },
      }),
    );

    expect(dungeons).toEqual([
      {
        epoch: 1,
        instanceId: 1209,
        runs: 3,
        npcs: [
          { npcId: 1001, seen: 9, looted: 8 },
          { npcId: 1002, seen: 4, looted: 0 },
          { npcId: 1003, seen: 0, looted: 2 },
        ],
      },
      { epoch: 2, instanceId: 1210, runs: 1, npcs: [] },
    ]);
    expect(instances).toEqual([
      { instanceId: 1209, name: 'The Rookery' },
      { instanceId: 1210, name: 'x'.repeat(128) },
    ]);
  });

  it('stops adding dungeon runs at 200000 mobs in all', () => {
    const seen = Object.fromEntries(Array.from({ length: 1000 }, (_, index) => [index + 1, 1]));
    const runs = Object.fromEntries(
      Array.from({ length: 201 }, (_, index) => [index + 1, { runs: 1, seen }]),
    );

    const { dungeons } = contributionSection(sections({ sources: { dungeons: [runs] } }));

    expect(dungeons).toHaveLength(200);
  });

  it('never sends the salvage log or its character', () => {
    const salvageLog = [
      { t: 1, a: 'mill', id: 2449, n: 5, c: 1, who: 'Ane-Draenor', r: { '39151': 4 } },
    ];

    const sent = JSON.stringify(contributionSection(sections({ salvageLog })));

    expect(sent).not.toContain('Ane-Draenor');
    expect(sent).not.toContain('2449');
  });

  it('sends each recipe once, the most complete copy, without the characters', () => {
    const recipe = (reagents: LuaValue) => ({
      recipeID: 2840,
      info: { recipeID: 2840, name: 'Copper Bar' },
      schematic: { reagentSlotSchematics: reagents },
    });
    const { recipes } = contributionSection(
      sections({
        professionsByCharacter: {
          'Una-Ravencrest': { '186': { skillLineID: 186, recipes: { '2840': recipe({}) } } },
          'Bob-Ravencrest': {
            '186': {
              skillLineID: 186,
              recipes: {
                '2840': recipe([{ quantityRequired: 1, reagents: [{ itemID: 2770 }] }]),
                '2841': { info: { recipeID: 2841, name: 'Bronze Bar' } },
              },
            },
          },
        },
      }),
    );

    expect(recipes?.map(({ recipeId, reagentSlots }) => [recipeId, reagentSlots.length])).toEqual([
      [2840, 1],
      [2841, 0],
    ]);
    expect(JSON.stringify(recipes)).not.toMatch(/Una|Bob|Ravencrest/);
  });

  it('sends at most 20000 recipes', () => {
    const recipes = Object.fromEntries(
      Array.from({ length: 20_001 }, (_, index) => [index + 1, { info: { recipeID: index + 1 } }]),
    );
    const section = contributionSection(
      sections({
        professionsByCharacter: { 'Una-Ravencrest': { '186': { skillLineID: 186, recipes } } },
      }),
    );

    expect(section.recipes).toHaveLength(20_000);
  });

  it('sends NPC facts with the profile and texts resolved and drops invalid ones', () => {
    const npc = (fields: Record<string, LuaValue>) => ({ name: 'Wolf', places: [], ...fields });
    const section = contributionSection(
      sections({
        sources: {
          texts: ['Innkeeper', 'Tauren', 'Bestie'],
          profiles: [
            { reaction: 24, class: 3, type: 1, skin: 1, title: 1, race: 2 },
            { reaction: 50, class: 9, typeText: 3, familyText: 3, skin: 7 },
          ],
          npcs: {
            '1': npc({ levelMin: 10, levelMax: 12, profile: 1, seenAtOnce: { '12': 3, '14': 5 } }),
            '2': npc({ level: -1, profile: 2, seenInWindow: { '12': 4 } }),
            '3': npc({ level: 900, profile: 7 }),
          },
        },
      }),
    );

    expect(section.npcs.map((row) => row.facts)).toEqual([
      {
        title: 'Innkeeper',
        levelMin: 10,
        levelMax: 12,
        classification: 'rareElite',
        creatureTypeId: 1,
        race: 'Tauren',
        skin: 'leather',
        reactionAlliance: 'hostile',
        reactionHorde: 'neutral',
        seenAtOnce: 5,
      },
      {
        levelMin: -1,
        levelMax: -1,
        creatureType: 'Bestie',
        family: 'Bestie',
        reactionAlliance: 'friendly',
        seenInWindow: 4,
      },
      undefined,
    ]);
  });

  it('keeps id-keyed NPCs, vendors and trainers and skips name keys and places off the map', () => {
    const section = contributionSection(
      sections({
        sources: {
          npcs: {
            '142668': {
              name: 'Merchant Maku',
              faction: 'Alliance',
              places: [
                [2393, 0.495, 0.661],
                [2393, 1.5, 0.2],
              ],
              seenPlaces: [
                [2393, 0.4, 0.6],
                [0, 0.4, 0.6],
              ],
            },
            'name:Una': { name: 'Una', places: [[1, 0.1, 0.1]] },
          },
          objects: { '179426': { places: [[1434, 0.249, 0.231]] } },
          sold: {
            '2512': {
              '9551': { price: 0.045, limited: 3, seenAt: 1796200583 },
              'name:Jyn Stonehoof': { price: 1324, seenAt: 1 },
            },
          },
          taught: {
            '165': {
              'Heavy Leather': { npcs: { '257022': true, 'name:Una': true }, cost: 900, seenAt: 5 },
            },
          },
          ranks: {
            '186': { 'Artisan Mining': { npcs: { 'name:Una': true }, cost: 50000, seenAt: 5 } },
          },
          recipeItems: { 'Mithril Claws': 251461 },
        },
      }),
    );

    expect(section.npcs).toEqual([
      {
        npcId: 142668,
        name: 'Merchant Maku',
        faction: 'Alliance',
        places: [{ mapId: 2393, x: 0.495, y: 0.661 }],
        seenPlaces: [{ mapId: 2393, x: 0.4, y: 0.6 }],
      },
    ]);
    expect(section.objects).toEqual([
      { objectId: 179426, places: [{ mapId: 1434, x: 0.249, y: 0.231 }] },
    ]);
    expect(section.vendorItems).toEqual([
      { npcId: 9551, itemId: 2512, price: 0.045, limited: 3, seenAt: 1796200583 },
    ]);
    expect(section.trainers).toEqual([
      {
        npcId: 257022,
        skillLineId: 165,
        service: 'Heavy Leather',
        kind: 'taught',
        cost: 900,
        seenAt: 5,
      },
    ]);
    expect(section.recipeItems).toEqual([{ recipeName: 'Mithril Claws', itemId: 251461 }]);
  });

  it('numbers epochs from 1 and reads item counts as a number or { held, amount }', () => {
    const section = contributionSection(
      sections({
        sources: {
          tallies: [
            {
              n250039: {
                opened: 4,
                coin: 416,
                items: { '260672': 2, '774': { held: 1, amount: 3 } },
              },
            },
            { f1418: { opened: 1, items: [] }, bogus: { opened: 1 } },
          ],
          yields: [
            [],
            {
              'p:237361': {
                casts: 44,
                inputs: 220,
                single: 32,
                items: { '242554': 7 },
                hits: { '242554': 3 },
              },
              'x:1': { casts: 1 },
              [`d:1:2:W:${'9'.repeat(41)}`]: { casts: 1 },
            },
          ],
        },
      }),
    );

    expect(section.loot).toEqual([
      {
        epoch: 1,
        sourceKind: 'kill',
        sourceId: 250039,
        opened: 4,
        coin: 416,
        items: [
          { itemId: 774, held: 1, amount: 3 },
          { itemId: 260672, held: 2, amount: 2 },
        ],
      },
      { epoch: 2, sourceKind: 'fishing', sourceId: 1418, opened: 1, items: [] },
    ]);
    expect(section.yields).toEqual([
      {
        epoch: 2,
        key: 'p:237361',
        casts: 44,
        inputs: 220,
        single: 32,
        items: [{ itemId: 242554, amount: 7, hits: 3 }],
      },
    ]);
  });

  it('merges tallies with a difficulty suffix into their source', () => {
    const section = contributionSection(
      sections({
        sources: {
          tallies: [
            {
              n7: { opened: 1, items: { '1': 1 } },
              'n7@2': { opened: 2, coin: 5, items: { '1': 2, '2': 1 } },
              'n7@8:12': { opened: 1, items: {} },
              'o9@208:3': { opened: 1, items: {} },
              'n7@x': { opened: 9 },
            },
          ],
        },
      }),
    );

    expect(section.loot).toEqual([
      {
        epoch: 1,
        sourceKind: 'kill',
        sourceId: 7,
        opened: 4,
        coin: 5,
        items: [
          { itemId: 1, held: 3, amount: 3 },
          { itemId: 2, held: 1, amount: 1 },
        ],
      },
      { epoch: 1, sourceKind: 'object', sourceId: 9, opened: 1, items: [] },
    ]);
  });

  it('reads pruned epochs by key and drops epoch 0', () => {
    const section = contributionSection(
      sections({
        sources: { tallies: { '0': { n1: { opened: 1 } }, '3': { o2: { opened: 2 } } } },
      }),
    );

    expect(section.loot.map(({ epoch, sourceKind }) => [epoch, sourceKind])).toEqual([
      [3, 'object'],
    ]);
  });

  it('sends the build of each epoch, by list index or pruned key, and drops unknown or invalid builds', () => {
    const builds = [
      [71139, '1.60.1'],
      [70000, 'not a version'],
    ];
    const listed = contributionSection(
      sections({ sources: { builds, epochBuilds: [1, 1, 2, 3] } }),
    );
    const pruned = contributionSection(sections({ sources: { builds, epochBuilds: { '4': 1 } } }));

    expect(listed.epochBuilds).toEqual([
      { epoch: 1, build: 71139, version: '1.60.1' },
      { epoch: 2, build: 71139, version: '1.60.1' },
    ]);
    expect(pruned.epochBuilds).toEqual([{ epoch: 4, build: 71139, version: '1.60.1' }]);
  });

  it('sends mailed sale outcomes without character, buyer or money details', () => {
    const section = contributionSection(
      sections({
        ledgerEvents: [
          {
            characterKey: 'Ane-Draenor',
            ts: 1795160086.25,
            kind: 'cancelled',
            itemID: 5635,
            quantity: 2,
            unitCopper: 95,
            netCopper: 181,
            source: 'mail',
          },
          {
            characterKey: 'Ane-Draenor',
            ts: 1,
            kind: 'buy',
            itemID: 1,
            quantity: 1,
            source: 'mail',
          },
          { ts: 1, kind: 'sell', itemID: 1, quantity: 1, source: 'auction' },
          { ts: 1, kind: 'sell', itemID: 1, quantity: 0, source: 'mail' },
        ],
      }),
    );

    expect(section.sales).toEqual([
      { ts: 1795158000000, itemId: 5635, kind: 'cancel', quantity: 2, unitCopper: 95 },
    ]);
  });

  it('sends the deposit per unit of each item and drops invalid ones', () => {
    const section = contributionSection(
      sections({ itemDeposits: { '5': 1.5, '6': 0, '7': 'x', '8': 2e9, abc: 3, '9': 40 } }),
    );

    expect(section.itemDeposits).toEqual([
      { itemId: 5, deposit: 1.5 },
      { itemId: 9, deposit: 40 },
    ]);
  });

  it("sends the upload region's plain items and commodities scanned in the last 14 days, without variants", () => {
    const now = 1_800_000_000;
    const scan = (price: number, seenAt = now - 60) => ({
      p: price,
      h: price * 2,
      q: 3,
      n: 2,
      t: seenAt,
      s: 'replicate_full',
    });
    const section = contributionSection(
      sections({
        scans: {
          items: {
            '3:506:15639': scan(3004100),
            '3:506:20815:10:0:0': scan(10),
            '3:506:2972': scan(5, now - 15 * 24 * 3600),
            '3:506:2973': scan(5, now + 2 * 24 * 3600),
            '1:12:2974': scan(5),
          },
          commodities: { '3:190396': scan(1200), '1:190397': scan(7) },
          priceSteps: { '3:1': { l: [1] } },
        },
        sources: {
          sold: { '2512': { '9551': { price: 4, seenAt: now + 2 * 24 * 3600 } } },
          taught: {
            '165': { Skinning: { npcs: { '257022': true }, seenAt: now + 2 * 24 * 3600 } },
          },
        },
      }),
      { region: 'eu', foreverHouse: 'normal-horde' },
      now * 1000,
    );

    expect(section.vendorItems).toEqual([]);
    expect(section.trainers).toEqual([]);

    expect(section.scans).toEqual({
      foreverHouse: 'normal-horde',
      rows: [
        { itemId: 190396, price: 1200, quantity: 3, seenAt: now - 60 },
        { realmId: 506, itemId: 15639, price: 3004100, quantity: 3, seenAt: now - 60 },
      ],
    });
  });
});

describe('contributionSection Forever scans', () => {
  const now = 1_800_000_000;
  const scan = { p: 50, q: 1, t: now - 60 };
  const rows = (items: Record<string, LuaValue>, foreverHouse: string | null = null) =>
    contributionSection(
      sections({ scans: { items, commodities: { '3:7': scan } } }),
      { region: 'eu', foreverHouse },
      now * 1000,
    ).scans?.rows;

  it('sends the auction house of each row and gives commodities the only house scanned', () => {
    expect(rows({ '3:ah113:5': scan, '3:ah113:6:10:0:0': scan, '3:ahx:8': scan })).toEqual([
      { foreverAuctionHouseId: 113, itemId: 7, price: 50, quantity: 1, seenAt: now - 60 },
      {
        realmId: 0,
        foreverAuctionHouseId: 113,
        itemId: 5,
        price: 50,
        quantity: 1,
        seenAt: now - 60,
      },
    ]);
  });

  it('leaves commodities and unknown houses to the chosen house when several houses were scanned', () => {
    expect(rows({ '3:ah113:5': scan, '3:ah110:6': scan, '3:0:8': scan }, 'pvp-horde')).toEqual([
      { itemId: 7, price: 50, quantity: 1, seenAt: now - 60 },
      {
        realmId: 0,
        foreverAuctionHouseId: 113,
        itemId: 5,
        price: 50,
        quantity: 1,
        seenAt: now - 60,
      },
      {
        realmId: 0,
        foreverAuctionHouseId: 110,
        itemId: 6,
        price: 50,
        quantity: 1,
        seenAt: now - 60,
      },
      { realmId: 0, itemId: 8, price: 50, quantity: 1, seenAt: now - 60 },
    ]);
  });
});

describe('foreverScanHouse', () => {
  const character = (realm: string, faction: string) => ({ name: 'Ane', realm, faction });

  it('is the shared ruleset and faction of all characters', () => {
    const characters = [character('Jaina', 'horde'), character('Thrall', 'horde')];
    expect(foreverScanHouse(characters, { Jaina: 'rp-pvp', Thrall: 'rp-pvp' })).toBe(
      'rp-pvp-horde',
    );
  });

  it('is unknown for mixed houses, neutral characters or a missing ruleset', () => {
    const rulesets = { Jaina: 'normal', Thrall: 'pvp' };
    expect(
      foreverScanHouse([character('Jaina', 'horde'), character('Thrall', 'horde')], rulesets),
    ).toBeNull();
    expect(
      foreverScanHouse([character('Jaina', 'horde'), character('Jaina', 'alliance')], rulesets),
    ).toBeNull();
    expect(foreverScanHouse([character('Jaina', 'neutral')], rulesets)).toBeNull();
    expect(foreverScanHouse([character('Other', 'horde')], rulesets)).toBeNull();
  });
});
