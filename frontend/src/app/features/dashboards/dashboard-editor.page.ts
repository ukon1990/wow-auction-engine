import { ChangeDetectionStrategy, Component, computed, inject, viewChild } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { RealmSelectionService } from '@core/services/realm-selection.service';
import { PageFrameComponent } from '@ui';

import { DashboardEditorComponent } from './dashboard-editor.component';
import { DashboardEditorActionsComponent } from './dashboard-editor-actions.component';
import { DashboardEditorPageModel } from './dashboard-editor-page.model';
import { dashboardsLink } from './dashboard-pages';
import { PendingChanges } from './dashboard-pending-changes.guard';
import { DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** New and edit routes for the signed-in user's own dashboards. */
@Component({
  selector: 'app-dashboard-editor-page',
  imports: [
    DashboardEditorActionsComponent,
    DashboardEditorComponent,
    PageFrameComponent,
    RouterLink,
  ],
  template: `
    <ee-page-frame [title]="heading()" i18n-eyebrow="@@route.dashboards" eyebrow="Dashboards">
      @if (page.status() === 'ready') {
        <app-dashboard-editor-actions
          eePageActions
          [dirty]="page.state.dirty()"
          [saving]="page.saving()"
          [backLink]="backLink()"
          (save)="editor()?.submit()"
        />
      }
      @switch (page.status()) {
        @case ('notFound') {
          <div class="ee-glass flex flex-col items-start gap-3 rounded-lg p-6" role="alert">
            <p i18n="@@dashboard.notFound">
              This dashboard does not exist or is not visible to you.
            </p>
            <a
              class="text-primary underline"
              [routerLink]="backLink()"
              i18n="@@dashboard.editor.back"
              >Back to dashboards</a
            >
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
            [state]="page.state"
            [testRealm]="realm()"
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
export class DashboardEditorPage implements PendingChanges {
  private readonly service = inject(DashboardService);
  private readonly router = inject(Router);
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly realm = inject(RealmSelectionService).selected;
  protected readonly backLink = computed(() => dashboardsLink(this.realm()));
  protected readonly page = new DashboardEditorPageModel({
    load: (id) => this.service.get(id),
    save: (id, request) =>
      id === null ? this.service.create(request) : this.service.update(id, request),
    saved: (saved) =>
      this.router.navigate(this.backLink(), { state: { focusDashboardId: saved.id } }),
  });
  protected readonly heading = computed(() =>
    this.page.dashboardId === null
      ? $localize`:@@dashboard.editor.new:New dashboard`
      : $localize`:@@dashboard.editor.edit:Edit dashboard`,
  );

  protected readonly editor = viewChild(DashboardEditorComponent);

  hasPendingChanges(): boolean {
    return this.page.hasPendingChanges();
  }
}
