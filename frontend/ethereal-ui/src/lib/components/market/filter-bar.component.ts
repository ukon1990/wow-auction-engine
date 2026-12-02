import { CdkConnectedOverlay, CdkOverlayOrigin } from '@angular/cdk/overlay';
import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { FilterSection } from '../../models/ui-models';
import { SymbolIconComponent } from '../primitives/symbol-icon.component';
import {
  FilterOptionChanged,
  FilterPanelComponent,
  FilterRangeChanged,
} from './filter-panel.component';

/** Id of the one dropdown that holds every min/max filter. */
const RANGES_ID = 'ranges';

interface FilterDropdown {
  readonly id: string;
  readonly label: string;
  readonly sections: readonly FilterSection[];
  readonly activeCount: number;
}

const BUTTON =
  'inline-flex h-10 items-center gap-1.5 rounded border px-3 ee-label transition focus-visible:ring-2 focus-visible:ring-primary/60';
const BUTTON_IDLE = `${BUTTON} border-white/10 bg-surface-container-high text-on-surface hover:bg-surface-container-highest`;
const BUTTON_ACTIVE = `${BUTTON} border-primary/50 bg-primary/10 text-primary hover:bg-primary/20`;

/**
 * The filters as one row of controls: a dropdown per option list, one dropdown for all min/max filters, a
 * native select per single-choice filter and a toggle per yes/no filter.
 */
@Component({
  selector: 'ee-filter-bar',
  host: { class: 'flex flex-wrap items-center gap-2' },
  imports: [CdkConnectedOverlay, CdkOverlayOrigin, FilterPanelComponent, SymbolIconComponent],
  template: `
    @for (dropdown of dropdowns(); track dropdown.id) {
      <button
        #origin="cdkOverlayOrigin"
        cdkOverlayOrigin
        type="button"
        aria-haspopup="dialog"
        [attr.aria-expanded]="openId() === dropdown.id"
        [class]="buttonClass(dropdown.activeCount > 0)"
        (click)="openId.set(openId() === dropdown.id ? null : dropdown.id)"
      >
        {{ dropdown.label }}
        @if (dropdown.activeCount > 0) {
          <span
            class="rounded-full bg-primary px-1.5 text-[11px] font-bold leading-4 text-on-primary"
            >{{ dropdown.activeCount }}</span
          >
        }
        <ee-symbol-icon aria-hidden="true" class="text-base" name="expand_more" />
      </button>
      <ng-template
        cdkConnectedOverlay
        [cdkConnectedOverlayOrigin]="origin"
        [cdkConnectedOverlayOpen]="openId() === dropdown.id"
        [cdkConnectedOverlayOffsetY]="6"
        (detach)="openId.set(null)"
        (overlayOutsideClick)="openId.set(null)"
      >
        <ee-filter-panel
          bare
          role="dialog"
          panelClass="flex max-h-[min(26rem,70vh)] w-72 flex-col overflow-hidden rounded-lg border border-white/10 bg-surface-container-high shadow-[0_12px_32px_rgba(0,0,0,0.55)]"
          [attr.aria-label]="dropdown.label"
          [sections]="dropdown.sections"
          (optionToggled)="optionToggled.emit($event)"
          (rangeChanged)="rangeChanged.emit($event)"
        />
      </ng-template>
    }
    @for (section of selects(); track section.id) {
      <select
        [attr.aria-label]="section.label"
        [class]="buttonClass(selectedId(section) !== '') + ' max-w-48'"
        [value]="selectedId(section)"
        (change)="optionSelected.emit({ sectionId: section.id, optionId: selectValue($event) })"
      >
        <option value="" [selected]="selectedId(section) === ''">{{ section.label }}</option>
        @for (option of section.options; track option.id) {
          <option [value]="option.id" [selected]="option.selected">{{ option.label }}</option>
        }
      </select>
    }
    @for (section of toggles(); track section.id) {
      @for (option of section.options; track option.id) {
        <button
          type="button"
          [attr.aria-pressed]="option.selected"
          [class]="buttonClass(option.selected)"
          (click)="optionToggled.emit(option.id)"
        >
          {{ section.label }}
        </button>
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FilterBarComponent {
  readonly sections = input.required<readonly FilterSection[]>();
  readonly optionToggled = output<string>();
  readonly optionSelected = output<FilterOptionChanged>();
  readonly rangeChanged = output<FilterRangeChanged>();

  protected readonly openId = signal<string | null>(null);

  protected readonly selects = computed(() => this.sections().filter(isSelect));
  protected readonly toggles = computed(() => this.sections().filter(isToggle));

  protected readonly dropdowns = computed<FilterDropdown[]>(() => {
    const lists = this.sections()
      .filter((section) => !isSelect(section) && !isToggle(section) && section.type !== 'range')
      .map((section) => ({
        id: section.id,
        label: section.label,
        sections: [section],
        activeCount: section.options.filter((option) => option.selected).length,
      }));
    const ranges = this.sections().filter((section) => section.type === 'range');
    if (ranges.length === 0) return lists;
    return [
      ...lists,
      {
        id: RANGES_ID,
        label: $localize`:@@filters.ranges:Ranges`,
        sections: ranges,
        activeCount: ranges.reduce(
          (count, section) =>
            count + Number(section.selectedMin != null) + Number(section.selectedMax != null),
          0,
        ),
      },
    ];
  });

  protected buttonClass(active: boolean): string {
    return active ? BUTTON_ACTIVE : BUTTON_IDLE;
  }

  protected selectedId(section: FilterSection): string {
    return section.options.find((option) => option.selected)?.id ?? '';
  }

  protected selectValue(event: Event): string | null {
    return (event.target as HTMLSelectElement).value || null;
  }
}

function isSelect(section: FilterSection): boolean {
  return section.type === 'select';
}

function isToggle(section: FilterSection): boolean {
  return section.type === 'boolean';
}
