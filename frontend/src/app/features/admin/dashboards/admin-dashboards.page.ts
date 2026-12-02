import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { AdminDashboardApiService, Dashboard } from '@api/generated';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';
import { moveItem } from '@features/dashboards/dashboard-editor.state';
import { realmLabel } from '@features/dashboards/dashboard-labels';
import { focusMainAfterRender } from '@features/dashboards/dashboard-pages';
import { orderQueue, toDashboardRequest } from '@features/dashboards/dashboard.service';
import { DASHBOARD_BUTTON, DASHBOARD_PRIMARY_BUTTON } from '@features/dashboards/dashboard-styles';
import { PageFrameComponent, SymbolIconComponent, TableComponent } from '@ui';

import { createAdminDashboardColumns } from './admin-dashboards.columns';

/** The default dashboards everyone sees: order, publish, edit and delete them. */
@Component({
  selector: 'app-admin-dashboards-page',
  imports: [PageFrameComponent, RouterLink, SymbolIconComponent, TableComponent],
  template: `
    <ee-page-frame
      i18n-title="@@admin.dashboards.title"
      title="Default dashboards"
      i18n-eyebrow="@@route.admin.title"
      eyebrow="Admin"
      titleId="admin-dashboards-title"
    >
      <div class="flex flex-wrap items-center justify-between gap-3">
        <p class="text-on-surface-variant" i18n="@@admin.dashboards.intro">
          Published defaults are shown to everyone, signed in or not, in this order.
        </p>
        <a [class]="primaryButtonClass" routerLink="/admin/dashboards/new">
          <ee-symbol-icon name="add" />
          <ng-container i18n="@@admin.dashboards.new">New default</ng-container>
        </a>
      </div>
      @if (dashboards.error()) {
        <div
          class="flex flex-wrap items-center gap-3 rounded-lg border border-error/40 p-4 text-sm"
          role="alert"
        >
          <span i18n="@@admin.dashboards.loadFailed"
            >The default dashboards could not be loaded.</span
          >
          <button
            type="button"
            [class]="buttonClass"
            (click)="dashboards.reload()"
            i18n="@@dashboard.result.retry"
          >
            Retry
          </button>
        </div>
      } @else {
        <ee-table
          [columns]="columns()"
          [data]="list()"
          [loading]="dashboards.isLoading()"
          [skeletonRowCount]="6"
          [getRowId]="rowId"
          i18n-emptyMessage="@@admin.dashboards.empty"
          emptyMessage="There are no default dashboards yet. Create one with New default."
          i18n-sectionAriaLabel="@@admin.dashboards.title"
          sectionAriaLabel="Default dashboards"
        />
      }
    </ee-page-frame>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminDashboardsPage {
  private readonly api = inject(AdminDashboardApiService);
  private readonly toast = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly realm = inject(RealmSelectionService).selected;

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly primaryButtonClass = DASHBOARD_PRIMARY_BUTTON;
  protected readonly dashboards = rxResource({ stream: () => this.api.listAdminDashboards() });
  protected readonly list = computed(() =>
    this.dashboards.hasValue() ? this.dashboards.value() : [],
  );
  protected readonly columns = computed(() =>
    createAdminDashboardColumns(
      {
        realm: this.realm,
        move: (dashboard, offset) => this.move(dashboard, offset),
        togglePublished: (dashboard) => void this.togglePublished(dashboard),
        publishing: this.publishing,
        remove: (dashboard) => void this.remove(dashboard),
      },
      realmLabel(this.realm()),
    ),
  );
  private readonly publishing = signal<ReadonlySet<number>>(new Set());
  protected readonly rowId = (dashboard: Dashboard): string => String(dashboard.id);
  /** Saves reorders one after another, so a later order never lands before an earlier one. */
  private readonly saveOrder = orderQueue(
    (ids) => this.api.orderAdminDashboards({ ids }),
    () => {
      // Reload rather than roll back to a snapshot that may undo moves or publishes saved meanwhile.
      this.dashboards.reload();
      this.toast.error($localize`:@@dashboard.orderFailed:The new order could not be saved.`);
    },
  );

  constructor() {
    focusMainAfterRender();
  }

  /** Optimistic: the table moves at once and reloads from the server when the new order cannot be saved. */
  private move(dashboard: Dashboard, offset: -1 | 1): void {
    const previous = this.list();
    const from = previous.findIndex((candidate) => candidate.id === dashboard.id);
    const to = from + offset;
    if (from < 0 || to < 0 || to >= previous.length) return;
    const next = moveItem(previous, from, to);
    this.dashboards.set(next);
    const title = dashboard.title;
    const position = to + 1;
    const total = next.length;
    this.toast.success(
      $localize`:@@dashboard.moved:${title}:title: moved to position ${position}:position: of ${total}:total:`,
    );
    this.focusOrderButton(dashboard.id, offset === 1 ? to < total - 1 : to === 0);
    this.saveOrder(next.map(({ id }) => id));
  }

  private async togglePublished(dashboard: Dashboard): Promise<void> {
    if (this.publishing().has(dashboard.id)) return;
    this.publishing.update((ids) => new Set(ids).add(dashboard.id));
    try {
      const saved = await firstValueFrom(
        this.api.updateAdminDashboard(
          dashboard.id,
          toDashboardRequest(dashboard, { isPublic: !dashboard.isPublic }),
        ),
      );
      this.dashboards.update((list) =>
        list?.map((candidate) => (candidate.id === saved.id ? saved : candidate)),
      );
      const title = saved.title;
      this.toast.success(
        saved.isPublic
          ? $localize`:@@admin.dashboards.published:Published ${title}:title:.`
          : $localize`:@@admin.dashboards.unpublished:Unpublished ${title}:title:.`,
      );
    } catch {
      this.toast.error($localize`:@@dashboard.saveFailed:The change could not be saved.`);
    } finally {
      this.publishing.update((ids) => {
        const next = new Set(ids);
        next.delete(dashboard.id);
        return next;
      });
    }
  }

  private async remove(dashboard: Dashboard): Promise<void> {
    const title = dashboard.title;
    const confirmed = await this.confirmDialog.confirm({
      message: $localize`:@@dashboard.deleteConfirm:Delete '${title}:title:'? This cannot be undone.`,
      confirmLabel: $localize`:@@dashboard.card.delete:Delete`,
      destructive: true,
    });
    if (!confirmed) return;
    try {
      await firstValueFrom(this.api.deleteAdminDashboard(dashboard.id));
      this.dashboards.update((list) => list?.filter((candidate) => candidate.id !== dashboard.id));
      this.toast.success($localize`:@@dashboard.deleted:Deleted ${title}:title:.`);
    } catch {
      this.toast.error($localize`:@@dashboard.deleteFailed:The dashboard could not be deleted.`);
    }
  }

  /** Keeps focus on the moved row: the pressed button, or its sibling once the row reached an end. */
  private focusOrderButton(id: number, down: boolean): void {
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(`#admin-dashboard-${id}-${down ? 'down' : 'up'} button`)
          ?.focus(),
      { injector: this.injector },
    );
  }
}
