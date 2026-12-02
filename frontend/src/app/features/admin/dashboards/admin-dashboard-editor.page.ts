import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  PLATFORM_ID,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';

import { AdminDashboardApiService, Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { gameVersionOf } from '@core/utils/forever-realm';
import { DashboardEditorComponent } from '@features/dashboards/dashboard-editor.component';
import { DashboardEditorActionsComponent } from '@features/dashboards/dashboard-editor-actions.component';
import { DashboardEditorPageModel } from '@features/dashboards/dashboard-editor-page.model';
import { gameVersionLabel, realmLabel } from '@features/dashboards/dashboard-labels';
import { PendingChanges } from '@features/dashboards/dashboard-pending-changes.guard';
import { dashboardSaveErrors, httpStatus } from '@features/dashboards/dashboard.service';
import { DASHBOARD_BUTTON } from '@features/dashboards/dashboard-styles';
import { PageFrameComponent, SymbolIconComponent } from '@ui';

const realmKey = (realm: Realm | null): string => (realm ? `${realm.region}/${realm.slug}` : '');
const GAME_VERSION_ORDER: readonly Realm.GameVersionEnum[] = ['retail', 'forever', 'classic'];

/** New and edit routes for default dashboards: the shared editor, previewed on a realm the admin picks. */
@Component({
  selector: 'app-admin-dashboard-editor-page',
  imports: [
    DashboardEditorActionsComponent,
    DashboardEditorComponent,
    PageFrameComponent,
    RouterLink,
    SymbolIconComponent,
  ],
  template: `
    <ee-page-frame [title]="heading()" i18n-eyebrow="@@route.admin.title" eyebrow="Admin">
      @if (page.status() === 'ready') {
        <app-dashboard-editor-actions
          eePageActions
          [dirty]="page.state.dirty()"
          [saving]="page.saving()"
          [backLink]="backLink"
          (save)="editor()?.submit()"
        >
          <div class="flex min-w-0 flex-col">
            <label class="mb-2 flex items-center gap-1 ee-label text-outline" for="test-realm">
              <ng-container i18n="@@admin.dashboards.testOn">Test on</ng-container>
              <ee-symbol-icon class="text-base" name="info" [attr.title]="testOnHint" />
            </label>
            <select
              id="test-realm"
              class="min-h-11 max-w-64 rounded-lg border border-white/10 bg-surface-container-highest px-3 font-inter text-sm text-on-surface focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary"
              aria-describedby="test-realm-hint"
              [value]="testRealmKey()"
              (change)="pickTestRealm($event)"
            >
              @for (group of realmGroups(); track group.label) {
                <optgroup [label]="group.label">
                  @for (option of group.options; track option.id) {
                    <option [value]="option.id" [selected]="option.id === testRealmKey()">
                      {{ option.label }}
                    </option>
                  }
                </optgroup>
              }
            </select>
            <span id="test-realm-hint" class="sr-only">{{ testOnHint }}</span>
          </div>
        </app-dashboard-editor-actions>
      }
      @switch (page.status()) {
        @case ('notFound') {
          <div class="ee-glass flex flex-col items-start gap-3 rounded-lg p-6" role="alert">
            <p i18n="@@admin.dashboards.notFound">This default dashboard does not exist.</p>
            <a
              class="text-primary underline"
              [routerLink]="backLink"
              i18n="@@admin.dashboards.back"
            >
              Back to default dashboards
            </a>
          </div>
        }
        @case ('error') {
          <div
            class="flex flex-wrap items-center gap-3 rounded-lg border border-error/40 p-4"
            role="alert"
          >
            <span i18n="@@dashboard.loadFailed">The dashboard could not be loaded.</span>
            <button
              type="button"
              [class]="buttonClass"
              (click)="page.load()"
              i18n="@@dashboard.result.retry"
            >
              Retry
            </button>
          </div>
        }
        @case ('ready') {
          <app-dashboard-editor
            mode="admin"
            [state]="page.state"
            [testRealm]="testRealm()"
            [saveErrors]="page.saveErrors()"
            (save)="page.save($event)"
          />
        }
        @default {
          <p class="text-on-surface-variant" role="status" i18n="@@dashboard.loading">
            Loading dashboard…
          </p>
        }
      }
    </ee-page-frame>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminDashboardEditorPage implements PendingChanges {
  private readonly api = inject(AdminDashboardApiService);
  private readonly router = inject(Router);
  private readonly realmSelection = inject(RealmSelectionService);
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly backLink = ['/admin/dashboards'];
  /** Drafts are not readable through the public dashboard endpoint, so a default comes from the admin list. */
  protected readonly page = new DashboardEditorPageModel({
    load: (id) =>
      this.api
        .listAdminDashboards()
        .pipe(map((dashboards) => dashboards.find((candidate) => candidate.id === id))),
    save: (id, request) =>
      id === null
        ? this.api.createAdminDashboard(request)
        : this.api.updateAdminDashboard(id, request),
    saved: () => this.router.navigate(this.backLink),
    saveErrors: (error) =>
      httpStatus(error) === 409
        ? {
            form: $localize`:@@admin.dashboards.limit:There are already 50 default dashboards. Delete one before you add another.`,
          }
        : dashboardSaveErrors(error),
  });
  protected readonly heading = computed(() =>
    this.page.dashboardId === null
      ? $localize`:@@admin.dashboards.newTitle:New default dashboard`
      : $localize`:@@admin.dashboards.editTitle:Edit default dashboard`,
  );

  protected readonly editor = viewChild(DashboardEditorComponent);
  protected readonly testOnHint = $localize`:@@admin.dashboards.testOnShort:The live result runs on this realm or house.`;

  /** Starts on the selected realm; the picker lists the realms and houses of its region by game version. */
  protected readonly testRealm = linkedSignal(() => this.realmSelection.selected());
  protected readonly testRealmKey = computed(() => realmKey(this.testRealm()));
  private readonly testRealms = computed(() => {
    const region = this.realmSelection.selected()?.region;
    return this.realmSelection
      .realms()
      .filter((realm) => !region || realm.region === region)
      .map((realm) => ({ id: realmKey(realm), label: realmLabel(realm), realm }))
      .sort((first, second) => first.label.localeCompare(second.label));
  });
  protected readonly realmGroups = computed(() => {
    const current = this.testRealm();
    const options = this.testRealms();
    const all =
      current && !options.some((option) => option.id === realmKey(current))
        ? [{ id: realmKey(current), label: realmLabel(current), realm: current }, ...options]
        : options;
    return GAME_VERSION_ORDER.map((version) => ({
      label: gameVersionLabel(version),
      options: all.filter((option) => gameVersionOf(option.realm) === version),
    })).filter((group) => group.options.length > 0);
  });

  constructor() {
    if (isPlatformBrowser(inject(PLATFORM_ID))) void this.realmSelection.ensureCatalogLoaded();
  }

  hasPendingChanges(): boolean {
    return this.page.hasPendingChanges();
  }

  protected pickTestRealm(event: Event): void {
    const key = (event.target as HTMLSelectElement).value;
    const option = this.testRealms().find((candidate) => candidate.id === key);
    if (option) this.testRealm.set(option.realm);
  }
}
