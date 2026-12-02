import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  output,
} from '@angular/core';

import {
  DashboardField,
  DashboardProblem,
  DashboardRule,
  DashboardRuleGroup,
} from '@api/generated';
import { SymbolIconComponent } from '@ui';

import { DASHBOARD_LIMITS } from './dashboard-editor.state';
import { problemMessage } from './dashboard-labels';
import { DashboardRuleRowComponent } from './dashboard-rule-row.component';
import { DASHBOARD_BUTTON } from './dashboard-styles';

/** A rule group (rules joined by AND); moves focus to the new or next rule after adding or removing one. */
@Component({
  selector: 'app-dashboard-rule-group',
  imports: [DashboardRuleRowComponent, SymbolIconComponent],
  template: `
    <fieldset class="flex flex-col gap-3 rounded-lg border border-white/10 p-4">
      <legend class="px-1 ee-label text-on-surface" i18n="@@dashboard.group.legend">
        Group {{ groupNumber() }} · all of
      </legend>
      @if (groupProblem(); as message) {
        <p class="flex items-start gap-2 text-sm text-error" role="status">
          <ee-symbol-icon class="mt-0.5 shrink-0" name="info" />
          <span>{{ message }}</span>
        </p>
      }
      @for (rule of group().rules; track $index) {
        <app-dashboard-rule-row
          [rule]="rule"
          [fields]="fields()"
          [groupIndex]="groupIndex()"
          [ruleIndex]="$index"
          [problem]="ruleProblem($index)"
          [parentOptionId]="itemClassId()"
          [textRulesFull]="textRulesFull()"
          (ruleChange)="ruleChange.emit({ index: $index, rule: $event })"
          (remove)="onRemove($index)"
        />
      }
      <div class="flex flex-wrap items-center gap-3">
        <button
          type="button"
          data-add-rule
          [class]="buttonClass"
          [disabled]="rulesFull()"
          (click)="onAdd()"
        >
          <ee-symbol-icon name="add" />
          <ng-container i18n="@@dashboard.group.addRule">Add rule</ng-container>
        </button>
        <button type="button" [class]="buttonClass" (click)="removeGroup.emit()">
          <ee-symbol-icon name="delete" />
          <ng-container i18n="@@dashboard.group.remove">Remove group</ng-container>
        </button>
        @if (rulesFull()) {
          <span class="text-sm text-outline" i18n="@@dashboard.group.rulesFull">
            A group has at most 10 rules.
          </span>
        }
      </div>
    </fieldset>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardRuleGroupComponent {
  readonly group = input.required<DashboardRuleGroup>();
  readonly groupIndex = input.required<number>();
  readonly fields = input.required<readonly DashboardField[]>();
  readonly problems = input<readonly DashboardProblem[]>([]);
  readonly textRulesFull = input(false);
  readonly ruleChange = output<{ index: number; rule: DashboardRule }>();
  readonly addRule = output<void>();
  readonly removeRule = output<number>();
  readonly removeGroup = output<void>();

  protected readonly buttonClass = DASHBOARD_BUTTON;
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  protected readonly groupNumber = computed(() => this.groupIndex() + 1);
  protected readonly rulesFull = computed(
    () => this.group().rules.length >= DASHBOARD_LIMITS.rules,
  );
  protected readonly groupProblem = computed(() => {
    const problem = this.problems().find((candidate) => candidate.rule == null);
    return problem ? problemMessage(problem) : null;
  });
  protected readonly itemClassId = computed(
    () =>
      this.group().rules.find((rule) => rule.field === 'itemClass' && rule.condition === 'eq')
        ?.target.value,
  );

  protected ruleProblem(index: number): string | null {
    const problem = this.problems().find((candidate) => candidate.rule === index);
    return problem ? problemMessage(problem) : null;
  }

  protected onAdd(): void {
    const index = this.group().rules.length;
    this.addRule.emit();
    this.focusAfterRender(`[data-rule="g${this.groupIndex()}-r${index}"] select`);
  }

  protected onRemove(index: number): void {
    const hasNext = index < this.group().rules.length - 1;
    this.removeRule.emit(index);
    this.focusAfterRender(
      hasNext ? `[data-rule="g${this.groupIndex()}-r${index}"] select` : '[data-add-rule]',
    );
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }
}
