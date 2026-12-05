import { DecimalPipe } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { AddonDataApiService, AddonImport, AddonImportRequest } from '@api/generated';
import {
  AddonUploadService,
  fileRulesets,
  readErrorMessage,
  rulesetOptions,
  uploadErrorMessage,
} from '@core/services/addon-upload.service';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';
import { foreverHouseOptions, gameVersionLabel } from '@core/utils/forever-realm';
import {
  EE_FORMAT_LOCALE,
  formatLocaleDate,
  IconButtonComponent,
  LocaleDatePipe,
  SelectInputComponent,
  SwitchComponent,
} from '@ui';
import {
  TRADEWRIGHT_ERRORS,
  TradewrightUpload,
  TradewrightUploadError,
  foreverScanHouse,
  isTradewrightFile,
  readTradewrightFilesInWorker,
} from '../../../utilities/process';
import { CurseforgeLinkComponent } from '@shared/curseforge-link/curseforge-link.component';
import { CharacterRealm, characterRealms, findRealm } from '../../desktop-app/desktop-houses';
import { AddonDataFrameComponent } from './addon-data-frame.component';

const REGIONS = Object.values(AddonImportRequest.RegionEnum);

@Component({
  selector: 'app-addon-data-page',
  imports: [
    CurseforgeLinkComponent,
    DecimalPipe,
    IconButtonComponent,
    LocaleDatePipe,
    AddonDataFrameComponent,
    RouterLink,
    SelectInputComponent,
    SwitchComponent,
  ],
  templateUrl: './addon-data.page.html',
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddonDataPage {
  private readonly api = inject(AddonDataApiService);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  private readonly toast = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly uploader = inject(AddonUploadService);
  private readonly realmSelection = inject(RealmSelectionService);

  protected readonly files = signal<readonly File[]>([]);
  protected readonly upload = signal<TradewrightUpload | null>(null);
  protected readonly reading = signal(false);
  protected readonly readError = signal<string | null>(null);
  protected readonly personal = signal(true);
  protected readonly contribute = signal(false);
  protected readonly region = signal<string>(this.realmSelection.selected()?.region ?? 'eu');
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
  protected readonly rulesetOptions = rulesetOptions();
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
  protected readonly uploadSteps = computed(() =>
    AddonUploadService.steps({ personal: this.personal(), contribute: this.contributes() }),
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

  protected readonly gameVersionLabel = gameVersionLabel;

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
    try {
      await this.uploader.upload(
        upload,
        {
          personal: this.personal(),
          contribute: this.contributes(),
          region: this.region(),
          rulesets: this.rulesets(),
          foreverHouse: this.derivedHouse() ?? this.chosenHouse(),
        },
        (step) => this.uploadStep.set(step),
      );
      void this.rememberRealms(characterRealms(upload, this.rulesets()), this.region());
      this.files.set([]);
      this.upload.set(null);
    } catch (cause) {
      this.uploadError.set(uploadErrorMessage(cause));
    } finally {
      this.uploadStep.set(0);
    }
    await this.loadImports();
  }

  protected async deleteImport(addonImport: AddonImport): Promise<void> {
    const confirmed = await this.confirmDialog.confirm({
      message: $localize`:@@addonData.history.deleteConfirm:Delete this import? Its characters, inventory, ledger and sales, income and salvage log are removed. Anonymous game data you contributed stays. This cannot be undone.`,
      confirmLabel: $localize`:@@addonData.history.delete:Delete`,
      destructive: true,
    });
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

  /** The characters' realms join the recent realms of the realm picker (`addKnown`). */
  private async rememberRealms(refs: readonly CharacterRealm[], region: string): Promise<void> {
    const catalogue = await this.realmSelection.ensureCatalogLoaded().catch(() => []);
    this.realmSelection.addKnown(refs.flatMap((ref) => findRealm(ref, region, catalogue) ?? []));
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
