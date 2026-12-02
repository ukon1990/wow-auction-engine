import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { DashboardField, DashboardProblem, DashboardRows, Realm } from '@api/generated';
import { LocaleService } from '@core/services/locale.service';

import { DashboardEditorComponent } from './dashboard-editor.component';
import { DashboardEditorState, emptyDraft, removeGroup } from './dashboard-editor.state';
import { PREVIEW_DEBOUNCE_MS } from './dashboard-preview';
import { testRealm } from './dashboard-test-fixtures';
import { DashboardService } from './dashboard.service';

const fields: DashboardField[] = [
  {
    id: 'quantity',
    type: 'number',
    conditions: ['ge', 'lt'],
    gameVersions: ['retail', 'forever', 'classic'],
    requiresSignIn: false,
    sortable: true,
    options: [],
  },
];

function previewRows(problems: DashboardProblem[] = []): DashboardRows {
  return {
    source: 'market',
    marketRows: [],
    page: { page: 0, pageSize: 25, totalItems: 0, totalPages: 0 },
    problems,
  };
}

describe('DashboardEditorComponent', () => {
  let preview: ReturnType<typeof vi.fn>;
  let state: DashboardEditorState;

  function render(realm: Realm = testRealm) {
    TestBed.configureTestingModule({
      imports: [DashboardEditorComponent],
      providers: [
        provideRouter([]),
        { provide: DashboardService, useValue: { fields: () => of(fields), preview } },
        { provide: LocaleService, useValue: { formatLocale: () => 'en' } },
      ],
    });
    const fixture = TestBed.createComponent(DashboardEditorComponent);
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('testRealm', realm);
    fixture.componentRef.setInput('backLink', ['/']);
    fixture.detectChanges();
    return fixture;
  }

  function settle(fixture: ReturnType<typeof render>): HTMLElement {
    TestBed.tick();
    vi.advanceTimersByTime(PREVIEW_DEBOUNCE_MS);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    vi.useFakeTimers();
    preview = vi.fn(() => of(previewRows()));
    state = new DashboardEditorState();
    const draft = emptyDraft();
    state.reset({
      ...draft,
      definition: {
        ...draft.definition,
        ruleGroups: [{ rules: [{ field: 'quantity', condition: 'ge', target: { value: 'x' } }] }],
      },
    });
  });

  afterEach(() => vi.useRealTimers());

  it('previews the definition on the test realm once the edits settle', () => {
    const fixture = render();
    expect(preview).not.toHaveBeenCalled();

    settle(fixture);

    expect(preview).toHaveBeenCalledExactlyOnceWith(state.definition(), testRealm, 0);
  });

  it('shows a rule problem under its rule and links it to the rule controls', () => {
    preview.mockReturnValue(
      of(previewRows([{ group: 0, rule: 0, code: 'invalidValue', field: 'quantity' }])),
    );
    const page = settle(render());

    const problem = page.querySelector('#rule-g0-r0-problem');
    const fieldSelect = page.querySelector('[data-rule="g0-r0"] select');
    expect(problem?.textContent).toContain(
      'Rule 1: check the condition and value. Group 1 is left out',
    );
    expect(fieldSelect?.getAttribute('aria-describedby')).toContain('rule-g0-r0-problem');
    expect(fieldSelect?.getAttribute('aria-invalid')).toBe('true');
    expect(page.textContent).toContain('Every group is left out');
  });

  it('asks for a title instead of saving an untitled dashboard', () => {
    const fixture = render();
    const saved = vi.fn();
    fixture.componentInstance.save.subscribe(saved);
    const page = fixture.nativeElement as HTMLElement;

    Array.from(page.querySelectorAll('button'))
      .find((button) => button.textContent?.trim() === 'Save')
      ?.click();
    fixture.detectChanges();

    expect(saved).not.toHaveBeenCalled();
    expect(page.textContent).toContain('Enter a title.');
  });

  it('disables the crafting source on MoP Classic and says why', () => {
    const page = render({ ...testRealm, gameVersion: 'classic' }).nativeElement as HTMLElement;

    const crafting = Array.from(page.querySelectorAll('button')).find(
      (button) => button.textContent?.trim() === 'Crafting',
    );
    expect(crafting?.disabled).toBe(true);
    expect(page.querySelector('#dashboard-source-hint')?.textContent).toContain(
      'Crafting is not available on MoP Classic.',
    );
  });

  it('clears rule problems while the changed definition is not previewed yet', () => {
    preview.mockReturnValue(
      of(previewRows([{ group: 0, rule: 0, code: 'invalidValue', field: 'quantity' }])),
    );
    const fixture = render();
    settle(fixture);

    state.updateDefinition((definition) => removeGroup(definition, 0));
    state.updateDefinition((definition) => ({
      ...definition,
      ruleGroups: [{ rules: [{ field: 'quantity', condition: 'lt', target: { value: '5' } }] }],
    }));
    TestBed.tick();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('#rule-g0-r0-problem')).toBeNull();
  });

  it('marks a too long value next to its rule and neither previews nor saves it', () => {
    state.patch({ title: 'Long' });
    state.updateDefinition((definition) => ({
      ...definition,
      ruleGroups: [
        { rules: [{ field: 'quantity', condition: 'ge', target: { value: '1'.repeat(101) } }] },
      ],
    }));
    const fixture = render();
    const saved = vi.fn();
    fixture.componentInstance.save.subscribe(saved);
    const page = settle(fixture);

    Array.from(page.querySelectorAll('button'))
      .find((button) => button.textContent?.trim() === 'Save')
      ?.click();
    fixture.detectChanges();

    expect(preview).not.toHaveBeenCalled();
    expect(saved).not.toHaveBeenCalled();
    expect(page.querySelector('#rule-g0-r0-problem')?.textContent).toContain(
      'A value has at most 100 characters.',
    );
    expect(page.querySelector('[data-rule="g0-r0"] input')?.getAttribute('aria-invalid')).toBe(
      'true',
    );
    expect(page.textContent).toContain('Fix the marked rules before saving.');
    expect(page.textContent).toContain('Fix the marked rules to update the result.');
  });
});
