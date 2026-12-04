import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { CharacterSummary, EE_FORMAT_LOCALE, formatLocaleDate, TopNavComponent } from '@ui';

import { AuthService } from '@core/services/auth.service';
import { MenuService } from '@core/services/menu.service';
import { RealmSwitcherComponent } from '@core/components/realm-switcher/realm-switcher.component';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { realmHeaderLabel } from '@core/utils/forever-realm';
import { LocaleService } from '@core/services/locale.service';
import { AppLocale, isAppLocale } from '@core/services/locale-support';
import { ToastRegion } from '@core/components/toast-region/toast-region';
import { ItemDetailModalHostComponent } from '@shared/item-detail-modal/item-detail-modal.host';
import { AdminMonitorWidgetComponent } from '@features/admin/status/admin-monitor-widget.component';
import { FactionSwitcherComponent } from '@core/components/faction-switcher/faction-switcher.component';
import { relativeTime } from '@features/dashboards/dashboard-labels';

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
  ],
  template: `
    <div class="flex h-dvh flex-col overflow-hidden bg-background text-on-surface">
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
        (toggleMobileDrawer)="toggleMobileNav()"
        (navSelected)="onPrimaryNavSelected($event)"
        (localeSelected)="onLocaleSelected($event)"
      >
        <app-realm-switcher eeRealmSwitcher />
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
      <div class="flex min-h-0 min-w-0 flex-1 flex-col">
        <router-outlet />
      </div>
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
  readonly commodityDetails = this.realmSelection.commodityDetails.asReadonly();
  readonly auctionHouseDetails = this.realmSelection.auctionHouseDetails.asReadonly();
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

  protected onLocaleSelected(locale: string): void {
    if (isAppLocale(locale)) {
      this.locale.switchLocale(locale as AppLocale);
    }
  }

  private age(value: string | null | undefined): string {
    return value ? relativeTime(value, this.now(), this.locale.activeLocale()) : '';
  }

  private formatLastModified(value: string | null | undefined): string {
    return formatLocaleDate(value, 'short', this.formatLocale());
  }
}
