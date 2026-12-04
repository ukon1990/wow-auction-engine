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
  type FormCheckboxControl,
  type ValidationError,
  type WithOptionalFieldTree,
} from '@angular/forms/signals';

import {
  describedByIds,
  FieldFeedbackState,
  isShownInvalid,
  visibleErrorLines,
} from './field-feedback';

@Component({
  selector: 'ee-checkbox-input',
  imports: [A11yModule],
  providers: [
    {
      provide: NG_VALUE_ACCESSOR,
      useExisting: forwardRef(() => CheckboxInputComponent),
      multi: true,
    },
  ],
  template: `
    @if (!hidden()) {
      <div>
        <label [class]="labelClass()">
          <input
            cdkMonitorElementFocus
            type="checkbox"
            class="mt-0.5 h-4 w-4 rounded border-white/20 bg-surface text-primary accent-primary phone:h-5 phone:w-5"
            [id]="fieldId"
            [attr.aria-invalid]="ariaInvalid()"
            [attr.aria-describedby]="describedBy()"
            [checked]="checked()"
            [disabled]="isDisabled()"
            [required]="required()"
            (blur)="onBlur()"
            (change)="onChangeBox(checkboxValue($event))"
          />
          <span>
            <span class="block ee-label text-on-surface">
              {{ label() }}
              @if (required()) {
                <span class="text-error">*</span>
              }
            </span>
            @if (hint()) {
              <span class="mt-1 block ee-data text-outline">{{ hint() }}</span>
            }
          </span>
        </label>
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
      </div>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CheckboxInputComponent implements ControlValueAccessor, FormCheckboxControl {
  readonly checked = model(false);
  readonly label = input('Checkbox');
  readonly hint = input('');
  readonly error = input('');
  readonly checkedChanged = output<boolean>();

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

  protected readonly fieldId = inject(_IdGenerator).getId('ee-checkbox-input-');
  protected readonly formDisabled = signal(false);

  private onChange: (value: boolean) => void = () => undefined;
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
      hint: false,
    }),
  );

  protected showDisabledReasons(): boolean {
    return this.disabled() && this.disabledReasons().length > 0;
  }

  writeValue(value: boolean | null): void {
    this.checked.set(value === true);
  }

  registerOnChange(fn: (value: boolean) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.formDisabled.set(isDisabled);
  }

  protected checkboxValue(event: Event): boolean {
    return (event.target as HTMLInputElement).checked;
  }

  protected isDisabled(): boolean {
    return this.disabled() || this.formDisabled();
  }

  protected labelClass(): string {
    const border = this.ariaInvalid()
      ? 'border-error hover:border-error'
      : 'border-white/10 hover:border-primary/40';
    return `flex cursor-pointer items-start gap-3 rounded-lg border ${border} bg-surface-container-highest p-3 transition has-[:disabled]:cursor-not-allowed has-[:disabled]:opacity-50`;
  }

  protected onBlur(): void {
    this.touched.set(true);
    this.onTouched();
  }

  protected onChangeBox(next: boolean): void {
    this.checked.set(next);
    this.checkedChanged.emit(next);
    this.onChange(next);
  }
}
