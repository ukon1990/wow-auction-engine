import { _IdGenerator, A11yModule } from '@angular/cdk/a11y';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  forwardRef,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import {
  type DisabledReason,
  type FormValueControl,
  type ValidationError,
  type WithOptionalFieldTree,
} from '@angular/forms/signals';

import {
  describedByIds,
  FieldFeedbackState,
  isShownInvalid,
  visibleErrorLines,
} from './field-feedback';

export interface SelectInputOption {
  readonly id: string;
  readonly label: string;
  readonly disabled?: boolean;
}

@Component({
  selector: 'ee-select-input',
  imports: [A11yModule],
  providers: [
    {
      provide: NG_VALUE_ACCESSOR,
      useExisting: forwardRef(() => SelectInputComponent),
      multi: true,
    },
  ],
  template: `
    @if (!hidden()) {
      <div class="block">
        <label class="mb-2 block ee-label text-outline" [for]="fieldId">
          {{ label() }}
          @if (required()) {
            <span class="text-error" aria-hidden="true">*</span>
          }
        </label>
        <select
          cdkMonitorElementFocus
          [id]="fieldId"
          [class]="selectClass()"
          [attr.aria-invalid]="ariaInvalid()"
          [attr.aria-describedby]="describedBy()"
          [attr.name]="name() || null"
          [disabled]="isDisabled()"
          [required]="required()"
          [value]="value()"
          (blur)="onBlur()"
          (change)="onSelectChange(selectValue($event))"
        >
          @if (placeholder()) {
            <option value="" disabled [selected]="value() === ''">{{ placeholder() }}</option>
          }
          @for (option of options(); track option.id) {
            <option
              [value]="option.id"
              [selected]="option.id === value()"
              [disabled]="option.disabled === true"
            >
              {{ option.label }}
            </option>
          }
        </select>
        @for (msg of errorLines(); track $index) {
          <span
            [id]="fieldId + '-error-' + $index"
            class="mt-2 block ee-data text-error"
            role="alert"
            >{{ msg }}</span
          >
        }
        @if (showDisabledReasons()) {
          <span [id]="fieldId + '-disabled'" class="mt-2 block ee-data text-outline">
            @for (reason of disabledReasons(); track $index) {
              <span>{{ reason.message }}</span>
            }
          </span>
        }
        @if (hint()) {
          <span [id]="fieldId + '-hint'" class="mt-2 block ee-data text-outline">{{ hint() }}</span>
        }
      </div>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SelectInputComponent implements ControlValueAccessor, FormValueControl<string> {
  readonly value = model('');
  readonly label = input('Select');
  readonly placeholder = input('');
  readonly hint = input('');
  readonly options = input<readonly SelectInputOption[]>([]);
  readonly error = input('');
  /** Extra `aria-describedby` ids, for messages rendered outside the control. */
  readonly describedByExtra = input('');
  readonly valueChanged = output<string>();

  readonly errors = input<readonly ValidationError.WithOptionalFieldTree[]>([]);
  readonly disabled = input(false);
  readonly disabledReasons = input<readonly WithOptionalFieldTree<DisabledReason>[]>([]);
  readonly readonly = input(false);
  readonly hidden = input(false);
  readonly invalid = input(false);
  readonly pending = input(false);
  readonly touched = model(false);
  readonly dirty = input(false);
  readonly name = input('');
  readonly required = input(false);
  readonly min = input<number | undefined>(undefined);
  readonly max = input<number | undefined>(undefined);
  readonly minLength = input<number | undefined>(undefined);
  readonly maxLength = input<number | undefined>(undefined);
  readonly pattern = input<readonly RegExp[]>([]);

  protected readonly fieldId = inject(_IdGenerator).getId('ee-select-input-');
  protected readonly formDisabled = signal(false);

  private onChange: (value: string) => void = () => undefined;
  private onTouched: () => void = () => undefined;

  private readonly feedback = computed<FieldFeedbackState>(() => ({
    touched: this.touched(),
    invalid: this.invalid(),
    errors: this.errors(),
    error: this.error(),
  }));

  readonly ariaInvalid = computed(() => isShownInvalid(this.feedback()));

  readonly errorLines = computed(() => visibleErrorLines(this.feedback()));

  protected readonly describedBy = computed(() =>
    describedByIds(this.fieldId, {
      errorCount: this.errorLines().length,
      disabledReasons: this.showDisabledReasons(),
      hint: !!this.hint(),
      extra: this.describedByExtra(),
    }),
  );

  protected showDisabledReasons(): boolean {
    return this.disabled() && this.disabledReasons().length > 0;
  }

  writeValue(value: string | null): void {
    this.value.set(value ?? '');
  }

  registerOnChange(fn: (value: string) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.formDisabled.set(isDisabled);
  }

  protected selectValue(event: Event): string {
    return (event.target as HTMLSelectElement).value;
  }

  protected isDisabled(): boolean {
    return this.disabled() || this.formDisabled();
  }

  protected selectClass(): string {
    const border = this.ariaInvalid()
      ? 'border-error focus:border-error focus:ring-error'
      : 'border-white/10 focus:border-primary focus:ring-primary';
    return `w-full rounded-lg border ${border} bg-surface-container-highest px-4 py-3 font-inter text-sm text-on-surface transition focus:outline-none focus:ring-1 disabled:cursor-not-allowed disabled:opacity-50`;
  }

  protected onBlur(): void {
    this.touched.set(true);
    this.onTouched();
  }

  protected onSelectChange(next: string): void {
    this.value.set(next);
    this.valueChanged.emit(next);
    this.onChange(next);
  }
}
