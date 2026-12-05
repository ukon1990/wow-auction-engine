import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { NavigationEnd, NavigationStart, Router, RouterOutlet } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { filter, map, pairwise, tap } from 'rxjs';
import { CharacterSummary, EE_FORMAT_LOCALE, formatLocaleDate, TopNavComponent } from '@ui';

import { AuthService } from '@core/services/auth.service';
import { MenuService } from '@core/services/menu.service';
import { RealmSwitcherComponent } from '@core/components/realm-switcher/realm-switcher.component';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { realmHeaderLabel } from '@core/utils/forever-realm';
import { LocaleService } from '@core/services/locale.service';
import { AppLocale, isAppLocale } from '@core/services/locale-support';
import { ToastRegion } from '@core/components/toast-region/toast-region';
import { BlizzardStatusBannerComponent } from '@core/components/blizzard-status-banner/blizzard-status-banner.component';
import { ItemDetailModalHostComponent } from '@shared/item-detail-modal/item-detail-modal.host';
import { AdminMonitorWidgetComponent } from '@features/admin/status/admin-monitor-widget.component';
import { FactionSwitcherComponent } from '@core/components/faction-switcher/faction-switcher.component';
import { relativeTime } from '@core/utils/relative-time';
import { DesktopViewSwitchComponent } from '@core/components/desktop-view-switch/desktop-view-switch.component';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';
import { DesktopViewService } from '@core/services/desktop-view.service';
import { DesktopSyncChipComponent } from '@features/desktop-app/desktop-sync-chip.component';
import { DesktopConflictDialogComponent } from '@features/desktop-app/desktop-conflict-dialog.component';

const FALLBACK_CHARACTER: CharacterSummary = {
  name: $localize`:@@app.fallbackCharacter.name:Adventurer`,
  realm: $localize`:@@app.fallbackCharacter.realm:No realm selected`,
  level: 0,
  profession: '',
  skill: '',
};

@Component({
  selector: 'app-root',
  imports: [
    RouterOutlet,
    TopNavComponent,
    ToastRegion,
    ItemDetailModalHostComponent,
    AdminMonitorWidgetComponent,
    FactionSwitcherComponent,
    RealmSwitcherComponent,
    DesktopViewSwitchComponent,
    DesktopSyncChipComponent,
    DesktopConflictDialogComponent,
    BlizzardStatusBannerComponent,
  ],
  template: `
    <div
      class="flex h-dvh flex-col overflow-hidden bg-background text-on-surface phone:h-auto phone:min-h-dvh phone:overflow-visible"
    >
      <app-toast-region />
      <app-item-detail-modal-host />
      <app-admin-monitor-widget />
      <a
        href="#page-main"
        class="sr-only focus:not-sr-only focus:absolute focus:left-2 focus:top-2 focus:z-[200] focus:rounded-md focus:bg-primary focus:px-3 focus:py-2 focus:font-medium focus:text-on-primary focus:shadow-lg"
      >
        <ng-container i18n="@@app.skipToMain">Skip to main content</ng-container>
      </a>
      <ee-top-nav
        [items]="menu.links()"
        [activeId]="'dashboard'"
        [character]="character()"
        [showRealm]="hasSelectedRealm()"
        [accountRouterLink]="accountRouterLink()"
        [accountQueryParams]="accountQueryParams()"
        [accountLabel]="accountLabel()"
        [localeOptions]="locale.localeOptions"
        [activeLocale]="locale.activeLocale()"
        [mobileDrawerOpen]="mobileNavOpen()"
        [subText]="lastModifiedSubText()"
        [subTextTitle]="lastModifiedTitle()"
        [subTextShort]="lastModifiedShort()"
        (toggleMobileDrawer)="toggleMobileNav()"
        (navSelected)="onPrimaryNavSelected($event)"
        (localeSelected)="onLocaleSelected($event)"
      >
        @if (desktopView.inApp()) {
          <app-desktop-view-switch eeBrandAddon />
        }
        @if (desktopView.inApp() && signedIn()) {
          <span eeActionsAddon class="contents">
            @defer {
              <app-desktop-sync-chip />
            }
          </span>
        }
        <app-realm-switcher eeRealmSwitcher [freshness]="lastModifiedSubText()" />
        <app-faction-switcher eeRealmAddon />
        <app-realm-switcher
          eeDrawerRealmSwitcher
          variant="toggle"
          [drawerOpen]="mobileNavOpen()"
          (switched)="mobileNavOpen.set(false)"
        />
        <app-faction-switcher
          eeDrawerRealmAddon
          variant="toggle"
          (switched)="mobileNavOpen.set(false)"
        />
      </ee-top-nav>
      @if (realmInactive()) {
        <p
          role="status"
          class="bg-surface-container-high px-4 py-2 text-center text-sm text-on-surface"
          i18n="@@app.realmInactive"
        >
          Blizzard reports almost no auctions on this realm. Most MoP Classic players moved to the
          new realms, so pick another one under Change realm.
        </p>
      }
      <app-blizzard-status-banner />
      <div class="flex min-h-0 min-w-0 flex-1 flex-col phone:flex-auto">
        <router-outlet />
      </div>
      @if (desktopView.inApp() && signedIn()) {
        @defer {
          <app-desktop-conflict-dialog />
        }
      }
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App {
  readonly menu = inject(MenuService);
  private readonly auth = inject(AuthService);
  private readonly realmSelection = inject(RealmSelectionService);
  protected readonly locale = inject(LocaleService);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  protected readonly mobileNavOpen = signal(false);
  /** Inside the desktop app: the App | Website switch, the sync chip and the conflict question. */
  protected readonly desktopView = inject(DesktopViewService);
  private readonly desktopBridge = inject(DesktopBridgeService);
  protected readonly signedIn = computed(() => !!this.auth.user());
  readonly commodityDetails = this.realmSelection.commodityDetails.asReadonly();
  readonly auctionHouseDetails = this.realmSelection.auctionHouseDetails.asReadonly();
  protected readonly realmInactive = this.realmSelection.inactive.asReadonly();
  protected readonly hasSelectedRealm = computed(() => this.realmSelection.selected() !== null);

  /** Ticks every minute so the relative "updated" times stay current. */
  private readonly now = signal(Date.now());
  private readonly destroyRef = inject(DestroyRef);

  /** How old the auction data is: one age, or the realm and commodity ages when they differ. */
  protected readonly lastModifiedSubText = computed(() => {
    if (!this.hasSelectedRealm()) return '';
    const realm = this.age(this.auctionHouseDetails()?.lastModified);
    const commodities = this.age(this.commodityDetails()?.lastModified);
    if (!realm || !commodities || realm === commodities) {
      const age = realm || commodities;
      return age ? $localize`:@@app.lastModified.updated:Updated ${age}:age:` : '';
    }
    return $localize`:@@app.lastModified.realmAndCommoditiesAge:Auctions ${realm}:realmAge: · Commodities ${commodities}:commoditiesAge:`;
  });

  /** The newest data's age, short ("37 min"), for the phone header badge. */
  protected readonly lastModifiedShort = computed(() => {
    if (!this.hasSelectedRealm()) return '';
    const times = [this.auctionHouseDetails()?.lastModified, this.commodityDetails()?.lastModified]
      .map((value) => (value ? Date.parse(value) : NaN))
      .filter((time) => Number.isFinite(time));
    if (!times.length) return '';
    const minutes = Math.max(0, Math.round((this.now() - Math.max(...times)) / 60_000));
    if (minutes < 60) return $localize`:@@app.lastModified.shortMinutes:${minutes}:minutes: min`;
    const hours = Math.round(minutes / 60);
    if (hours < 48) return $localize`:@@app.lastModified.shortHours:${hours}:hours: h`;
    return $localize`:@@app.lastModified.shortDays:${Math.round(hours / 24)}:days: d`;
  });

  /** The exact times, as the sub text's tooltip. */
  protected readonly lastModifiedTitle = computed(() => {
    const realm = this.formatLastModified(this.auctionHouseDetails()?.lastModified);
    const commodities = this.formatLastModified(this.commodityDetails()?.lastModified);
    if (!realm && !commodities) return '';
    return $localize`:@@app.lastModified.realmAndCommodities:Realm ${realm}:realmTime: · Commodities ${commodities}:commoditiesTime:`;
  });

  constructor() {
    afterNextRender(() => {
      void this.auth.whenReady();
      const timer = setInterval(() => this.now.set(Date.now()), 60_000);
      this.destroyRef.onDestroy(() => clearInterval(timer));
    });
    this.scrollToTopOnNewPage();
  }

  /**
   * On phones the document scrolls, so a new page (another path; not a query change from filters or
   * "Load more") starts at the top. Back and forward keep the browser's own scroll restoration.
   */
  private scrollToTopOnNewPage(): void {
    const router = inject(Router);
    let fromHistory = false;
    router.events
      .pipe(
        tap((event) => {
          if (event instanceof NavigationStart)
            fromHistory = event.navigationTrigger === 'popstate';
        }),
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        map((event) => event.urlAfterRedirects.split(/[?#]/)[0]),
        pairwise(),
        filter(([previous, next]) => previous !== next && !fromHistory),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => window.scrollTo(0, 0));
  }

  protected readonly character = computed<CharacterSummary>(() => {
    const realm = this.realmSelection.selected();
    if (!realm) return FALLBACK_CHARACTER;
    return {
      ...FALLBACK_CHARACTER,
      realm: realmHeaderLabel(realm),
    };
  });

  protected readonly accountRouterLink = computed(() => (this.auth.user() ? '/profile' : '/login'));

  protected readonly accountQueryParams = computed(() => null);

  protected readonly accountLabel = computed(() =>
    this.auth.user()
      ? $localize`:@@app.account.openProfile:Open profile`
      : $localize`:@@app.account.signIn:Sign in`,
  );

  protected toggleMobileNav(): void {
    this.mobileNavOpen.update((open) => !open);
  }

  protected onPrimaryNavSelected(id: string): void {
    console.log(id);
  }

  protected async onLocaleSelected(locale: string): Promise<void> {
    if (!isAppLocale(locale)) return;
    // The desktop app opens the chosen language next time too.
    if (this.desktopView.inApp()) {
      await this.desktopBridge.setSettings({ siteLocale: locale }).catch(() => undefined);
    }
    this.locale.switchLocale(locale as AppLocale);
  }

  private age(value: string | null | undefined): string {
    return value ? relativeTime(value, this.now(), this.locale.activeLocale()) : '';
  }

  private formatLastModified(value: string | null | undefined): string {
    return formatLocaleDate(value, 'short', this.formatLocale());
  }
}
