import { personalSection } from './addon-personal-section';
import { TradewrightSections } from './tradewright-upload';

const characters = [{ name: 'Ane', realm: 'Draenor', faction: 'horde' }];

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

describe('personalSection', () => {
  it('maps holdings of included characters, summing entries of one item and bound bank items', () => {
    const section = personalSection(
      sections({
        holdings: {
          'Ane-Draenor': {
            name: 'Ane',
            money: 1500,
            seenAt: 1795217217.5,
            bags: { '5956': 1, '3371': 2, '03371': 1 },
            bank: { '3371': 10 },
            boundInBank: { '215683': 1 },
          },
          'Other-Draenor': { money: 1, bags: { '1': 1 } },
        },
        warbandBank: { name: 'Warband bank', money: 5, bank: { '22445': 3 } },
      }),
      characters,
    );

    expect(section.holdings).toEqual([
      {
        character: 'Ane-Draenor',
        money: 1500,
        seenAt: 1795217217,
        items: [
          { itemId: 3371, bags: 3, bank: 10 },
          { itemId: 5956, bags: 1, bank: 0 },
          { itemId: 215683, bags: 0, bank: 1 },
        ],
      },
    ]);
    expect(section.warbandBank).toEqual([{ itemId: 22445, count: 3 }]);
  });

  it('maps ledger events with whole seconds and API kinds, without names', () => {
    const section = personalSection(
      sections({
        ledgerEvents: [
          {
            characterKey: 'Ane-Draenor',
            ts: 1795945774.04,
            kind: 'cancelled',
            itemID: 5635,
            quantity: 2,
            unitCopper: 95,
            netCopper: -3,
            consignmentCopper: 9,
            source: 'mail',
          },
          { characterKey: 'Ane-Draenor', ts: 1, kind: 'visible_refresh', itemID: 1, quantity: 1 },
          { characterKey: 'Other-Draenor', ts: 1, kind: 'sell', itemID: 1, quantity: 1 },
        ],
      }),
      characters,
    );

    expect(section.ledgerEvents).toEqual([
      {
        character: 'Ane-Draenor',
        ts: 1795945774040,
        kind: 'cancel',
        itemId: 5635,
        quantity: 2,
        unitCopper: 95,
        netCopper: -3,
        source: 'mail',
      },
    ]);
  });

  it('maps daily income per source and leaves the wallet out', () => {
    const section = personalSection(
      sections({
        income: {
          'Ane-Draenor': {
            '20786': {
              mail: { gain: 2245804, spend: 0 },
              trade: { gain: 5, spend: 1 },
              other: { gain: 10, spend: 0 },
            },
          },
        },
        walletHistory: {
          'Ane-Draenor': { buckets: { '1776546000': { min: 1, last: 8552554, count: 33 } } },
        },
      }),
      characters,
    );

    expect(section.income).toEqual([
      { character: 'Ane-Draenor', day: 20786, source: 'mail', gain: 2245804, spend: 0 },
      { character: 'Ane-Draenor', day: 20786, source: 'other', gain: 15, spend: 1 },
    ]);
    expect(section).not.toHaveProperty('wallet');
  });

  it('maps the salvage log of included characters, skipping invalid entries and results', () => {
    const entry = {
      t: 1795945774.5,
      a: 'mill',
      id: 2449,
      n: 5,
      c: 1,
      who: 'Ane-Draenor',
      r: { '39151': 4, '43103': 0, x: 1 },
      w: 12.6,
      p: { '39151': 30 },
      pt: 1795940000,
    };
    const section = personalSection(
      sections({
        salvageLog: [
          entry,
          { ...entry, who: 'Other-Draenor' },
          { ...entry, a: 'smelt' },
          { ...entry, n: 0 },
          { ...entry, r: {} },
          { ...entry, t: 'soon' },
        ],
      }),
      characters,
    );

    expect(section.salvageLog).toEqual([
      {
        character: 'Ane-Draenor',
        ts: 1795945774500,
        action: 'mill',
        itemId: 2449,
        inputs: 5,
        casts: 1,
        itemWorth: 12,
        scanAt: 1795940000,
        results: [{ itemId: 39151, quantity: 4, worth: 30 }],
      },
    ]);
  });

  it('sends the newest 2000 salvage log entries', () => {
    const log = Array.from({ length: 2001 }, (_, index) => ({
      t: index,
      a: 'disenchant',
      id: 100,
      n: 1,
      c: 1,
      who: 'Ane-Draenor',
      r: { '10940': 2 },
    }));

    const { salvageLog } = personalSection(sections({ salvageLog: log }), characters);

    expect(salvageLog).toHaveLength(2000);
    expect(salvageLog?.[0]?.ts).toBe(1000);
  });
});
