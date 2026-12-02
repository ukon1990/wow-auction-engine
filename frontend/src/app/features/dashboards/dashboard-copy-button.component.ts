import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';
import { SymbolIconComponent } from '@ui';

import { dashboardsLink } from './dashboard-pages';
import { DashboardService, httpStatus } from './dashboard.service';
import { DASHBOARD_BUTTON, DASHBOARD_MENU_ITEM } from './dashboard-styles';

/** "Copy to my dashboards" (opens the copy in the editor), or "Sign in to copy" for anonymous visitors. */
@Component({
  selector: 'app-dashboard-copy-button',
  imports: [RouterLink, SymbolIconComponent],
  template: `
    @if (signedIn()) {
      <button
        type="button"
        [attr.role]="menuItem() ? 'menuitem' : null"
        [class]="buttonClass()"
        [disabled]="copying()"
        (click)="copy()"
      >
        <ee-symbol-icon name="content_copy" />
        <ng-container i18n="@@dashboard.copy">Copy to my dashboards</ng-container>
      </button>
    } @else {
      <a
        [attr.role]="menuItem() ? 'menuitem' : null"
        [class]="buttonClass()"
        routerLink="/login"
        [queryParams]="{ returnTo: returnTo }"
      >
        <ee-symbol-icon name="content_copy" />
        <ng-container i18n="@@dashboard.signInToCopy">Sign in to copy</ng-container>
      </a>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardCopyButtonComponent {
  readonly dashboardId = input.required<number>();
  readonly signedIn = input(false);
  /** Renders as an item of a more-actions menu. */
  readonly menuItem = input(false);

  private readonly service = inject(DashboardService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly realm = inject(RealmSelectionService).selected;
  protected readonly buttonClass = computed(() =>
    this.menuItem() ? DASHBOARD_MENU_ITEM : DASHBOARD_BUTTON,
  );
  protected readonly returnTo = this.router.url;
  protected readonly copying = signal(false);

  protected async copy(): Promise<void> {
    this.copying.set(true);
    try {
      const copy = await firstValueFrom(this.service.copy(this.dashboardId()));
      const title = copy.title;
      this.toast.success($localize`:@@dashboard.copied:Copied ${title}:title: to your dashboards.`);
      await this.router.navigate(dashboardsLink(this.realm(), copy.id, 'edit'));
    } catch (error: unknown) {
      this.toast.error(
        httpStatus(error) === 409
          ? $localize`:@@dashboard.copyLimit:You already have 50 dashboards. Delete one to copy another.`
          : $localize`:@@dashboard.copyFailed:The dashboard could not be copied.`,
      );
    } finally {
      this.copying.set(false);
    }
  }
}
