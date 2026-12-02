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
import { map } from 'rxjs';

import { UserRole } from '@api/auth/auth.model';
import { AuthService } from '@core/services/auth.service';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { PageFrameComponent, SymbolIconComponent } from '@ui';

import { DashboardCopyButtonComponent } from './dashboard-copy-button.component';
import { unsupportedVersion } from './dashboard-labels';
import { DashboardProblemsNoticeComponent } from './dashboard-problems-notice.component';
import { dashboardEditLink, dashboardsLink, focusMainAfterRender } from './dashboard-pages';
import { DashboardRowsTableComponent } from './dashboard-rows-table.component';
import { DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** One dashboard with all its rows, paged (`page` query param). */
@Component({
  selector: 'app-dashboard-rows-page',
  imports: [
    DashboardCopyButtonComponent,
    DashboardProblemsNoticeComponent,
    DashboardRowsTableComponent,
    PageFrameComponent,
    RouterLink,
    SymbolIconComponent,
  ],
  template: `
    <ee-page-frame [title]="title()" i18n-eyebrow="@@route.dashboards" eyebrow="Dashboards">
      <a
        class="self-start text-sm text-primary underline"
        [routerLink]="backLink()"
        i18n="@@dashboard.editor.back"
      >
        Back to dashboards
      </a>
      @if (dashboard.error() || !validId) {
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
          } @else {
            <app-dashboard-copy-button [dashboardId]="shown.id" [signedIn]="signedIn()" />
          }
        </div>
        @if (unsupportedVersion(); as version) {
          <p class="ee-glass rounded-lg p-4" i18n="@@dashboard.card.unsupported">
            Doesn't work on {{ version }}.
          </p>
        } @else {
          @if (problems().length > 0) {
            <app-dashboard-problems-notice [problems]="problems()" [editLink]="problemEditLink()" />
          }
          @if (!onlyProblems()) {
            <app-dashboard-rows-table
              [definition]="shown.definition"
              [rows]="currentRows()"
              [loading]="rows.isLoading()"
              [skeletonRowCount]="12"
              [paged]="true"
              [label]="shown.title"
              [failed]="!!rows.error()"
              (retry)="rows.reload()"
              (pageChange)="goToPage($event)"
            />
          }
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
  private readonly pageTitle = inject(PageTitleStrategy);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly id = Number(this.route.snapshot.paramMap.get('id'));
  protected readonly validId = Number.isInteger(this.id) && this.id > 0;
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
  protected readonly dashboard = rxResource({
    params: () => (this.validId ? this.id : undefined),
    stream: ({ params }) => this.service.get(params),
  });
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
  protected readonly problemEditLink = computed(() => {
    const dashboard = this.current();
    const admin = this.auth.user()?.roles.includes(UserRole.Admin) ?? false;
    return dashboard ? dashboardEditLink(this.realm(), dashboard, this.isOwn(), admin) : null;
  });
  protected readonly unsupportedVersion = computed(() => {
    const dashboard = this.current();
    return dashboard ? unsupportedVersion(dashboard, this.realm()) : null;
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
  protected readonly currentRows = computed(() =>
    this.rows.hasValue() ? this.rows.value() : null,
  );
  protected readonly problems = computed(() => this.currentRows()?.problems ?? []);
  /** Problems and no rows: the notice explains it, so no empty table. */
  protected readonly onlyProblems = computed(
    () => this.problems().length > 0 && this.currentRows()?.page.totalItems === 0,
  );

  constructor() {
    void this.auth.whenReady();
    focusMainAfterRender();
    effect(() => this.showTitle());
  }

  /** Paging is a navigation, which resets the tab title to the route's; the dashboard title comes back after it. */
  protected goToPage(page: number): void {
    void this.router
      .navigate([], { relativeTo: this.route, queryParams: { page: page || null } })
      .then(() => this.showTitle());
  }

  private showTitle(): void {
    const dashboard = this.current();
    if (dashboard) this.pageTitle.setPageTitle(dashboard.title);
  }
}
