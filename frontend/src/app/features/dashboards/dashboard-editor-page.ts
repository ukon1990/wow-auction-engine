import { inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { firstValueFrom, Observable } from 'rxjs';

import { Dashboard, DashboardRequest } from '@api/generated';
import { PageTitleStrategy } from '@core/services/page-title.strategy';

import { DashboardEditorState, draftOf, emptyDraft } from './dashboard-editor.state';
import { focusMainAfterRender } from './dashboard-pages';
import { confirmDiscard, PendingChanges } from './dashboard-pending-changes.guard';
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
 * one). Create it in a component's injection context.
 */
export class DashboardEditorPageModel implements PendingChanges {
  readonly state = new DashboardEditorState();
  readonly dashboardId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id')) || null;
  readonly status = signal<'loading' | 'ready' | 'notFound' | 'error'>('loading');
  readonly saving = signal(false);
  readonly saveErrors = signal<DashboardSaveErrors>({});
  private readonly pageTitle = inject(PageTitleStrategy);

  constructor(private readonly config: DashboardEditorPageConfig) {
    focusMainAfterRender();
    void this.load();
  }

  confirmDiscardChanges(): boolean {
    return confirmDiscard(this.state.dirty());
  }

  async save(request: DashboardRequest): Promise<void> {
    this.saving.set(true);
    this.saveErrors.set({});
    try {
      const saved = await firstValueFrom(this.config.save(this.dashboardId, request));
      this.state.markSaved();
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
