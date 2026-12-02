import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import { DashboardField, DashboardRule } from '@api/generated';
import {
  IconButtonComponent,
  PillToggleComponent,
  SelectInputComponent,
  SelectInputOption,
  SymbolIconComponent,
  TextInputComponent,
} from '@ui';

import { DASHBOARD_LIMITS, withField } from './dashboard-editor.state';
import { conditionLabel, fieldLabel, optionLabel, ruleInputProblem } from './dashboard-labels';
import { goldText, parseGold } from './dashboard-gold';

const NUMERIC_TYPES: ReadonlySet<string> = new Set(['gold', 'number', 'percent']);

/** One rule: field, condition, and a value or another field (scaled by a percent). */
@Component({
  selector: 'app-dashboard-rule-row',
  imports: [
    IconButtonComponent,
    PillToggleComponent,
    SelectInputComponent,
    SymbolIconComponent,
    TextInputComponent,
  ],
  template: `
    <div
      role="group"
      class="grid gap-3 rounded-lg border border-white/10 bg-surface-container/60 p-3 sm:grid-cols-2 xl:grid-cols-[minmax(0,1.2fr)_minmax(0,1fr)_minmax(0,1.4fr)_auto] xl:items-end"
      [attr.aria-label]="groupLabel()"
      [attr.data-rule]="ruleKey()"
    >
      <ee-select-input
        i18n-label="@@dashboard.rule.field"
        label="Field"
        [options]="fieldOptions()"
        [value]="rule().field"
        [describedByExtra]="problemId()"
        [invalid]="hasProblem()"
        [touched]="hasProblem()"
        (valueChanged)="onField($event)"
      />
      <ee-select-input
        i18n-label="@@dashboard.rule.condition"
        label="Condition"
        [options]="conditionOptions()"
        [value]="rule().condition"
        [describedByExtra]="problemId()"
        (valueChanged)="onCondition($event)"
      />
      <div class="flex min-w-0 flex-col gap-2">
        @if (canCompareFields()) {
          <ee-pill-toggle
            i18n-label="@@dashboard.rule.compareWith"
            label="Compare with"
            [options]="modeOptions"
            [value]="mode()"
            (selected)="onMode($event)"
          />
        }
        @if (mode() === 'field') {
          <div class="grid grid-cols-[6rem_minmax(0,1fr)] items-end gap-2">
            <ee-text-input
              i18n-label="@@dashboard.rule.percent"
              label="% of"
              inputMode="numeric"
              [value]="percentText()"
              [describedByExtra]="problemId()"
              [invalid]="hasProblem()"
              [touched]="hasProblem()"
              (valueChanged)="onPercent($event)"
            />
            <ee-select-input
              i18n-label="@@dashboard.rule.targetField"
              label="Field to compare"
              [options]="targetOptions()"
              [value]="rule().target.field ?? ''"
              [describedByExtra]="problemId()"
              (valueChanged)="onTargetField($event)"
            />
          </div>
        } @else if (field()?.type === 'enum') {
          <ee-select-input
            i18n-label="@@dashboard.rule.value"
            label="Value"
            [options]="valueOptions()"
            [value]="rule().target.value ?? ''"
            [describedByExtra]="problemId()"
            [invalid]="hasProblem()"
            [touched]="hasProblem()"
            (valueChanged)="onValue($event)"
          />
        } @else {
          <ee-text-input
            i18n-label="@@dashboard.rule.value"
            label="Value"
            [inputMode]="isNumeric() ? 'decimal' : 'text'"
            [hint]="valueHint()"
            [maxLength]="valueLength"
            [value]="valueText()"
            [describedByExtra]="problemId()"
            [invalid]="hasProblem()"
            [touched]="hasProblem()"
            (valueChanged)="onValue($event)"
          />
        }
      </div>
      <div class="flex justify-end">
        <ee-icon-button icon="delete" [label]="removeLabel()" (pressed)="remove.emit()" />
      </div>
    </div>
    @if (shownProblem(); as message) {
      <p [id]="problemId()" class="mt-2 flex items-start gap-2 text-sm text-error">
        <ee-symbol-icon class="mt-0.5 shrink-0" name="info" />
        <span>{{ message }}</span>
      </p>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardRuleRowComponent {
  readonly rule = input.required<DashboardRule>();
  readonly fields = input.required<readonly DashboardField[]>();
  readonly groupIndex = input.required<number>();
  readonly ruleIndex = input.required<number>();
  readonly problem = input<string | null>(null);
  /** The item class chosen in the same group; item subclass values are limited to it. */
  readonly parentOptionId = input<string | undefined>(undefined);
  readonly textRulesFull = input(false);
  readonly ruleChange = output<DashboardRule>();
  readonly remove = output<void>();

  protected readonly modeOptions = [
    { id: 'value', label: $localize`:@@dashboard.rule.modeValue:Value` },
    { id: 'field', label: $localize`:@@dashboard.rule.modeField:Field` },
  ];
  protected readonly field = computed(() =>
    this.fields().find((candidate) => candidate.id === this.rule().field),
  );
  protected readonly isNumeric = computed(() => NUMERIC_TYPES.has(this.field()?.type ?? ''));
  protected readonly canCompareFields = computed(
    () => this.isNumeric() && this.targetOptions().length > 0,
  );
  protected readonly mode = computed(() =>
    this.rule().target.field === undefined ? 'value' : 'field',
  );
  protected readonly valueLength = DASHBOARD_LIMITS.valueLength;
  /** A percent or value the API would reject is marked here before it is sent; otherwise the preview's problem. */
  protected readonly shownProblem = computed(() => ruleInputProblem(this.rule()) ?? this.problem());
  protected readonly hasProblem = computed(() => this.shownProblem() !== null);
  protected readonly ruleKey = computed(() => `g${this.groupIndex()}-r${this.ruleIndex()}`);
  protected readonly problemId = computed(() =>
    this.hasProblem() ? `rule-${this.ruleKey()}-problem` : '',
  );
  protected readonly groupLabel = computed(() => {
    const rule = this.ruleIndex() + 1;
    const group = this.groupIndex() + 1;
    return $localize`:@@dashboard.rule.groupLabel:Rule ${rule}:rule: of group ${group}:group:`;
  });
  protected readonly removeLabel = computed(() => {
    const rule = this.ruleIndex() + 1;
    return $localize`:@@dashboard.rule.remove:Remove rule ${rule}:rule:`;
  });
  protected readonly fieldOptions = computed<SelectInputOption[]>(() =>
    this.fields().map((field) => ({
      id: field.id,
      label: fieldLabel(field.id),
      disabled: this.textRulesFull() && field.type === 'text' && this.field()?.type !== 'text',
    })),
  );
  protected readonly conditionOptions = computed<SelectInputOption[]>(() =>
    (this.field()?.conditions ?? []).map((id) => ({ id, label: conditionLabel(id) })),
  );
  protected readonly targetOptions = computed<SelectInputOption[]>(() =>
    this.fields()
      .filter((field) => field.type === this.field()?.type && field.id !== this.rule().field)
      .map((field) => ({ id: field.id, label: fieldLabel(field.id) })),
  );
  protected readonly valueOptions = computed<SelectInputOption[]>(() => {
    const field = this.field();
    const parent = this.parentOptionId();
    return (field?.options ?? [])
      .filter((option) => !parent || !option.parentId || option.parentId === parent)
      .map((option) => ({ id: option.id, label: optionLabel(field, option.id) }));
  });
  /** What the percent field shows; keeps the typed text while it still means the stored percent. */
  protected readonly percentText = linkedSignal<number | undefined, string>({
    source: () => this.rule().target.percent,
    computation: (percent, previous) =>
      previous && Object.is(toPercent(previous.value), percent ?? 100)
        ? previous.value
        : String(percent ?? 100),
  });
  protected readonly valueHint = computed(() => {
    switch (this.field()?.type) {
      case 'gold':
        return $localize`:@@dashboard.rule.goldHint:Gold, such as 12g 50s or 12.5`;
      case 'percent':
        return $localize`:@@dashboard.rule.percentHint:Percent, such as 25 for 25%`;
      default:
        return '';
    }
  });
  /** What the value field shows; keeps the typed text while it still means the stored value. */
  protected readonly valueText = linkedSignal<string, string>({
    source: () => this.rule().target.value ?? '',
    computation: (value, previous) =>
      previous && this.toValue(previous.value) === value ? previous.value : this.display(value),
  });

  protected onField(fieldId: string): void {
    const field = this.fields().find((candidate) => candidate.id === fieldId);
    if (field) this.ruleChange.emit(withField(this.rule(), field, this.fields()));
  }

  protected onCondition(condition: string): void {
    this.ruleChange.emit({ ...this.rule(), condition: condition as DashboardRule.ConditionEnum });
  }

  protected onMode(mode: string): void {
    const target =
      mode === 'field' ? { field: this.targetOptions()[0]?.id ?? '', percent: 100 } : { value: '' };
    this.ruleChange.emit({ ...this.rule(), target });
  }

  protected onValue(text: string): void {
    this.valueText.set(text);
    this.ruleChange.emit({ ...this.rule(), target: { value: this.toValue(text) } });
  }

  protected onPercent(text: string): void {
    this.percentText.set(text);
    const target = { ...this.rule().target, percent: toPercent(text) };
    this.ruleChange.emit({ ...this.rule(), target });
  }

  protected onTargetField(fieldId: string): void {
    this.ruleChange.emit({ ...this.rule(), target: { ...this.rule().target, field: fieldId } });
  }

  private toValue(text: string): string {
    switch (this.field()?.type) {
      case 'gold':
        return parseGold(text) ?? text.trim();
      case 'number':
      case 'percent':
        return text.trim().replace(',', '.');
      default:
        return text;
    }
  }

  private display(value: string): string {
    return this.field()?.type === 'gold' ? goldText(value) : value;
  }
}

/** The typed percent; not a number (NaN) for text, which {@link ruleInputProblem} marks. */
function toPercent(text: string): number {
  return text.trim() === '' ? Number.NaN : Number(text.trim().replace(',', '.'));
}
