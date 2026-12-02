import { LiveAnnouncer } from '@angular/cdk/a11y';
import { CdkDrag, CdkDragDrop, CdkDropList } from '@angular/cdk/drag-drop';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { Dashboard } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';
import {
  CheckboxInputComponent,
  PageFrameComponent,
  SearchInputComponent,
  SymbolIconComponent,
} from '@ui';

import { DashboardCardAction, DashboardCardComponent } from './dashboard-card.component';
import { moveItem } from './dashboard-editor.state';
import { realmLabel } from './dashboard-labels';
import { dashboardsLink, focusMainAfterRender } from './dashboard-pages';
import { DashboardService, httpStatus, toDashboardRequest } from './dashboard.service';
import { DASHBOARD_BUTTON, DASHBOARD_PRIMARY_BUTTON } from './dashboard-styles';

/** Defaults and the user's own dashboards on the selected realm. */
@Component({
  selector: 'app-dashboards-page',
  imports: [
    CdkDrag,
    CdkDropList,
    CheckboxInputComponent,
    DashboardCardComponent,
    PageFrameComponent,
    RouterLink,
    SearchInputComponent,
    SymbolIconComponent,
  ],
  templateUrl: './dashboards.page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardsPage {
  private readonly service = inject(DashboardService);
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly announcer = inject(LiveAnnouncer);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly focusDashboardId = this.router.currentNavigation()?.extras.state?.[
    'focusDashboardId'
  ] as number | undefined;

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly primaryButtonClass = DASHBOARD_PRIMARY_BUTTON;
  protected readonly realm = inject(RealmSelectionService).selected;
  protected readonly realmName = computed(() => realmLabel(this.realm()));
  protected readonly newLink = computed(() => dashboardsLink(this.realm(), 'new'));
  protected readonly publicLink = computed(() => dashboardsLink(this.realm(), 'public'));
  protected readonly returnTo = this.router.url;
  protected readonly signedIn = computed(() => this.auth.user() !== null);
  protected readonly query = signal('');
  protected readonly showHidden = signal(false);

  protected readonly defaults = rxResource({ stream: () => this.service.defaults() });
  protected readonly own = rxResource({
    params: () => (this.signedIn() ? true : undefined),
    stream: () => this.service.own(),
  });
  private readonly ownList = computed(() => (this.own.hasValue() ? this.own.value() : []));
  protected readonly visibleDefaults = computed(() =>
    (this.defaults.hasValue() ? this.defaults.value() : []).filter((dashboard) =>
      this.matches(dashboard),
    ),
  );
  protected readonly visibleOwn = computed(() =>
    this.ownList().filter(
      (dashboard) => (this.showHidden() || !dashboard.isHidden) && this.matches(dashboard),
    ),
  );
  protected readonly hiddenCount = computed(
    () => this.ownList().filter((dashboard) => dashboard.isHidden).length,
  );
  protected readonly showHiddenLabel = computed(() => {
    const count = this.hiddenCount();
    return $localize`:@@dashboards.showHidden:Show hidden (${count}:count:)`;
  });
  protected readonly loading = computed(() => this.defaults.isLoading() || this.own.isLoading());
  protected readonly failed = computed(() => !!this.defaults.error() || !!this.own.error());
  protected readonly nothingMatches = computed(
    () =>
      !this.loading() &&
      this.query().trim() !== '' &&
      this.visibleDefaults().length === 0 &&
      this.visibleOwn().length === 0,
  );

  constructor() {
    void this.auth.whenReady();
    focusMainAfterRender();
    if (this.focusDashboardId !== undefined) this.focusCardWhenLoaded(this.focusDashboardId);
  }

  protected reload(): void {
    this.defaults.reload();
    this.own.reload();
  }

  protected onDrop(event: CdkDragDrop<Dashboard[]>): void {
    void this.move(event.previousIndex, event.currentIndex, false);
  }

  protected async onAction(
    dashboard: Dashboard,
    index: number,
    action: DashboardCardAction,
  ): Promise<void> {
    switch (action) {
      case 'copy':
        return this.copy(dashboard);
      case 'togglePublic':
        return this.save(dashboard, { isPublic: !dashboard.isPublic });
      case 'toggleHidden':
        return this.save(dashboard, { isHidden: !dashboard.isHidden });
      case 'moveUp':
        return this.move(index, index - 1, true);
      case 'moveDown':
        return this.move(index, index + 1, true);
      case 'delete':
        return this.delete(dashboard);
      case 'pullParent':
        return this.pullParent(dashboard);
    }
  }

  private matches(dashboard: Dashboard): boolean {
    const query = this.query().trim().toLowerCase();
    return !query || dashboard.title.toLowerCase().includes(query);
  }

  /** Moves a visible card; hidden or filtered-out dashboards keep their place in the full list. */
  private async move(from: number, to: number, fromKeyboard: boolean): Promise<void> {
    const visible = this.visibleOwn();
    if (from === to || to < 0 || to >= visible.length) return;
    const previous = this.ownList();
    const moved = visible[from];
    const next = moveItem(previous, previous.indexOf(moved), previous.indexOf(visible[to]));
    this.own.set(next);
    const title = moved.title;
    const position = to + 1;
    const total = visible.length;
    void this.announcer.announce(
      $localize`:@@dashboard.moved:${title}:title: moved to position ${position}:position: of ${total}:total:`,
    );
    if (fromKeyboard) this.focusAfterRender(`#dashboard-${moved.id} ee-dropdown > button`);
    try {
      await firstValueFrom(this.service.order(next.map((dashboard) => dashboard.id)));
    } catch {
      this.own.set(previous);
      this.toast.error($localize`:@@dashboard.orderFailed:The new order could not be saved.`);
    }
  }

  private async copy(dashboard: Dashboard): Promise<void> {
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

  private async save(dashboard: Dashboard, changes: Partial<Dashboard>): Promise<void> {
    try {
      const saved = await firstValueFrom(
        this.service.update(dashboard.id, toDashboardRequest(dashboard, changes)),
      );
      this.replace(saved);
    } catch {
      this.toast.error($localize`:@@dashboard.saveFailed:The change could not be saved.`);
    }
  }

  private async delete(dashboard: Dashboard): Promise<void> {
    const title = dashboard.title;
    if (
      !window.confirm(
        $localize`:@@dashboard.deleteConfirm:Delete '${title}:title:'? This cannot be undone.`,
      )
    ) {
      return;
    }
    try {
      await firstValueFrom(this.service.delete(dashboard.id));
      this.own.update((list) => list?.filter((candidate) => candidate.id !== dashboard.id));
      void this.announcer.announce($localize`:@@dashboard.deleted:Deleted ${title}:title:.`);
    } catch {
      this.toast.error($localize`:@@dashboard.deleteFailed:The dashboard could not be deleted.`);
    }
  }

  private async pullParent(dashboard: Dashboard): Promise<void> {
    const confirmed = window.confirm(
      $localize`:@@dashboard.pullConfirm:Replace the rules, columns and sort with the original's? Title, description and tags stay.`,
    );
    if (!confirmed) return;
    try {
      this.replace(await firstValueFrom(this.service.pullParent(dashboard.id)));
    } catch (error: unknown) {
      if (httpStatus(error) === 409) {
        this.replace({ ...dashboard, parentChanged: false });
        this.toast.error($localize`:@@dashboard.pullGone:The original is no longer available.`);
        return;
      }
      this.toast.error($localize`:@@dashboard.pullFailed:The dashboard could not be updated.`);
    }
  }

  private replace(dashboard: Dashboard): void {
    this.own.update((list) =>
      list?.map((candidate) => (candidate.id === dashboard.id ? dashboard : candidate)),
    );
  }

  private focusCardWhenLoaded(id: number): void {
    const watcher = effect(() => {
      if (this.loading()) return;
      watcher.destroy();
      this.focusAfterRender(`#dashboard-${id}`);
    });
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }
}
