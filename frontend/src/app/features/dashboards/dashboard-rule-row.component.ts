import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import { DashboardField, DashboardProblem, DashboardRule } from '@api/generated';
import {
  IconButtonComponent,
  SelectInputComponent,
  SelectInputOption,
  SymbolIconComponent,
  TextInputComponent,
} from '@ui';

import {
  DASHBOARD_LIMITS,
  isUnfinished,
  ruleInputProblem,
  withField,
} from './dashboard-editor.state';
import {
  conditionLabel,
  conditionSymbol,
  fieldLabel,
  optionLabel,
  problemMessage,
  ruleInputHint,
} from './dashboard-labels';
import { goldText, parseGold } from './dashboard-gold';

const NUMERIC_TYPES: ReadonlySet<string> = new Set(['gold', 'number', 'percent']);
/** "Compare to" option for a typed value instead of another field. */
const AMOUNT = '';

/**
 * One rule on one line (two on phones): Field | Condition | value or "% of" a field | Compare to | Remove. The
 * condition select shows its symbol closed and the full words in the list.
 */
@Component({
  selector: 'app-dashboard-rule-row',
  imports: [IconButtonComponent, SelectInputComponent, SymbolIconComponent, TextInputComponent],
  template: `
    <div
      role="group"
      class="grid grid-cols-[minmax(0,1fr)_7rem_auto] items-end gap-2 rounded-lg border border-white/10 bg-surface-container/60 p-3 md:grid-cols-[minmax(10rem,1fr)_7rem_minmax(0,1.6fr)_auto]"
      [attr.aria-label]="groupLabel()"
      [attr.data-rule]="ruleKey()"
    >
      <ee-select-input
        i18n-label="@@dashboard.rule.field"
        label="Field"
        [options]="fieldOptions()"
        [value]="rule().field"
        [describedByExtra]="messageId()"
        [invalid]="hasProblem()"
        [touched]="hasProblem()"
        (valueChanged)="onField($event)"
      />
      <div class="relative">
        <label
          class="mb-2 block ee-label text-outline"
          [for]="conditionId()"
          i18n="@@dashboard.rule.condition"
          >Condition</label
        >
        <select
          [id]="conditionId()"
          class="w-full rounded-lg border border-white/10 bg-surface-container-highest px-3 py-3 font-inter text-sm text-transparent transition focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary"
          [attr.aria-describedby]="messageId() || null"
          [value]="rule().condition"
          (change)="onCondition($event)"
        >
          @for (option of conditionOptions(); track option.id) {
            <option
              class="text-on-surface"
              [value]="option.id"
              [selected]="option.id === rule().condition"
            >
              {{ option.label }}
            </option>
          }
        </select>
        <span
          class="pointer-events-none absolute bottom-3 left-3 right-6 truncate text-sm text-on-surface"
          aria-hidden="true"
          >{{ conditionShort() }}</span
        >
      </div>
      <div class="order-last col-span-3 flex min-w-0 items-end gap-2 md:order-none md:col-span-1">
        @if (comparesField()) {
          <ee-text-input
            class="w-20 shrink-0"
            i18n-label="@@dashboard.rule.percent"
            label="% of"
            inputMode="numeric"
            [value]="percentText()"
            [describedByExtra]="messageId()"
            [invalid]="hasProblem()"
            [touched]="hasProblem()"
            (valueChanged)="onPercent($event)"
          />
        } @else if (field()?.type === 'enum') {
          <ee-select-input
            class="min-w-0 flex-1"
            i18n-label="@@dashboard.rule.value"
            label="Value"
            [options]="valueOptions()"
            [value]="rule().target.value ?? ''"
            [describedByExtra]="messageId()"
            [invalid]="hasProblem()"
            [touched]="hasProblem()"
            (valueChanged)="onValue($event)"
          />
        } @else {
          <ee-text-input
            class="min-w-0 flex-1"
            i18n-label="@@dashboard.rule.value"
            label="Value"
            [inputMode]="isNumeric() ? 'decimal' : 'text'"
            [maxLength]="valueLength"
            [value]="valueText()"
            [describedByExtra]="messageId()"
            [invalid]="hasProblem()"
            [touched]="hasProblem()"
            (valueChanged)="onValue($event)"
          />
        }
        @if (canCompareFields()) {
          <ee-select-input
            [class]="comparesField() ? 'min-w-0 flex-1' : 'w-36 shrink-0'"
            i18n-label="@@dashboard.rule.compareTo"
            label="Compare to"
            [options]="compareOptions()"
            [value]="rule().target.field ?? amount"
            [describedByExtra]="messageId()"
            (valueChanged)="onCompareTo($event)"
          />
        }
      </div>
      <ee-icon-button icon="delete" [label]="removeLabel()" (pressed)="remove.emit()" />
    </div>
    @if (message(); as shown) {
      <p
        [id]="messageId()"
        class="mt-2 flex items-start gap-2 text-sm"
        [class]="hasProblem() ? 'text-error' : 'text-outline'"
      >
        <ee-symbol-icon class="mt-0.5 shrink-0" name="info" />
        <span>{{ shown }}</span>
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
  /** The preview's problem with this rule, if any. */
  readonly problem = input<DashboardProblem | null>(null);
  /** The item class chosen in the same group; item subclass values are limited to it. */
  readonly parentOptionId = input<string | undefined>(undefined);
  readonly textRulesFull = input(false);
  readonly ruleChange = output<DashboardRule>();
  readonly remove = output<void>();

  protected readonly amount = AMOUNT;
  protected readonly field = computed(() =>
    this.fields().find((candidate) => candidate.id === this.rule().field),
  );
  protected readonly isNumeric = computed(() => NUMERIC_TYPES.has(this.field()?.type ?? ''));
  protected readonly canCompareFields = computed(
    () => this.isNumeric() && this.targetOptions().length > 0,
  );
  protected readonly comparesField = computed(() => this.rule().target.field != null);
  protected readonly valueLength = DASHBOARD_LIMITS.valueLength;
  /** A percent or value the API would reject is marked here before it is sent; otherwise the preview's problem. */
  private readonly problemText = computed(() => {
    const local = ruleInputProblem(this.rule());
    if (local) return local;
    const problem = this.problem();
    if (!problem) return null;
    return problem.code === 'invalidValue'
      ? ruleInputHint(this.field(), this.comparesField())
      : problemMessage(problem);
  });
  protected readonly hasProblem = computed(() => this.problemText() !== null);
  /** The problem; else, for a rule without a value, what to enter; else the gold format. */
  protected readonly message = computed(() => {
    if (this.problemText()) return this.problemText();
    if (isUnfinished(this.rule())) {
      const hint = ruleInputHint(this.field(), false);
      return $localize`:@@dashboard.rule.notApplied:Not applied yet. ${hint}:hint:`;
    }
    return this.field()?.type === 'gold' && !this.comparesField()
      ? $localize`:@@dashboard.rule.goldHint:Gold, such as 12g 50s or 12.5`
      : null;
  });
  protected readonly ruleKey = computed(() => `g${this.groupIndex()}-r${this.ruleIndex()}`);
  protected readonly conditionId = computed(() => `rule-${this.ruleKey()}-condition`);
  protected readonly messageId = computed(() =>
    this.message() ? `rule-${this.ruleKey()}-problem` : '',
  );
  protected readonly groupLabel = computed(() => {
    const rule = this.ruleIndex() + 1;
    const group = this.groupIndex() + 1;
    return $localize`:@@dashboard.rule.groupLabel:Rule ${rule}:rule: of group ${group}:group:`;
  });
  protected readonly removeLabel = computed(() => {
    const rule = this.ruleIndex() + 1;
    const group = this.groupIndex() + 1;
    return $localize`:@@dashboard.rule.removeInGroup:Remove rule ${rule}:rule: of group ${group}:group:`;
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
  protected readonly conditionShort = computed(() => conditionSymbol(this.rule().condition));
  private readonly targetOptions = computed<SelectInputOption[]>(() =>
    this.fields()
      .filter((field) => field.type === this.field()?.type && field.id !== this.rule().field)
      .map((field) => ({ id: field.id, label: fieldLabel(field.id) })),
  );
  protected readonly compareOptions = computed<SelectInputOption[]>(() => [
    { id: AMOUNT, label: $localize`:@@dashboard.rule.anAmount:An amount` },
    ...this.targetOptions(),
  ]);
  protected readonly valueOptions = computed<SelectInputOption[]>(() => {
    const field = this.field();
    const parent = this.parentOptionId();
    return (field?.options ?? [])
      .filter((option) => !parent || !option.parentId || option.parentId === parent)
      .map((option) => ({ id: option.id, label: optionLabel(field, option.id) }));
  });
  /** What the percent field shows; keeps the typed text while it still means the stored percent. */
  protected readonly percentText = linkedSignal<number | undefined | null, string>({
    source: () => this.rule().target.percent,
    computation: (percent, previous) =>
      previous && Object.is(toPercent(previous.value), percent ?? 100)
        ? previous.value
        : String(percent ?? 100),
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

  protected onCondition(event: Event): void {
    const condition = (event.target as HTMLSelectElement).value as DashboardRule.ConditionEnum;
    this.ruleChange.emit({ ...this.rule(), condition });
  }

  protected onCompareTo(fieldId: string): void {
    const target =
      fieldId === AMOUNT
        ? { value: '' }
        : { field: fieldId, percent: this.rule().target.percent ?? 100 };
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
