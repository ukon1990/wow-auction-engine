import { DashboardDefinition, DashboardField, DashboardRule } from '@api/generated';

import { dashboard } from './dashboard-test-fixtures';
import {
  addColumn,
  addGroup,
  addRule,
  appliedDefinition,
  DashboardEditorState,
  draftOf,
  emptyDraft,
  isUnfinished,
  moveColumn,
  newRule,
  removeColumn,
  removeGroup,
  removeRule,
  ruleInputProblem,
  setSort,
  setSource,
  textRuleCount,
  toDefinition,
  updateRule,
  withField,
} from './dashboard-editor.state';

function field(overrides: Partial<DashboardField> = {}): DashboardField {
  return {
    id: 'price',
    type: 'gold',
    conditions: ['lt', 'gt'],
    gameVersions: ['retail'],
    requiresSignIn: false,
    sortable: true,
    options: [],
    ...overrides,
  };
}

function rule(overrides: Partial<DashboardRule> = {}): DashboardRule {
  return { field: 'price', condition: 'lt', target: { value: '100' }, ...overrides };
}

const market = (): DashboardDefinition => emptyDraft().definition;

describe('dashboard editor state', () => {
  it('starts a market draft with the default columns and no rules', () => {
    expect(market()).toEqual({
      source: 'market',
      ruleGroups: [],
      columns: ['item', 'price', 'quantity'],
    });
  });

  it('adds and removes rule groups', () => {
    const twoGroups = addGroup(addGroup(market(), rule()), rule({ field: 'quantity' }));

    expect(twoGroups.ruleGroups).toHaveLength(2);
    expect(removeGroup(twoGroups, 0).ruleGroups).toEqual([
      { rules: [rule({ field: 'quantity' })] },
    ]);
  });

  it('adds, updates and removes rules inside one group only', () => {
    const definition = addGroup(addGroup(market(), rule()), rule());

    const added = addRule(definition, 1, rule({ field: 'quantity' }));
    const updated = updateRule(added, 1, 1, rule({ field: 'tsmSoldPerDay' }));
    const removed = removeRule(updated, 1, 0);

    expect(added.ruleGroups[0].rules).toHaveLength(1);
    expect(updated.ruleGroups[1].rules[1].field).toBe('tsmSoldPerDay');
    expect(removed.ruleGroups[1].rules).toEqual([rule({ field: 'tsmSoldPerDay' })]);
  });

  it('adds, removes and moves columns, ignoring moves past either end', () => {
    const definition = addColumn(market(), 'tsmMarketValue');

    expect(definition.columns).toEqual(['item', 'price', 'quantity', 'tsmMarketValue']);
    expect(moveColumn(definition, 3, -1).columns).toEqual([
      'item',
      'price',
      'tsmMarketValue',
      'quantity',
    ]);
    expect(moveColumn(definition, 0, -1).columns).toEqual(definition.columns);
    expect(removeColumn(definition, 0).columns).toEqual(['price', 'quantity', 'tsmMarketValue']);
  });

  it('clears rules, columns and sort when the source changes', () => {
    const definition = setSort(addGroup(market(), rule()), { field: 'price', direction: 'asc' });

    expect(setSource('crafting')).toEqual({
      source: 'crafting',
      ruleGroups: [],
      columns: ['item', 'profession', 'reagentCost', 'outputPrice', 'profit', 'roi'],
    });
    expect(setSort(definition, undefined).sort).toBeUndefined();
  });

  it('sends a value or a field target, with the percent only when it is not 100', () => {
    const definition = addGroup(
      market(),
      rule({ target: { field: 'tsmMarketValue', percent: 100 } }),
    );
    const scaled = updateRule(
      definition,
      0,
      0,
      rule({ target: { field: 'vendorSellPrice', percent: 70 } }),
    );

    expect(toDefinition(definition).ruleGroups[0].rules[0].target).toEqual({
      field: 'tsmMarketValue',
    });
    expect(toDefinition(scaled).ruleGroups[0].rules[0].target).toEqual({
      field: 'vendorSellPrice',
      percent: 70,
    });
    expect(
      toDefinition(addGroup(market(), rule({ target: {} }))).ruleGroups[0].rules[0].target,
    ).toEqual({
      value: '',
    });
  });

  it('starts a new enum rule on the first option', () => {
    const quality = field({
      id: 'itemQuality',
      type: 'enum',
      conditions: ['eq'],
      options: [{ id: '3', name: 'Rare' }],
    });

    expect(newRule([quality])).toEqual({
      field: 'itemQuality',
      condition: 'eq',
      target: { value: '3' },
    });
  });

  it('starts a new rule on Price below an amount still to enter', () => {
    const fields = [field({ id: 'item', type: 'text', conditions: ['contains'] }), field()];

    expect(newRule(fields)).toEqual({ field: 'price', condition: 'lt', target: { value: '' } });
    expect(newRule([])).toBeUndefined();
  });

  it('loads targets the API sends with null members as value targets, unchanged on save', () => {
    const saved: DashboardDefinition = {
      source: 'market',
      ruleGroups: [
        {
          rules: [
            rule({ target: { value: '125000', field: null, percent: null } as never }),
            rule({ target: { value: null, field: 'tsmMarketValue', percent: 70 } as never }),
          ],
        },
      ],
      columns: ['item', 'price'],
    };
    const loaded = draftOf(dashboard({ definition: saved })).definition;

    expect(loaded.ruleGroups[0].rules.map((loadedRule) => loadedRule.target)).toEqual([
      { value: '125000' },
      { field: 'tsmMarketValue', percent: 70 },
    ]);
    expect(toDefinition(loaded)).toEqual(loaded);
  });

  it('leaves unfinished rules out of the preview and maps problems back to the shown rules', () => {
    const empty = rule({ target: { value: '' } });
    const definition = addGroup(addGroup(market(), empty), empty);
    const withRules = addRule(definition, 1, rule({ field: 'quantity' }));
    const applied = appliedDefinition(withRules);

    expect(isUnfinished(empty)).toBe(true);
    expect(applied.definition.ruleGroups).toEqual([{ rules: [rule({ field: 'quantity' })] }]);
    expect(
      applied.problems([{ group: 0, rule: 0, code: 'invalidValue', field: 'quantity' }]),
    ).toEqual([{ group: 1, rule: 1, code: 'invalidValue', field: 'quantity' }]);
  });

  it('checks percents and value lengths before they are sent', () => {
    expect(
      ruleInputProblem(rule({ target: { field: 'tsmMarketValue', percent: 1000 } })),
    ).toBeNull();
    expect(
      ruleInputProblem(rule({ target: { field: 'tsmMarketValue', percent: 1001 } })),
    ).toContain('1 to 1000');
    expect(ruleInputProblem(rule({ target: { field: 'tsmMarketValue', percent: 1.5 } }))).toContain(
      'whole',
    );
    expect(ruleInputProblem(rule({ target: { value: 'x'.repeat(101) } }))).toContain(
      '100 characters',
    );
  });

  it('keeps a fitting condition and field target when the field changes, and resets the rest', () => {
    const fields = [
      field(),
      field({ id: 'tsmMarketValue' }),
      field({ id: 'quantity', type: 'number', conditions: ['ge'] }),
    ];
    const compared = rule({ target: { field: 'tsmMarketValue', percent: 70 } });

    expect(withField(compared, field({ id: 'vendorSellPrice' }), fields)).toEqual({
      field: 'vendorSellPrice',
      condition: 'lt',
      target: { field: 'tsmMarketValue', percent: 70 },
    });
    expect(withField(compared, fields[2], fields)).toEqual({
      field: 'quantity',
      condition: 'ge',
      target: { value: '' },
    });
  });

  it('counts the text rules of every group', () => {
    const fields = [field({ id: 'item', type: 'text' })];
    const definition = addGroup(
      addGroup(market(), rule({ field: 'item' })),
      rule({ field: 'item' }),
    );

    expect(textRuleCount(definition, fields)).toBe(2);
  });

  describe('DashboardEditorState', () => {
    it('is dirty after an edit and clean again after saving', () => {
      const state = new DashboardEditorState();
      state.reset(emptyDraft());

      state.patch({ title: 'Cheap herbs' });
      expect(state.dirty()).toBe(true);

      state.markSaved();
      expect(state.dirty()).toBe(false);
    });

    it('is not dirty when an edit is undone', () => {
      const state = new DashboardEditorState();
      state.reset(emptyDraft());

      state.updateDefinition((definition) => addColumn(definition, 'expansion'));
      state.updateDefinition((definition) => removeColumn(definition, 3));

      expect(state.dirty()).toBe(false);
    });
  });
});
