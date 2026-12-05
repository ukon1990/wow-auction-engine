import { ChangeDetectionStrategy, Component, computed } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

/**
 * A ticked or empty checkbox for a boolean cell, e.g. row selection in a table with `clickableRows`: the row button
 * toggles the value, so the box itself is not focusable and screen readers hear the header and "Selected"/"Not selected".
 */
@Component({
  selector: 'ee-checkbox-column',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<input
      type="checkbox"
      tabindex="-1"
      aria-hidden="true"
      class="pointer-events-none h-4 w-4 rounded border-white/20 bg-surface align-middle accent-primary phone:h-5 phone:w-5"
      [checked]="checked()"
    /><span class="sr-only">{{ label() }}</span>`,
})
export class CheckboxColumn {
  private readonly ctx = injectFlexRenderContext<CellContext<unknown, unknown>>();
  readonly checked = computed(() => this.ctx.getValue() === true);
  protected readonly label = computed(() =>
    this.checked()
      ? $localize`:@@table.checkbox.selected:Selected`
      : $localize`:@@table.checkbox.notSelected:Not selected`,
  );
}
