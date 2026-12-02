import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { debounceTime, firstValueFrom, map, of, Subject } from 'rxjs';

import { Dashboard } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';
import {
  EE_FORMAT_LOCALE,
  PageFrameComponent,
  PaginationComponent,
  PillToggleComponent,
  SearchInputComponent,
  SymbolIconComponent,
} from '@ui';

import { DashboardCardBodyComponent } from './dashboard-card-body.component';
import { describeRule, realmLabel, relativeTime, sourceLabel } from './dashboard-labels';
import { dashboardsLink, focusMainAfterRender } from './dashboard-pages';
import { DashboardService, httpStatus } from './dashboard.service';
import type { DashboardSource } from './dashboard-editor.state';
import { DASHBOARD_BUTTON, DASHBOARD_CHIP, DASHBOARD_PRIMARY_BUTTON } from './dashboard-styles';

interface PublicSearch {
  readonly query: string;
  readonly tag: string;
  readonly source: DashboardSource | '';
  readonly page: number;
  readonly selected: number | null;
}

/** Search other players' public dashboards; `query`, `tag`, `source`, `page` and `selected` live in the URL. */
@Component({
  selector: 'app-public-dashboards-page',
  imports: [
    DashboardCardBodyComponent,
    PageFrameComponent,
    PaginationComponent,
    PillToggleComponent,
    RouterLink,
    SearchInputComponent,
    SymbolIconComponent,
  ],
  templateUrl: './public-dashboards.page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PublicDashboardsPage {
  private readonly service = inject(DashboardService);
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly primaryButtonClass = DASHBOARD_PRIMARY_BUTTON;
  protected readonly chipClass = DASHBOARD_CHIP;
  protected readonly sourceLabel = sourceLabel;
  protected readonly returnTo = this.router.url;
  protected readonly realm = inject(RealmSelectionService).selected;
  protected readonly realmName = computed(() => realmLabel(this.realm()));
  protected readonly backLink = computed(() => dashboardsLink(this.realm()));
  protected readonly signedIn = computed(() => this.auth.user() !== null);
  protected readonly sourceOptions = [
    { id: '', label: $localize`:@@dashboards.public.allSources:All` },
    { id: 'market', label: $localize`:@@dashboard.source.market:Market` },
    { id: 'crafting', label: $localize`:@@dashboard.source.crafting:Crafting` },
  ];

  protected readonly search = toSignal(this.route.queryParamMap.pipe(map(readSearch)), {
    initialValue: readSearch(this.route.snapshot.queryParamMap),
  });
  private readonly terms = computed(
    () => {
      const { query, tag, source, page } = this.search();
      return { query, tag, source, page };
    },
    { equal: (first, second) => JSON.stringify(first) === JSON.stringify(second) },
  );
  protected readonly results = rxResource({
    params: () => this.terms(),
    stream: ({ params }) =>
      this.service.searchPublic(params.query, params.tag, params.source, params.page),
  });
  protected readonly items = computed(() =>
    this.results.hasValue() ? this.results.value().items : [],
  );
  protected readonly total = computed(() =>
    this.results.hasValue() ? this.results.value().page.totalItems : 0,
  );
  protected readonly tags = computed(() => {
    const active = this.search().tag;
    const tags = new Set(this.items().flatMap((dashboard) => dashboard.tags));
    if (active) tags.add(active);
    return [...tags].sort((first, second) => first.localeCompare(second));
  });
  private readonly selectedResource = rxResource({
    params: () => this.search().selected ?? undefined,
    stream: ({ params }) => {
      const listed = this.items().find((dashboard) => dashboard.id === params);
      return listed ? of(listed) : this.service.get(params);
    },
  });
  protected readonly selected = computed(() =>
    this.selectedResource.hasValue() ? this.selectedResource.value() : null,
  );
  private readonly fields = rxResource({
    params: () => this.selected()?.definition.source,
    stream: ({ params }) => this.service.fields(params, this.realm()),
  });
  protected readonly rules = computed(() => {
    const fields = this.fields.hasValue() ? this.fields.value() : [];
    return (this.selected()?.definition.ruleGroups ?? []).map((group) =>
      group.rules.map((rule) => describeRule(rule, fields)),
    );
  });

  private readonly typedQuery = new Subject<string>();

  constructor() {
    void this.auth.whenReady();
    focusMainAfterRender();
    this.typedQuery
      .pipe(debounceTime(300), takeUntilDestroyed())
      .subscribe((query) => this.setSearch({ query, selected: null }));
  }

  protected onQuery(query: string): void {
    this.typedQuery.next(query);
  }

  protected updated(dashboard: Dashboard): string {
    return relativeTime(dashboard.updatedAt, Date.now(), this.formatLocale());
  }

  protected setSearch(changes: Partial<PublicSearch>): void {
    const next = { ...this.search(), page: 0, ...changes };
    void this.router.navigate([], {
      relativeTo: this.route,
      replaceUrl: true,
      queryParams: {
        query: next.query || null,
        tag: next.tag || null,
        source: next.source || null,
        page: next.page || null,
        selected: next.selected,
      },
    });
  }

  protected tagClass(tag: string): string {
    const state =
      this.search().tag === tag ? 'border-primary bg-primary/10 text-primary' : 'border-white/10';
    return `min-h-11 rounded-full border px-3 text-sm transition hover:bg-white/5 ${state}`;
  }

  protected toggleTag(tag: string): void {
    this.setSearch({ tag: this.search().tag === tag ? '' : tag, selected: null });
  }

  protected async copy(dashboard: Dashboard): Promise<void> {
    try {
      const copy = await firstValueFrom(this.service.copy(dashboard.id));
      await this.router.navigate(dashboardsLink(this.realm(), copy.id, 'edit'));
    } catch (error: unknown) {
      this.toast.error(
        httpStatus(error) === 409
          ? $localize`:@@dashboard.copyLimit:You already have 50 dashboards. Delete one to copy another.`
          : $localize`:@@dashboard.copyFailed:The dashboard could not be copied.`,
      );
    }
  }
}

function readSearch(params: { get(name: string): string | null }): PublicSearch {
  const source = params.get('source');
  const selected = Number(params.get('selected'));
  return {
    query: params.get('query') ?? '',
    tag: params.get('tag') ?? '',
    source: source === 'market' || source === 'crafting' ? source : '',
    page: Math.max(0, Number(params.get('page')) || 0),
    selected: selected > 0 ? selected : null,
  };
}
