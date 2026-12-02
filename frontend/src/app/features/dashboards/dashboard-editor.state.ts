import { computed, signal } from '@angular/core';

import {
  Dashboard,
  DashboardDefinition,
  DashboardField,
  DashboardProblem,
  DashboardRequest,
  DashboardRule,
  DashboardRuleTarget,
  DashboardSort,
} from '@api/generated';

export type DashboardSource = DashboardDefinition.SourceEnum;

export const DASHBOARD_LIMITS = {
  groups: 5,
  rules: 10,
  columns: 12,
  textRules: 2,
  tags: 8,
  valueLength: 100,
  minPercent: 1,
  maxPercent: 1000,
} as const;

export const DEFAULT_COLUMNS: Readonly<Record<DashboardSource, readonly string[]>> = {
  market: ['item', 'price', 'quantity'],
  crafting: ['item', 'profession', 'reagentCost', 'outputPrice', 'profit', 'roi'],
};

export interface DashboardDraft {
  readonly title: string;
  readonly description: string;
  readonly tags: readonly string[];
  readonly isPublic: boolean;
  readonly isHidden: boolean;
  readonly definition: DashboardDefinition;
}

export function emptyDraft(source: DashboardSource = 'market'): DashboardDraft {
  return {
    title: '',
    description: '',
    tags: [],
    isPublic: false,
    isHidden: false,
    definition: { source, ruleGroups: [], columns: [...DEFAULT_COLUMNS[source]] },
  };
}

export function draftOf(dashboard: Dashboard): DashboardDraft {
  return {
    title: dashboard.title,
    description: dashboard.description ?? '',
    tags: dashboard.tags,
    isPublic: dashboard.isPublic,
    isHidden: dashboard.isHidden,
    definition: toDefinition(dashboard.definition),
  };
}

export function toRequest(draft: DashboardDraft): DashboardRequest {
  return {
    title: draft.title.trim(),
    description: draft.description.trim() || null,
    tags: [...draft.tags],
    isPublic: draft.isPublic,
    isHidden: draft.isHidden,
    definition: toDefinition(draft.definition),
  };
}

/** The definition as the API takes it: each target has either a value or a field (percent only when not 100). */
export function toDefinition(definition: DashboardDefinition): DashboardDefinition {
  return {
    source: definition.source,
    ruleGroups: definition.ruleGroups.map((group) => ({
      rules: group.rules.map((rule) => ({ ...rule, target: normalizeTarget(rule.target) })),
    })),
    columns: [...definition.columns],
    ...(definition.sort ? { sort: { ...definition.sort } } : {}),
  };
}

/** The API may send absent members as null; both mean "not set". */
function normalizeTarget(target: DashboardRuleTarget): DashboardRuleTarget {
  if (target.field == null) return { value: target.value ?? '' };
  const percent = target.percent ?? 100;
  return percent === 100 ? { field: target.field } : { field: target.field, percent };
}

export function setSource(source: DashboardSource): DashboardDefinition {
  return emptyDraft(source).definition;
}

export function addGroup(
  definition: DashboardDefinition,
  rule: DashboardRule,
): DashboardDefinition {
  return { ...definition, ruleGroups: [...definition.ruleGroups, { rules: [rule] }] };
}

export function removeGroup(definition: DashboardDefinition, group: number): DashboardDefinition {
  return { ...definition, ruleGroups: removeAt(definition.ruleGroups, group) };
}

export function addRule(
  definition: DashboardDefinition,
  group: number,
  rule: DashboardRule,
): DashboardDefinition {
  return updateRules(definition, group, (rules) => [...rules, rule]);
}

export function removeRule(
  definition: DashboardDefinition,
  group: number,
  index: number,
): DashboardDefinition {
  return updateRules(definition, group, (rules) => removeAt(rules, index));
}

export function updateRule(
  definition: DashboardDefinition,
  group: number,
  index: number,
  rule: DashboardRule,
): DashboardDefinition {
  return updateRules(definition, group, (rules) =>
    rules.map((old, at) => (at === index ? rule : old)),
  );
}

export function addColumn(definition: DashboardDefinition, fieldId: string): DashboardDefinition {
  return { ...definition, columns: [...definition.columns, fieldId] };
}

export function removeColumn(definition: DashboardDefinition, index: number): DashboardDefinition {
  return { ...definition, columns: removeAt(definition.columns, index) };
}

/** Moves a column one place up (-1) or down (1); a move past either end changes nothing. */
export function moveColumn(
  definition: DashboardDefinition,
  index: number,
  offset: -1 | 1,
): DashboardDefinition {
  return { ...definition, columns: moveItem(definition.columns, index, index + offset) };
}

export function setSort(
  definition: DashboardDefinition,
  sort: DashboardSort | undefined,
): DashboardDefinition {
  const { sort: _old, ...rest } = definition;
  return sort ? { ...rest, sort } : rest;
}

export function moveItem<T>(items: readonly T[], from: number, to: number): T[] {
  if (to < 0 || to >= items.length || from === to) return [...items];
  const moved = [...items];
  const [item] = moved.splice(from, 1);
  moved.splice(to, 0, item);
  return moved;
}

/** Where a new rule starts: Price below, or Profit above, an amount the user still has to enter. */
const NEW_RULE_STARTS: readonly Pick<DashboardRule, 'field' | 'condition'>[] = [
  { field: 'price', condition: 'lt' },
  { field: 'profit', condition: 'gt' },
];

/** A new rule: Price or Profit when the source has it, else the first field; empty value (first enum option). */
export function newRule(fields: readonly DashboardField[]): DashboardRule | undefined {
  const start = NEW_RULE_STARTS.find((candidate) =>
    fields.some((field) => field.id === candidate.field),
  );
  const field = fields.find((candidate) => candidate.id === start?.field) ?? fields[0];
  if (!field) return undefined;
  const condition =
    start && field.conditions.includes(start.condition) ? start.condition : field.conditions[0];
  return { field: field.id, condition, target: { value: defaultValue(field) } };
}

/** The rule on another field: keeps the condition and a field target when they still fit, else resets them. */
export function withField(
  rule: DashboardRule,
  field: DashboardField,
  fields: readonly DashboardField[],
): DashboardRule {
  const condition = field.conditions.includes(rule.condition)
    ? rule.condition
    : field.conditions[0];
  const targetType = fields.find((candidate) => candidate.id === rule.target.field)?.type;
  const target =
    rule.target.field != null && targetType === field.type
      ? rule.target
      : { value: defaultValue(field) };
  return { field: field.id, condition, target };
}

export function textRuleCount(
  definition: DashboardDefinition,
  fields: readonly DashboardField[],
): number {
  const textFields = new Set(
    fields.filter((field) => field.type === 'text').map((field) => field.id),
  );
  return definition.ruleGroups
    .flatMap((group) => group.rules)
    .filter((rule) => textFields.has(rule.field)).length;
}

/** A rule still waiting for its value: not applied (left out of the preview), and not saved. */
export function isUnfinished(rule: DashboardRule): boolean {
  return rule.target.field == null && (rule.target.value ?? '').trim() === '';
}

/** What is wrong with a rule's percent or value before it is sent, or null. */
export function ruleInputProblem(rule: DashboardRule): string | null {
  const { field, percent, value } = rule.target;
  const { minPercent: min, maxPercent: max, valueLength: length } = DASHBOARD_LIMITS;
  const scale = percent ?? 100;
  if (field != null && !(Number.isInteger(scale) && scale >= min && scale <= max)) {
    return $localize`:@@dashboard.rule.percentRange:Enter a whole percent from ${min}:min: to ${max}:max:.`;
  }
  if (field == null && (value ?? '').length > length) {
    return $localize`:@@dashboard.rule.valueTooLong:A value has at most ${length}:length: characters.`;
  }
  return null;
}

/** Whether any rule has a percent or value that {@link ruleInputProblem} rejects. */
export function hasRuleInputProblem(definition: DashboardDefinition): boolean {
  return definition.ruleGroups.some((group) => group.rules.some((rule) => ruleInputProblem(rule)));
}

/** The definition the preview runs: unfinished rules left out, and groups that are left without rules. */
export interface AppliedDefinition {
  readonly definition: DashboardDefinition;
  /** Maps a problem of the applied definition back to the group and rule the editor shows. */
  readonly problems: (problems: readonly DashboardProblem[]) => DashboardProblem[];
}

export function appliedDefinition(definition: DashboardDefinition): AppliedDefinition {
  const kept = definition.ruleGroups
    .map((group, groupIndex) => ({
      groupIndex,
      rules: group.rules
        .map((rule, ruleIndex) => ({ rule, ruleIndex }))
        .filter(({ rule }) => !isUnfinished(rule)),
    }))
    .filter((group) => group.rules.length > 0);
  return {
    definition: {
      ...definition,
      ruleGroups: kept.map((group) => ({ rules: group.rules.map(({ rule }) => rule) })),
    },
    problems: (problems) =>
      problems.map((problem) => {
        const group = problem.group == null ? undefined : kept[problem.group];
        if (!group) return problem;
        const rule = problem.rule == null ? problem.rule : group.rules[problem.rule]?.ruleIndex;
        return { ...problem, group: group.groupIndex, rule };
      }),
  };
}

function defaultValue(field: DashboardField): string {
  return field.type === 'enum' ? (field.options[0]?.id ?? '') : '';
}

function updateRules(
  definition: DashboardDefinition,
  group: number,
  change: (rules: readonly DashboardRule[]) => DashboardRule[],
): DashboardDefinition {
  return {
    ...definition,
    ruleGroups: definition.ruleGroups.map((ruleGroup, at) =>
      at === group ? { rules: change(ruleGroup.rules) } : ruleGroup,
    ),
  };
}

function removeAt<T>(items: readonly T[], index: number): T[] {
  return items.filter((_, at) => at !== index);
}

/** Draft signals for the editor: what is edited, what was last saved, and whether they differ. */
export class DashboardEditorState {
  readonly draft = signal<DashboardDraft>(emptyDraft());
  private readonly saved = signal(serialize(emptyDraft()));
  readonly dirty = computed(() => serialize(this.draft()) !== this.saved());
  readonly definition = computed(() => toDefinition(this.draft().definition));
  /** The definition as a string, to compare definitions cheaply. */
  readonly definitionKey = computed(() => JSON.stringify(this.definition()));

  reset(draft: DashboardDraft): void {
    this.draft.set(draft);
    this.markSaved();
  }

  markSaved(): void {
    this.saved.set(serialize(this.draft()));
  }

  patch(changes: Partial<DashboardDraft>): void {
    this.draft.update((draft) => ({ ...draft, ...changes }));
  }

  updateDefinition(change: (definition: DashboardDefinition) => DashboardDefinition): void {
    this.draft.update((draft) => ({ ...draft, definition: change(draft.definition) }));
  }
}

function serialize(draft: DashboardDraft): string {
  return JSON.stringify(toRequest(draft));
}
