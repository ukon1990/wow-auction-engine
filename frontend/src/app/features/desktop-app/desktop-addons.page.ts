import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { DesktopActionsService } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';
import { InstallCardComponent } from './install-card.component';

/** Addons: each WoW install with its accounts and the Tradewright pack's version, with Update or Install. */
@Component({
  selector: 'app-desktop-addons-page',
  imports: [InstallCardComponent],
  template: `
    <div class="flex flex-col gap-1">
      <span class="ee-label text-outline" i18n="@@desktopApp.eyebrow">Tradewright desktop</span>
      <h1
        class="font-cinzel text-3xl font-bold text-primary-container"
        i18n="@@desktopApp.addons.route"
      >
        Addons
      </h1>
      <p class="text-sm text-on-surface-variant" i18n="@@desktopApp.addons.intro">
        Installs the whole Tradewright pack, including Tradewright_Data, which holds the website's
        prices for the game. Close World of Warcraft first.
      </p>
    </div>
    @for (install of sync.installs(); track install.id) {
      <app-install-card
        [install]="install"
        [updating]="actions.updatingInstall() === install.id"
        (update)="actions.updateAddons(install)"
      />
    }
    @if (actions.errors().addons; as message) {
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
export class DesktopAddonsPage {
  protected readonly sync = inject(DesktopSyncService);
  protected readonly actions = inject(DesktopActionsService);
}
