import { Dialog, DialogRef } from '@angular/cdk/dialog';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  untracked,
} from '@angular/core';

import { gameVersionLabel } from '@core/utils/forever-realm';
import { LocaleDatePipe, SymbolIconComponent } from '@ui';
import { DesktopPersonalSyncService } from './desktop-personal-sync.service';
import { DesktopSyncService } from './desktop-sync.service';

const OPTION =
  'flex flex-col gap-2 rounded-lg border bg-surface-container-low p-4 text-left text-on-surface transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60';

/** "Choose which data to keep": the first conflict the player has not put off. */
@Component({
  selector: 'app-desktop-conflict-choice',
  imports: [LocaleDatePipe, SymbolIconComponent],
  template: `
    @if (current(); as item) {
      <div
        class="ee-glass flex w-[min(40rem,calc(100vw-2rem))] flex-col gap-5 rounded-lg border border-white/10 bg-surface-container-high p-6"
      >
        <div class="flex flex-col gap-1.5">
          <span class="ee-label text-outline"
            >{{ versionLabel(item.install.gameVersion) }} ·
            <ng-container i18n="@@desktopApp.conflict.account"
              >account {{ sync.accountOf(item.install)?.name }}</ng-container
            ></span
          >
          <h2
            id="desktop-conflict-title"
            class="font-cinzel text-xl font-bold text-primary-container"
            i18n="@@desktopApp.conflict.title"
          >
            Choose which data to keep
          </h2>
          <p
            id="desktop-conflict-text"
            class="text-on-surface-variant"
            i18n="@@desktopApp.conflict.text"
          >
            Your addon data changed on this computer and on another one since they last synced. Pick
            the version to keep for bags, bank, ledger, income and salvage log.
          </p>
        </div>
        <div class="grid gap-3 sm:grid-cols-2">
          <button
            type="button"
            [class]="optionClass + ' border-primary'"
            [disabled]="sync.busy(item.install.id)"
            (click)="keepLocal(item.install.id)"
          >
            <span class="flex items-center gap-2 font-semibold">
              <ee-symbol-icon class="text-[20px] text-primary" name="computer" />
              <ng-container i18n="@@desktopApp.conflict.local">This computer</ng-container>
            </span>
            <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.conflict.localWhen"
              >{{ sync.status()?.deviceName }} · changed
              {{ item.conflict.localModifiedAt | eeDate: 'short' }}</span
            >
            <span class="text-xs" i18n="@@desktopApp.conflict.localEffect"
              >Uploads this computer's copy. Your other computers get it at their next sync.</span
            >
          </button>
          <button
            type="button"
            [class]="optionClass + ' border-outline'"
            [disabled]="sync.busy(item.install.id)"
            (click)="useServer(item.install.id)"
          >
            <span class="flex items-center gap-2 font-semibold">
              <ee-symbol-icon class="text-[20px] text-tertiary" name="cloud" />
              <ng-container i18n="@@desktopApp.conflict.server">Server</ng-container>
            </span>
            <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.conflict.serverWhen"
              >From {{ deviceName(item.conflict.server.deviceName) }} · uploaded
              {{
                item.conflict.server.completedAt ?? item.conflict.server.createdAt | eeDate: 'short'
              }}</span
            >
            <span class="text-xs text-on-surface-variant" i18n="@@desktopApp.conflict.characters"
              >{{ item.conflict.server.characterCount }} characters</span
            >
            <span class="text-xs" i18n="@@desktopApp.conflict.serverEffect"
              >Replaces this computer's copy at your next login or /reload.</span
            >
          </button>
        </div>
        <div class="flex flex-wrap items-center justify-between gap-3">
          <span class="text-xs text-outline" i18n="@@desktopApp.conflict.nothingMoves"
            >Nothing is uploaded or downloaded until you choose.</span
          >
          <button
            type="button"
            class="inline-flex min-h-11 items-center rounded-md border border-outline px-5 text-on-surface hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container"
            (click)="later(item.key)"
            i18n="@@desktopApp.conflict.later"
          >
            Decide later
          </button>
        </div>
      </div>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopConflictChoiceComponent {
  protected readonly sync = inject(DesktopSyncService);
  private readonly personal = inject(DesktopPersonalSyncService);
  private readonly dialogRef = inject(DialogRef);
  protected readonly optionClass = OPTION;
  protected readonly versionLabel = gameVersionLabel;
  protected readonly current = computed(() => this.personal.pendingConflicts()[0] ?? null);

  protected deviceName(name: string | null | undefined): string {
    return name ?? $localize`:@@desktopApp.sync.website:the website`;
  }

  protected keepLocal(installId: string): void {
    void this.personal.keepLocal(installId);
  }

  protected useServer(installId: string): void {
    void this.personal.useServer(installId);
  }

  protected later(key: string): void {
    this.personal.decideLater(key);
    if (!this.personal.pendingConflicts().length) this.dialogRef.close();
  }
}

/** Opens the conflict question on any page of the app while a conflict waits, and closes it once none does. */
@Component({
  selector: 'app-desktop-conflict-dialog',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopConflictDialogComponent {
  private readonly dialog = inject(Dialog);
  private readonly personal = inject(DesktopPersonalSyncService);
  private ref: DialogRef<unknown, DesktopConflictChoiceComponent> | null = null;

  constructor() {
    effect(() => {
      const waiting = this.personal.pendingConflicts().length > 0;
      untracked(() => (waiting ? this.open() : this.close()));
    });
  }

  private open(): void {
    if (this.ref) return;
    this.ref = this.dialog.open(DesktopConflictChoiceComponent, {
      ariaLabelledBy: 'desktop-conflict-title',
      ariaDescribedBy: 'desktop-conflict-text',
      disableClose: true,
      backdropClass: ['bg-black/70'],
    });
    this.ref.closed.subscribe(() => (this.ref = null));
    // Escape is "Decide later" for every waiting conflict.
    this.ref.keydownEvents.subscribe((event) => {
      if (event.key !== 'Escape') return;
      for (const { key } of this.personal.pendingConflicts()) this.personal.decideLater(key);
    });
  }

  private close(): void {
    this.ref?.close();
  }
}
