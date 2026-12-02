import { LiveAnnouncer } from '@angular/cdk/a11y';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { DashboardField } from '@api/generated';
import { IconButtonComponent, SelectInputComponent, SymbolIconComponent } from '@ui';

import { DASHBOARD_LIMITS } from './dashboard-editor.state';
import { fieldLabel } from './dashboard-labels';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** The ordered column list: move up and down, remove, add from the fields not shown yet. */
@Component({
  selector: 'app-dashboard-columns-editor',
  imports: [IconButtonComponent, SelectInputComponent, SymbolIconComponent],
  template: `
    <fieldset class="flex flex-col gap-3">
      <legend class="mb-2 ee-section-heading text-primary" i18n="@@dashboard.columns.legend">
        Columns
      </legend>
      @for (problem of problems(); track $index) {
        <p class="flex items-start gap-2 text-sm text-error">
          <ee-symbol-icon class="mt-0.5 shrink-0" name="info" />
          <span>{{ problem }}</span>
        </p>
      }
      <ol class="flex flex-col gap-2">
        @for (column of columns(); track column; let first = $first, last = $last) {
          <li
            class="flex items-center gap-2 rounded-lg border border-white/10 bg-surface-container/60 py-1 pl-3 pr-1"
          >
            <span class="min-w-0 flex-1 truncate text-sm">{{ label(column) }}</span>
            <ee-icon-button
              icon="arrow_upward"
              [label]="moveUpLabel(column)"
              [disabled]="first"
              (pressed)="move($index, -1)"
            />
            <ee-icon-button
              icon="arrow_downward"
              [label]="moveDownLabel(column)"
              [disabled]="last"
              (pressed)="move($index, 1)"
            />
            <ee-icon-button
              icon="close"
              [label]="removeLabel(column)"
              (pressed)="remove.emit($index)"
            />
          </li>
        }
      </ol>
      <div class="flex flex-wrap items-end gap-2">
        <ee-select-input
          class="min-w-48 flex-1"
          i18n-label="@@dashboard.columns.add"
          label="Add column"
          i18n-placeholder="@@dashboard.columns.choose"
          placeholder="Choose a field"
          [options]="addOptions()"
          [value]="chosen()"
          [disabled]="full()"
          (valueChanged)="chosen.set($event)"
        />
        <button
          type="button"
          [class]="buttonClass"
          [disabled]="!chosen() || full()"
          (click)="addChosen()"
        >
          <ee-symbol-icon name="add" />
          <ng-container i18n="@@dashboard.columns.addButton">Add</ng-container>
        </button>
      </div>
      @if (full()) {
        <p class="text-sm text-outline" i18n="@@dashboard.columns.full">
          A dashboard has at most 12 columns.
        </p>
      }
    </fieldset>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardColumnsEditorComponent {
  readonly columns = input.required<readonly string[]>();
  readonly fields = input.required<readonly DashboardField[]>();
  readonly problems = input<readonly string[]>([]);
  readonly add = output<string>();
  readonly remove = output<number>();
  readonly moved = output<{ index: number; offset: -1 | 1 }>();

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly label = fieldLabel;
  protected readonly chosen = signal('');
  private readonly announcer = inject(LiveAnnouncer);
  protected readonly full = computed(() => this.columns().length >= DASHBOARD_LIMITS.columns);
  protected readonly addOptions = computed(() =>
    this.fields()
      .filter((field) => field.sortable && !this.columns().includes(field.id))
      .map((field) => ({ id: field.id, label: fieldLabel(field.id) })),
  );

  protected addChosen(): void {
    this.add.emit(this.chosen());
    this.chosen.set('');
  }

  protected move(index: number, offset: -1 | 1): void {
    const column = fieldLabel(this.columns()[index]);
    this.moved.emit({ index, offset });
    const position = index + offset + 1;
    const total = this.columns().length;
    void this.announcer.announce(
      $localize`:@@dashboard.moved:${column}:title: moved to position ${position}:position: of ${total}:total:`,
    );
  }

  protected moveUpLabel(column: string): string {
    const name = fieldLabel(column);
    return $localize`:@@dashboard.columns.moveUp:Move ${name}:name: up`;
  }

  protected moveDownLabel(column: string): string {
    const name = fieldLabel(column);
    return $localize`:@@dashboard.columns.moveDown:Move ${name}:name: down`;
  }

  protected removeLabel(column: string): string {
    const name = fieldLabel(column);
    return $localize`:@@dashboard.columns.remove:Remove column ${name}:name:`;
  }
}
