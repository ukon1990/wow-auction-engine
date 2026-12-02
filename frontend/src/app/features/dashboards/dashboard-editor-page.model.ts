import { isPlatformBrowser } from '@angular/common';
import { inject, PLATFORM_ID, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { firstValueFrom, Observable } from 'rxjs';

import { Dashboard, DashboardRequest } from '@api/generated';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { ToastService } from '@core/services/toast.service';

import { DashboardEditorState, draftOf, emptyDraft } from './dashboard-editor.state';
import { focusMainAfterRender } from './dashboard-pages';
import { PendingChanges } from './dashboard-pending-changes.guard';
import { DashboardSaveErrors, dashboardSaveErrors, httpStatus } from './dashboard.service';

export interface DashboardEditorPageConfig {
  /** The dashboard to edit; undefined (or a 404) means it does not exist. */
  load(id: number): Observable<Dashboard | undefined>;
  save(id: number | null, request: DashboardRequest): Observable<Dashboard>;
  /** Runs after a save, usually navigating back. */
  saved(dashboard: Dashboard): Promise<unknown>;
  /** Maps a failed save onto the form; defaults to {@link dashboardSaveErrors}. */
  saveErrors?(error: unknown): DashboardSaveErrors;
}

/**
 * Loading, saving and the unsaved-changes check shared by the user and admin editor pages (`:id`, or new without
 * one). Create it in a component's injection context. Loads in the browser only.
 */
export class DashboardEditorPageModel implements PendingChanges {
  readonly state = new DashboardEditorState();
  private readonly idParam = inject(ActivatedRoute).snapshot.paramMap.get('id');
  readonly dashboardId = this.idParam === null ? null : Number(this.idParam);
  readonly status = signal<'loading' | 'ready' | 'notFound' | 'error'>('loading');
  readonly saving = signal(false);
  readonly saveErrors = signal<DashboardSaveErrors>({});
  private readonly pageTitle = inject(PageTitleStrategy);
  private readonly toast = inject(ToastService);

  constructor(private readonly config: DashboardEditorPageConfig) {
    focusMainAfterRender();
    if (isPlatformBrowser(inject(PLATFORM_ID))) void this.load();
  }

  hasPendingChanges(): boolean {
    return this.state.dirty();
  }

  async save(request: DashboardRequest): Promise<void> {
    this.saving.set(true);
    this.saveErrors.set({});
    try {
      const saved = await firstValueFrom(this.config.save(this.dashboardId, request));
      this.state.markSaved();
      const title = saved.title;
      this.toast.success($localize`:@@dashboard.saved:Saved ${title}:title:.`);
      await this.config.saved(saved);
    } catch (error: unknown) {
      this.saveErrors.set((this.config.saveErrors ?? dashboardSaveErrors)(error));
    } finally {
      this.saving.set(false);
    }
  }

  async load(): Promise<void> {
    if (this.dashboardId === null) {
      this.state.reset(emptyDraft());
      this.status.set('ready');
      return;
    }
    if (!Number.isInteger(this.dashboardId) || this.dashboardId <= 0) {
      this.status.set('notFound');
      return;
    }
    this.status.set('loading');
    try {
      const dashboard = await firstValueFrom(this.config.load(this.dashboardId));
      if (!dashboard) {
        this.status.set('notFound');
        return;
      }
      this.state.reset(draftOf(dashboard));
      this.pageTitle.setPageTitle(dashboard.title);
      this.status.set('ready');
    } catch (error: unknown) {
      this.status.set(httpStatus(error) === 404 ? 'notFound' : 'error');
    }
  }
}
