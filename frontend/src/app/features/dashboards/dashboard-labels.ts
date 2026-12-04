import {
  Dashboard,
  DashboardField,
  DashboardProblem,
  DashboardRule,
  DashboardRuleTarget,
  Realm,
} from '@api/generated';
import { gameVersionOf, gameVersionOptions, realmDisplayName } from '@core/utils/forever-realm';
import { formatCopperCurrency } from '@ui';

type Labels = Readonly<Record<string, () => string>>;

const FIELD_LABELS: Labels = {
  item: () => $localize`:@@dashboard.field.item:Item`,
  price: () => $localize`:@@dashboard.field.price:Price`,
  quantity: () => $localize`:@@dashboard.field.quantity:Quantity`,
  marketValue: () => $localize`:@@dashboard.field.marketValue:Market value`,
  otherFactionPrice: () =>
    $localize`:@@dashboard.field.otherFactionPrice:Lowest price on other factions`,
  usualPrice: () => $localize`:@@dashboard.field.usualPrice:Usual price`,
  vendorSellPrice: () => $localize`:@@dashboard.field.vendorSellPrice:Vendor sell price`,
  itemQuality: () => $localize`:@@dashboard.field.itemQuality:Quality`,
  itemClass: () => $localize`:@@dashboard.field.itemClass:Item class`,
  itemSubclass: () => $localize`:@@dashboard.field.itemSubclass:Item subclass`,
  expansion: () => $localize`:@@dashboard.field.expansion:Expansion`,
  saleRate: () => $localize`:@@dashboard.field.saleRate:Sale rate`,
  soldPerDay: () => $localize`:@@dashboard.field.soldPerDay:Sold per day`,
  tsmMarketValue: () => $localize`:@@dashboard.field.tsmMarketValue:Market value (TSM)`,
  tsmHistorical: () => $localize`:@@dashboard.field.tsmHistorical:Historical price (TSM)`,
  tsmSaleRate: () => $localize`:@@dashboard.field.tsmSaleRate:Sale rate (TSM)`,
  tsmSoldPerDay: () => $localize`:@@dashboard.field.tsmSoldPerDay:Sold per day (TSM)`,
  profit: () => $localize`:@@dashboard.field.profit:Profit`,
  roi: () => $localize`:@@dashboard.field.roi:ROI`,
  reagentCost: () => $localize`:@@dashboard.field.reagentCost:Reagent cost`,
  outputPrice: () => $localize`:@@dashboard.field.outputPrice:Sell price`,
  outputListingAgeHours: () =>
    $localize`:@@dashboard.field.outputListingAgeHours:Hours as cheapest listing`,
  craftedQuantity: () => $localize`:@@dashboard.field.craftedQuantity:Crafted quantity`,
  profession: () => $localize`:@@dashboard.field.profession:Profession`,
  knownRecipe: () => $localize`:@@dashboard.field.knownRecipe:Known recipe`,
};

const CONDITION_LABELS: Labels = {
  gt: () => $localize`:@@dashboard.condition.gt:greater than (>)`,
  ge: () => $localize`:@@dashboard.condition.ge:at least (≥)`,
  eq: () => $localize`:@@dashboard.condition.eq:equal to (=)`,
  le: () => $localize`:@@dashboard.condition.le:at most (≤)`,
  lt: () => $localize`:@@dashboard.condition.lt:less than (<)`,
  ne: () => $localize`:@@dashboard.condition.ne:not equal to (≠)`,
  contains: () => $localize`:@@dashboard.condition.contains:contains`,
  notContains: () => $localize`:@@dashboard.condition.notContains:does not contain`,
};

const CONDITION_SYMBOLS: Labels = {
  gt: () => '>',
  ge: () => '≥',
  eq: () => '=',
  le: () => '≤',
  lt: () => '<',
  ne: () => '≠',
  contains: () => $localize`:@@dashboard.conditionShort.contains:contains`,
  notContains: () => $localize`:@@dashboard.conditionShort.notContains:doesn't contain`,
};

const SOURCE_LABELS: Labels = {
  market: () => $localize`:@@dashboard.source.market:Market`,
  crafting: () => $localize`:@@dashboard.source.crafting:Crafting`,
};

const KNOWN_RECIPE_LABELS: Labels = {
  true: () => $localize`:@@dashboard.knownRecipe.true:Yes`,
  false: () => $localize`:@@dashboard.knownRecipe.false:No`,
};

const label = (labels: Labels, id: string): string => labels[id]?.() ?? id;

export const fieldLabel = (id: string): string => label(FIELD_LABELS, id);
export const conditionLabel = (id: string): string => label(CONDITION_LABELS, id);
/** The short form a closed condition select shows, such as "<". */
export const conditionSymbol = (id: string): string => label(CONDITION_SYMBOLS, id);
export const sourceLabel = (id: string): string => label(SOURCE_LABELS, id);
export const sourceOptions = (): { id: string; label: string }[] =>
  Object.keys(SOURCE_LABELS).map((id) => ({ id, label: sourceLabel(id) }));

/** Enum option name: knownRecipe options are labelled here, the others come named from the API. */
export function optionLabel(field: DashboardField | undefined, optionId: string): string {
  if (field?.id === 'knownRecipe') return label(KNOWN_RECIPE_LABELS, optionId);
  return field?.options.find((option) => option.id === optionId)?.name ?? optionId;
}

/** "Draenor (EU)", or "MoP Classic · Everlook (US)". */
export function realmLabel(realm: Realm | null): string {
  return realm ? `${realmDisplayName(realm)} (${realm.region.toUpperCase()})` : '';
}

export function gameVersionLabel(version: Realm.GameVersionEnum): string {
  return gameVersionOptions().find((option) => option.id === version)?.label ?? version;
}

/** The realm's game version when the dashboard uses a field it lacks (crafting on MoP Classic), else null. */
export function unsupportedVersion(dashboard: Dashboard, realm: Realm | null): string | null {
  const version = gameVersionOf(realm);
  return dashboard.gameVersions.includes(version) ? null : gameVersionLabel(version);
}

export const noRowsMessage = (): string => $localize`:@@dashboard.noRows:No items match right now.`;

/** What to enter for a rule's value or column, by the rule's field type. */
export function ruleInputHint(field: DashboardField | undefined, comparesField: boolean): string {
  if (comparesField) return $localize`:@@dashboard.rule.pickColumn:Pick a column to compare with.`;
  switch (field?.type) {
    case 'gold':
      return $localize`:@@dashboard.rule.enterGold:Enter an amount such as 12g 50s.`;
    case 'number':
      return $localize`:@@dashboard.rule.enterNumber:Enter a number such as 5.`;
    case 'percent':
      return $localize`:@@dashboard.rule.enterPercent:Enter a percent such as 25.`;
    case 'text':
      return $localize`:@@dashboard.rule.enterText:Enter a word to look for.`;
    default:
      return $localize`:@@dashboard.rule.pickValue:Pick a value.`;
  }
}

/** Message for a preview problem; rule and group numbers count from 1. */
export function problemMessage(problem: DashboardProblem): string {
  const field = fieldLabel(problem.field ?? '');
  if (problem.group == null) {
    return $localize`:@@dashboard.problem.ignored:${field}:field: cannot be used here and is ignored.`;
  }
  const group = problem.group + 1;
  if (problem.rule == null) {
    return $localize`:@@dashboard.problem.emptyGroup:Group ${group}:group: has no rules and is left out.`;
  }
  const rule = problem.rule + 1;
  switch (problem.code) {
    case 'unknownField':
      return $localize`:@@dashboard.problem.unknownField:Rule ${rule}:rule:: unknown field ${field}:field:. Group ${group}:group: is left out until it is fixed.`;
    case 'fieldUnavailable':
      return $localize`:@@dashboard.problem.fieldUnavailable:Rule ${rule}:rule:: ${field}:field: is not available on this realm or needs sign-in. Group ${group}:group: is left out until it is fixed.`;
    default:
      return $localize`:@@dashboard.problem.invalidValue:Rule ${rule}:rule:: check the condition and value. Group ${group}:group: is left out until it is fixed.`;
  }
}

/** A rule in words, such as "Price less than (<) 90% of Market value (TSM)". */
export function describeRule(rule: DashboardRule, fields: readonly DashboardField[]): string {
  const field = fields.find((candidate) => candidate.id === rule.field);
  return `${fieldLabel(rule.field)} ${conditionLabel(rule.condition)} ${describeTarget(rule.target, field)}`;
}

function describeTarget(target: DashboardRuleTarget, field: DashboardField | undefined): string {
  if (target.field) {
    const percent = target.percent ?? 100;
    const name = fieldLabel(target.field);
    return percent === 100 ? name : `${percent}% ${$localize`:@@dashboard.rule.of:of`} ${name}`;
  }
  const value = target.value ?? '';
  if (field?.type === 'gold' && /^\d+$/.test(value)) return formatCopperCurrency(Number(value));
  if (field?.type === 'enum') return optionLabel(field, value);
  return field?.type === 'percent' ? `${value}%` : value;
}

/** "3 days ago" in the app's format locale. */
export function relativeTime(iso: string, now: number, locale: string): string {
  const seconds = (Date.parse(iso) - now) / 1000;
  const units: [Intl.RelativeTimeFormatUnit, number][] = [
    ['year', 31_536_000],
    ['month', 2_592_000],
    ['week', 604_800],
    ['day', 86_400],
    ['hour', 3_600],
    ['minute', 60],
  ];
  const format = new Intl.RelativeTimeFormat(locale, { numeric: 'auto' });
  const [unit, size] = units.find(([, unitSeconds]) => Math.abs(seconds) >= unitSeconds) ?? [
    'second',
    1,
  ];
  return format.format(Math.round(seconds / size), unit);
}
