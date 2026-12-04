import { CdkDragHandle } from '@angular/cdk/drag-drop';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { of } from 'rxjs';

import { Dashboard, Realm } from '@api/generated';
import { DropdownComponent, EE_FORMAT_LOCALE, SymbolIconComponent } from '@ui';

import { DashboardCardBodyComponent } from './dashboard-card-body.component';
import { DashboardCopyButtonComponent } from './dashboard-copy-button.component';
import { relativeTime } from '@core/utils/relative-time';
import { sourceLabel, unsupportedVersion } from './dashboard-labels';
import { dashboardsLink } from './dashboard-pages';
import { DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON, DASHBOARD_CHIP, DASHBOARD_MENU_ITEM } from './dashboard-styles';

export type DashboardCardAction =
  'togglePublic' | 'toggleHidden' | 'moveUp' | 'moveDown' | 'delete' | 'pullParent';

/** One dashboard on the dashboards page: header with the more-actions menu, copy banner and first rows. */
@Component({
  selector: 'app-dashboard-card',
  imports: [
    CdkDragHandle,
    DashboardCardBodyComponent,
    DashboardCopyButtonComponent,
    DropdownComponent,
    RouterLink,
    SymbolIconComponent,
  ],
  templateUrl: './dashboard-card.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardCardComponent {
  readonly dashboard = input.required<Dashboard>();
  readonly realm = input.required<Realm>();
  readonly signedIn = input(false);
  /** Own dashboards get edit, publish, reorder and delete in the more-actions menu. */
  readonly own = input(false);
  /** Shown with rule problems: the editor link for viewers who may change the dashboard (own, or admin). */
  readonly problemEditLink = input<readonly (string | number)[] | null>(null);
  readonly first = input(false);
  readonly last = input(false);
  readonly action = output<DashboardCardAction>();
  /** Whether the rows, once loaded, came back with no rows and no rule problems. */
  readonly empty = output<boolean>();

  private readonly service = inject(DashboardService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly chipClass = DASHBOARD_CHIP;
  protected readonly menuItemClass = DASHBOARD_MENU_ITEM;
  protected readonly menuOpen = signal(false);
  protected readonly previewRows = 5;
  protected readonly total = signal<number | null>(null);
  protected readonly totalText = computed(() =>
    new Intl.NumberFormat(this.formatLocale()).format(this.total() ?? 0),
  );
  protected readonly isDefault = computed(() => this.dashboard().kind === 'default');
  protected readonly headingId = computed(() => `dashboard-${this.dashboard().id}-title`);
  protected readonly source = computed(() => sourceLabel(this.dashboard().definition.source));
  protected readonly link = computed(() => dashboardsLink(this.realm(), this.dashboard().id));
  protected readonly editLink = computed(() =>
    dashboardsLink(this.realm(), this.dashboard().id, 'edit'),
  );
  protected readonly unsupportedVersion = computed(() =>
    unsupportedVersion(this.dashboard(), this.realm()),
  );
  private readonly parent = rxResource({
    params: () => (this.own() && this.dashboard().parentChanged ? this.dashboard().parentId : null),
    stream: ({ params }) => (params ? this.service.get(params) : of(null)),
  });
  protected readonly parentTitle = computed(() =>
    this.parent.hasValue() ? (this.parent.value()?.title ?? '') : '',
  );
  protected readonly parentChangedAgo = computed(() => {
    const parent = this.parent.hasValue() ? this.parent.value() : null;
    return parent ? relativeTime(parent.updatedAt, Date.now(), this.formatLocale()) : '';
  });

  protected menuLabel(): string {
    const title = this.dashboard().title;
    return $localize`:@@dashboard.card.moreActions:More actions for ${title}:title:`;
  }

  protected dragLabel(): string {
    const title = this.dashboard().title;
    return $localize`:@@dashboard.card.reorder:Reorder ${title}:title:`;
  }

  /** Focuses the more-actions button first, so a confirm dialog opened by the action returns focus there. */
  protected run(action: DashboardCardAction): void {
    this.menuOpen.set(false);
    this.host.nativeElement.querySelector<HTMLElement>('ee-dropdown > button')?.focus();
    this.action.emit(action);
  }
}
