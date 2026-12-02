import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { AdminDashboardApiService, DashboardRequest, Realm } from '@api/generated';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { DashboardEditorComponent } from '@features/dashboards/dashboard-editor.component';
import {
  DashboardEditorState,
  draftOf,
  emptyDraft,
} from '@features/dashboards/dashboard-editor.state';
import { realmLabel } from '@features/dashboards/dashboard-labels';
import { focusMainAfterRender } from '@features/dashboards/dashboard-pages';
import {
  confirmDiscard,
  PendingChanges,
} from '@features/dashboards/dashboard-pending-changes.guard';
import {
  DashboardSaveErrors,
  dashboardSaveErrors,
  httpStatus,
} from '@features/dashboards/dashboard.service';
import { PageFrameComponent, SelectInputComponent } from '@ui';

const realmKey = (realm: Realm | null): string => (realm ? `${realm.region}/${realm.slug}` : '');

/** New and edit routes for default dashboards: the shared editor, previewed on a realm the admin picks. */
@Component({
  selector: 'app-admin-dashboard-editor-page',
  imports: [DashboardEditorComponent, PageFrameComponent, RouterLink, SelectInputComponent],
  template: `
    <ee-page-frame [title]="heading()" i18n-eyebrow="@@route.admin.title" eyebrow="Admin">
      @switch (status()) {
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
            [state]="state"
            [testRealm]="testRealm()"
            [backLink]="backLink"
            [saving]="saving()"
            [saveErrors]="saveErrors()"
            (save)="save($event)"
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
  protected readonly state = new DashboardEditorState();
  private readonly api = inject(AdminDashboardApiService);
  private readonly router = inject(Router);
  private readonly pageTitle = inject(PageTitleStrategy);
  private readonly realmSelection = inject(RealmSelectionService);
  private readonly dashboardId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id')) || null;
  protected readonly backLink = ['/admin/dashboards'];
  protected readonly status = signal<'loading' | 'ready' | 'notFound'>('loading');
  protected readonly saving = signal(false);
  protected readonly saveErrors = signal<DashboardSaveErrors>({});
  protected readonly heading = computed(() =>
    this.dashboardId === null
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
    focusMainAfterRender();
    if (isPlatformBrowser(inject(PLATFORM_ID))) void this.realmSelection.ensureCatalogLoaded();
    void this.load();
  }

  confirmDiscardChanges(): boolean {
    return confirmDiscard(this.state.dirty());
  }

  protected pickTestRealm(key: string): void {
    const option = this.testRealms().find((candidate) => candidate.id === key);
    if (option) this.testRealm.set(option.realm);
  }

  protected async save(request: DashboardRequest): Promise<void> {
    this.saving.set(true);
    this.saveErrors.set({});
    try {
      await firstValueFrom(
        this.dashboardId === null
          ? this.api.createAdminDashboard(request)
          : this.api.updateAdminDashboard(this.dashboardId, request),
      );
      this.state.markSaved();
      await this.router.navigate(this.backLink);
    } catch (error: unknown) {
      this.saveErrors.set(
        httpStatus(error) === 409
          ? {
              form: $localize`:@@admin.dashboards.limit:There are already 50 default dashboards. Delete one before you add another.`,
            }
          : dashboardSaveErrors(error),
      );
    } finally {
      this.saving.set(false);
    }
  }

  protected leave(): void {
    void this.router.navigate(this.backLink);
  }

  /** Drafts are not readable through the public dashboard endpoint, so the default comes from the admin list. */
  private async load(): Promise<void> {
    if (this.dashboardId === null) {
      this.state.reset(emptyDraft());
      this.status.set('ready');
      return;
    }
    try {
      const dashboards = await firstValueFrom(this.api.listAdminDashboards());
      const dashboard = dashboards.find((candidate) => candidate.id === this.dashboardId);
      if (!dashboard) {
        this.status.set('notFound');
        return;
      }
      this.state.reset(draftOf(dashboard));
      this.pageTitle.setPageTitle(dashboard.title);
      this.status.set('ready');
    } catch {
      this.status.set('notFound');
    }
  }
}
