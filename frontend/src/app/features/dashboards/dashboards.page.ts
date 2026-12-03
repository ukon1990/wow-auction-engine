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
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { UserRole } from '@api/auth/auth.model';
import { Dashboard } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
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
import { unsupportedVersion } from './dashboard-labels';
import { dashboardEditLink, dashboardsLink, focusMainAfterRender } from './dashboard-pages';
import { DashboardService, httpStatus, orderQueue, toDashboardRequest } from './dashboard.service';
import { DASHBOARD_BUTTON, DASHBOARD_PRIMARY_BUTTON } from './dashboard-styles';

const SHOW_EMPTY_KEY = 'wae.dashboards.showEmpty';

/** One list on the selected realm: the user's own dashboards in their order, then the defaults. */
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
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly focusDashboardId = this.router.currentNavigation()?.extras.state?.[
    'focusDashboardId'
  ] as number | undefined;

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly primaryButtonClass = DASHBOARD_PRIMARY_BUTTON;
  protected readonly realm = inject(RealmSelectionService).selected;
  protected readonly newLink = computed(() => dashboardsLink(this.realm(), 'new'));
  protected readonly publicLink = computed(() => dashboardsLink(this.realm(), 'public'));
  protected readonly returnTo = this.router.url;
  protected readonly signedIn = computed(() => this.auth.user() !== null);
  protected readonly isAdmin = computed(
    () => this.auth.user()?.roles.includes(UserRole.Admin) ?? false,
  );
  protected readonly query = signal('');
  protected readonly showHidden = signal(false);
  /** Remembered per browser; read after the first render so SSR and hydration agree. */
  protected readonly showEmpty = signal(false);
  /** Region and slug: navigation may set a new realm object for the same realm. */
  private readonly realmKey = computed(() => {
    const realm = this.realm();
    return realm ? `${realm.region}/${realm.slug}`.toLowerCase() : '';
  });
  /** Cards whose rows loaded with no rows and no problems on the selected realm. */
  private readonly emptyIds = linkedSignal<string, ReadonlySet<number>>({
    source: this.realmKey,
    computation: () => new Set(),
  });

  protected readonly defaults = rxResource({
    params: () => ({ signedIn: this.signedIn() }),
    stream: () => this.service.defaults(),
  });
  protected readonly own = rxResource({
    params: () => (this.signedIn() ? true : undefined),
    stream: () => this.service.own(),
  });
  private readonly ownList = computed(() => (this.own.hasValue() ? this.own.value() : []));
  private readonly defaultList = computed(() =>
    this.defaults.hasValue() ? this.defaults.value() : [],
  );
  private readonly matchingOwn = computed(() =>
    this.ownList().filter((dashboard) => this.shown(dashboard)),
  );
  private readonly matchingDefaults = computed(() =>
    this.defaultList().filter((dashboard) => this.shown(dashboard)),
  );
  protected readonly visibleOwn = computed(() =>
    this.matchingOwn().filter((dashboard) => this.listed(dashboard)),
  );
  protected readonly visibleDefaults = computed(() =>
    this.matchingDefaults().filter((dashboard) => this.listed(dashboard)),
  );
  protected readonly emptyCount = computed(
    () =>
      [...this.matchingOwn(), ...this.matchingDefaults()].filter((dashboard) =>
        this.hidesWhenEmpty(dashboard),
      ).length,
  );
  protected readonly showEmptyLabel = computed(() => {
    const count = this.emptyCount();
    return $localize`:@@dashboards.showEmpty:Show empty (${count}:count:)`;
  });
  protected readonly hiddenCount = computed(
    () =>
      [...this.ownList(), ...this.defaultList()].filter((dashboard) => dashboard.isHidden).length,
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
      this.matchingDefaults().length === 0 &&
      this.matchingOwn().length === 0,
  );
  /** Every matching dashboard is empty, so the list would be blank without a word. */
  protected readonly allEmpty = computed(
    () =>
      this.emptyCount() > 0 &&
      this.query().trim() === '' &&
      this.visibleOwn().length === 0 &&
      this.visibleDefaults().length === 0,
  );
  /** Saves reorders one after another, so a later order never lands before an earlier one. */
  private readonly saveOrder = orderQueue(
    (ids) => this.service.order(ids),
    () => {
      // Reload rather than roll back to a snapshot that may undo moves or changes saved meanwhile.
      this.own.reload();
      this.toast.error($localize`:@@dashboard.orderFailed:The new order could not be saved.`);
    },
  );

  constructor() {
    void this.auth.whenReady();
    focusMainAfterRender();
    afterNextRender(() => this.showEmpty.set(readShowEmpty()));
    if (this.focusDashboardId !== undefined) this.focusCardWhenLoaded(this.focusDashboardId);
  }

  protected reload(): void {
    this.defaults.reload();
    this.own.reload();
  }

  protected setShowEmpty(show: boolean): void {
    this.showEmpty.set(show);
    try {
      if (show) localStorage.setItem(SHOW_EMPTY_KEY, 'on');
      else localStorage.removeItem(SHOW_EMPTY_KEY);
    } catch {
      // Storage blocked: the choice lasts for this page only.
    }
  }

  /** A card reports its loaded rows; an empty one leaves the list, focus moving to a neighbour. */
  protected onEmpty(dashboard: Dashboard, empty: boolean): void {
    if (empty === this.emptyIds().has(dashboard.id)) return;
    const card = this.host.nativeElement.querySelector(`#dashboard-${dashboard.id}`);
    const hadFocus = !!card?.contains(card.ownerDocument.activeElement);
    const next = this.neighbour(dashboard);
    this.emptyIds.update((ids) => {
      const updated = new Set(ids);
      if (empty) updated.add(dashboard.id);
      else updated.delete(dashboard.id);
      return updated;
    });
    const left = ![...this.visibleOwn(), ...this.visibleDefaults()].includes(dashboard);
    if (hadFocus && left && next) this.focusAfterRender(`#dashboard-${next.id}`);
  }

  /** The editor link in a card's problem notice. */
  protected editLink(dashboard: Dashboard, own: boolean): string[] | null {
    return dashboardEditLink(this.realm(), dashboard, own, this.isAdmin());
  }

  protected onDrop(event: CdkDragDrop<Dashboard[]>): void {
    this.move(event.previousIndex, event.currentIndex, false);
  }

  protected async onAction(
    dashboard: Dashboard,
    index: number,
    action: DashboardCardAction,
  ): Promise<void> {
    switch (action) {
      case 'togglePublic':
        return this.togglePublic(dashboard);
      case 'toggleHidden':
        return this.toggleHidden(dashboard);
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

  /** The card that takes focus when this one leaves the list. */
  private neighbour(dashboard: Dashboard): Dashboard | undefined {
    const cards = [...this.visibleOwn(), ...this.visibleDefaults()];
    const index = cards.indexOf(dashboard);
    return cards[index + 1] ?? cards[index - 1];
  }

  private listed(dashboard: Dashboard): boolean {
    return this.showEmpty() || !this.hidesWhenEmpty(dashboard);
  }

  /** Empty, or not for this realm's game version; the just-saved dashboard stays listed. */
  private hidesWhenEmpty(dashboard: Dashboard): boolean {
    return (
      dashboard.id !== this.focusDashboardId &&
      (this.emptyIds().has(dashboard.id) || unsupportedVersion(dashboard, this.realm()) !== null)
    );
  }

  private shown(dashboard: Dashboard): boolean {
    const query = this.query().trim().toLowerCase();
    return (
      (this.showHidden() || !dashboard.isHidden) &&
      (!query || dashboard.title.toLowerCase().includes(query))
    );
  }

  /** Moves a visible own card; hidden or filtered-out dashboards keep their place in the full list. */
  private move(from: number, to: number, fromKeyboard: boolean): void {
    const visible = this.visibleOwn();
    if (from === to || to < 0 || to >= visible.length) return;
    const list = this.ownList();
    const moved = visible[from];
    const next = moveItem(list, list.indexOf(moved), list.indexOf(visible[to]));
    this.own.set(next);
    const title = moved.title;
    const position = to + 1;
    const total = visible.length;
    this.toast.success(
      $localize`:@@dashboard.moved:${title}:title: moved to position ${position}:position: of ${total}:total:`,
    );
    if (fromKeyboard) this.focusAfterRender(`#dashboard-${moved.id} ee-dropdown > button`);
    this.saveOrder(next.map((dashboard) => dashboard.id));
  }

  private async togglePublic(dashboard: Dashboard): Promise<void> {
    const saved = await this.save(dashboard, { isPublic: !dashboard.isPublic });
    if (!saved) return;
    const title = saved.title;
    this.toast.success(
      saved.isPublic
        ? $localize`:@@dashboard.madePublic:${title}:title: is public now.`
        : $localize`:@@dashboard.madePrivate:${title}:title: is private now.`,
    );
  }

  /** Own dashboards save `isHidden`; defaults are hidden for this user only. Focus moves to the next card. */
  private async toggleHidden(dashboard: Dashboard): Promise<void> {
    const hidden = !dashboard.isHidden;
    const next = this.neighbour(dashboard);
    if (dashboard.kind === 'default') {
      try {
        await firstValueFrom(this.service.setDefaultHidden(dashboard.id, hidden));
        this.defaults.update((list) =>
          list?.map((candidate) =>
            candidate.id === dashboard.id ? { ...candidate, isHidden: hidden } : candidate,
          ),
        );
      } catch {
        this.toast.error($localize`:@@dashboard.saveFailed:The change could not be saved.`);
        return;
      }
    } else if (!(await this.save(dashboard, { isHidden: hidden }))) {
      return;
    }
    const title = dashboard.title;
    this.toast.success(
      hidden
        ? $localize`:@@dashboard.hiddenToast:${title}:title: is hidden. Show hidden lists it again.`
        : $localize`:@@dashboard.unhiddenToast:${title}:title: is shown again.`,
    );
    if (hidden && !this.showHidden() && next) this.focusAfterRender(`#dashboard-${next.id}`);
  }

  private async save(dashboard: Dashboard, changes: Partial<Dashboard>): Promise<Dashboard | null> {
    try {
      const saved = await firstValueFrom(
        this.service.update(dashboard.id, toDashboardRequest(dashboard, changes)),
      );
      this.replace(saved);
      return saved;
    } catch {
      this.toast.error($localize`:@@dashboard.saveFailed:The change could not be saved.`);
      return null;
    }
  }

  private async delete(dashboard: Dashboard): Promise<void> {
    const title = dashboard.title;
    const confirmed = await this.confirmDialog.confirm({
      message: $localize`:@@dashboard.deleteConfirm:Delete '${title}:title:'? This cannot be undone.`,
      confirmLabel: $localize`:@@dashboard.card.delete:Delete`,
      destructive: true,
    });
    if (!confirmed) return;
    const next = this.neighbour(dashboard);
    try {
      await firstValueFrom(this.service.delete(dashboard.id));
      if (next) this.focusAfterRender(`#dashboard-${next.id}`);
      this.own.update((list) => list?.filter((candidate) => candidate.id !== dashboard.id));
      this.toast.success($localize`:@@dashboard.deleted:Deleted ${title}:title:.`);
    } catch {
      this.toast.error($localize`:@@dashboard.deleteFailed:The dashboard could not be deleted.`);
    }
  }

  private async pullParent(dashboard: Dashboard): Promise<void> {
    const confirmed = await this.confirmDialog.confirm({
      message: $localize`:@@dashboard.pullConfirm:Replace the rules, columns and sort with the original's? Title, description and tags stay.`,
      confirmLabel: $localize`:@@dashboard.card.pullParent:Update from original`,
    });
    if (!confirmed) return;
    try {
      this.replace(await firstValueFrom(this.service.pullParent(dashboard.id)));
      const title = dashboard.title;
      this.toast.success($localize`:@@dashboard.pulled:Updated ${title}:title: from the original.`);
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

function readShowEmpty(): boolean {
  try {
    return localStorage.getItem(SHOW_EMPTY_KEY) === 'on';
  } catch {
    return false;
  }
}
