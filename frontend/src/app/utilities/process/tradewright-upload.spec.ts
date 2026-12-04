import { GAME_VERSION_ERRORS } from './auction-helper-file-processor';
import {
  TRADEWRIGHT_ERRORS,
  TradewrightUploadError,
  buildTradewrightUpload,
  isTradewrightFile,
  readTradewrightFiles,
} from './tradewright-upload';

const build = (interfaceVersion: number) =>
  `build = { interfaceVersion = ${interfaceVersion}, version = "x" }`;

function professions(interfaceVersion = 120005, formatVersion = 1): string {
  return `TradewrightProfessionsDB = {
    formatVersion = ${formatVersion}, addonVersion = "1.2.0", settings = { x = 1 },
    characters = {
      ["Ane-Draenor"] = {
        meta = { guid = "Player-1-ABC", name = "Ane", faction = "Horde", ${build(interfaceVersion)} },
        professions = { ["164"] = { recipes = { ["1"] = { name = "Axe" }, ["2"] = {} } } },
        inventorySnapshot = { items = { 1, 2 } },
      },
      ["Odd-Realm"] = { meta = { faction = "Pandaren?", ${build(interfaceVersion)} } },
      NoRealm = { meta = { faction = "Horde", ${build(interfaceVersion)} } },
    },
  }`;
}

const inventory = `TradewrightInventoryDB = {
  formatVersion = 1,
  holdings = { ["Ane-Draenor"] = { name = "Ane", money = 5, bags = { [118] = 3, [119] = 1 }, bank = {} } },
  warbandBank = { bank = { [120] = 2 } },
  ledger = {
    itemIDsByName = { Axe = 1 },
    events = {
      { kind = "sell", source = "mail", itemID = 1, itemName = "Axe", buyer = "Bob", characterKey = "Ane-Draenor" },
      { kind = "expired", source = "mail", itemID = 1 },
      { kind = "buy", source = "mail", itemID = 2 },
    },
  },
  itemLog = { ["Ane-Draenor"] = { { who = "Bob" } } },
  salvageLog = { { t = 5, a = "mill", id = 2449, n = 5, c = 1, who = "Ane-Draenor", r = { [39151] = 4 }, note = "Bob" } },
}`;

const core = `TradewrightDB = { formatVersion = 2, addonVersion = "1.2.0", settings = {}, meta = { lastLoad = { ${build(120005)} } } }
TradewrightSourcesDB = {
  formatVersion = 1, collectorID = "abc123", epoch = 1,
  run = { character = "Ane-Draenor" },
  sold = { [7] = { [1] = { price = 5 }, [2] = { price = 6 } } },
  tallies = { { n7 = { items = { [1] = 2, [3] = 1 }, opened = 4 } } },
  yields = { { ["d:0:2:A:35"] = { casts = 1 } } },
  builds = { { build = 71139, version = "1.60.1" } },
  epochBuilds = { 1 },
}`;

const auction = (formatVersion = 4) => `TradewrightAuctionDB = {
  formatVersion = ${formatVersion},
  auction = { snapshot = { items = { ["3:1:5"] = { p = 10 } } }, itemDepositPerUnit = { ["5"] = 1.5 }, indexes = { a = 1 }, rules = {} },
}`;

function file(name: string, text: string) {
  return { name, size: text.length, text };
}

function upload(...files: ReturnType<typeof file>[]) {
  return buildTradewrightUpload(files);
}

function refusal(action: () => unknown): TradewrightUploadError {
  try {
    action();
  } catch (cause) {
    return cause as TradewrightUploadError;
  }
  throw new Error('expected a refusal');
}

describe('Tradewright upload', () => {
  it('reads only the Tradewright files, never backups or other addons', () => {
    expect(isTradewrightFile('Tradewright_AuctionData.lua')).toBe(true);
    expect(isTradewrightFile('tradewright.lua')).toBe(true);
    expect(isTradewrightFile('Tradewright.lua.bak')).toBe(false);
    expect(isTradewrightFile('Tradewright_Bags.lua')).toBe(false);
    expect(isTradewrightFile('constructor')).toBe(false);
  });

  it('summarises a retail folder with formats, collector, characters and counts', () => {
    const result = upload(
      file('Tradewright_Professions.lua', professions()),
      file('Tradewright_Inventory.lua', inventory),
      file('Tradewright.lua', core),
      file('Tradewright_AuctionData.lua', auction()),
    );

    expect(result).toMatchObject({
      gameVersion: 'retail',
      addonVersion: '1.2.0',
      formats: { professions: 1, inventory: 1, sources: 1, auctionData: 4 },
      collectorId: 'abc123',
      characters: [
        { name: 'Ane', realm: 'Draenor', faction: 'horde', professions: [164] },
        { name: 'Odd', realm: 'Realm', faction: 'neutral' },
      ],
      counts: {
        characters: 2,
        itemsHeld: 3,
        ledgerEvents: 3,
        vendorItems: 2,
        lootCounts: 2,
        yields: 1,
        saleOutcomes: 2,
        recipes: 2,
      },
    });
    expect(result.files.map(({ name, format }) => [name, format])).toEqual([
      ['Tradewright_Professions.lua', 1],
      ['Tradewright_Inventory.lua', 1],
      ['Tradewright.lua', 1],
      ['Tradewright_AuctionData.lua', 4],
    ]);
    expect(result.sections.scans).toEqual({ items: { '3:1:5': { p: 10 } } });
    expect(result.sections.itemDeposits).toEqual({ '5': 1.5 });
  });

  it('strips buyer names, item names, GUIDs, settings and the current dungeon run', () => {
    const result = upload(
      file('Tradewright_Professions.lua', professions()),
      file('Tradewright_Inventory.lua', inventory),
      file('Tradewright.lua', core),
    );
    const sent = JSON.stringify(result.sections);

    expect(result.sections.ledgerEvents[0]).toEqual({
      kind: 'sell',
      source: 'mail',
      itemID: 1,
      characterKey: 'Ane-Draenor',
    });
    expect(result.sections.salvageLog).toEqual([
      { t: 5, a: 'mill', id: 2449, n: 5, c: 1, who: 'Ane-Draenor', r: { '39151': 4 } },
    ]);
    for (const text of ['Bob', 'itemName', 'Player-1', 'settings', 'run', 'inventorySnapshot']) {
      expect(sent).not.toContain(text);
    }
  });

  it('keeps the game build of each epoch for the contribution', () => {
    const sources = upload(
      file('Tradewright_Professions.lua', professions()),
      file('Tradewright.lua', core),
    ).sections.sources;

    expect(sources?.['builds']).toEqual([{ build: 71139, version: '1.60.1' }]);
    expect(sources?.['epochBuilds']).toEqual([1]);
  });

  it('keeps dungeon runs and names for the contribution', () => {
    const sources = upload(
      file('Tradewright_Professions.lua', professions()),
      file(
        'Tradewright.lua',
        `TradewrightSourcesDB = { formatVersion = 1, epoch = 1,
          dungeons = { { [189] = { runs = 2, seen = { [4] = 6 }, looted = { [4] = 5 } } } },
          instances = { [189] = "Scarlet Monastery" } }`,
      ),
    ).sections.sources;

    expect(sources?.['dungeons']).toEqual([
      { '189': { runs: 2, seen: { '4': 6 }, looted: { '4': 5 } } },
    ]);
    expect(sources?.['instances']).toEqual({ '189': 'Scarlet Monastery' });
  });

  it('detects WoW Forever from the character builds', () => {
    expect(upload(file('Tradewright_Professions.lua', professions(16001))).gameVersion).toBe(
      'forever',
    );
  });

  it('reads auction format 5 and the Forever ruleset of each character, never its GUID', () => {
    const forever = `TradewrightProfessionsDB = { formatVersion = 1, characters = {
      ["Bo-Stinson"] = { meta = { guid = "Player-9-XYZ", faction = "Horde", auctionHouseId = 113,
        ruleset = { id = 1, name = "PvP" }, ${build(16001)} } },
      ["Cy-Stinson"] = { meta = { faction = "Alliance", ruleset = { id = 99 }, ${build(16001)} } },
    } }`;
    const result = upload(
      file('Tradewright_Professions.lua', forever),
      file('Tradewright_AuctionData.lua', auction(5)),
    );

    expect(result.formats).toEqual({ professions: 1, auctionData: 5 });
    expect(result.characters).toEqual([
      { name: 'Bo', realm: 'Stinson', faction: 'horde', ruleset: 'pvp' },
      { name: 'Cy', realm: 'Stinson', faction: 'alliance' },
    ]);
    expect(JSON.stringify(result)).not.toContain('Player-9');
  });

  it('reads sources format 2 (quest objects dropped)', () => {
    const result = upload(
      file('Tradewright_Professions.lua', professions()),
      file('Tradewright.lua', core.replace('formatVersion = 1', 'formatVersion = 2')),
    );

    expect(result.formats['sources']).toBe(2);
  });

  it.each([
    ['Tradewright_Professions.lua', professions(120005, 2)],
    ['Tradewright_AuctionData.lua', auction(3)],
    ['Tradewright_AuctionData.lua', auction(6)],
    ['Tradewright.lua', core.replace('formatVersion = 1', 'formatVersion = 3')],
  ])('refuses an unknown format version in %s', (name, text) => {
    const error = refusal(() =>
      upload(file('Tradewright_Professions.lua', professions()), file(name, text)),
    );

    expect(error.message).toBe(TRADEWRIGHT_ERRORS.unsupportedFormat);
    expect(error.fileName).toBe(name);
  });

  it('refuses Classic files and folders that mix game versions', () => {
    expect(
      refusal(() => upload(file('Tradewright_Professions.lua', professions(50500)))).message,
    ).toBe(GAME_VERSION_ERRORS.unsupported);
    expect(
      refusal(() =>
        upload(
          file('Tradewright_Professions.lua', professions(16001)),
          file('Tradewright.lua', core),
        ),
      ).message,
    ).toBe(GAME_VERSION_ERRORS.mixed);
  });

  it('needs the professions file', () => {
    expect(refusal(() => upload(file('Tradewright.lua', core))).message).toBe(
      TRADEWRIGHT_ERRORS.professionsMissing,
    );
  });

  it('refuses the same file twice', async () => {
    const text = professions();
    const same = { name: 'Tradewright_Professions.lua', size: 1, text: async () => text } as File;

    await expect(readTradewrightFiles([same, same])).rejects.toMatchObject({
      message: TRADEWRIGHT_ERRORS.duplicateFile,
    });
  });
});
