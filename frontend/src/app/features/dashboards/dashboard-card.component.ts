import { CdkDragHandle } from '@angular/cdk/drag-drop';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { of } from 'rxjs';

import { Dashboard, Realm } from '@api/generated';
import { gameVersionOf } from '@core/utils/forever-realm';
import { DropdownComponent, EE_FORMAT_LOCALE, SymbolIconComponent } from '@ui';

import { DashboardCardBodyComponent } from './dashboard-card-body.component';
import { gameVersionLabel, relativeTime, sourceLabel } from './dashboard-labels';
import { dashboardsLink } from './dashboard-pages';
import { DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON, DASHBOARD_CHIP, DASHBOARD_MENU_ITEM } from './dashboard-styles';

export type DashboardCardAction =
  'copy' | 'togglePublic' | 'toggleHidden' | 'moveUp' | 'moveDown' | 'delete' | 'pullParent';

/** One dashboard on the dashboards page: header, copy banner, first rows and actions. */
@Component({
  selector: 'app-dashboard-card',
  imports: [
    CdkDragHandle,
    DashboardCardBodyComponent,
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
  /** Own dashboards get edit, reorder and the more-actions menu; others get Copy. */
  readonly own = input(false);
  readonly first = input(false);
  readonly last = input(false);
  readonly action = output<DashboardCardAction>();

  private readonly service = inject(DashboardService);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  protected readonly returnTo = inject(Router).url;
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly chipClass = DASHBOARD_CHIP;
  protected readonly menuItemClass = DASHBOARD_MENU_ITEM;
  protected readonly menuOpen = signal(false);
  protected readonly total = signal<number | null>(null);
  protected readonly headingId = computed(() => `dashboard-${this.dashboard().id}-title`);
  protected readonly source = computed(() => sourceLabel(this.dashboard().definition.source));
  protected readonly link = computed(() => dashboardsLink(this.realm(), this.dashboard().id));
  protected readonly editLink = computed(() =>
    dashboardsLink(this.realm(), this.dashboard().id, 'edit'),
  );
  /** The realm's game version when the dashboard uses a field it lacks (crafting on MoP Classic). */
  protected readonly unsupportedVersion = computed(() => {
    const version = gameVersionOf(this.realm());
    return this.dashboard().gameVersions.includes(version) ? null : gameVersionLabel(version);
  });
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

  protected run(action: DashboardCardAction): void {
    this.menuOpen.set(false);
    this.action.emit(action);
  }
}
