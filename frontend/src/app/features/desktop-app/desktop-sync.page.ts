import { ChangeDetectionStrategy, Component, computed, inject, linkedSignal } from '@angular/core';

import { gameVersionLabel } from '@core/utils/forever-realm';
import { SelectInputComponent } from '@ui';
import { DesktopActionsService } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';
import { SyncPanelComponent } from './sync-panel.component';

/** Sync: the switches, each install's state with "Sync now", the history, and Restore. */
@Component({
  selector: 'app-desktop-sync-page',
  imports: [SelectInputComponent, SyncPanelComponent],
  template: `
    <div class="flex flex-col gap-1">
      <span class="ee-label text-outline" i18n="@@desktopApp.eyebrow">Tradewright desktop</span>
      <h1
        class="font-cinzel text-3xl font-bold text-primary-container"
        i18n="@@desktopApp.sync.route"
      >
        Sync
      </h1>
    </div>
    <section
      class="grid min-w-0 gap-4 rounded-lg border border-white/10 bg-surface-container-high p-4"
      aria-label="Sync"
      i18n-aria-label="@@desktopApp.sync.route"
    >
      <app-sync-panel (failed)="actions.failed('sync', $event)" />
      @if (actions.errors().sync; as message) {
        <p
          class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
          role="alert"
        >
          {{ message }}
        </p>
      }
    </section>

    <section
      id="desktop-restore"
      class="grid min-w-0 gap-3 rounded-lg border border-white/10 bg-surface-container-high p-4"
      aria-labelledby="desktop-restore-title"
    >
      <h2
        id="desktop-restore-title"
        class="font-cinzel text-lg font-bold text-primary-container"
        i18n="@@desktopApp.restore.title"
      >
        Restore on this computer
      </h2>
      <p class="text-sm text-on-surface-variant" i18n="@@desktopApp.restore.introReplace">
        New computer or wiped WTF folder? Restore replaces Tradewright's data on this computer with
        your uploaded characters, bags and bank, ledger, income and salvage log.
      </p>
      @if (options().length > 1) {
        <ee-select-input
          label="Install"
          i18n-label="@@desktopApp.restore.install"
          [options]="options()"
          [value]="installId()"
          (valueChanged)="installId.set($event)"
        />
      }
      <div class="flex flex-wrap items-center gap-3">
        <button
          type="button"
          class="min-h-11 rounded-md bg-primary px-4 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
          [disabled]="actions.restoring() || !installId()"
          [attr.aria-busy]="actions.restoring()"
          (click)="actions.restore(installId())"
          i18n="@@desktopApp.restore.button"
        >
          Restore
        </button>
        <span class="text-sm text-on-surface-variant" i18n="@@desktopApp.restore.applied"
          >Applied at next login or /reload</span
        >
      </div>
      @if (actions.errors().restore; as message) {
        <p
          class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
          role="alert"
        >
          {{ message }}
        </p>
      }
    </section>
  `,
  host: { class: 'flex flex-col gap-6' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopSyncPage {
  private readonly sync = inject(DesktopSyncService);
  protected readonly actions = inject(DesktopActionsService);
  protected readonly installId = linkedSignal(() => this.sync.supportedInstalls()[0]?.id ?? '');
  protected readonly options = computed(() =>
    this.sync.supportedInstalls().map((install) => ({
      id: install.id,
      label: gameVersionLabel(install.gameVersion),
    })),
  );
}
