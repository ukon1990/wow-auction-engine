import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { FilterSection } from '../../models/ui-models';
import { SymbolIconComponent } from '../primitives/symbol-icon.component';
import type { FilterOptionChanged, FilterRangeChanged } from './filter-panel.component';

export interface FilterChip {
  readonly id: string;
  readonly label: string;
  readonly section: FilterSection;
  readonly optionId?: string;
  readonly bound?: 'min' | 'max';
}

/** One chip per selected option and per set range bound. */
export function activeFilterChips(sections: readonly FilterSection[]): FilterChip[] {
  return sections.flatMap((section): FilterChip[] => {
    if (section.type === 'range') {
      const bounds = [
        { bound: 'min' as const, value: section.selectedMin, sign: '≥' },
        { bound: 'max' as const, value: section.selectedMax, sign: '≤' },
      ];
      return bounds
        .filter(({ value }) => value != null)
        .map(({ bound, value, sign }) => ({
          id: `${section.id}:${bound}`,
          label: `${section.label} ${sign} ${value}`,
          section,
          bound,
        }));
    }
    return section.options
      .filter((option) => option.selected)
      .map((option) => ({
        id: option.id,
        label: option.label === section.label ? option.label : `${section.label}: ${option.label}`,
        section,
        optionId: option.id,
      }));
  });
}

/** The active filters as removable chips; renders nothing when no filter is set. */
@Component({
  selector: 'ee-filter-chips',
  imports: [SymbolIconComponent],
  template: `
    @if (chips().length > 0) {
      <ul class="flex flex-wrap items-center gap-2">
        @for (chip of chips(); track chip.id) {
          <li>
            <button
              type="button"
              class="inline-flex items-center gap-1 rounded-full border border-primary/40 bg-primary/10 py-1 pl-3 pr-2 text-xs phone:min-h-11 phone:text-sm text-on-surface transition hover:bg-primary/20 focus-visible:ring-2 focus-visible:ring-primary/60"
              [attr.aria-label]="removeLabel(chip.label)"
              (click)="remove(chip)"
            >
              {{ chip.label }}
              <ee-symbol-icon aria-hidden="true" class="text-sm text-outline" name="close" />
            </button>
          </li>
        }
        <li>
          <button
            type="button"
            class="rounded px-2 py-1 ee-label text-outline transition hover:text-on-surface phone:min-h-11"
            (click)="reset.emit()"
          >
            <ng-container i18n="@@filters.reset">Reset Filters</ng-container>
          </button>
        </li>
      </ul>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FilterChipsComponent {
  readonly sections = input.required<readonly FilterSection[]>();
  readonly optionToggled = output<string>();
  readonly optionSelected = output<FilterOptionChanged>();
  readonly rangeChanged = output<FilterRangeChanged>();
  readonly reset = output<void>();

  protected readonly chips = computed(() => activeFilterChips(this.sections()));

  protected removeLabel(label: string): string {
    return $localize`:@@filters.removeChip:Remove filter ${label}:label:`;
  }

  protected remove(chip: FilterChip): void {
    if (chip.bound) {
      this.rangeChanged.emit({ sectionId: chip.section.id, bound: chip.bound, value: null });
    } else if (chip.section.type === 'select') {
      this.optionSelected.emit({ sectionId: chip.section.id, optionId: null });
    } else if (chip.optionId) {
      this.optionToggled.emit(chip.optionId);
    }
  }
}
