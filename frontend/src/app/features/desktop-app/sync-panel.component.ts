import { ChangeDetectionStrategy, Component, computed, inject, output } from '@angular/core';

import { AddonImport } from '@api/generated';
import { rulesetOptions } from '@core/services/addon-upload.service';
import { foreverHouseOptions, gameVersionLabel } from '@core/utils/forever-realm';
import { LocaleDatePipe, SelectInputComponent } from '@ui';
import { DesktopInstall } from '@core/services/desktop-bridge.service';
import { DesktopPersonalSyncService } from './desktop-personal-sync.service';
import { DesktopSyncService } from './desktop-sync.service';
import { SyncSwitchesComponent } from './sync-switches.component';

const HISTORY_ROWS = 5;

/** Sync settings, each install's sync state and conflict, "Sync now" and the recent uploads. */
@Component({
  selector: 'app-sync-panel',
  imports: [LocaleDatePipe, SelectInputComponent, SyncSwitchesComponent],
  template: `
    <app-sync-switches />

    @for (install of sync.supportedInstalls(); track install.id) {
      <div class="grid gap-2 rounded-lg border border-white/10 bg-surface-container-highest p-3">
        <div class="flex flex-wrap items-center justify-between gap-3">
          <div class="grid gap-0.5">
            <span class="font-semibold"
              >{{ gameVersionLabel(install.gameVersion) }} ·
              {{ sync.accountOf(install)?.name }}</span
            >
            <span class="text-sm text-on-surface-variant">
              @if (lastUpload(install); as last) {
                <ng-container i18n="@@desktopApp.sync.last"
                  >Last upload {{ last.createdAt | eeDate: 'short' }},
                  {{ last.characterCount }} characters</ng-container
                >
              } @else {
                <ng-container i18n="@@desktopApp.sync.never">No upload yet</ng-container>
              }
            </span>
          </div>
          <button
            type="button"
            class="min-h-11 rounded-md bg-primary px-4 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
            [disabled]="sync.busy(install.id) || !sync.accountOf(install)"
            [attr.aria-busy]="sync.busy(install.id)"
            (click)="run(personal.check(install.id, true))"
            i18n="@@desktopApp.sync.now"
          >
            Sync now
          </button>
        </div>
        @let state = sync.syncStateOf(install.id);
        <div role="status" class="text-sm">
          @switch (state.phase) {
            @case ('reading') {
              <span i18n="@@desktopApp.sync.reading">Reading the saved files…</span>
            }
            @case ('downloading') {
              <span i18n="@@desktopApp.sync.downloading">Downloading your data…</span>
            }
            @case ('inSync') {
              <span class="text-primary" i18n="@@desktopApp.sync.inSync">In sync.</span>
            }
            @case ('downloaded') {
              <span class="text-primary" i18n="@@desktopApp.sync.downloaded"
                >Downloaded. Applied at next login or /reload.</span
              >
            }
            @case ('off') {
              <span class="text-on-surface-variant" i18n="@@desktopApp.sync.off"
                >Sync of your addon data is off.</span
              >
            }
            @case ('uploading') {
              <progress
                class="h-2 w-full accent-primary"
                [max]="state.steps"
                [value]="state.step"
              ></progress>
              <span class="ee-data text-on-surface-variant" i18n="@@desktopApp.sync.progress"
                >Sending part {{ state.step }} of {{ state.steps }}</span
              >
            }
            @case ('uploaded') {
              <span class="text-primary" i18n="@@desktopApp.sync.uploaded">Uploaded.</span>
            }
            @case ('needsAnswers') {
              <span i18n="@@desktopApp.sync.needsAnswers"
                >Answer the questions below, then choose Sync now.</span
              >
            }
          }
        </div>
        @if (state.conflict; as conflict) {
          <div
            class="grid gap-2 rounded-md border border-tertiary/40 bg-tertiary/10 p-3 text-sm"
            role="alert"
          >
            <p class="font-semibold" i18n="@@desktopApp.sync.conflict">
              Your addon data changed on this computer and on the server.
            </p>
            <div class="flex flex-wrap gap-2">
              <button
                type="button"
                class="min-h-11 rounded-md bg-primary px-4 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
                [disabled]="sync.busy(install.id)"
                (click)="run(personal.keepLocal(install.id))"
                i18n="@@desktopApp.sync.keepLocal"
              >
                Keep this computer's data (changed
                {{ conflict.localModifiedAt | eeDate: 'short' }})
              </button>
              <button
                type="button"
                class="min-h-11 rounded-md border border-white/10 bg-surface-container px-4 font-semibold text-on-surface hover:bg-white/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
                [disabled]="sync.busy(install.id)"
                (click)="run(personal.useServer(install.id))"
                i18n="@@desktopApp.sync.useServer"
              >
                Use the server's data (from {{ deviceName(conflict.server.deviceName) }},
                {{ conflict.server.completedAt ?? conflict.server.createdAt | eeDate: 'short' }})
              </button>
            </div>
          </div>
        }
        @if (state.phase === 'error' && state.message) {
          <p
            class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
            role="alert"
          >
            {{ state.message }}
          </p>
        }
        @for (realm of state.askedRealms; track realm) {
          <ee-select-input
            label="Ruleset of {{ realm }}"
            i18n-label="@@addonData.ruleset.label"
            placeholder="Choose a ruleset"
            i18n-placeholder="@@addonData.ruleset.placeholder"
            hint="The files do not say which ruleset a WoW Forever realm has."
            i18n-hint="@@addonData.ruleset.hint"
            [required]="true"
            [options]="rulesetOptions"
            [value]="sync.prefsOf(install.id).rulesets?.[realm] ?? ''"
            (valueChanged)="setRuleset(install, realm, $event)"
          />
        }
        @if (state.asksHouse) {
          <ee-select-input
            label="Which auction house did you scan?"
            i18n-label="@@addonData.scanHouse.label"
            placeholder="Choose an auction house"
            i18n-placeholder="@@addonData.scanHouse.placeholder"
            hint="The files do not say which WoW Forever auction house your scans come from."
            i18n-hint="@@addonData.scanHouse.hint"
            [required]="true"
            [options]="houseOptions"
            [value]="sync.prefsOf(install.id).foreverHouse ?? ''"
            (valueChanged)="sync.updatePrefs(install.id, { foreverHouse: $event })"
          />
        }
      </div>
    }

    <h3 class="font-semibold" id="desktop-history-title" i18n="@@desktopApp.sync.history">
      Recent uploads
    </h3>
    @if (sync.importsError()) {
      <p class="text-sm text-error" role="alert" i18n="@@desktopApp.sync.loadError">
        Your uploads could not be loaded.
      </p>
    } @else if (history().length) {
      <div class="overflow-x-auto">
        <table class="w-full text-left text-sm" aria-labelledby="desktop-history-title">
          <thead class="bg-surface-container-highest">
            <tr>
              <th class="ee-label px-3 py-2" scope="col" i18n="@@desktopApp.sync.time">Time</th>
              <th class="ee-label px-3 py-2" scope="col" i18n="@@desktopApp.sync.characters">
                Characters
              </th>
              <th class="ee-label px-3 py-2" scope="col" i18n="@@desktopApp.sync.result">Result</th>
            </tr>
          </thead>
          <tbody>
            @for (item of history(); track item.id) {
              <tr class="border-t border-white/5">
                <td class="ee-data px-3 py-2">{{ item.createdAt | eeDate: 'short' }}</td>
                <td class="ee-data px-3 py-2">{{ item.characterCount }}</td>
                <td class="px-3 py-2">
                  @switch (item.status) {
                    @case ('uploading') {
                      <ng-container i18n="@@addonData.history.status.uploading"
                        >Unfinished</ng-container
                      >
                    }
                    @case ('replaced') {
                      <ng-container i18n="@@addonData.history.status.replaced"
                        >Replaced</ng-container
                      >
                    }
                    @default {
                      <ng-container i18n="@@addonData.history.status.complete"
                        >Complete</ng-container
                      >
                    }
                  }
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    } @else {
      <p class="text-sm text-on-surface-variant" i18n="@@addonData.history.empty">
        No imports yet.
      </p>
    }
  `,
  host: { class: 'grid min-w-0 gap-4' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SyncPanelComponent {
  protected readonly sync = inject(DesktopSyncService);
  protected readonly personal = inject(DesktopPersonalSyncService);
  protected readonly rulesetOptions = rulesetOptions();
  protected readonly houseOptions = foreverHouseOptions();
  protected readonly history = computed(() => this.sync.imports().slice(0, HISTORY_ROWS));
  protected readonly gameVersionLabel = gameVersionLabel;
  /** A bridge call of this panel failed; the page shows its error. */
  readonly failed = output<unknown>();

  protected lastUpload(install: DesktopInstall): AddonImport | null {
    return (
      this.sync
        .imports()
        .find((item) => item.gameVersion === install.gameVersion && item.status === 'complete') ??
      null
    );
  }

  protected deviceName(name: string | null | undefined): string {
    return name ?? $localize`:@@desktopApp.sync.website:the website`;
  }

  protected setRuleset(install: DesktopInstall, realm: string, ruleset: string): void {
    this.run(this.sync.setRuleset(install.id, realm, ruleset));
  }

  protected run(action: Promise<unknown>): void {
    action.catch((cause: unknown) => this.failed.emit(cause));
  }
}
