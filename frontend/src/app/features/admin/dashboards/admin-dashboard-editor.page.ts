import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  PLATFORM_ID,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';

import { AdminDashboardApiService, Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { DashboardEditorComponent } from '@features/dashboards/dashboard-editor.component';
import { DashboardEditorPageModel } from '@features/dashboards/dashboard-editor-page';
import { realmLabel } from '@features/dashboards/dashboard-labels';
import { PendingChanges } from '@features/dashboards/dashboard-pending-changes.guard';
import { dashboardSaveErrors, httpStatus } from '@features/dashboards/dashboard.service';
import { DASHBOARD_BUTTON } from '@features/dashboards/dashboard-styles';
import { PageFrameComponent, SelectInputComponent } from '@ui';

const realmKey = (realm: Realm | null): string => (realm ? `${realm.region}/${realm.slug}` : '');

/** New and edit routes for default dashboards: the shared editor, previewed on a realm the admin picks. */
@Component({
  selector: 'app-admin-dashboard-editor-page',
  imports: [DashboardEditorComponent, PageFrameComponent, RouterLink, SelectInputComponent],
  template: `
    <ee-page-frame [title]="heading()" i18n-eyebrow="@@route.admin.title" eyebrow="Admin">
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
          <ee-select-input
            class="max-w-md"
            i18n-label="@@admin.dashboards.testOn"
            label="Test on"
            i18n-hint="@@admin.dashboards.testOnHint"
            hint="The live result runs on this realm or house. Try retail, Forever and MoP Classic before publishing."
            [options]="realmOptions()"
            [value]="testRealmKey()"
            (valueChanged)="pickTestRealm($event)"
          />
          <app-dashboard-editor
            mode="admin"
            [state]="page.state"
            [testRealm]="testRealm()"
            [backLink]="backLink"
            [saving]="page.saving()"
            [saveErrors]="page.saveErrors()"
            (save)="page.save($event)"
            (cancel)="leave()"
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

  /** Starts on the selected realm; the picker lists the realms and houses of its region. */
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
  protected readonly realmOptions = computed(() => {
    const options = this.testRealms();
    const current = this.testRealm();
    return current && !options.some((option) => option.id === realmKey(current))
      ? [{ id: realmKey(current), label: realmLabel(current) }, ...options]
      : options;
  });

  constructor() {
    if (isPlatformBrowser(inject(PLATFORM_ID))) void this.realmSelection.ensureCatalogLoaded();
  }

  confirmDiscardChanges(): boolean {
    return this.page.confirmDiscardChanges();
  }

  protected pickTestRealm(key: string): void {
    const option = this.testRealms().find((candidate) => candidate.id === key);
    if (option) this.testRealm.set(option.realm);
  }

  protected leave(): void {
    void this.router.navigate(this.backLink);
  }
}
