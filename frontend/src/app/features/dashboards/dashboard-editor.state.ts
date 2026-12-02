import { computed, signal } from '@angular/core';

import {
  Dashboard,
  DashboardDefinition,
  DashboardField,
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
    definition: dashboard.definition,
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

function normalizeTarget(target: DashboardRuleTarget): DashboardRuleTarget {
  if (target.field === undefined) return { value: target.value ?? '' };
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

/** A new rule on `field`: its first condition and an empty value (the first option for enums). */
export function newRule(field: DashboardField): DashboardRule {
  return {
    field: field.id,
    condition: field.conditions[0],
    target: { value: defaultValue(field) },
  };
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
    rule.target.field !== undefined && targetType === field.type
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
