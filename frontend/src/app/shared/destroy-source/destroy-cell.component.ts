import { PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import type { ColumnDef } from '@tanstack/angular-table';
import { flexRenderComponent, injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

import { LocaleService } from '@core/services/locale.service';
import {
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  type DestroyFields,
  formatCopperCurrency,
} from '@ui';

import {
  DestroyActionComponent,
  destroyActionVerb,
  DestroySourceComponent,
  MIN_DESTROY_CASTS,
} from './destroy-source.component';

/** Destroy value, margin, or in cards both on one line ("Mill → 27s 10c (+27%)"), of an auctions or crafting row. */
@Component({
  selector: 'app-destroy-cell',
  imports: [
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DestroyActionComponent,
    DestroySourceComponent,
    PercentPipe,
  ],
  template: `
    @let row = ctx.row.original;
    @if (row.destroyValue != null && row.destroyAction) {
      @switch (ctx.column.id) {
        @case ('destroyValue') {
          <span class="inline-flex flex-wrap items-center justify-end gap-x-1.5 gap-y-0.5">
            <app-destroy-action [action]="row.destroyAction" />
            <ee-currency-amount compact [amount]="row.destroyValue | copperToCurrency" />
            @if (row.destroySource) {
              <app-destroy-source [source]="row.destroySource" />
            }
          </span>
        }
        @case ('destroyMargin') {
          @if (row.destroyMargin != null) {
            <span
              class="ee-data inline-flex flex-wrap items-center justify-end gap-x-1"
              [class]="tone(row.destroyMargin)"
              [title]="valueTitle(row)"
            >
              <span class="inline-flex items-center"
                >{{ row.destroyMargin > 0 ? '+' : ''
                }}<ee-currency-amount
                  compact
                  class="[&>span]:text-inherit"
                  [amount]="row.destroyMargin | copperToCurrency"
              /></span>
              @if (row.destroyMarginPercent != null) {
                <span
                  >·
                  {{
                    row.destroyMarginPercent / 100 | percent: '1.0-0' : locale.formatLocale()
                  }}</span
                >
              }
            </span>
          } @else {
            <span class="text-outline">—</span>
          }
        }
        @default {
          <span class="ee-data inline-flex flex-wrap items-center gap-x-1 text-on-surface">
            {{ verb(row) }} <span aria-hidden="true">→</span>
            <ee-currency-amount compact [amount]="row.destroyValue | copperToCurrency" />
            @if (row.destroyMarginPercent != null) {
              @let percent = rounded(row.destroyMarginPercent);
              <span [class]="tone(percent)"
                >({{ percent > 0 ? '+' : ''
                }}{{ percent / 100 | percent: '1.0-0' : locale.formatLocale() }})</span
              >
            }
          </span>
        }
      }
    } @else if (
      row.destroyCasts != null && row.destroyCasts < minCasts && ctx.column.id !== 'destroyMargin'
    ) {
      <span
        class="text-xs text-outline"
        [title]="fewCastsTitle(row.destroyCasts)"
        i18n="@@destroy.casts"
        >{row.destroyCasts, plural, =1 {1 cast} other {{{ row.destroyCasts }} casts}}</span
      >
    } @else {
      <span class="text-outline">—</span>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DestroyCellComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<DestroyFields, unknown>>();
  protected readonly locale = inject(LocaleService);
  protected readonly minCasts = MIN_DESTROY_CASTS;

  protected tone(value: number): string {
    return value < 0 ? 'text-error' : value > 0 ? 'text-green-300' : 'text-on-surface';
  }

  /** Whole percent as shown, so sign and tone match it; never -0. */
  protected rounded(percent: number): number {
    return Math.round(percent) || 0;
  }

  protected verb(row: DestroyFields): string {
    return row.destroyAction ? destroyActionVerb(row.destroyAction) : '';
  }

  /** The value, for when the value column does not fit. */
  protected valueTitle(row: DestroyFields): string {
    return $localize`:@@destroy.valueTitle:${this.verb(row)}:action:: ${formatCopperCurrency(row.destroyValue)}:value:`;
  }

  protected fewCastsTitle(casts: number): string {
    return $localize`:@@destroy.fewCasts:Not enough casts for a value (${casts}:casts: of ${MIN_DESTROY_CASTS}:min:)`;
  }
}

/**
 * "Destroy value" and the sortable [marginLabel] column ("Destroy margin" or "Destroy profit"); in [cardView] one
 * "Destroy" line instead.
 */
export function destroyColumns<Row extends DestroyFields>(
  cardView: boolean,
  marginLabel: string,
  cardPriority: number,
): ColumnDef<Row, unknown>[] {
  const valueLabel = $localize`:@@destroy.column.value:Destroy value`;
  const column = (id: string, header: string, gridTrack: string, enableSorting: boolean) => ({
    id,
    accessorFn: (row: Row) => row[id as keyof DestroyFields],
    header,
    enableSorting,
    meta: { align: 'right', gridTrack, cardRole: 'metric', cardLabel: header, cardPriority },
    cell: () => flexRenderComponent(DestroyCellComponent),
  });
  if (cardView) {
    return [column('destroy', $localize`:@@destroy.column.card:Destroy`, 'auto', false)];
  }
  return [
    column('destroyValue', valueLabel, '10.5rem', false),
    column('destroyMargin', marginLabel, '9rem', true),
  ];
}
