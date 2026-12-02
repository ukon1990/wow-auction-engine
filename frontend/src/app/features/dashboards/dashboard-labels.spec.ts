import { DashboardField } from '@api/generated';

import { dashboard, testRealm } from './dashboard-test-fixtures';
import { describeRule, problemMessage, relativeTime, unsupportedVersion } from './dashboard-labels';

const price: DashboardField = {
  id: 'price',
  type: 'gold',
  conditions: ['lt'],
  gameVersions: ['retail'],
  requiresSignIn: false,
  sortable: true,
  options: [],
};

describe('dashboard labels', () => {
  it('words preview problems with rule and group numbers from 1', () => {
    expect(problemMessage({ group: 1, rule: 0, code: 'unknownField', field: 'price' })).toBe(
      'Rule 1: unknown field Price. Group 2 is left out until it is fixed.',
    );
    expect(problemMessage({ group: 0, code: 'invalidValue', field: null })).toBe(
      'Group 1 has no rules and is left out.',
    );
    expect(problemMessage({ code: 'fieldUnavailable', field: 'profit' })).toBe(
      'Profit cannot be used here and is ignored.',
    );
  });

  it('describes value and field rules', () => {
    expect(
      describeRule({ field: 'price', condition: 'lt', target: { value: '125000' } }, [price]),
    ).toBe('Price less than (<) 12g 50s');
    expect(
      describeRule(
        { field: 'price', condition: 'lt', target: { field: 'tsmMarketValue', percent: 90 } },
        [price],
      ),
    ).toBe('Price less than (<) 90% of Market value (TSM)');
  });

  it('says how long ago a time was', () => {
    const now = Date.parse('2026-11-04T10:00:00Z');

    expect(relativeTime('2026-11-01T10:00:00Z', now, 'en')).toBe('3 days ago');
    expect(relativeTime('2026-11-04T09:59:50Z', now, 'en')).toBe('10 seconds ago');
  });

  it('names the game version a dashboard does not work on', () => {
    const crafting = dashboard({ gameVersions: ['retail', 'forever'] });

    expect(unsupportedVersion(crafting, testRealm)).toBeNull();
    expect(unsupportedVersion(crafting, { ...testRealm, gameVersion: 'classic' })).toBe(
      'MoP Classic',
    );
  });
});
