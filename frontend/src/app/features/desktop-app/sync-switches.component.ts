import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';

import { SwitchComponent } from '@ui';
import { DesktopActionsService, DesktopSection } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';

/** The two sync switches (own data between computers, anonymous contribution), on the Sync page and in setup. */
@Component({
  selector: 'app-sync-switches',
  imports: [SwitchComponent],
  template: `
    @if (sync.settings(); as settings) {
      <ee-switch
        switchId="desktop-sync-personal"
        label="Sync my addon data between computers"
        i18n-label="@@desktopApp.sync.personal"
        description="Bags, bank, ledger, income and salvage log. Uploads after each play session and downloads what your other computers uploaded."
        i18n-description="@@desktopApp.sync.personalDescription"
        [checked]="settings.syncPersonal"
        (checkedChange)="actions.saveSettings({ syncPersonal: $event }, section())"
      />
      <div class="flex gap-3">
        <ee-switch
          class="shrink-0"
          switchId="desktop-contribute"
          labelledBy="desktop-contribute-label"
          describedBy="desktop-contribute-shares desktop-contribute-anonymous"
          [checked]="settings.contribute"
          (checkedChange)="actions.saveSettings({ contribute: $event }, section())"
        />
        <div class="grid gap-1 pt-0.5 text-sm text-on-surface-variant">
          <span
            id="desktop-contribute-label"
            class="text-base font-semibold text-on-surface"
            i18n="@@addonData.contribute.label"
            >Contribute game data (anonymous)</span
          >
          <span id="desktop-contribute-shares" i18n="@@addonData.contribute.shares">
            Shares what describes the game, not you: vendors and their prices, NPCs and where they
            stand, what drops from what, trainers, salvage yields, auction prices you scanned, and
            your sale outcomes for community sale rates (item, price, quantity, sold, expired or
            cancelled, and when) without character, realm or buyer names.
          </span>
          <span id="desktop-contribute-anonymous" i18n="@@addonData.contribute.anonymous">
            Other players see totals, never who you are. What you contribute stays when you delete
            your personal data, and is then no longer linked to you.
          </span>
        </div>
      </div>
    }
  `,
  host: { class: 'grid gap-4' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SyncSwitchesComponent {
  protected readonly sync = inject(DesktopSyncService);
  protected readonly actions = inject(DesktopActionsService);
  /** Where a failed save shows its message. */
  readonly section = input<DesktopSection>('sync');
}
