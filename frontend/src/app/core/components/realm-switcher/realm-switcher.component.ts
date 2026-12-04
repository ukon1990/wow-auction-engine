import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { CdkMenu, CdkMenuItem, CdkMenuItemRadio, CdkMenuTrigger } from '@angular/cdk/menu';
import { RouterLink } from '@angular/router';
import { SymbolIconComponent } from '@ui';

import { Realm } from '@api/generated';
import { AnalyticsService } from '@core/analytics/analytics.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { realmDisplayName, realmHeaderLabel } from '@core/utils/forever-realm';

/**
 * Switches between recently used realms. `menu`: the header realm name as a menu button; `toggle`: a collapsed
 * drawer row that expands to the same list.
 */
@Component({
  selector: 'app-realm-switcher',
  imports: [
    CdkMenu,
    CdkMenuItem,
    CdkMenuItemRadio,
    CdkMenuTrigger,
    NgTemplateOutlet,
    RouterLink,
    SymbolIconComponent,
  ],
  template: `
    <ng-template #row let-realm>
      <span class="min-w-0 flex-1 truncate">{{ name(realm) }}</span>
      <span class="ee-data text-outline">{{ realm.region.toUpperCase() }}</span>
      <ee-symbol-icon
        class="text-[18px] text-primary"
        [class.invisible]="!selection.isSelected(realm)"
        name="check"
      />
    </ng-template>
    <ng-template #chooseAnother>
      <ng-container i18n="@@realmSwitcher.chooseAnother">Choose another realm…</ng-container>
    </ng-template>
    @if (variant() === 'menu') {
      <button
        type="button"
        class="inline-flex min-w-0 items-center gap-0.5 rounded-sm text-sm font-semibold leading-5 text-primary hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container phone:min-h-11 phone:text-base sm:text-xs sm:leading-4"
        [cdkMenuTriggerFor]="menu"
      >
        <span class="sr-only" i18n="@@topNav.changeRealmCurrent">Change realm, current realm:</span>
        <span class="truncate">{{ currentName() }}</span>
        <ee-symbol-icon class="text-[16px]" name="expand_more" />
      </button>
      <ng-template #menu>
        <div
          cdkMenu
          class="mt-1 w-72 rounded-arcane border border-white/10 bg-surface-container-high p-1.5 shadow-[0_18px_50px_rgba(0,0,0,0.55)] phone:w-[min(24rem,calc(100vw-1.5rem))]"
        >
          @if (freshness()) {
            <p
              class="mb-1 rounded-md bg-surface-container-lowest px-2.5 py-2 text-xs leading-5 text-on-surface-variant sm:hidden"
            >
              {{ freshness() }}
            </p>
          }
          @for (realm of selection.recent(); track realm.region + ':' + realm.slug) {
            <button
              type="button"
              cdkMenuItemRadio
              [cdkMenuItemChecked]="selection.isSelected(realm)"
              class="flex min-h-11 w-full items-center gap-2.5 rounded-md px-2.5 py-2 text-left text-sm text-on-surface hover:bg-white/5 focus:bg-white/5 focus:outline-none aria-checked:bg-surface-container-highest aria-checked:font-semibold"
              (cdkMenuItemTriggered)="switchTo(realm)"
            >
              <ng-container *ngTemplateOutlet="row; context: { $implicit: realm }" />
            </button>
          }
          <div class="my-1 border-t border-white/10" role="separator"></div>
          <a
            cdkMenuItem
            routerLink="/realms"
            class="flex min-h-11 w-full items-center rounded-md px-2.5 py-2 text-sm text-primary hover:bg-white/5 focus:bg-white/5 focus:outline-none"
            ><ng-container *ngTemplateOutlet="chooseAnother"
          /></a>
        </div>
      </ng-template>
    } @else {
      <div class="border-b border-white/10">
        <button
          type="button"
          class="flex min-h-11 w-full items-center justify-between gap-3 px-4 py-3 text-left text-sm text-on-surface transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-primary-container"
          [attr.aria-controls]="expanded() ? 'app-drawer-recent-realms' : null"
          [attr.aria-expanded]="expanded()"
          (click)="expanded.set(!expanded())"
        >
          <span class="min-w-0 truncate">
            <span class="sr-only" i18n="@@topNav.changeRealmCurrent"
              >Change realm, current realm:</span
            >
            {{ currentName() }}
          </span>
          <ee-symbol-icon
            class="shrink-0 text-[20px] text-primary transition-transform"
            [class.rotate-180]="expanded()"
            name="expand_more"
          />
        </button>
        @if (expanded()) {
          <ul id="app-drawer-recent-realms" class="pb-2">
            @for (realm of selection.recent(); track realm.region + ':' + realm.slug) {
              <li>
                <button
                  type="button"
                  class="flex min-h-11 w-full items-center gap-2.5 px-6 py-2 text-left text-sm text-on-surface hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-primary-container"
                  [attr.aria-current]="selection.isSelected(realm) ? 'true' : null"
                  (click)="switchTo(realm)"
                >
                  <ng-container *ngTemplateOutlet="row; context: { $implicit: realm }" />
                </button>
              </li>
            }
            <li>
              <a
                routerLink="/realms"
                class="flex min-h-11 items-center px-6 py-2 text-sm text-primary hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-primary-container"
                (click)="close()"
                ><ng-container *ngTemplateOutlet="chooseAnother"
              /></a>
            </li>
          </ul>
        }
      </div>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RealmSwitcherComponent {
  protected readonly selection = inject(RealmSelectionService);
  private readonly analytics = inject(AnalyticsService);

  readonly variant = input<'menu' | 'toggle'>('menu');
  /** How old the realm's data is; shown at the top of the menu on phones, where the header has only a badge. */
  readonly freshness = input('');
  /** Whether the drawer holding the `toggle` variant is open; closing it collapses the list. */
  readonly drawerOpen = input(true);
  /** After a realm or "Choose another realm" was picked, so a drawer can close. */
  readonly switched = output<void>();

  protected readonly expanded = signal(false);
  protected readonly currentName = computed(() => {
    const realm = this.selection.selected();
    return realm ? realmHeaderLabel(realm) : '';
  });
  protected readonly name = realmDisplayName;

  constructor() {
    effect(() => {
      if (!this.drawerOpen()) this.expanded.set(false);
    });
  }

  protected switchTo(realm: Realm): void {
    if (!this.selection.isSelected(realm)) {
      this.analytics.track('realm_selected');
      void this.selection.switchTo(realm);
    }
    this.close();
  }

  protected close(): void {
    this.expanded.set(false);
    this.switched.emit();
  }
}
