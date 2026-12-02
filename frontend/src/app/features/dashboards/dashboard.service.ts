import { inject, Injectable } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, concatMap, EMPTY, Observable, shareReplay, Subject } from 'rxjs';

import {
  Dashboard,
  DashboardApiService,
  DashboardDefinition,
  DashboardField,
  DashboardPage,
  DashboardRequest,
  DashboardRows,
  ProfileDashboardApiService,
  Realm,
} from '@api/generated';
import { LocaleService } from '@core/services/locale.service';
import { gameVersionOf } from '@core/utils/forever-realm';

import type { DashboardSource } from './dashboard-editor.state';

/** The dashboard endpoints the pages use; rows and previews run in the browser only (rate limited per client). */
@Injectable({ providedIn: 'root' })
export class DashboardService {
  private readonly api = inject(DashboardApiService);
  private readonly profileApi = inject(ProfileDashboardApiService);
  private readonly locale = inject(LocaleService);
  private readonly fieldCache = new Map<string, Observable<DashboardField[]>>();

  fields(source: DashboardSource, realm: Realm | null): Observable<DashboardField[]> {
    const gameVersion = gameVersionOf(realm);
    const locale = this.dataLocale(realm);
    const key = `${source}|${gameVersion}|${locale ?? ''}`;
    let fields = this.fieldCache.get(key);
    if (!fields) {
      fields = this.api.listDashboardFields(source, gameVersion, locale).pipe(shareReplay(1));
      this.fieldCache.set(key, fields);
    }
    return fields;
  }

  defaults(): Observable<Dashboard[]> {
    return this.api.listDefaultDashboards();
  }

  own(): Observable<Dashboard[]> {
    return this.profileApi.listProfileDashboards();
  }

  get(id: number): Observable<Dashboard> {
    return this.api.getDashboard(id);
  }

  rows(id: number, realm: Realm, page = 0): Observable<DashboardRows> {
    return this.api.getDashboardRows(id, realm.region, realm.slug, this.dataLocale(realm), page);
  }

  preview(definition: DashboardDefinition, realm: Realm, page = 0): Observable<DashboardRows> {
    return this.api.previewDashboard({
      definition,
      region: realm.region,
      realmSlug: realm.slug,
      locale: this.dataLocale(realm),
      page,
    });
  }

  searchPublic(
    query: string,
    tag: string,
    source: DashboardSource | '',
    page = 0,
  ): Observable<DashboardPage> {
    return this.api.searchPublicDashboards(
      query || undefined,
      tag || undefined,
      source || undefined,
      page,
    );
  }

  create(request: DashboardRequest): Observable<Dashboard> {
    return this.profileApi.createProfileDashboard(request);
  }

  update(id: number, request: DashboardRequest): Observable<Dashboard> {
    return this.profileApi.updateProfileDashboard(id, request);
  }

  delete(id: number): Observable<unknown> {
    return this.profileApi.deleteProfileDashboard(id);
  }

  order(ids: number[]): Observable<unknown> {
    return this.profileApi.orderProfileDashboards({ ids });
  }

  /** Hides a published default from this user's dashboards page, or shows it again. */
  setDefaultHidden(id: number, hidden: boolean): Observable<unknown> {
    return this.profileApi.setDefaultDashboardHidden(id, { hidden });
  }

  copy(id: number): Observable<Dashboard> {
    return this.profileApi.copyDashboard(id);
  }

  pullParent(id: number): Observable<Dashboard> {
    return this.profileApi.pullDashboardParent(id);
  }

  private dataLocale(realm: Realm | null): string | undefined {
    return this.locale.apiLocaleOverride() ?? (realm?.locale || undefined);
  }
}

/** The request body that saves `dashboard` unchanged apart from `changes`. */
export function toDashboardRequest(
  dashboard: Dashboard,
  changes: Partial<DashboardRequest> = {},
): DashboardRequest {
  return {
    title: dashboard.title,
    description: dashboard.description ?? null,
    tags: dashboard.tags,
    isPublic: dashboard.isPublic,
    isHidden: dashboard.isHidden,
    definition: dashboard.definition,
    ...changes,
  };
}

/**
 * Saves orders one after another, so a slow earlier order never lands after a later one; `failed` runs for each
 * order that could not be saved. Create it in an injection context (stops with the component).
 */
export function orderQueue(
  save: (ids: number[]) => Observable<unknown>,
  failed: () => void,
): (ids: number[]) => void {
  const orders = new Subject<number[]>();
  orders
    .pipe(
      concatMap((ids) =>
        save(ids).pipe(
          catchError(() => {
            failed();
            return EMPTY;
          }),
        ),
      ),
      takeUntilDestroyed(),
    )
    .subscribe();
  return (ids) => orders.next(ids);
}

/** HTTP status of a failed call, or 0 when it is not an HTTP error. */
export function httpStatus(error: unknown): number {
  return typeof error === 'object' && error !== null && 'status' in error
    ? Number((error as { status: unknown }).status)
    : 0;
}

export interface DashboardSaveErrors {
  readonly title?: string;
  readonly description?: string;
  readonly tags?: string;
  readonly form?: string;
}

/** Maps a failed save (400 ProblemDetail with `errors[].field` or "field: message" details) onto the form fields. */
export function dashboardSaveErrors(error: unknown): DashboardSaveErrors {
  const body = (error as { error?: { detail?: string; errors?: { field?: string }[] } })?.error;
  const fields = [
    ...(body?.errors ?? []).map((fieldError) => fieldError.field ?? ''),
    ...(body?.detail ?? '').split(';').map((part) => part.split(':')[0].trim()),
  ];
  const has = (name: string) => fields.some((field) => field.startsWith(name));
  const errors: DashboardSaveErrors = {
    ...(has('title')
      ? { title: $localize`:@@dashboard.save.titleError:Enter a title of at most 120 characters.` }
      : {}),
    ...(has('description')
      ? {
          description: $localize`:@@dashboard.save.descriptionError:The description has at most 1000 characters.`,
        }
      : {}),
    ...(has('tags')
      ? {
          tags: $localize`:@@dashboard.save.tagsError:Use at most 8 different tags of at most 32 characters.`,
        }
      : {}),
  };
  return Object.keys(errors).length > 0 ? errors : { form: saveFailedMessage(error) };
}

function saveFailedMessage(error: unknown): string {
  return httpStatus(error) === 409
    ? $localize`:@@dashboard.save.conflict:The dashboard could not be saved: you may have reached 50 dashboards, or it changed meanwhile.`
    : $localize`:@@dashboard.save.failed:The dashboard could not be saved. Check the rules and try again.`;
}
