import { DecimalPipe, NgTemplateOutlet } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  signal,
} from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';

import {
  AddonCharacterRequest,
  AddonDataApiService,
  AddonImport,
  AddonImportRequest,
} from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';
import { foreverHouseOptions, gameVersionOptions } from '@core/utils/forever-realm';
import {
  EE_FORMAT_LOCALE,
  formatLocaleDate,
  IconButtonComponent,
  LocaleDatePipe,
  SelectInputComponent,
} from '@ui';
import {
  TRADEWRIGHT_ERRORS,
  TradewrightCharacter,
  TradewrightUpload,
  TradewrightUploadError,
  contributionSection,
  foreverScanHouse,
  gameVersionErrorMessage,
  isTradewrightFile,
  personalSection,
  readTradewrightFilesInWorker,
} from '../../../utilities/process';
import { CurseforgeLinkComponent } from '@shared/curseforge-link/curseforge-link.component';
import { AddonDataFrameComponent } from './addon-data-frame.component';

const REGIONS = Object.values(AddonImportRequest.RegionEnum);

@Component({
  selector: 'app-addon-data-page',
  imports: [
    CurseforgeLinkComponent,
    DecimalPipe,
    IconButtonComponent,
    LocaleDatePipe,
    NgTemplateOutlet,
    AddonDataFrameComponent,
    SelectInputComponent,
  ],
  templateUrl: './addon-data.page.html',
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddonDataPage {
  private readonly api = inject(AddonDataApiService);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  private readonly toast = inject(ToastService);

  protected readonly files = signal<readonly File[]>([]);
  protected readonly upload = signal<TradewrightUpload | null>(null);
  protected readonly reading = signal(false);
  protected readonly readError = signal<string | null>(null);
  protected readonly personal = signal(true);
  protected readonly contribute = signal(false);
  protected readonly region = signal<string>(
    inject(RealmSelectionService).selected()?.region ?? 'eu',
  );
  /** The player's ruleset choices; realms whose characters all carry one in the files are prefilled. */
  private readonly chosenRulesets = signal<Readonly<Partial<Record<string, string>>>>({});
  private readonly fileRulesets = computed(() => fileRulesets(this.upload()?.characters ?? []));
  protected readonly rulesets = computed(() => ({
    ...this.chosenRulesets(),
    ...this.fileRulesets(),
  }));
  protected readonly uploadStep = signal(0);
  protected readonly uploadError = signal<string | null>(null);
  protected readonly imports = signal<readonly AddonImport[]>([]);
  protected readonly historyError = signal<string | null>(null);
  /** The account setting; null until loaded. */
  protected readonly preferOwnSaleRates = signal<boolean | null>(null);

  protected readonly regionOptions = REGIONS.map((id) => ({ id, label: id.toUpperCase() }));
  protected readonly rulesetOptions = [
    { id: 'normal', label: $localize`:@@addonData.ruleset.normal:Normal` },
    { id: 'pvp', label: $localize`:@@addonData.ruleset.pvp:PvP` },
    { id: 'rp', label: $localize`:@@addonData.ruleset.rp:Roleplay` },
    { id: 'rp-pvp', label: $localize`:@@addonData.ruleset.rpPvp:Roleplay PvP` },
    { id: 'hardcore', label: $localize`:@@addonData.ruleset.hardcore:Hardcore` },
  ];
  protected readonly foreverRealms = computed(() => {
    const upload = this.upload();
    return upload?.gameVersion === 'forever' && this.personal()
      ? [...new Set(upload.characters.map((character) => character.realm))]
      : [];
  });
  /** Forever realms the files give no single ruleset for: the player picks it. */
  protected readonly askedRealms = computed(() =>
    this.foreverRealms().filter((realm) => !this.fileRulesets()[realm]),
  );
  /** Contributing needs the collector id the addon creates on its first login. */
  protected readonly canContribute = computed(() => !!this.upload()?.collectorId);
  protected readonly contributes = computed(() => this.contribute() && this.canContribute());
  protected readonly withdrawing = signal(false);
  protected readonly houseOptions = foreverHouseOptions();
  protected readonly chosenHouse = signal('');
  /** The Forever house the scans come from when every character shares one; else the player chooses. */
  private readonly derivedHouse = computed(() =>
    foreverScanHouse(this.upload()?.characters ?? [], this.rulesets()),
  );
  protected readonly asksHouse = computed(
    () =>
      this.upload()?.gameVersion === 'forever' &&
      !!this.upload()?.sections.scans &&
      this.contributes() &&
      !this.derivedHouse(),
  );
  protected readonly uploadSteps = computed(
    () => 2 + Number(this.personal()) + Number(this.contributes()),
  );
  protected readonly canUpload = computed(
    () =>
      this.upload() !== null &&
      (this.personal() || this.contributes()) &&
      this.uploadStep() === 0 &&
      this.foreverRealms().every((realm) => this.rulesets()[realm]) &&
      (!this.asksHouse() || !!this.chosenHouse()),
  );

  constructor() {
    afterNextRender(() => {
      void this.loadImports();
      this.api.getAddonSettings().subscribe({
        next: (settings) => this.preferOwnSaleRates.set(settings.preferOwnSaleRates),
        error: () => undefined,
      });
    });
  }

  protected async savePreferOwnSaleRates(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    try {
      const saved = await firstValueFrom(
        this.api.putAddonSettings({ preferOwnSaleRates: input.checked }),
      );
      this.preferOwnSaleRates.set(saved.preferOwnSaleRates);
      this.toast.success($localize`:@@addonData.preferOwnSaleRates.saved:Setting saved.`);
    } catch {
      input.checked = !input.checked;
      this.toast.error(
        $localize`:@@addonData.preferOwnSaleRates.error:The setting could not be saved. Try again.`,
      );
    }
  }

  protected gameVersionLabel(version: string): string {
    return gameVersionOptions().find((option) => option.id === version)?.label ?? version;
  }

  protected formatOf(fileName: string): string {
    const format = this.upload()?.files.find((file) => file.name === fileName)?.format;
    return format ? `v${format}` : '—';
  }

  protected factionLabel(faction: string): string {
    if (faction === 'alliance') return $localize`:@@addonData.faction.alliance:Alliance`;
    if (faction === 'horde') return $localize`:@@addonData.faction.horde:Horde`;
    return $localize`:@@addonData.faction.neutral:Neutral`;
  }

  protected deleteLabel(addonImport: AddonImport): string {
    const date = formatLocaleDate(addonImport.createdAt, 'short', this.formatLocale());
    return $localize`:@@addonData.history.deleteLabel:Delete import of ${date}:date:`;
  }

  protected setRuleset(realm: string, ruleset: string): void {
    this.chosenRulesets.update((rulesets) => ({ ...rulesets, [realm]: ruleset }));
  }

  protected async onFolderSelected(event: Event): Promise<void> {
    const files = [...((event.target as HTMLInputElement).files ?? [])].filter((file) =>
      isTradewrightFile(file.name),
    );
    this.files.set(files);
    this.upload.set(null);
    this.readError.set(null);
    this.uploadError.set(null);
    if (!files.length) {
      this.readError.set(readErrorMessage(new TradewrightUploadError(TRADEWRIGHT_ERRORS.noFiles)));
      return;
    }
    this.reading.set(true);
    try {
      this.upload.set(await readTradewrightFilesInWorker(files));
    } catch (cause) {
      this.readError.set(readErrorMessage(cause));
    } finally {
      this.reading.set(false);
    }
  }

  protected async startUpload(): Promise<void> {
    const upload = this.upload();
    if (!upload || !this.canUpload()) return;
    this.uploadError.set(null);
    let created: AddonImport | null = null;
    try {
      this.uploadStep.set(1);
      created = await firstValueFrom(this.api.createAddonImport(this.importRequest(upload)));
      if (this.personal()) {
        this.uploadStep.update((step) => step + 1);
        const section = personalSection(upload.sections, upload.characters);
        await firstValueFrom(this.api.putAddonImportPersonal(created.id, section));
      }
      if (this.contributes()) {
        this.uploadStep.update((step) => step + 1);
        const section = contributionSection(upload.sections, {
          region: this.region(),
          foreverHouse:
            upload.gameVersion === 'forever' ? (this.derivedHouse() ?? this.chosenHouse()) : null,
        });
        await firstValueFrom(this.api.putAddonImportContribution(created.id, section));
      }
      this.uploadStep.set(this.uploadSteps());
      await firstValueFrom(this.api.completeAddonImport(created.id));
      this.files.set([]);
      this.upload.set(null);
    } catch (cause) {
      if (created) await firstValueFrom(this.api.deleteAddonImport(created.id)).catch(() => null);
      this.uploadError.set(uploadErrorMessage(cause));
    } finally {
      this.uploadStep.set(0);
    }
    await this.loadImports();
  }

  protected async deleteImport(addonImport: AddonImport): Promise<void> {
    const confirmed = window.confirm(
      $localize`:@@addonData.history.deleteConfirm:Delete this import? Its private data is removed. Your contributions stay until you withdraw them or delete your last import.`,
    );
    if (!confirmed) return;
    try {
      await firstValueFrom(this.api.deleteAddonImport(addonImport.id));
      this.imports.update((imports) => imports.filter((item) => item.id !== addonImport.id));
    } catch {
      this.historyError.set(
        $localize`:@@addonData.history.deleteError:The import could not be deleted. Try again.`,
      );
    }
  }

  protected async withdrawContributions(): Promise<void> {
    const confirmed = window.confirm(
      $localize`:@@addonData.contributions.withdrawConfirm:Withdraw everything you contributed? Your private data stays.`,
    );
    if (!confirmed || this.withdrawing()) return;
    this.withdrawing.set(true);
    try {
      await firstValueFrom(this.api.withdrawAddonContributions());
      this.toast.success(
        $localize`:@@addonData.contributions.withdrawn:Your contributions were withdrawn.`,
      );
    } catch {
      this.toast.error(
        $localize`:@@addonData.contributions.withdrawError:Your contributions could not be withdrawn. Try again.`,
      );
    } finally {
      this.withdrawing.set(false);
    }
  }

  private importRequest(upload: TradewrightUpload): AddonImportRequest {
    const personal = this.personal();
    const contribute = this.contributes();
    return {
      gameVersion: upload.gameVersion,
      region: this.region() as AddonImportRequest.RegionEnum,
      addonVersion: upload.addonVersion,
      formats: upload.formats,
      personal,
      contribute,
      ...(contribute && upload.collectorId ? { collectorId: upload.collectorId } : {}),
      characters: (personal ? upload.characters : []).map(
        ({ name, realm, faction, professions }) => ({
          name,
          realm,
          faction: faction as AddonCharacterRequest.FactionEnum,
          professions,
          ...(upload.gameVersion === 'forever'
            ? {
                foreverRuleset: this.rulesets()[realm] as AddonCharacterRequest.ForeverRulesetEnum,
              }
            : {}),
        }),
      ),
    };
  }

  private async loadImports(): Promise<void> {
    try {
      this.imports.set(await firstValueFrom(this.api.listAddonImports()));
      this.historyError.set(null);
    } catch {
      this.historyError.set(
        $localize`:@@addonData.history.loadError:Your imports could not be loaded.`,
      );
    }
  }
}

/** The ruleset of each realm whose characters all carry the same one in the files. */
export function fileRulesets(
  characters: readonly TradewrightCharacter[],
): Readonly<Partial<Record<string, string>>> {
  const byRealm = new Map<string, Set<string | undefined>>();
  for (const { realm, ruleset } of characters) {
    byRealm.set(realm, (byRealm.get(realm) ?? new Set()).add(ruleset));
  }
  return Object.fromEntries(
    [...byRealm].flatMap(([realm, rulesets]) => {
      const [ruleset] = rulesets;
      return rulesets.size === 1 && ruleset ? [[realm, ruleset]] : [];
    }),
  );
}

/** The translated message for a failed upload; nothing of it is kept. */
export function uploadErrorMessage(cause: unknown): string {
  // The backend's detail when the addon's collector id is linked to another account.
  if (
    cause instanceof HttpErrorResponse &&
    cause.status === 400 &&
    /another account/i.test(String(cause.error?.detail))
  ) {
    return $localize`:@@addonData.upload.collectorTaken:These files contribute under a contributor id that belongs to another account. Turn off Contribute game data to save only your own data.`;
  }
  if (cause instanceof HttpErrorResponse && cause.status === 403) {
    return $localize`:@@addonData.upload.blocked:Contributions from this account are blocked. Turn off Contribute game data to save only your own data.`;
  }
  return $localize`:@@addonData.upload.error:The upload failed. Nothing was saved; try again.`;
}

/** The translated message for a refused folder. */
export function readErrorMessage(cause: unknown): string {
  const fileName = cause instanceof TradewrightUploadError ? cause.fileName : null;
  switch (cause instanceof Error ? cause.message : null) {
    case TRADEWRIGHT_ERRORS.noFiles:
      return $localize`:@@addonData.error.noFiles:No Tradewright files in this folder. Choose the SavedVariables folder of your account.`;
    case TRADEWRIGHT_ERRORS.professionsMissing:
      return $localize`:@@addonData.error.professionsMissing:Tradewright_Professions.lua is missing. Log in to a character with Tradewright, then try again.`;
    case TRADEWRIGHT_ERRORS.duplicateFile:
      return $localize`:@@addonData.error.duplicateFile:${fileName}:fileName: was found twice. Choose one SavedVariables folder.`;
    case TRADEWRIGHT_ERRORS.unsupportedFormat:
      return $localize`:@@addonData.error.unsupportedFormat:${fileName}:fileName: uses a Tradewright file format this site does not support. Use the current Tradewright release and log in once so it saves the file again.`;
    default:
      return (
        gameVersionErrorMessage(cause) ??
        $localize`:@@addonData.error.unreadable:These files could not be read. Log in once with Tradewright so it saves them again, then try again.`
      );
  }
}
