import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { DashboardField, DashboardRule } from '@api/generated';

import { DashboardRuleRowComponent } from './dashboard-rule-row.component';

const goldField = (id: string): DashboardField => ({
  id,
  type: 'gold',
  conditions: ['lt', 'gt'],
  gameVersions: ['retail'],
  requiresSignIn: false,
  sortable: true,
  options: [],
});
const fields = [goldField('price'), goldField('tsmMarketValue')];

describe('DashboardRuleRowComponent', () => {
  function render(rule: DashboardRule) {
    TestBed.configureTestingModule({ imports: [DashboardRuleRowComponent] });
    const fixture = TestBed.createComponent(DashboardRuleRowComponent);
    fixture.componentRef.setInput('rule', rule);
    fixture.componentRef.setInput('fields', fields);
    fixture.componentRef.setInput('groupIndex', 0);
    fixture.componentRef.setInput('ruleIndex', 0);
    const changes = vi.fn();
    fixture.componentInstance.ruleChange.subscribe(changes);
    fixture.detectChanges();
    return { fixture, changes, page: fixture.nativeElement as HTMLElement };
  }

  function type(page: HTMLElement, label: string, text: string): void {
    const input = Array.from(page.querySelectorAll('input')).find(
      (candidate) =>
        page.querySelector(`label[for="${candidate.id}"]`)?.textContent?.trim() === label,
    )!;
    input.value = text;
    input.dispatchEvent(new Event('input'));
  }

  it('stores a typed gold value as copper', () => {
    const { page, changes } = render({ field: 'price', condition: 'lt', target: { value: '' } });

    type(page, 'Value', '12.5g');

    expect(changes).toHaveBeenLastCalledWith({
      field: 'price',
      condition: 'lt',
      target: { value: '125000' },
    });
  });

  function choose(page: HTMLElement, label: string, value: string): void {
    const select = Array.from(page.querySelectorAll('select')).find(
      (candidate) =>
        page.querySelector(`label[for="${candidate.id}"]`)?.textContent?.trim() === label,
    )!;
    select.value = value;
    select.dispatchEvent(new Event('change'));
  }

  it('compares to another field at 100 % and back to an amount', () => {
    const { fixture, page, changes } = render({
      field: 'price',
      condition: 'lt',
      target: { value: '125000' },
    });

    choose(page, 'Compare to', 'tsmMarketValue');
    expect(changes).toHaveBeenLastCalledWith({
      field: 'price',
      condition: 'lt',
      target: { field: 'tsmMarketValue', percent: 100 },
    });

    fixture.componentRef.setInput('rule', changes.mock.lastCall?.[0]);
    fixture.detectChanges();
    choose(page, 'Compare to', '');
    expect(changes).toHaveBeenLastCalledWith({
      field: 'price',
      condition: 'lt',
      target: { value: '' },
    });
  });

  it('shows the condition as its symbol and names it in full in the list', () => {
    const { page } = render({ field: 'price', condition: 'lt', target: { value: '' } });

    expect(page.querySelector('select + span[aria-hidden="true"]')?.textContent?.trim()).toBe('<');
    expect(
      Array.from(page.querySelectorAll('option')).map((option) => option.textContent?.trim()),
    ).toContain('less than (<)');
  });

  it('caps the value at 100 characters', () => {
    const { page } = render({ field: 'price', condition: 'lt', target: { value: '' } });

    expect(page.querySelector('input')?.getAttribute('maxlength')).toBe('100');
  });

  it('marks a percent outside 1 to 1000 next to the rule', () => {
    const { page } = render({
      field: 'price',
      condition: 'lt',
      target: { field: 'tsmMarketValue', percent: 0 },
    });

    const percent = page.querySelector('input');
    expect(page.querySelector('#rule-g0-r0-problem')?.textContent).toContain(
      'Enter a whole percent from 1 to 1000.',
    );
    expect(percent?.getAttribute('aria-invalid')).toBe('true');
    expect(percent?.getAttribute('aria-describedby')).toContain('rule-g0-r0-problem');
  });

  it('passes a typed percent on, also when it is not a number', () => {
    const { page, changes } = render({
      field: 'price',
      condition: 'lt',
      target: { field: 'tsmMarketValue', percent: 100 },
    });

    type(page, '% of', '90');
    expect(changes).toHaveBeenLastCalledWith(
      expect.objectContaining({ target: { field: 'tsmMarketValue', percent: 90 } }),
    );

    type(page, '% of', 'abc');
    expect(changes.mock.lastCall?.[0].target.percent).toBeNaN();
  });
});
