import { HttpErrorResponse } from '@angular/common/http';
import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';

import { AddonDataApiService, AddonImport, AddonImportRequest } from '@api/generated';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import {
  GAME_VERSION_ERRORS,
  TRADEWRIGHT_ERRORS,
  TradewrightUpload,
  TradewrightUploadError,
} from '../../../utilities/process';
import { readErrorMessage } from '@core/services/addon-upload.service';
import { AddonDataPage } from './addon-data.page';

function tradewrightUpload(overrides: Partial<TradewrightUpload> = {}): TradewrightUpload {
  return {
    gameVersion: 'retail',
    addonVersion: '1.2.0',
    formats: { professions: 1, sources: 1 },
    collectorId: 'abc123',
    characters: [{ name: 'Ane', realm: 'Draenor', faction: 'horde' }],
    files: [{ name: 'Tradewright_Professions.lua', size: 1, format: 1 }],
    counts: {
      characters: 1,
      itemsHeld: 2,
      ledgerEvents: 3,
      vendorItems: 4,
      lootCounts: 5,
      yields: 6,
      saleOutcomes: 7,
      recipes: 8,
    },
    sections: {
      holdings: { 'Ane-Draenor': { money: 5, bags: { '3371': 2 } } },
      warbandBank: null,
      ledgerEvents: [],
      income: {},
      salvageLog: [],
      walletHistory: {},
      sources: null,
      scans: null,
      professionsByCharacter: {},
    },
    ...overrides,
  };
}

function addonImport(overrides: Partial<AddonImport> = {}): AddonImport {
  return {
    id: 7,
    gameVersion: 'retail',
    region: 'eu',
    addonVersion: '1.2.0',
    personal: true,
    contribute: false,
    status: 'complete',
    characterCount: 1,
    counts: {},
    createdAt: '2026-12-02T15:58:00Z',
    ...overrides,
  };
}

async function setup(imports: AddonImport[] = []) {
  const api = {
    listAddonImports: vi.fn(() => of(imports)),
    createAddonImport: vi.fn<(request: AddonImportRequest) => Observable<AddonImport>>(() =>
      of(addonImport({ status: 'uploading' })),
    ),
    putAddonImportPersonal: vi.fn(() => of(undefined)),
    putAddonImportContribution: vi.fn(() => of(undefined)),
    completeAddonImport: vi.fn<(id: number) => Observable<AddonImport>>(() => of(addonImport())),
    deleteAddonImport: vi.fn(() => of(undefined)),
    getAddonSettings: vi.fn(() => of({ preferOwnSaleRates: true })),
    putAddonSettings: vi.fn((settings: { preferOwnSaleRates: boolean }) => of(settings)),
  };
  const confirm = vi.fn<ConfirmDialogService['confirm']>(() => Promise.resolve(true));
  const realmSelection = {
    selected: signal({ region: 'us' }),
    ensureCatalogLoaded: () =>
      Promise.resolve([{ region: 'us', slug: 'draenor', name: 'Draenor', gameVersion: 'retail' }]),
    addKnown: vi.fn(),
  };
  TestBed.configureTestingModule({
    imports: [AddonDataPage],
    providers: [
      provideRouter([]),
      { provide: ConfirmDialogService, useValue: { confirm } },
      { provide: AddonDataApiService, useValue: api },
      { provide: RealmSelectionService, useValue: realmSelection },
    ],
  });
  const fixture = TestBed.createComponent(AddonDataPage);
  await fixture.whenStable();
  const page = fixture.componentInstance as unknown as {
    upload: WritableSignal<TradewrightUpload | null>;
  };
  const element = fixture.nativeElement as HTMLElement;
  const show = async (upload: TradewrightUpload) => {
    page.upload.set(upload);
    await fixture.whenStable();
  };
  const button = (name: string) =>
    [...element.querySelectorAll('button')].find(
      (candidate) =>
        candidate.textContent?.includes(name) ||
        candidate.getAttribute('aria-label')?.includes(name),
    )!;
  return { api, confirm, fixture, element, show, button, realmSelection };
}

describe('AddonDataPage', () => {
  it('saves private data by default and contributes only when switched on', async () => {
    const { element, show } = await setup();
    await show(tradewrightUpload());

    const switches = [...element.querySelectorAll('[role="switch"]')];
    expect(switches.map((item) => item.getAttribute('aria-checked'))).toEqual(['true', 'false']);
    expect(element.textContent).toContain('Ledger entries: 3');
    expect(element.textContent).toContain('Sale outcomes: 7');
  });

  it('loads the sale rate setting and saves it on change', async () => {
    const { api, element, show, fixture } = await setup();
    await show(tradewrightUpload());

    const checkbox = element.querySelector<HTMLInputElement>('input[type="checkbox"]')!;
    expect(checkbox.checked).toBe(true);
    checkbox.click();
    await fixture.whenStable();
    expect(api.putAddonSettings).toHaveBeenCalledWith({ preferOwnSaleRates: false });
    expect(checkbox.checked).toBe(false);
  });

  it('creates and completes the import, sending characters only when saving private data', async () => {
    const { api, element, show, button, fixture } = await setup();
    await show(tradewrightUpload());

    button('Upload').click();
    await fixture.whenStable();
    expect(api.createAddonImport).toHaveBeenCalledWith(
      expect.objectContaining({ region: 'us', personal: true, contribute: false }),
    );
    expect(api.createAddonImport.mock.calls[0]![0]).not.toHaveProperty('collectorId');
    expect(api.putAddonImportPersonal).toHaveBeenCalledWith(
      7,
      expect.objectContaining({
        holdings: [
          { character: 'Ane-Draenor', money: 5, items: [{ itemId: 3371, bags: 2, bank: 0 }] },
        ],
      }),
    );
    expect(api.completeAddonImport).toHaveBeenCalledWith(7);
    expect(api.putAddonImportContribution).not.toHaveBeenCalled();

    await show(tradewrightUpload({ gameVersion: 'forever' }));
    const [personal, contribute] = element.querySelectorAll<HTMLElement>('[role="switch"]');
    personal!.click();
    contribute!.click();
    await fixture.whenStable();
    button('Upload').click();
    await fixture.whenStable();
    expect(api.createAddonImport).toHaveBeenLastCalledWith(
      expect.objectContaining({
        personal: false,
        contribute: true,
        collectorId: 'abc123',
        characters: [],
      }),
    );
    expect(api.putAddonImportPersonal).toHaveBeenCalledOnce();
    expect(api.putAddonImportContribution).toHaveBeenCalledWith(
      7,
      expect.objectContaining({ npcs: [], sales: [] }),
    );
  });

  it('needs a ruleset for every WoW Forever realm before uploading, and sends the professions', async () => {
    const { api, element, show, button, fixture } = await setup();
    await show(
      tradewrightUpload({
        gameVersion: 'forever',
        characters: [{ name: 'Bo', realm: 'Stinson', faction: 'horde', professions: [393] }],
      }),
    );

    expect(button('Upload').disabled).toBe(true);
    const ruleset = element.querySelectorAll('select')[1] as HTMLSelectElement;
    ruleset.value = 'pvp';
    ruleset.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    button('Upload').click();
    await fixture.whenStable();

    expect(api.createAddonImport).toHaveBeenCalledWith(
      expect.objectContaining({
        characters: [
          {
            name: 'Bo',
            realm: 'Stinson',
            faction: 'horde',
            professions: [393],
            foreverRuleset: 'pvp',
          },
        ],
      }),
    );
  });

  it('takes WoW Forever rulesets from the files and asks only for unknown or mixed realms', async () => {
    const { api, element, show, button, fixture } = await setup();
    await show(
      tradewrightUpload({
        gameVersion: 'forever',
        characters: [
          { name: 'Bo', realm: 'Stinson', faction: 'horde', ruleset: 'pvp' },
          { name: 'Cy', realm: 'Stinson', faction: 'horde', ruleset: 'pvp' },
          { name: 'Di', realm: 'Mixed', faction: 'alliance', ruleset: 'pvp' },
          { name: 'Ed', realm: 'Mixed', faction: 'alliance', ruleset: 'normal' },
        ],
      }),
    );

    const selects = element.querySelectorAll('select');
    expect(selects).toHaveLength(2);
    expect(selects[1]!.labels?.[0]?.textContent).toContain('Mixed');
    expect(button('Upload').disabled).toBe(true);
    selects[1]!.value = 'normal';
    selects[1]!.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    button('Upload').click();
    await fixture.whenStable();

    expect(api.createAddonImport).toHaveBeenCalledWith(
      expect.objectContaining({
        characters: [
          { name: 'Bo', realm: 'Stinson', faction: 'horde', foreverRuleset: 'pvp' },
          { name: 'Cy', realm: 'Stinson', faction: 'horde', foreverRuleset: 'pvp' },
          { name: 'Di', realm: 'Mixed', faction: 'alliance', foreverRuleset: 'normal' },
          { name: 'Ed', realm: 'Mixed', faction: 'alliance', foreverRuleset: 'normal' },
        ],
      }),
    );
  });

  it('asks which WoW Forever auction house contributed scans come from', async () => {
    const { api, element, show, button, fixture } = await setup();
    const upload = tradewrightUpload({ gameVersion: 'forever' });
    await show({ ...upload, sections: { ...upload.sections, scans: { commodities: {} } } });
    const [personal, contribute] = element.querySelectorAll<HTMLElement>('[role="switch"]');
    personal!.click();
    contribute!.click();
    await fixture.whenStable();

    expect(button('Upload').disabled).toBe(true);
    const house = element.querySelectorAll('select')[1] as HTMLSelectElement;
    expect(house.labels?.[0]?.textContent).toContain('Which auction house did you scan?');
    house.value = 'pvp-blackwater';
    house.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    button('Upload').click();
    await fixture.whenStable();

    expect(api.putAddonImportContribution).toHaveBeenCalledWith(
      7,
      expect.objectContaining({ scans: { foreverHouse: 'pvp-blackwater', rows: [] } }),
    );
  });

  it('adds the characters’ realms to the recent realms after an upload', async () => {
    const { show, button, fixture, realmSelection } = await setup();
    await show(tradewrightUpload());

    button('Upload').click();
    await fixture.whenStable();

    expect(realmSelection.addKnown).toHaveBeenCalledWith([
      expect.objectContaining({ region: 'us', slug: 'draenor' }),
    ]);
  });

  it('removes a half-finished import and explains a blocked contributor', async () => {
    const { api, element, show, button, fixture, realmSelection } = await setup();
    api.completeAddonImport.mockReturnValueOnce(throwError(() => new Error('offline')));
    await show(tradewrightUpload());
    button('Upload').click();
    await fixture.whenStable();

    expect(api.deleteAddonImport).toHaveBeenCalledWith(7);
    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Nothing was saved');

    api.createAddonImport.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 403 })),
    );
    button('Upload').click();
    await fixture.whenStable();
    expect(api.deleteAddonImport).toHaveBeenCalledOnce();
    expect(element.querySelector('[role="alert"]')?.textContent).toContain('blocked');
    expect(realmSelection.addKnown).not.toHaveBeenCalled();
  });

  it('deletes an import from the history only after the destructive confirm', async () => {
    const { api, confirm, element, button, fixture } = await setup([
      addonImport(),
      addonImport({ id: 8, status: 'replaced' }),
    ]);
    expect(element.textContent).toContain('Replaced');
    confirm.mockResolvedValueOnce(false);

    button('Delete').click();
    await fixture.whenStable();
    expect(confirm).toHaveBeenCalledWith(expect.objectContaining({ destructive: true }));
    expect(api.deleteAddonImport).not.toHaveBeenCalled();

    button('Delete').click();
    await fixture.whenStable();
    expect(api.deleteAddonImport).toHaveBeenCalledWith(7);
    expect(element.querySelectorAll('tbody tr')).toHaveLength(1);
  });

  it('has no withdraw and links to the profile for deleting all personal data', async () => {
    const { element } = await setup();

    expect(element.textContent).not.toContain('Withdraw');
    expect(element.querySelector('a[href="/profile"]')?.textContent).toContain('your profile');
  });

  it('cannot contribute without a collector id and explains a collector id of another account', async () => {
    const { api, element, show, button, fixture } = await setup();
    await show(tradewrightUpload({ collectorId: null }));
    const contribute = element.querySelectorAll<HTMLButtonElement>('[role="switch"]')[1]!;
    expect(contribute.disabled).toBe(true);
    expect(element.textContent).toContain('has not created a contributor id');

    await show(tradewrightUpload());
    contribute.click();
    api.putAddonImportContribution.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: { detail: 'The collector id belongs to another account' },
          }),
      ),
    );
    await fixture.whenStable();
    button('Upload').click();
    await fixture.whenStable();
    expect(element.querySelector('[role="alert"]')?.textContent).toContain(
      'belongs to another account',
    );
  });

  it('explains refused folders', () => {
    expect(
      readErrorMessage(
        new TradewrightUploadError(TRADEWRIGHT_ERRORS.unsupportedFormat, 'Tradewright.lua'),
      ),
    ).toContain('Tradewright.lua uses a Tradewright file format');
    expect(readErrorMessage(new Error(GAME_VERSION_ERRORS.mixed))).toContain('mix retail');
  });
});
