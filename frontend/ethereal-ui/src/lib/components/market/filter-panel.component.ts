import { booleanAttribute, ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { FilterOption, FilterSection } from '../../models/ui-models';
import { QualityBadgeComponent } from '../primitives/quality-badge.component';
import { SymbolIconComponent } from '../primitives/symbol-icon.component';

export type FilterRangeChanged = {
  sectionId: string;
  bound: 'min' | 'max';
  value: number | null;
};
export type FilterOptionChanged = {
  sectionId: string;
  optionId: string | null;
};

@Component({
  selector: 'ee-filter-panel',
  imports: [QualityBadgeComponent, SymbolIconComponent],
  template: `
    <aside [class]="panelClass()" aria-label="Market filters" i18n-aria-label="@@filters.aria">
      @if (!bare()) {
        <div
          class="flex items-center justify-between gap-2 border-b border-white/10 bg-surface-container-high px-inner-padding py-3"
        >
          <h2 class="ee-section-heading flex items-center gap-2 text-primary">
            <ee-symbol-icon class="text-lg" name="filter_alt" />
            <ng-container i18n="@@filters.titleShort">Filters</ng-container>
          </h2>
          <button
            type="button"
            class="inline-flex h-11 w-11 items-center justify-center rounded text-outline transition hover:bg-white/5 hover:text-on-surface focus-visible:ring-2 focus-visible:ring-primary/60"
            aria-label="Close filters"
            i18n-aria-label="@@filters.close"
            (click)="closed.emit()"
          >
            <ee-symbol-icon aria-hidden="true" name="close" />
          </button>
        </div>
      }
      <div class="min-h-0 flex-1 flex flex-col gap-5 overflow-y-auto p-inner-padding">
        @for (section of sections(); track section.id) {
          <section [class]="section.type === 'range' ? 'flex items-center gap-2' : ''">
            @if (!bare() || section.type === 'range') {
              <h3 [class]="sectionLabelClass(section)">{{ section.label }}</h3>
            }
            @if (section.type === 'range') {
              <div class="grid w-40 shrink-0 grid-cols-2 gap-2 phone:w-52">
                <input
                  type="number"
                  class="min-w-0 rounded border border-white/10 bg-surface px-2 py-1.5 text-sm text-on-surface phone:h-12"
                  placeholder="Min"
                  i18n-placeholder="@@filters.min"
                  [value]="section.selectedMin ?? ''"
                  [attr.min]="section.min ?? null"
                  [attr.max]="section.max ?? null"
                  (change)="
                    rangeChanged.emit({
                      sectionId: section.id,
                      bound: 'min',
                      value: rangeValue($event),
                    })
                  "
                />
                <input
                  type="number"
                  class="min-w-0 rounded border border-white/10 bg-surface px-2 py-1.5 text-sm text-on-surface phone:h-12"
                  placeholder="Max"
                  i18n-placeholder="@@filters.max"
                  [value]="section.selectedMax ?? ''"
                  [attr.min]="section.min ?? null"
                  [attr.max]="section.max ?? null"
                  (change)="
                    rangeChanged.emit({
                      sectionId: section.id,
                      bound: 'max',
                      value: rangeValue($event),
                    })
                  "
                />
              </div>
            } @else {
              @if (section.type === 'select') {
                <select
                  class="w-full rounded-lg border border-white/10 bg-surface-container-highest px-3 py-2 phone:h-12 font-inter text-sm text-on-surface transition focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary"
                  [attr.aria-label]="section.label"
                  [value]="selectedOptionId(section)"
                  (change)="
                    optionSelected.emit({ sectionId: section.id, optionId: selectedValue($event) })
                  "
                >
                  <option value="" i18n="@@filters.allOption">All {{ section.label }}</option>
                  @for (option of section.options; track option.id) {
                    <option [value]="option.id">{{ option.label }}</option>
                  }
                </select>
              } @else {
                <div class="flex flex-col gap-2">
                  @for (option of section.options; track option.id) {
                    <label class="flex cursor-pointer items-center gap-3 phone:min-h-11">
                      <input
                        type="checkbox"
                        class="h-4 w-4 rounded border-white/20 bg-surface text-primary accent-primary phone:h-5 phone:w-5"
                        [checked]="option.selected"
                        (change)="optionToggled.emit(option.id)"
                      />
                      @if (option.quality) {
                        <ee-quality-badge [quality]="option.quality" />
                      } @else {
                        <span class="text-sm text-outline transition hover:text-on-surface">{{
                          option.label
                        }}</span>
                      }
                    </label>
                  }
                </div>
              }
            }
          </section>
        }
      </div>
      @if (!bare()) {
        <div
          class="mt-auto flex gap-2 border-t border-white/10 bg-surface-container-low p-inner-padding"
        >
          <button
            type="button"
            class="rounded border border-white/10 bg-surface py-2 ee-label text-outline transition hover:bg-surface-container-high hover:text-on-surface"
            [class.w-full]="!applyLabel()"
            [class.h-12]="!!applyLabel()"
            [class.shrink-0]="!!applyLabel()"
            [class.px-4]="!!applyLabel()"
            (click)="reset.emit()"
          >
            <ng-container i18n="@@filters.reset">Reset Filters</ng-container>
          </button>
          @if (applyLabel()) {
            <button
              type="button"
              class="h-12 min-w-0 flex-1 rounded bg-primary px-4 font-inter text-[15px] font-semibold text-on-primary transition hover:brightness-110 focus-visible:ring-2 focus-visible:ring-primary/60"
              (click)="closed.emit()"
            >
              {{ applyLabel() }}
            </button>
          }
        </div>
      }
    </aside>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FilterPanelComponent {
  readonly sections = input.required<readonly FilterSection[]>();
  /** A primary button beside reset that closes the panel ("Show 1,284 items"); none when empty. */
  readonly applyLabel = input('');
  readonly panelClass = input('ee-glass flex w-72 shrink-0 flex-col overflow-hidden rounded-lg');
  /** Only the filter controls: no heading, close button or reset footer (for dropdowns). */
  readonly bare = input(false, { transform: booleanAttribute });
  readonly optionToggled = output<string>();
  readonly optionSelected = output<FilterOptionChanged>();
  readonly rangeChanged = output<FilterRangeChanged>();
  readonly reset = output<void>();
  readonly closed = output<void>();

  protected sectionLabelClass(section: FilterSection): string {
    return section.type === 'range'
      ? 'min-w-0 flex-1 ee-label text-on-surface-variant'
      : 'mb-3 ee-label text-on-surface-variant';
  }

  protected selectedOptionId(section: FilterSection): string {
    return section.options.find((option: FilterOption) => option.selected)?.id ?? '';
  }

  protected selectedValue(event: Event): string | null {
    const value = (event.target as HTMLSelectElement).value;
    return value === '' ? null : value;
  }

  protected rangeValue(event: Event): number | null {
    const value = (event.target as HTMLInputElement).value;
    return value === '' ? null : Number(value);
  }
}
