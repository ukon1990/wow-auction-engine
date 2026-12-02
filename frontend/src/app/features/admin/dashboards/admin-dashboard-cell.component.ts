import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

import { Dashboard } from '@api/generated';
import { gameVersionLabel } from '@features/dashboards/dashboard-labels';
import { DASHBOARD_BUTTON, DASHBOARD_CHIP } from '@features/dashboards/dashboard-styles';
import { IconButtonComponent, SymbolIconComponent } from '@ui';

import { AdminDashboardRowCountComponent } from './admin-dashboard-row-count.component';
import type { AdminDashboardColumnMeta } from './admin-dashboards.columns';

/** Every custom cell of the admin default-dashboard table, chosen by column id. */
@Component({
  selector: 'app-admin-dashboard-cell',
  imports: [AdminDashboardRowCountComponent, IconButtonComponent, RouterLink, SymbolIconComponent],
  template: `
    @switch (columnId) {
      @case ('order') {
        <div class="flex items-center gap-1">
          <ee-icon-button
            [id]="'admin-dashboard-' + dashboard().id + '-up'"
            icon="arrow_upward"
            [label]="moveUpLabel()"
            [disabled]="index() === 0"
            (pressed)="meta.move(dashboard(), -1)"
          />
          <ee-icon-button
            [id]="'admin-dashboard-' + dashboard().id + '-down'"
            icon="arrow_downward"
            [label]="moveDownLabel()"
            [disabled]="index() === count() - 1"
            (pressed)="meta.move(dashboard(), 1)"
          />
        </div>
      }
      @case ('title') {
        <div class="flex min-w-0 flex-col">
          <span class="font-semibold text-on-surface">{{ dashboard().title }}</span>
          @if (dashboard().description) {
            <span class="text-xs text-outline">{{ dashboard().description }}</span>
          }
        </div>
      }
      @case ('worksOn') {
        <ul class="flex flex-wrap gap-1">
          @for (version of dashboard().gameVersions; track version) {
            <li [class]="chipClass">{{ versionLabel(version) }}</li>
          }
        </ul>
      }
      @case ('status') {
        @if (dashboard().isPublic) {
          <span [class]="chipClass + ' border-tertiary-container text-tertiary'">
            <ee-symbol-icon name="public" />
            <ng-container i18n="@@admin.dashboards.status.published">Published</ng-container>
          </span>
        } @else {
          <span [class]="chipClass" i18n="@@admin.dashboards.status.draft">Draft</span>
        }
      }
      @case ('rows') {
        @if (meta.realm(); as realm) {
          @defer (on viewport) {
            <app-admin-dashboard-row-count [dashboard]="dashboard()" [realm]="realm" />
          } @placeholder {
            <span class="ee-data text-outline" aria-hidden="true">…</span>
          }
        } @else {
          <span class="ee-data text-outline" aria-hidden="true">—</span>
        }
      }
      @case ('actions') {
        <div class="flex flex-wrap items-center justify-end gap-2">
          <a
            [class]="buttonClass"
            [routerLink]="['/admin/dashboards', dashboard().id, 'edit']"
            [attr.aria-label]="editLabel()"
          >
            <ee-symbol-icon name="edit" />
            <ng-container i18n="@@dashboard.card.edit">Edit</ng-container>
          </a>
          <button
            type="button"
            [class]="buttonClass + ' min-w-32'"
            [attr.aria-label]="publishLabel()"
            [disabled]="meta.publishing().has(dashboard().id)"
            (click)="meta.togglePublished(dashboard())"
          >
            @if (dashboard().isPublic) {
              <ng-container i18n="@@admin.dashboards.unpublish">Unpublish</ng-container>
            } @else {
              <ng-container i18n="@@admin.dashboards.publish">Publish</ng-container>
            }
          </button>
          <ee-icon-button
            icon="delete"
            [label]="deleteLabel()"
            (pressed)="meta.remove(dashboard())"
          />
        </div>
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminDashboardCellComponent {
  private readonly context = injectFlexRenderContext<CellContext<Dashboard, unknown>>();
  protected readonly columnId = this.context.column.id;
  protected readonly meta = this.context.column.columnDef.meta as AdminDashboardColumnMeta;
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly chipClass = DASHBOARD_CHIP;
  protected readonly versionLabel = gameVersionLabel;

  /** Plain methods, not `computed`: the flex-render context is replaced when the row data changes. */
  protected dashboard(): Dashboard {
    return this.context.row.original;
  }

  protected index(): number {
    return this.context.row.index;
  }

  protected count(): number {
    return this.context.table.getRowModel().rows.length;
  }

  protected moveUpLabel(): string {
    const name = this.dashboard().title;
    return $localize`:@@dashboard.columns.moveUp:Move ${name}:name: up`;
  }

  protected moveDownLabel(): string {
    const name = this.dashboard().title;
    return $localize`:@@dashboard.columns.moveDown:Move ${name}:name: down`;
  }

  protected editLabel(): string {
    const title = this.dashboard().title;
    return $localize`:@@admin.dashboards.editNamed:Edit ${title}:title:`;
  }

  protected publishLabel(): string {
    const title = this.dashboard().title;
    return this.dashboard().isPublic
      ? $localize`:@@admin.dashboards.unpublishNamed:Unpublish ${title}:title:`
      : $localize`:@@admin.dashboards.publishNamed:Publish ${title}:title:`;
  }

  protected deleteLabel(): string {
    const title = this.dashboard().title;
    return $localize`:@@admin.dashboards.delete:Delete ${title}:title:`;
  }
}
