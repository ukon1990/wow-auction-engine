import { ChangeDetectionStrategy, Component, inject, OnInit } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { SymbolIconComponent, type SymbolIconName } from '@ui';
import { DesktopActionsService } from './desktop-actions.service';
import { DesktopSyncService } from './desktop-sync.service';

/** The App view: section nav on the left (above the content below 900 px), the version card under it. */
@Component({
  selector: 'app-desktop-app-shell',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, SymbolIconComponent],
  template: `
    <div class="flex min-h-0 flex-1 flex-col gap-6 overflow-y-auto p-4 min-[900px]:flex-row sm:p-6">
      <div class="flex shrink-0 flex-col gap-4 min-[900px]:w-56">
        <nav
          class="flex flex-wrap gap-1 min-[900px]:flex-col"
          aria-label="App sections"
          i18n-aria-label="@@desktopApp.nav.label"
        >
          @for (link of links; track link.path) {
            <a
              class="flex min-h-11 items-center gap-2.5 rounded-md px-3 text-on-surface-variant hover:bg-white/5 hover:text-on-surface focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container"
              [routerLink]="link.path"
              routerLinkActive="bg-surface-container-highest font-semibold text-primary"
              ariaCurrentWhenActive="page"
              [routerLinkActiveOptions]="{ exact: link.path === '/app' }"
            >
              <ee-symbol-icon class="text-[20px]" [name]="link.icon" />
              {{ link.label }}
            </a>
          }
        </nav>
        @if (sync.status(); as current) {
          <div
            class="hidden flex-col gap-1 rounded-lg border border-white/10 bg-surface-container-lowest p-3 min-[900px]:flex"
          >
            <span class="ee-label text-outline" i18n="@@desktopApp.app.title">App</span>
            <span class="ee-data text-sm">{{ current.appVersion }}</span>
            <span class="text-xs text-on-surface-variant">
              @if (current.updateAvailable && current.latestAppVersion) {
                <a
                  class="text-primary underline"
                  routerLink="/app/settings"
                  fragment="desktop-settings-app"
                  i18n="@@desktopApp.app.updateAvailable"
                  >Update {{ current.latestAppVersion }} available</a
                >
              } @else {
                <ng-container i18n="@@desktopApp.app.upToDate">Up to date</ng-container>
              }
            </span>
          </div>
        }
      </div>
      <main id="page-main" class="flex min-w-0 max-w-5xl flex-1 flex-col gap-6">
        <router-outlet />
      </main>
    </div>
  `,
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopAppShellComponent implements OnInit {
  protected readonly sync = inject(DesktopSyncService);
  private readonly actions = inject(DesktopActionsService);
  protected readonly links: readonly { path: string; icon: SymbolIconName; label: string }[] = [
    {
      path: '/app',
      icon: 'space_dashboard',
      label: $localize`:@@desktopApp.overview.route:Overview`,
    },
    { path: '/app/sync', icon: 'sync', label: $localize`:@@desktopApp.sync.route:Sync` },
    {
      path: '/app/market-data',
      icon: 'storefront',
      label: $localize`:@@desktopApp.market.route:Market data`,
    },
    {
      path: '/app/addons',
      icon: 'extension',
      label: $localize`:@@desktopApp.addons.route:Addons`,
    },
    {
      path: '/app/settings',
      icon: 'settings',
      label: $localize`:@@desktopApp.settings.route:Settings`,
    },
  ];

  ngOnInit(): void {
    void this.actions.load();
  }
}
