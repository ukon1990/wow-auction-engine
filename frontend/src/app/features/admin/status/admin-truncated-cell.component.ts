import { ChangeDetectionStrategy, Component, computed } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

/** One line with an ellipsis; the full text shows on hover. Use for SQL, routes and names. */
@Component({
  selector: 'app-admin-truncated-cell',
  template: `<span class="block truncate" [class.font-mono]="mono()" [attr.title]="text()">{{
    text()
  }}</span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminTruncatedCellComponent {
  private readonly context = injectFlexRenderContext<CellContext<object, unknown>>();

  protected readonly text = computed(() => {
    const value = this.context.getValue();
    return value === null || value === undefined || value === '' ? '-' : String(value);
  });
  protected readonly mono = computed(() => ['sql', 'info'].includes(this.context.column.id));
}
