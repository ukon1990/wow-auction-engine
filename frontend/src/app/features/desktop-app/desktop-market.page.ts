import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { DesktopInstall } from '@core/services/desktop-bridge.service';
import { gameVersionLabel } from '@core/utils/forever-realm';
import { SelectInputComponent } from '@ui';
import { DesktopActionsService } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';
import { HouseListComponent } from './house-list.component';

const REGION_OPTIONS = ['us', 'eu', 'kr', 'tw'].map((id) => ({ id, label: id.toUpperCase() }));

/** Market data: the houses kept current per install, the region when the files lack it, and "Add a realm". */
@Component({
  selector: 'app-desktop-market-page',
  imports: [HouseListComponent, SelectInputComponent],
  template: `
    <div class="flex flex-col gap-1">
      <span class="ee-label text-outline" i18n="@@desktopApp.eyebrow">Tradewright desktop</span>
      <h1
        class="font-cinzel text-3xl font-bold text-primary-container"
        i18n="@@desktopApp.market.route"
      >
        Market data
      </h1>
      <p class="text-sm text-on-surface-variant" i18n="@@desktopApp.market.intro">
        The app downloads prices for these auction houses into Tradewright. The game reads them at
        login or /reload.
      </p>
    </div>
    @for (install of sync.supportedInstalls(); track install.id) {
      <section
        class="grid min-w-0 gap-4 rounded-lg border border-white/10 bg-surface-container-high p-4"
      >
        @if (!sync.prefsOf(install.id).scanRegion) {
          <ee-select-input
            label="Region"
            i18n-label="@@desktopApp.install.region"
            hint="The files do not say which region you play in."
            i18n-hint="@@desktopApp.install.regionHint"
            placeholder="Choose a region"
            i18n-placeholder="@@desktopApp.install.regionPlaceholder"
            [options]="regionOptions"
            [value]="sync.regionOf(install.id) ?? ''"
            (valueChanged)="actions.chooseRegion(install, $event)"
          />
        }
        <app-house-list
          [install]="install"
          [title]="title(install)"
          [rows]="sync.housesOf(install.id)"
          [dataStatus]="sync.dataStatus()"
          [region]="sync.regionOf(install.id)"
          [adding]="actions.addingRealm()"
          (removed)="actions.removeHouse(install, $event)"
          (added)="actions.addRealm(install, $event)"
        />
      </section>
    } @empty {
      <p class="text-sm text-on-surface-variant" i18n="@@desktopApp.wow.noSupported">
        This folder has no Retail or Forever install. Tradewright does not support MoP Classic yet.
        Choose another folder with Change.
      </p>
    }
    @if (actions.errors().market; as message) {
      <p
        class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
        role="alert"
      >
        {{ message }}
      </p>
    }
  `,
  host: { class: 'flex flex-col gap-6' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopMarketPage {
  protected readonly sync = inject(DesktopSyncService);
  protected readonly actions = inject(DesktopActionsService);
  protected readonly regionOptions = REGION_OPTIONS;

  protected title(install: DesktopInstall): string {
    const version = gameVersionLabel(install.gameVersion);
    return $localize`:@@desktopApp.market.installTitle:${version}:version: realms`;
  }
}
