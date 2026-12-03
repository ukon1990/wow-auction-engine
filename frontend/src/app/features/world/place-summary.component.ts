import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import type { WorldPlace } from '@api/generated';
import { formatCoordinates, PLACE_KIND_COLORS } from '@shared/map-picture/map.helpers';
import { CopperToCurrencyPipe, CurrencyAmountComponent, formatCopperCurrency } from '@ui';
import { WORLD_ROLE_LABELS } from './world.helpers';

/**
 * One place at a glance, for the World place list and the map's pin tooltips: portrait (or the kind's dot), name,
 * worth with its AH/Vendor/Coin split and mix bar, and a quiet line of role, kills, items and coordinates.
 * Phrasing content only, so it fits inside a button; give `link` only outside one.
 */
@Component({
  selector: 'app-place-summary',
  imports: [CopperToCurrencyPipe, CurrencyAmountComponent, DecimalPipe, RouterLink],
  host: { class: 'grid grid-cols-[auto_minmax(0,1fr)_auto] items-center gap-x-3 gap-y-0.5' },
  template: `
    @let place = this.place();
    <span class="row-span-2 flex size-9 items-center justify-center">
      @if (place.portraitUrl) {
        <span class="shrink-0 rounded-full p-0.5" [class]="kindColors[place.role]">
          <img
            class="block size-8 rounded-full bg-surface-container object-cover"
            [src]="place.portraitUrl"
            alt=""
            loading="lazy"
          />
        </span>
      } @else {
        <span
          class="size-2.5 shrink-0 rounded-full"
          [class]="kindColors[place.role]"
          aria-hidden="true"
        ></span>
      }
    </span>
    @if (link(); as link) {
      <a class="truncate font-semibold text-on-surface underline" [routerLink]="link">{{
        name()
      }}</a>
    } @else {
      <span class="truncate font-semibold text-on-surface">{{ name() }}</span>
    }
    <span class="row-span-2 flex max-w-40 flex-col items-end gap-1 text-right">
      @if (place.worth; as worth) {
        <ee-currency-amount [amount]="worth.total | copperToCurrency" [emphasis]="true" />
        <span class="flex flex-wrap justify-end gap-1 text-[0.7rem]">
          @if (worth.auction) {
            <span class="rounded-full border border-tertiary/50 px-1.5 text-tertiary"
              ><ng-container i18n="@@world.worthAuction">AH</ng-container>
              {{ copper(worth.auction) }}</span
            >
          }
          @if (worth.vendor) {
            <span class="rounded-full border border-primary/45 px-1.5 text-primary"
              ><ng-container i18n="@@world.worthVendor">Vendor</ng-container>
              {{ copper(worth.vendor) }}</span
            >
          }
          @if (worth.coin) {
            <span class="rounded-full border border-white/15 px-1.5 text-on-surface-variant"
              ><ng-container i18n="@@world.worthCoin">Coin</ng-container>
              {{ copper(worth.coin) }}</span
            >
          }
        </span>
      } @else if (place.role === 'vendor') {
        <!-- prettier-ignore -->
        <span class="text-xs text-on-surface-variant" i18n="@@world.sellsItems">{place.itemsSold ?? 0, plural, =1 {Sells 1 item} other {Sells {{ place.itemsSold ?? 0 | number }} items} }</span>
      }
    </span>
    <span class="min-w-0 text-xs text-on-surface-variant">
      {{ roleLabels[place.role] }} ·
      @if (place.role === 'trainer') {
        <ng-container i18n="@@world.trains">trains players</ng-container> ·
      } @else if (place.role !== 'vendor') {
        @if (place.role === 'mob') {
          <!-- prettier-ignore -->
          <ng-container i18n="@@itemSources.kills">{place.kills ?? 0, plural, =1 {1 kill} other {{{ place.kills ?? 0 | number }} kills} }</ng-container>
        } @else {
          <!-- prettier-ignore -->
          <ng-container i18n="@@itemSources.loots">{place.kills ?? 0, plural, =1 {1 loot} other {{{ place.kills ?? 0 | number }} loots} }</ng-container>
        }
        ·
        <!-- prettier-ignore -->
        <ng-container i18n="@@world.items">{place.itemsDropped ?? 0, plural, =1 {1 item} other {{{ place.itemsDropped ?? 0 | number }} items} }</ng-container>
        ·
      }
      <span class="ee-data text-outline">{{ coordinates(place.x, place.y) }}</span>
    </span>
    @if (place.worth; as worth) {
      @if (worth.total) {
        <span
          class="col-span-2 col-start-2 flex h-1 overflow-hidden rounded-sm bg-surface-container-highest"
          aria-hidden="true"
        >
          <span class="bg-tertiary" [style.width.%]="(100 * worth.auction) / worth.total"></span>
          <span class="bg-primary" [style.width.%]="(100 * worth.vendor) / worth.total"></span>
          <span class="bg-outline" [style.width.%]="(100 * worth.coin) / worth.total"></span>
        </span>
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlaceSummaryComponent {
  readonly place = input.required<WorldPlace>();
  readonly name = input.required<string>();
  /** The place's page; the name links there (outside a button only). */
  readonly link = input<readonly (string | number)[]>();

  protected readonly roleLabels = WORLD_ROLE_LABELS;
  protected readonly kindColors = PLACE_KIND_COLORS;
  protected readonly coordinates = formatCoordinates;
  protected readonly copper = formatCopperCurrency;
}
