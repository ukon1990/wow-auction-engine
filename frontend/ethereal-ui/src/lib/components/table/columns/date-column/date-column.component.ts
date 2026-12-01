import { Component, computed } from '@angular/core';
import { injectFlexRenderContext } from '@tanstack/angular-table';
import type { CellContext } from '@tanstack/table-core';

import { LocaleDatePipe } from '../../../../pipes/locale-date.pipe';

@Component({
  selector: 'ee-date-column',
  imports: [LocaleDatePipe],
  template: `{{ value() | eeDate }}`,
})
export class DateColumnComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<unknown, unknown>>();
  readonly value = computed(() => {
    return this.ctx.getValue() as string;
  });
}

@Component({
  selector: 'ee-date-time-column',
  imports: [LocaleDatePipe],
  template: `{{ value() | eeDate: 'short' }}`,
})
export class DateTimeColumnComponent {
  protected readonly ctx = injectFlexRenderContext<CellContext<unknown, unknown>>();
  readonly value = computed(() => {
    return this.ctx.getValue() as string;
  });
}
