import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { DashboardRequest } from '@api/generated';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { PageFrameComponent } from '@ui';

import { DashboardEditorComponent } from './dashboard-editor.component';
import { DashboardEditorState, draftOf, emptyDraft } from './dashboard-editor.state';
import { dashboardsLink, focusMainAfterRender } from './dashboard-pages';
import { confirmDiscard, PendingChanges } from './dashboard-pending-changes.guard';
import { DashboardSaveErrors, dashboardSaveErrors, DashboardService } from './dashboard.service';

/** New and edit routes for the signed-in user's own dashboards. */
@Component({
  selector: 'app-dashboard-editor-page',
  imports: [DashboardEditorComponent, PageFrameComponent, RouterLink],
  template: `
    <ee-page-frame [title]="heading()" i18n-eyebrow="@@route.dashboards" eyebrow="Dashboards">
      @switch (status()) {
        @case ('notFound') {
          <div class="ee-glass flex flex-col items-start gap-3 rounded-lg p-6" role="alert">
            <p i18n="@@dashboard.notFound">
              This dashboard does not exist or is not visible to you.
            </p>
            <a
              class="text-primary underline"
              [routerLink]="backLink()"
              i18n="@@dashboard.editor.back"
            >
              Back to dashboards
            </a>
          </div>
        }
        @case ('ready') {
          <app-dashboard-editor
            [state]="state"
            [testRealm]="realm()"
            [backLink]="backLink()"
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
export class DashboardEditorPage implements PendingChanges {
  protected readonly state = new DashboardEditorState();
  private readonly service = inject(DashboardService);
  private readonly router = inject(Router);
  private readonly pageTitle = inject(PageTitleStrategy);
  private readonly dashboardId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id')) || null;
  protected readonly realm = inject(RealmSelectionService).selected;
  protected readonly backLink = computed(() => dashboardsLink(this.realm()));
  protected readonly status = signal<'loading' | 'ready' | 'notFound'>('loading');
  protected readonly saving = signal(false);
  protected readonly saveErrors = signal<DashboardSaveErrors>({});
  protected readonly heading = computed(() =>
    this.dashboardId === null
      ? $localize`:@@dashboard.editor.new:New dashboard`
      : $localize`:@@dashboard.editor.edit:Edit dashboard`,
  );

  constructor() {
    focusMainAfterRender();
    void this.load();
  }

  confirmDiscardChanges(): boolean {
    return confirmDiscard(this.state.dirty());
  }

  protected async save(request: DashboardRequest): Promise<void> {
    this.saving.set(true);
    this.saveErrors.set({});
    try {
      const saved = await firstValueFrom(
        this.dashboardId === null
          ? this.service.create(request)
          : this.service.update(this.dashboardId, request),
      );
      this.state.markSaved();
      await this.router.navigate(this.backLink(), { state: { focusDashboardId: saved.id } });
    } catch (error: unknown) {
      this.saveErrors.set(dashboardSaveErrors(error));
    } finally {
      this.saving.set(false);
    }
  }

  protected leave(): void {
    void this.router.navigate(this.backLink());
  }

  private async load(): Promise<void> {
    if (this.dashboardId === null) {
      this.state.reset(emptyDraft());
      this.status.set('ready');
      return;
    }
    try {
      const dashboard = await firstValueFrom(this.service.get(this.dashboardId));
      this.state.reset(draftOf(dashboard));
      this.pageTitle.setPageTitle(dashboard.title);
      this.status.set('ready');
    } catch {
      this.status.set('notFound');
    }
  }
}
