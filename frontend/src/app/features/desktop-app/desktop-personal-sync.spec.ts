import { describe, expect, it } from 'vitest';

import { AddonImport } from '@api/generated';
import {
  newestPersonalImport,
  otherDeviceImport,
  personalSyncAction,
} from './desktop-personal-sync';

const THIS_PC = 'this-pc';
const baseline = { importId: 7, localModifiedAt: 1_000 };
const server = (id: number, deviceId: string | null = 'other-pc') => ({ id, deviceId });

describe('personalSyncAction', () => {
  it.each([
    ['nothing changed', baseline, 1_000, server(7), 'none'],
    ['only this computer changed', baseline, 2_000, server(7), 'upload'],
    ['only another computer uploaded', baseline, 1_000, server(8), 'download'],
    ['the website uploaded', baseline, 1_000, server(8, null), 'download'],
    ['both changed', baseline, 2_000, server(8), 'conflict'],
    [
      'the newer import is this computer’s own (its baseline was lost)',
      baseline,
      2_000,
      server(8, THIS_PC),
      'adopt',
    ],
    [
      'the baseline import is this computer’s own',
      { importId: 8, localModifiedAt: 1_000 },
      2_000,
      server(8, THIS_PC),
      'upload',
    ],
    ['no baseline, data on both sides', null, 2_000, server(8), 'conflict'],
    ['no baseline, only local data', null, 2_000, null, 'upload'],
    ['no baseline, only server data', null, null, server(8), 'download'],
    ['no data anywhere', null, null, null, 'none'],
    ['no local files but a baseline', baseline, null, server(7), 'none'],
  ] as const)('%s → %s', (_case, base, localModifiedAt, newest, expected) => {
    expect(
      personalSyncAction({ baseline: base, localModifiedAt, server: newest, deviceId: THIS_PC }),
    ).toBe(expected);
  });
});

describe('newestPersonalImport', () => {
  const item = (overrides: Partial<AddonImport>) =>
    ({
      id: 1,
      gameVersion: 'retail',
      personal: true,
      status: 'complete',
      ...overrides,
    }) as AddonImport;

  it('takes the newest complete personal import of the game version', () => {
    const imports = [
      item({ id: 3 }),
      item({ id: 9, status: 'uploading' }),
      item({ id: 8, personal: false }),
      item({ id: 7, gameVersion: 'forever' }),
      item({ id: 5 }),
    ];

    expect(newestPersonalImport(imports, 'retail')?.id).toBe(5);
    expect(newestPersonalImport([], 'retail')).toBeNull();
  });
});

describe('otherDeviceImport', () => {
  const item = (overrides: Partial<AddonImport>) =>
    ({
      id: 1,
      gameVersion: 'retail',
      personal: true,
      status: 'complete',
      deviceId: 'other-pc',
      ...overrides,
    }) as AddonImport;

  it('finds another computer’s upload after the last sync, also when a later one replaced it', () => {
    const imports = [
      item({ id: 9, deviceId: THIS_PC }),
      item({ id: 8, status: 'replaced' }),
      item({ id: 6, status: 'replaced' }),
    ];

    expect(otherDeviceImport(imports, 'retail', THIS_PC, 7)?.id).toBe(8);
    expect(otherDeviceImport(imports, 'retail', THIS_PC, 8)).toBeNull();
  });

  it('ignores unfinished uploads, other game versions and this computer’s uploads', () => {
    const imports = [
      item({ id: 9, status: 'uploading' }),
      item({ id: 8, gameVersion: 'forever' }),
      item({ id: 7, deviceId: THIS_PC }),
    ];

    expect(otherDeviceImport(imports, 'retail', THIS_PC, 0)).toBeNull();
  });
});
