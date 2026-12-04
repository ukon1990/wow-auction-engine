import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { AddonDataApiService } from '@api/generated';
import { TradewrightUpload } from '../../utilities/process';
import {
  AddonUploadOptions,
  AddonUploadService,
  isSyncConflict,
  uploadErrorMessage,
} from './addon-upload.service';

function upload(gameVersion: 'retail' | 'forever'): TradewrightUpload {
  return {
    gameVersion,
    addonVersion: '1.3.0',
    formats: {},
    collectorId: 'collector',
    characters: [{ name: 'Ane', realm: 'Nightslayer', faction: 'horde' }],
    files: [],
    counts: {} as TradewrightUpload['counts'],
    sections: {
      holdings: {},
      warbandBank: null,
      ledgerEvents: [],
      income: {},
      salvageLog: [],
      walletHistory: {},
      sources: null,
      scans: {},
      itemDeposits: {},
      professionsByCharacter: {},
    },
  };
}

const OPTIONS: AddonUploadOptions = {
  personal: true,
  contribute: true,
  region: 'eu',
  rulesets: { Nightslayer: 'normal' },
  foreverHouse: 'normal-horde',
};

function setup(failContribution = false) {
  const api = {
    createAddonImport: vi.fn((..._args: unknown[]) => of({ id: 41 })),
    putAddonImportPersonal: vi.fn(() => of(null)),
    putAddonImportContribution: vi.fn((..._args: unknown[]) =>
      failContribution ? throwError(() => new Error('boom')) : of(null),
    ),
    completeAddonImport: vi.fn(() => of({ id: 41, status: 'complete' })),
    deleteAddonImport: vi.fn(() => of(null)),
  };
  TestBed.configureTestingModule({ providers: [{ provide: AddonDataApiService, useValue: api }] });
  return { api, service: TestBed.inject(AddonUploadService) };
}

describe('AddonUploadService', () => {
  it('creates, fills and completes an import, reporting each step', async () => {
    const { api, service } = setup();
    const steps: number[] = [];

    await expect(
      service.upload(upload('retail'), OPTIONS, (step) => steps.push(step)),
    ).resolves.toMatchObject({ id: 41, status: 'complete' });

    expect(steps).toEqual([1, 2, 3, 4]);
    expect(api.deleteAddonImport).not.toHaveBeenCalled();
  });

  it('deletes the import again when a part fails', async () => {
    const { api, service } = setup(true);

    await expect(service.upload(upload('retail'), OPTIONS)).rejects.toThrow('boom');

    expect(api.deleteAddonImport).toHaveBeenCalledWith(41);
    expect(api.completeAddonImport).not.toHaveBeenCalled();
  });

  it('sends the Forever house and rulesets only for Forever uploads', async () => {
    const { api, service } = setup();

    await service.upload(upload('retail'), OPTIONS);
    await service.upload(upload('forever'), OPTIONS);

    const [retailContribution, foreverContribution] = api.putAddonImportContribution.mock.calls;
    expect(JSON.stringify(retailContribution[1])).not.toContain('normal-horde');
    expect(JSON.stringify(foreverContribution[1])).toContain('normal-horde');
    const [retailImport, foreverImport] = api.createAddonImport.mock.calls.map(
      ([request]) => request as { characters: { foreverRuleset?: string }[] },
    );
    expect(retailImport.characters[0].foreverRuleset).toBeUndefined();
    expect(foreverImport.characters[0].foreverRuleset).toBe('normal');
  });

  it('adds the desktop app’s computer to the import', async () => {
    const { api, service } = setup();

    await service.upload(upload('retail'), {
      ...OPTIONS,
      device: { deviceId: 'pc-1', deviceName: 'Desk' },
    });

    expect(api.createAddonImport.mock.calls[0][0]).toMatchObject({
      deviceId: 'pc-1',
      deviceName: 'Desk',
    });
  });

  it('sends the expected import only when the desktop sync gives one', async () => {
    const { api, service } = setup();

    await service.upload(upload('retail'), { ...OPTIONS, expectedImportId: 0 });
    await service.upload(upload('retail'), OPTIONS);

    const [desktop, website] = api.createAddonImport.mock.calls.map(([request]) => request);
    expect(desktop).toMatchObject({ expectedImportId: 0 });
    expect(website).not.toHaveProperty('expectedImportId');
  });
});

describe('upload errors', () => {
  it('recognises the server’s sync conflict', () => {
    const conflict = { code: 'sync-conflict', currentImportId: 8 };

    expect(isSyncConflict(new HttpErrorResponse({ status: 409, error: conflict }))).toBe(true);
    expect(isSyncConflict(new HttpErrorResponse({ status: 409, error: {} }))).toBe(false);
  });

  it('says when the session ended', () => {
    expect(uploadErrorMessage(new HttpErrorResponse({ status: 401 }))).toBe(
      'Your session ended. Sign in again.',
    );
  });
});
