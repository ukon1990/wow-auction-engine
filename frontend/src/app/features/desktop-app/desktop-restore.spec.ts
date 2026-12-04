import { AddonDataExport } from '@api/generated';

import { exportedAtSeconds, restorePayload } from './desktop-restore';

function exported(overrides: Partial<AddonDataExport> = {}): AddonDataExport {
  return {
    gameVersion: 'forever',
    region: 'eu',
    exportedAt: '2026-12-04T12:00:00Z',
    characters: [
      {
        name: 'Ane',
        realm: 'Nightslayer',
        faction: 'horde',
        foreverRuleset: 'pvp',
        professions: [171, 182],
      },
    ],
    personal: {
      holdings: [
        {
          character: 'Ane-Nightslayer',
          money: 1200,
          seenAt: 1764849600,
          items: [
            { itemId: 3371, bags: 2, bank: 0 },
            { itemId: 2589, bags: 1, bank: 20 },
          ],
        },
      ],
      warbandBank: [{ itemId: 2589, count: 5 }],
      ledgerEvents: [
        {
          character: 'Ane-Nightslayer',
          ts: 1764849600500,
          kind: 'cancel',
          itemId: 3371,
          quantity: 4,
          unitCopper: 15,
          source: 'mail',
        },
      ],
      income: [
        { character: 'Ane-Nightslayer', day: 20426, source: 'auction', gain: 300, spend: 0 },
        { character: 'Ane-Nightslayer', day: 20426, source: 'vendor', gain: 10, spend: 5 },
      ],
      salvageLog: [
        {
          character: 'Ane-Nightslayer',
          ts: 1764849600000,
          action: 'disenchant',
          itemId: 2589,
          inputs: 1,
          casts: 1,
          itemWorth: 50,
          results: [
            { itemId: 10940, quantity: 2, worth: 30 },
            { itemId: 10938, quantity: 1 },
          ],
        },
      ],
    },
    ...overrides,
  } as AddonDataExport;
}

describe('restorePayload', () => {
  it('builds characters as the professions database keeps them', () => {
    expect(restorePayload(exported()).characters).toEqual({
      'Ane-Nightslayer': {
        meta: { faction: 'Horde', ruleset: { id: 1 } },
        professions: { 171: {}, 182: {} },
      },
    });
  });

  it('splits holdings into bags and bank, and keeps the warband bank', () => {
    const payload = restorePayload(exported());

    expect(payload.holdings['Ane-Nightslayer']).toEqual({
      money: 1200,
      seenAt: 1764849600,
      bags: { 3371: 2, 2589: 1 },
      bank: { 2589: 20 },
    });
    expect(payload.warbandBank).toEqual({ bank: { 2589: 5 } });
  });

  it('turns ledger events back into the addon fields and seconds', () => {
    expect(restorePayload(exported()).ledger.events).toEqual([
      {
        characterKey: 'Ane-Nightslayer',
        ts: 1764849600.5,
        kind: 'cancelled',
        itemID: 3371,
        quantity: 4,
        unitCopper: 15,
        source: 'mail',
      },
    ]);
  });

  it('nests income by character, day and source', () => {
    expect(restorePayload(exported()).ledger.income).toEqual({
      'Ane-Nightslayer': {
        20426: { auction: { gain: 300, spend: 0 }, vendor: { gain: 10, spend: 5 } },
      },
    });
  });

  it('writes salvage entries in the log short form', () => {
    expect(restorePayload(exported()).salvageLog).toEqual([
      {
        t: 1764849600,
        a: 'disenchant',
        id: 2589,
        n: 1,
        c: 1,
        w: 50,
        who: 'Ane-Nightslayer',
        r: { 10940: 2, 10938: 1 },
        p: { 10940: 30 },
      },
    ]);
  });

  it('leaves the ruleset out for Retail characters and handles a missing salvage log', () => {
    const payload = restorePayload(
      exported({
        gameVersion: 'retail',
        characters: [{ name: 'Bo', realm: 'Draenor', faction: 'alliance' }],
        personal: { holdings: [], warbandBank: [], ledgerEvents: [], income: [] },
      }),
    );

    expect(payload.characters).toEqual({
      'Bo-Draenor': { meta: { faction: 'Alliance' }, professions: {} },
    });
    expect(payload.salvageLog).toEqual([]);
  });

  it('keys characters exactly like the professions database, also for realms with a dash', () => {
    const payload = restorePayload(
      exported({
        characters: [{ name: 'Ane', realm: 'Azjol-Nerub', faction: 'alliance' }],
      }),
    );

    expect(Object.keys(payload.characters)).toEqual(['Ane-Azjol-Nerub']);
  });

  it('keeps ledger times to the millisecond, as the addon saved them', () => {
    const event = exported().personal.ledgerEvents[0];
    const payload = restorePayload(
      exported({
        personal: { ...exported().personal, ledgerEvents: [{ ...event, ts: 1764849600123 }] },
      }),
    );

    expect(payload.ledger.events[0]['ts']).toBe(1764849600.123);
  });

  it('maps every ruleset back to the addon id', () => {
    const ids = ['pvp', 'normal', 'rp', 'hardcore', 'rp-pvp'].map(
      (foreverRuleset) =>
        restorePayload(
          exported({
            characters: [
              {
                name: 'Ane',
                realm: 'Nightslayer',
                faction: 'horde',
                foreverRuleset: foreverRuleset as 'pvp',
              },
            ],
          }),
        ).characters['Ane-Nightslayer'].meta.ruleset?.id,
    );

    expect(ids).toEqual([1, 2, 3, 4, 15]);
  });

  it('gives the export time in epoch seconds', () => {
    expect(exportedAtSeconds(exported())).toBe(1796385600);
  });
});
