import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { debounceTime, firstValueFrom, map, of, Subject } from 'rxjs';

import { Dashboard } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { ToastService } from '@core/services/toast.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import {
  EE_FORMAT_LOCALE,
  PageFrameComponent,
  PaginationComponent,
  PillToggleComponent,
  SearchInputComponent,
  SymbolIconComponent,
} from '@ui';

import { relativeTime } from '@core/utils/relative-time';

import { DashboardCardBodyComponent } from './dashboard-card-body.component';
import { DashboardCopyButtonComponent } from './dashboard-copy-button.component';
import { describeRule, sourceLabel, sourceOptions, unsupportedVersion } from './dashboard-labels';
import { dashboardsLink, focusMainAfterRender } from './dashboard-pages';
import { DashboardService } from './dashboard.service';
import type { DashboardSource } from './dashboard-editor.state';
import { DASHBOARD_BUTTON, DASHBOARD_CHIP, DASHBOARD_PRIMARY_BUTTON } from './dashboard-styles';

interface PublicSearch {
  readonly query: string;
  readonly tag: string;
  readonly source: DashboardSource | '';
  readonly page: number;
  readonly selected: number | null;
}

/** Search public dashboards and published defaults; `query`, `tag`, `source`, `page` and `selected` live in the URL. */
@Component({
  selector: 'app-public-dashboards-page',
  imports: [
    DashboardCardBodyComponent,
    DashboardCopyButtonComponent,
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
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  private readonly toast = inject(ToastService);
  protected readonly adding = signal(false);
  /** Defaults added back to the user's dashboards page here (the search result still says hidden). */
  private readonly added = signal<ReadonlySet<number>>(new Set());

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly primaryButtonClass = DASHBOARD_PRIMARY_BUTTON;
  protected readonly chipClass = DASHBOARD_CHIP;
  protected readonly sourceLabel = sourceLabel;
  protected readonly returnTo = this.router.url;
  protected readonly realm = inject(RealmSelectionService).selected;
  protected readonly backLink = computed(() => dashboardsLink(this.realm()));
  protected readonly signedIn = computed(() => this.auth.user() !== null);
  protected readonly sourceOptions = [
    { id: '', label: $localize`:@@dashboards.public.allSources:All` },
    ...sourceOptions(),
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
  protected readonly unsupportedVersion = computed(() => {
    const dashboard = this.selected();
    return dashboard ? unsupportedVersion(dashboard, this.realm()) : null;
  });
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

  /** A default this user hid: "Add to my dashboards" shows it on their page again instead of copying it. */
  protected hiddenDefault(dashboard: Dashboard): boolean {
    return dashboard.kind === 'default' && dashboard.isHidden && !this.added().has(dashboard.id);
  }

  protected async addDefault(dashboard: Dashboard): Promise<void> {
    this.adding.set(true);
    try {
      await firstValueFrom(this.service.setDefaultHidden(dashboard.id, false));
      this.added.update((ids) => new Set(ids).add(dashboard.id));
      const title = dashboard.title;
      this.toast.success($localize`:@@dashboard.unhiddenToast:${title}:title: is shown again.`);
    } catch {
      this.toast.error($localize`:@@dashboard.saveFailed:The change could not be saved.`);
    } finally {
      this.adding.set(false);
    }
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
