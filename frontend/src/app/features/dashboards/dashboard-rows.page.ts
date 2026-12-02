import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  PLATFORM_ID,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom, map } from 'rxjs';

import { AuthService } from '@core/services/auth.service';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';
import { gameVersionOf } from '@core/utils/forever-realm';
import { PageFrameComponent, SymbolIconComponent } from '@ui';

import { gameVersionLabel, realmLabel } from './dashboard-labels';
import { dashboardsLink, focusMainAfterRender } from './dashboard-pages';
import { DashboardRowsTableComponent } from './dashboard-rows-table.component';
import { DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** One dashboard with all its rows, paged (`page` query param). */
@Component({
  selector: 'app-dashboard-rows-page',
  imports: [DashboardRowsTableComponent, PageFrameComponent, RouterLink, SymbolIconComponent],
  template: `
    <ee-page-frame [title]="title()" i18n-eyebrow="@@route.dashboards" eyebrow="Dashboards">
      <a
        class="self-start text-sm text-primary underline"
        [routerLink]="backLink()"
        i18n="@@dashboard.editor.back"
      >
        Back to dashboards
      </a>
      @if (dashboard.error()) {
        <div class="ee-glass rounded-lg p-6" role="alert">
          <p i18n="@@dashboard.notFound">This dashboard does not exist or is not visible to you.</p>
        </div>
      } @else if (current(); as shown) {
        @if (shown.description) {
          <p class="text-on-surface-variant">{{ shown.description }}</p>
        }
        <div class="flex flex-wrap gap-3">
          @if (isOwn()) {
            <a [class]="buttonClass" [routerLink]="editLink()">
              <ee-symbol-icon name="edit" />
              <ng-container i18n="@@dashboard.card.edit">Edit</ng-container>
            </a>
          } @else if (signedIn()) {
            <button type="button" [class]="buttonClass" (click)="copy()">
              <ee-symbol-icon name="content_copy" />
              <ng-container i18n="@@dashboard.copy">Copy to my dashboards</ng-container>
            </button>
          } @else {
            <a [class]="buttonClass" routerLink="/login" [queryParams]="{ returnTo: returnTo }">
              <ee-symbol-icon name="content_copy" />
              <ng-container i18n="@@dashboard.signInToCopy">Sign in to copy</ng-container>
            </a>
          }
        </div>
        @if (unsupportedVersion(); as version) {
          <p class="ee-glass rounded-lg p-4" i18n="@@dashboard.card.unsupported">
            Doesn't work on {{ version }}.
          </p>
        } @else if (rows.error()) {
          <div
            class="flex flex-wrap items-center gap-3 rounded-lg border border-error/40 p-4"
            role="alert"
          >
            <span i18n="@@dashboard.card.error">The rows could not be loaded.</span>
            <button
              type="button"
              [class]="buttonClass"
              (click)="rows.reload()"
              i18n="@@dashboard.result.retry"
            >
              Retry
            </button>
          </div>
        } @else {
          <app-dashboard-rows-table
            [definition]="shown.definition"
            [rows]="rows.hasValue() ? rows.value() : null"
            [loading]="rows.isLoading()"
            [skeletonRowCount]="12"
            [paged]="true"
            [label]="shown.title"
            [emptyMessage]="emptyMessage()"
            (pageChange)="goToPage($event)"
          />
        }
      }
    </ee-page-frame>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardRowsPage {
  private readonly service = inject(DashboardService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);
  private readonly pageTitle = inject(PageTitleStrategy);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly id = Number(this.route.snapshot.paramMap.get('id'));
  private readonly page = toSignal(
    this.route.queryParamMap.pipe(map((params) => Math.max(0, Number(params.get('page')) || 0))),
    { initialValue: 0 },
  );

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly returnTo = this.router.url;
  protected readonly realm = inject(RealmSelectionService).selected;
  protected readonly backLink = computed(() => dashboardsLink(this.realm()));
  protected readonly editLink = computed(() => dashboardsLink(this.realm(), this.id, 'edit'));
  protected readonly signedIn = computed(() => this.auth.user() !== null);
  protected readonly dashboard = rxResource({ stream: () => this.service.get(this.id) });
  protected readonly current = computed(() =>
    this.dashboard.hasValue() ? this.dashboard.value() : null,
  );
  private readonly own = rxResource({
    params: () => (this.signedIn() ? true : undefined),
    stream: () => this.service.own(),
  });
  protected readonly isOwn = computed(
    () => this.own.hasValue() && this.own.value().some((dashboard) => dashboard.id === this.id),
  );
  protected readonly unsupportedVersion = computed(() => {
    const version = gameVersionOf(this.realm());
    const dashboard = this.current();
    return dashboard && !dashboard.gameVersions.includes(version)
      ? gameVersionLabel(version)
      : null;
  });
  protected readonly rows = rxResource({
    params: () => {
      const realm = this.realm();
      return this.browser && realm && this.current() && !this.unsupportedVersion()
        ? { realm, page: this.page() }
        : undefined;
    },
    stream: ({ params }) => this.service.rows(this.id, params.realm, params.page),
  });
  protected readonly title = computed(
    () => this.current()?.title ?? $localize`:@@route.dashboards:Dashboards`,
  );
  protected readonly emptyMessage = computed(() => {
    const realm = realmLabel(this.realm());
    return $localize`:@@dashboard.card.noRows:No items match on ${realm}:realm: right now.`;
  });

  constructor() {
    void this.auth.whenReady();
    focusMainAfterRender();
    effect(() => {
      const dashboard = this.current();
      if (dashboard) this.pageTitle.setPageTitle(dashboard.title);
    });
  }

  protected goToPage(page: number): void {
    void this.router.navigate([], { relativeTo: this.route, queryParams: { page: page || null } });
  }

  protected async copy(): Promise<void> {
    try {
      const copy = await firstValueFrom(this.service.copy(this.id));
      await this.router.navigate(dashboardsLink(this.realm(), copy.id, 'edit'));
    } catch {
      this.toast.error($localize`:@@dashboard.copyFailed:The dashboard could not be copied.`);
    }
  }
}
