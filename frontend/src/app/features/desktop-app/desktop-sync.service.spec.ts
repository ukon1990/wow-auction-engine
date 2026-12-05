import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { expect, vi } from 'vitest';

import { AddonDataApiService, RealmApiService, RealmDetail } from '@api/generated';
import { AddonUploadService } from '@core/services/addon-upload.service';
import { AuthService } from '@core/services/auth.service';
import {
  DesktopAccount,
  DesktopBridgeService,
  DesktopInstall,
} from '@core/services/desktop-bridge.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { TradewrightUpload } from '../../utilities/process';
import { DesktopPersonalSyncService } from './desktop-personal-sync.service';
import { DesktopSyncService, TRADEWRIGHT_PARSER } from './desktop-sync.service';

function account(overrides: Partial<DesktopAccount> = {}): DesktopAccount {
  return { name: 'MAIN', savedVariablesModifiedAt: 2_000, baseline: null, ...overrides };
}

function install(overrides: Partial<DesktopInstall> = {}): DesktopInstall {
  return {
    id: 'retail',
    gameVersion: 'retail',
    path: 'C:/World of Warcraft/_retail_',
    supported: true,
    gameRunning: false,
    accounts: [account(), account({ name: 'ALT' })],
    addon: { installedVersion: '1.3.0', latestVersion: '1.3.0', dataAddon: true },
    ...overrides,
  };
}

function parsed(overrides: Partial<TradewrightUpload> = {}): TradewrightUpload {
  return {
    gameVersion: 'retail',
    addonVersion: '1.3.0',
    formats: { professions: 1 },
    collectorId: 'collector',
    characters: [{ name: 'Ane', realm: 'Draenor', faction: 'horde' }],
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
      scans: null,
      itemDeposits: {},
      professionsByCharacter: {},
    },
    ...overrides,
  };
}

const DRAENOR = {
  realm: { region: 'eu', name: 'Draenor', slug: 'draenor', gameVersion: 'retail' },
  auctionHouse: { connectedRealmId: 1305 },
  commodity: { connectedRealmId: -3 },
} as RealmDetail;

const NIGHTSLAYER_HORDE = {
  realm: {
    region: 'eu',
    name: 'Normal Horde',
    slug: 'forever-normal-horde',
    gameVersion: 'forever',
  },
  auctionHouse: { connectedRealmId: 7001 },
} as RealmDetail;

function desktopBridge(installs: DesktopInstall[] = [install()]) {
  return {
    available: signal(true),
    onEvent: vi.fn(() => () => undefined),
    installs: vi.fn(() => Promise.resolve(installs)),
    status: vi.fn(() =>
      Promise.resolve({ deviceId: 'this-pc', deviceName: 'Desk', appVersion: '1.0.0' }),
    ),
    getSettings: vi.fn(() =>
      Promise.resolve({ syncPersonal: true, contribute: false, startWithSystem: false }),
    ),
    readSavedVariables: vi.fn(() => Promise.resolve([new File(['x'], 'Tradewright.lua')])),
    setHouses: vi.fn(() => Promise.resolve(null)),
    session: vi.fn(() => Promise.resolve(null)),
    setSyncBaseline: vi.fn((..._args: unknown[]) => Promise.resolve(null)),
    writePersonal: vi.fn(() => Promise.resolve(null)),
    notify: vi.fn((_title: string, _body: string) => Promise.resolve(null)),
    dataStatus: vi.fn(() => Promise.resolve([])),
  };
}

function provideDesktopState({
  bridge = desktopBridge(),
  upload = parsed(),
  signedIn = true,
  api = {},
}: {
  bridge?: ReturnType<typeof desktopBridge>;
  upload?: TradewrightUpload;
  signedIn?: boolean;
  api?: Record<string, unknown>;
} = {}) {
  const user = signal(signedIn ? { email: 'mage@example.test', roles: [] } : null);
  return [
    { provide: DesktopBridgeService, useValue: bridge },
    {
      provide: AuthService,
      useValue: { user, loaded: signal(true), whenReady: () => Promise.resolve(user()) },
    },
    { provide: TRADEWRIGHT_PARSER, useValue: () => Promise.resolve(upload) },
    {
      provide: RealmSelectionService,
      useValue: {
        selected: signal({ region: 'eu' }),
        ensureCatalogLoaded: () => Promise.resolve([DRAENOR.realm, NIGHTSLAYER_HORDE.realm]),
        addKnown: vi.fn(),
      },
    },
    {
      provide: RealmApiService,
      useValue: {
        getRealm: vi.fn((_region: string, slug: string) =>
          of(slug === 'draenor' ? DRAENOR : NIGHTSLAYER_HORDE),
        ),
      },
    },
    { provide: AddonDataApiService, useValue: { listAddonImports: () => of([]), ...api } },
  ];
}

async function setup(options: Parameters<typeof provideDesktopState>[0] = {}) {
  localStorage.clear();
  const bridge = options.bridge ?? desktopBridge();
  TestBed.configureTestingModule({ providers: provideDesktopState({ ...options, bridge }) });
  const service = TestBed.inject(DesktopSyncService);
  await service.loadAll();
  return { service, bridge };
}

describe('DesktopSyncService', () => {
  it('derives the houses of the synced account’s characters', async () => {
    const { service, bridge } = await setup();

    await service.readFiles('retail');

    expect(bridge.readSavedVariables).toHaveBeenCalledWith('retail', 'MAIN');
    expect(bridge.setHouses).toHaveBeenCalledWith('retail', [
      { region: 'eu', auctionHouseId: 1305 },
      { region: 'eu', auctionHouseId: -3 },
    ]);
    // The characters' realms also join the realm picker's recent realms.
    expect(TestBed.inject(RealmSelectionService).addKnown).toHaveBeenCalledWith([DRAENOR.realm]);
  });

  it('lists the realms of the characters’ houses as recent realms without reading the files', async () => {
    const { service } = await setup();
    await service.readFiles('retail');
    const realmSelection = TestBed.inject(RealmSelectionService);
    vi.mocked(realmSelection.addKnown).mockClear();

    await service.rememberCharacterRealms();

    // Draenor's own house and its commodity house are one realm.
    expect(realmSelection.addKnown).toHaveBeenCalledWith([DRAENOR.realm]);
  });

  it('asks the ruleset of Forever realms the files lack, then derives their houses', async () => {
    const bridge = desktopBridge([install({ id: 'forever', gameVersion: 'forever' })]);
    const { service } = await setup({
      bridge,
      upload: parsed({
        gameVersion: 'forever',
        characters: [{ name: 'Ane', realm: 'Nightslayer', faction: 'horde' }],
      }),
    });

    await service.readFiles('forever');
    expect(service.syncStateOf('forever')).toMatchObject({
      phase: 'needsAnswers',
      askedRealms: ['Nightslayer'],
    });

    await service.setRuleset('forever', 'Nightslayer', 'normal');

    expect(service.syncStateOf('forever').phase).toBe('idle');
    expect(bridge.setHouses).toHaveBeenLastCalledWith('forever', [
      { region: 'eu', auctionHouseId: 7001 },
    ]);
  });

  it('removing a character house keeps it out and pushes the rest', async () => {
    const { service, bridge } = await setup();
    await service.readFiles('retail');

    await service.removeHouse('retail', service.housesOf('retail')[1].house);

    expect(bridge.setHouses).toHaveBeenLastCalledWith('retail', [
      { region: 'eu', auctionHouseId: 1305 },
    ]);
  });

  it('keeps prefs per WoW folder, so another folder of the same version starts fresh', async () => {
    const { service, bridge } = await setup();
    service.updatePrefs('retail', { region: 'us', account: 'ALT' });

    bridge.installs.mockResolvedValue([install({ path: 'D:/Games/WoW/_retail_' })]);
    await service.loadInstalls();
    expect(service.prefsOf('retail')).toEqual({});

    bridge.installs.mockResolvedValue([install()]);
    await service.loadInstalls();
    expect(service.prefsOf('retail')).toMatchObject({ region: 'us', account: 'ALT' });
    expect(service.accountOf(service.installs()[0])?.name).toBe('ALT');
  });
});

function serverImport(overrides: Record<string, unknown> = {}) {
  return {
    id: 7,
    gameVersion: 'retail',
    personal: true,
    status: 'complete',
    createdAt: '2026-12-04T10:00:00Z',
    deviceId: 'other-pc',
    deviceName: 'Laptop',
    ...overrides,
  };
}

async function setupPersonal({
  baseline = null as DesktopAccount['baseline'],
  imports = [] as unknown[],
  settings = { syncPersonal: true, contribute: false, startWithSystem: false },
  signedIn = true,
} = {}) {
  localStorage.clear();
  const bridge = desktopBridge([install({ accounts: [account({ baseline })] })]);
  bridge.getSettings.mockResolvedValue(settings);
  const uploader = { upload: vi.fn((..._args: unknown[]) => Promise.resolve({ id: 9 })) };
  const exported = {
    gameVersion: 'retail',
    region: 'eu',
    exportedAt: '2026-12-04T12:00:00Z',
    importId: 7,
    characters: [],
    personal: { holdings: [], warbandBank: [], ledgerEvents: [], income: [] },
  };
  const api = {
    listAddonImports: vi.fn(() => of(imports)),
    exportAddonPersonalData: vi.fn(() => of(exported)),
  };
  TestBed.configureTestingModule({
    providers: [
      ...provideDesktopState({ bridge, signedIn, api }),
      { provide: AddonUploadService, useValue: uploader },
    ],
  });
  const state = TestBed.inject(DesktopSyncService);
  await state.loadAll();
  const service = TestBed.inject(DesktopPersonalSyncService);
  return { service, state, bridge, uploader, api };
}

describe('DesktopPersonalSyncService', () => {
  it('uploads changes of this computer with the device and records the new baseline', async () => {
    const { service, bridge, uploader } = await setupPersonal({
      baseline: { importId: 7, localModifiedAt: 1_000 },
      imports: [serverImport()],
    });

    await service.check('retail', true);

    expect(uploader.upload.mock.calls[0][1]).toMatchObject({
      personal: true,
      region: 'eu',
      device: { deviceId: 'this-pc', deviceName: 'Desk' },
      expectedImportId: 7,
    });
    expect(bridge.setSyncBaseline).toHaveBeenCalledWith('retail', 'MAIN', {
      importId: 9,
      localModifiedAt: 2_000,
    });
  });

  it('turns a server refusal (another upload came first) into the conflict question', async () => {
    const { service, state, bridge, uploader, api } = await setupPersonal({
      baseline: { importId: 7, localModifiedAt: 1_000 },
      imports: [serverImport()],
    });
    uploader.upload.mockImplementation(() => {
      api.listAddonImports.mockReturnValue(of([serverImport({ id: 8 })]));
      const conflict = { code: 'sync-conflict', currentImportId: 8 };
      return Promise.reject(new HttpErrorResponse({ status: 409, error: conflict }));
    });

    await service.check('retail', true);

    expect(state.syncStateOf('retail')).toMatchObject({
      phase: 'conflict',
      conflict: { server: { id: 8 } },
    });
    expect(bridge.setSyncBaseline).not.toHaveBeenCalled();
    expect(bridge.notify).toHaveBeenCalledTimes(1);
  });

  it('asks instead of saving the baseline when another computer uploaded meanwhile', async () => {
    const { service, state, bridge, uploader, api } = await setupPersonal({
      baseline: { importId: 7, localModifiedAt: 1_000 },
      imports: [serverImport()],
    });
    uploader.upload.mockImplementation(() => {
      api.listAddonImports.mockReturnValue(
        of([
          serverImport({ id: 9, deviceId: 'this-pc' }),
          serverImport({ id: 8, status: 'replaced' }),
        ]),
      );
      return Promise.resolve({ id: 9 });
    });

    await service.check('retail', true);

    expect(state.syncStateOf('retail')).toMatchObject({
      phase: 'conflict',
      conflict: { server: { id: 8 } },
    });
    expect(bridge.setSyncBaseline).not.toHaveBeenCalled();
  });

  it('adopts its own newer upload as the baseline instead of uploading again', async () => {
    const { service, state, bridge, uploader } = await setupPersonal({
      baseline: { importId: 7, localModifiedAt: 1_000 },
      imports: [serverImport({ id: 9, deviceId: 'this-pc' })],
    });

    await service.check('retail');

    expect(uploader.upload).not.toHaveBeenCalled();
    expect(bridge.setSyncBaseline).toHaveBeenCalledWith('retail', 'MAIN', {
      importId: 9,
      localModifiedAt: 2_000,
    });
    expect(state.syncStateOf('retail').phase).toBe('inSync');
  });

  it('downloads what another computer uploaded and replaces the addon data', async () => {
    const { service, state, bridge, uploader } = await setupPersonal({
      baseline: { importId: 5, localModifiedAt: 2_000 },
      imports: [serverImport()],
    });

    await service.check('retail');

    expect(uploader.upload).not.toHaveBeenCalled();
    expect(bridge.writePersonal).toHaveBeenCalledWith(
      'retail',
      'retail',
      expect.any(Number),
      expect.objectContaining({ mode: 'replace' }),
    );
    expect(bridge.setSyncBaseline).toHaveBeenCalledWith('retail', 'MAIN', {
      importId: 7,
      localModifiedAt: 2_000,
    });
    expect(state.syncStateOf('retail').phase).toBe('downloaded');
  });

  it('asks once when both sides changed and moves nothing', async () => {
    const { service, state, bridge, uploader } = await setupPersonal({
      baseline: { importId: 5, localModifiedAt: 1_000 },
      imports: [serverImport()],
    });

    await service.check('retail');
    await service.check('retail');

    expect(state.syncStateOf('retail')).toMatchObject({
      phase: 'conflict',
      conflict: { localModifiedAt: 2_000_000, server: { id: 7, deviceName: 'Laptop' } },
    });
    expect(uploader.upload).not.toHaveBeenCalled();
    expect(bridge.writePersonal).not.toHaveBeenCalled();
    expect(bridge.notify).toHaveBeenCalledTimes(1);
    expect(bridge.notify.mock.calls[0][0]).toBe('Tradewright: choose which data to keep');
  });

  it('a conflict resolved with this computer’s data uploads it', async () => {
    const { service, bridge, uploader } = await setupPersonal({ imports: [serverImport()] });
    await service.check('retail');

    await service.keepLocal('retail');

    expect(uploader.upload.mock.calls[0][1]).toMatchObject({ expectedImportId: 7 });
    expect(bridge.writePersonal).not.toHaveBeenCalled();
    expect(bridge.setSyncBaseline).toHaveBeenCalledWith('retail', 'MAIN', {
      importId: 9,
      localModifiedAt: 2_000,
    });
  });

  it('keeping this computer’s data is remembered when the upload has to wait', async () => {
    const { service, state, bridge, uploader } = await setupPersonal({
      baseline: { importId: 5, localModifiedAt: 1_000 },
      imports: [serverImport()],
    });
    // The app keeps the baseline, as it does.
    const [installed] = await bridge.installs();
    bridge.setSyncBaseline.mockImplementation((...args: unknown[]) => {
      Object.assign(installed.accounts[0], { baseline: args[2] });
      return Promise.resolve(null);
    });
    await service.check('retail');
    uploader.upload.mockRejectedValueOnce(new Error('offline'));

    await service.keepLocal('retail');
    expect(bridge.setSyncBaseline).toHaveBeenCalledWith('retail', 'MAIN', {
      importId: 7,
      localModifiedAt: 1_000,
    });

    await service.check('retail');
    expect(uploader.upload).toHaveBeenLastCalledWith(
      expect.anything(),
      expect.objectContaining({ expectedImportId: 7 }),
      expect.anything(),
    );
    expect(state.syncStateOf('retail').phase).not.toBe('conflict');
  });

  it('keeping this computer’s data asks again when another upload came after the question', async () => {
    const { service, state, uploader, api } = await setupPersonal({
      baseline: { importId: 5, localModifiedAt: 1_000 },
      imports: [serverImport()],
    });
    await service.check('retail');
    api.listAddonImports.mockReturnValue(of([serverImport(), serverImport({ id: 8 })]));
    await state.loadImports();

    await service.keepLocal('retail');

    expect(uploader.upload).not.toHaveBeenCalled();
    expect(state.syncStateOf('retail').conflict?.server.id).toBe(8);
  });

  it('a conflict resolved with the server’s data downloads it', async () => {
    const { service, bridge, uploader } = await setupPersonal({ imports: [serverImport()] });
    await service.check('retail');

    await service.useServer('retail');

    expect(uploader.upload).not.toHaveBeenCalled();
    expect(bridge.writePersonal).toHaveBeenCalled();
  });

  it('with the sync off only the contribution is uploaded after a session', async () => {
    const { service, bridge, uploader } = await setupPersonal({
      settings: { syncPersonal: false, contribute: true, startWithSystem: false },
      imports: [serverImport()],
    });

    await service.check('retail', true);

    expect(uploader.upload).toHaveBeenCalledTimes(1);
    expect(uploader.upload.mock.calls[0][1]).toMatchObject({ personal: false, contribute: true });
    expect(bridge.writePersonal).not.toHaveBeenCalled();
    expect(bridge.setSyncBaseline).not.toHaveBeenCalled();
  });

  it('does nothing signed out', async () => {
    const { service, bridge } = await setupPersonal({ signedIn: false });

    await service.check('retail', true);

    expect(bridge.readSavedVariables).not.toHaveBeenCalled();
  });

  it('tells the app when the session ends', async () => {
    const { service, bridge } = await setupPersonal();
    service.start();
    TestBed.tick();
    await vi.waitFor(() => expect(bridge.session).toHaveBeenCalledWith(true));

    TestBed.inject(AuthService).user.set(null);
    TestBed.tick();

    await vi.waitFor(() => expect(bridge.session).toHaveBeenLastCalledWith(false));
  });

  it('tells the app the sign-in state when it starts', async () => {
    const { service, bridge } = await setupPersonal({ signedIn: false });

    service.start();
    TestBed.tick();

    await vi.waitFor(() => expect(bridge.session).toHaveBeenCalledWith(false));
  });
});
