import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  viewChild,
} from '@angular/core';

import { Realm } from '@api/generated';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { IconButtonComponent, LocaleDatePipe } from '@ui';
import { AddRealmComponent } from './add-realm.component';
import { DesktopDataStatus, DesktopInstall } from '@core/services/desktop-bridge.service';
import { HouseEntry, houseKey } from './desktop-houses';

export type HouseRow = Readonly<{ house: HouseEntry; manual: boolean }>;

/** The market files kept current for one install, the community file, and "Add a realm". */
@Component({
  selector: 'app-house-list',
  imports: [AddRealmComponent, IconButtonComponent, LocaleDatePipe, NgTemplateOutlet, RouterLink],
  template: `
    <div class="grid min-w-0 gap-3">
      <h3 class="font-semibold text-on-surface" [id]="titleId()">{{ title() }}</h3>
      <div class="overflow-x-auto">
        <table class="w-full text-left text-sm" [attr.aria-labelledby]="titleId()">
          <thead class="bg-surface-container-highest">
            <tr>
              <th class="ee-label px-3 py-2" scope="col" i18n="@@desktopApp.houses.house">House</th>
              <th class="ee-label px-3 py-2" scope="col" i18n="@@desktopApp.houses.region">
                Region
              </th>
              <th class="ee-label px-3 py-2" scope="col" i18n="@@desktopApp.houses.source">
                Source
              </th>
              <th class="ee-label px-3 py-2" scope="col" i18n="@@desktopApp.houses.updated">
                Last update
              </th>
              <th class="px-3 py-2" scope="col">
                <span class="sr-only" i18n="@@desktopApp.houses.actions">Actions</span>
              </th>
            </tr>
          </thead>
          <tbody>
            @for (row of rows(); track key(row); let index = $index) {
              <tr class="border-t border-white/5" [attr.data-row]="index">
                <td class="px-3 py-2">
                  @if (row.house.slug) {
                    <!-- Opens that realm's auctions on the website. -->
                    <a
                      class="text-primary underline-offset-2 hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container"
                      [routerLink]="['/', row.house.region, row.house.slug, 'auctions']"
                      >{{ row.house.label }}</a
                    >
                  } @else {
                    {{ row.house.label }}
                  }
                </td>
                <td class="ee-data px-3 py-2">{{ row.house.region.toUpperCase() }}</td>
                <td class="px-3 py-2">
                  @if (row.manual) {
                    <ng-container i18n="@@desktopApp.houses.added">Added</ng-container>
                  } @else {
                    <ng-container i18n="@@desktopApp.houses.fromCharacters"
                      >From your characters</ng-container
                    >
                  }
                </td>
                <td class="px-3 py-2">
                  <ng-container
                    *ngTemplateOutlet="
                      dateCell;
                      context: { $implicit: statusOf(row.house.region, row.house.auctionHouseId) }
                    "
                  />
                </td>
                <td class="px-3 py-2">
                  <ee-icon-button
                    icon="delete"
                    [label]="removeLabel(row.house)"
                    (pressed)="removeAt(index, row.house)"
                  />
                </td>
              </tr>
            }
            <tr class="border-t border-white/5">
              <td class="px-3 py-2" i18n="@@desktopApp.houses.community">Community data</td>
              <td class="ee-data px-3 py-2">—</td>
              <td class="px-3 py-2" i18n="@@desktopApp.houses.allPlayers">All players</td>
              <td class="px-3 py-2">
                <ng-container
                  *ngTemplateOutlet="dateCell; context: { $implicit: statusOf(null, null) }"
                />
              </td>
              <td class="px-3 py-2"></td>
            </tr>
          </tbody>
        </table>
      </div>
      @if (!rows().length) {
        <p class="text-sm text-on-surface-variant" i18n="@@desktopApp.houses.empty">
          No realms yet. They come from your characters after the next sync, or add one below.
        </p>
      }
      <app-add-realm
        [gameVersion]="install().gameVersion"
        [defaultRegion]="region()"
        [adding]="adding()"
        (realmChosen)="added.emit($event)"
      />
    </div>

    <ng-template #dateCell let-status>
      @if (status) {
        <span class="ee-data block">{{
          status.updatedAt ? (status.updatedAt | eeDate: 'short') : '—'
        }}</span>
        @if (status.checkedAt) {
          <span class="block text-xs text-outline" i18n="@@desktopApp.houses.checked"
            >Checked {{ status.checkedAt | eeDate: 'short' }}</span
          >
        }
      } @else {
        <span class="text-on-surface-variant" i18n="@@desktopApp.houses.waiting"
          >Not downloaded yet</span
        >
      }
    </ng-template>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HouseListComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly install = input.required<DesktopInstall>();
  readonly title = input.required<string>();
  readonly rows = input.required<readonly HouseRow[]>();
  readonly dataStatus = input<readonly DesktopDataStatus[]>([]);
  readonly region = input<string | null>(null);
  readonly adding = input<string | null>(null);
  readonly removed = output<HouseEntry>();
  readonly added = output<Realm>();

  private readonly addRealm = viewChild.required(AddRealmComponent);
  protected readonly titleId = computed(() => `houses-${this.install().id}-title`);

  /** The app's download times of a market file (`auctionHouseId` null: the community file). */
  protected statusOf(
    region: string | null,
    auctionHouseId: number | null,
  ): { updatedAt: Date | null; checkedAt: Date | null } | null {
    const status = this.dataStatus().find(
      (entry) =>
        entry.installId === this.install().id &&
        entry.auctionHouseId === auctionHouseId &&
        (auctionHouseId === null || entry.region === region),
    );
    return status
      ? { updatedAt: toDate(status.updatedAt), checkedAt: toDate(status.checkedAt) }
      : null;
  }

  protected key(row: HouseRow): string {
    return houseKey(row.house);
  }

  protected removeLabel(house: HouseEntry): string {
    const name = house.label;
    return $localize`:@@desktopApp.houses.remove:Remove ${name}:house:`;
  }

  /** No confirm: focus moves to the next row's remove button, or to "Add a realm" after the last row. */
  protected removeAt(index: number, house: HouseEntry): void {
    this.removed.emit(house);
    afterNextRender(
      () => {
        const buttons = this.host.nativeElement.querySelectorAll<HTMLButtonElement>(
          'tr[data-row] ee-icon-button button',
        );
        const next = buttons[Math.min(index, buttons.length - 1)];
        if (next) next.focus();
        else this.addRealm().focus();
      },
      { injector: this.injector },
    );
  }
}

/** The app's epoch seconds as a date. */
function toDate(value: number | null): Date | null {
  return value === null ? null : new Date(value * 1000);
}
