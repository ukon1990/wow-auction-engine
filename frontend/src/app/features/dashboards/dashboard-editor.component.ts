import { isPlatformBrowser } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { rxResource, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { EMPTY, filter, Subject, tap } from 'rxjs';

import { DashboardRequest, DashboardRule, DashboardSort, Realm } from '@api/generated';
import { hasCrafting } from '@core/utils/forever-realm';
import {
  CheckboxInputComponent,
  EE_FORMAT_LOCALE,
  PillToggleComponent,
  SelectInputComponent,
  SymbolIconComponent,
  TextInputComponent,
} from '@ui';

import { DashboardColumnsEditorComponent } from './dashboard-columns-editor.component';
import {
  addColumn,
  addGroup,
  addRule,
  appliedDefinition,
  DASHBOARD_LIMITS,
  DashboardEditorState,
  DashboardSource,
  hasRuleInputProblem,
  isUnfinished,
  moveColumn,
  newRule,
  removeColumn,
  removeGroup,
  removeRule,
  setSort,
  setSource,
  textRuleCount,
  toRequest,
  updateRule,
} from './dashboard-editor.state';
import { fieldLabel, problemMessage, sourceOptions } from './dashboard-labels';
import { dashboardPreview, PreviewState } from './dashboard-preview';
import { DashboardResultPanelComponent } from './dashboard-result-panel.component';
import { DashboardRuleGroupComponent } from './dashboard-rule-group.component';
import { DashboardSaveErrors, DashboardService } from './dashboard.service';
import { DASHBOARD_BUTTON } from './dashboard-styles';
import { DashboardTagInputComponent } from './dashboard-tag-input.component';

/**
 * The dashboard form and its live result, shared by the user and admin editors. The page owns the state, saving
 * and navigation; this component edits the draft and previews it on `testRealm`.
 */
@Component({
  selector: 'app-dashboard-editor',
  host: { class: 'flex min-w-0 flex-col gap-element-gap' },
  imports: [
    CheckboxInputComponent,
    DashboardColumnsEditorComponent,
    DashboardResultPanelComponent,
    DashboardRuleGroupComponent,
    DashboardTagInputComponent,
    PillToggleComponent,
    SelectInputComponent,
    SymbolIconComponent,
    TextInputComponent,
  ],
  templateUrl: './dashboard-editor.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardEditorComponent {
  readonly state = input.required<DashboardEditorState>();
  readonly mode = input<'user' | 'admin'>('user');
  readonly testRealm = input.required<Realm | null>();
  readonly saveErrors = input<DashboardSaveErrors>({});
  readonly save = output<DashboardRequest>();

  private readonly service = inject(DashboardService);
  private readonly formatLocale = inject(EE_FORMAT_LOCALE);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly retry$ = new Subject<void>();
  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly limits = DASHBOARD_LIMITS;
  protected readonly titleError = signal('');

  protected readonly draft = computed(() => this.state().draft());
  protected readonly definition = computed(() => this.state().definition());
  protected readonly source = computed(() => this.definition().source);
  protected readonly craftingAvailable = computed(() => hasCrafting(this.testRealm()));
  protected readonly sourceOptions = computed(() =>
    sourceOptions().map((option) => ({
      ...option,
      disabled: option.id === 'crafting' && !this.craftingAvailable(),
    })),
  );
  protected readonly directionOptions = [
    { id: 'asc', label: $localize`:@@dashboard.sort.asc:Ascending` },
    { id: 'desc', label: $localize`:@@dashboard.sort.desc:Descending` },
  ];

  private readonly fieldsResource = rxResource({
    params: () => ({ source: this.source(), realm: this.testRealm() }),
    stream: ({ params }) => this.service.fields(params.source, params.realm),
  });
  protected readonly fields = computed(() =>
    this.fieldsResource.hasValue() ? this.fieldsResource.value() : [],
  );
  protected readonly sortOptions = computed(() => [
    { id: '', label: $localize`:@@dashboard.sort.none:Item name (default)` },
    ...this.fields()
      .filter((field) => field.sortable)
      .map((field) => ({ id: field.id, label: fieldLabel(field.id) })),
  ]);
  protected readonly groupsFull = computed(
    () => this.definition().ruleGroups.length >= DASHBOARD_LIMITS.groups,
  );
  protected readonly textRulesFull = computed(
    () => textRuleCount(this.definition(), this.fields()) >= DASHBOARD_LIMITS.textRules,
  );

  private readonly page = linkedSignal({
    source: () => this.state().definitionKey(),
    computation: () => 0,
  });
  /** Rules with a percent or value the API rejects are marked locally and not sent. */
  protected readonly invalidRules = computed(() => hasRuleInputProblem(this.definition()));
  protected readonly unfinishedRules = computed(() =>
    this.definition().ruleGroups.some((group) => group.rules.some(isUnfinished)),
  );
  /** Set by a save attempt: from then on the rules message follows the current rules. */
  private readonly submitted = signal(false);
  protected readonly rulesError = computed(() => {
    if (!this.submitted()) return '';
    if (this.invalidRules())
      return $localize`:@@dashboard.save.rulesInvalid:Fix the marked rules before saving.`;
    return this.unfinishedRules()
      ? $localize`:@@dashboard.save.rulesUnfinished:Enter a value for each rule, or remove it.`
      : '';
  });
  /** Unfinished rules are left out of the preview; their problems map back to the rows shown. */
  private readonly applied = computed(() => appliedDefinition(this.definition()));
  protected readonly appliedDefinition = computed(() => this.applied().definition);
  private readonly appliedKey = computed(() => JSON.stringify(this.appliedDefinition()));
  private readonly previewRequests = computed(() => ({
    definition: this.appliedDefinition(),
    key: this.appliedKey(),
    realm: this.testRealm(),
    page: this.page(),
  }));
  protected readonly preview = toSignal(
    this.browser
      ? dashboardPreview(
          toObservable(this.previewRequests).pipe(
            filter((request) => request.realm !== null && !hasRuleInputProblem(request.definition)),
          ),
          (request) =>
            this.service
              .preview(request.definition, request.realm as Realm, request.page)
              .pipe(tap(() => this.previewedDefinition.set(request.key))),
          this.retry$,
        )
      : EMPTY,
    { initialValue: { status: 'loading' } as PreviewState },
  );
  /** The last rows that loaded, kept (dimmed) while the next preview runs. */
  protected readonly result = linkedSignal<PreviewState, { rows: PreviewRows; at: number } | null>({
    source: this.preview,
    computation: (state, previous) =>
      state.status === 'ready' ? { rows: state.rows, at: Date.now() } : (previous?.value ?? null),
  });
  protected readonly resultTotal = computed(() =>
    new Intl.NumberFormat(this.formatLocale()).format(this.result()?.rows.page.totalItems ?? 0),
  );
  /** The definition the shown rows belong to; its problems are shown only while it is still the current one. */
  private readonly previewedDefinition = signal('');
  private readonly problems = computed(() => {
    return this.previewedDefinition() === this.appliedKey()
      ? this.applied().problems(this.result()?.rows.problems ?? [])
      : [];
  });
  protected readonly columnProblems = computed(() =>
    this.unplacedProblems((field) => this.definition().columns.includes(field)),
  );
  protected readonly sortProblems = computed(() =>
    this.unplacedProblems((field) => field === this.definition().sort?.field),
  );

  protected groupProblems(group: number) {
    return this.problems().filter((problem) => problem.group === group);
  }

  protected onTitle(title: string): void {
    this.titleError.set('');
    this.state().patch({ title });
  }

  protected onDescription(event: Event): void {
    this.state().patch({ description: (event.target as HTMLTextAreaElement).value });
  }

  protected onSource(source: string): void {
    if (source !== this.source())
      this.state().updateDefinition(() => setSource(source as DashboardSource));
  }

  protected addGroup(): void {
    const rule = newRule(this.fields());
    if (rule) this.state().updateDefinition((definition) => addGroup(definition, rule));
  }

  protected removeGroup(group: number): void {
    this.state().updateDefinition((definition) => removeGroup(definition, group));
  }

  protected addRule(group: number): void {
    const rule = newRule(this.fields());
    if (rule) this.state().updateDefinition((definition) => addRule(definition, group, rule));
  }

  protected removeRule(group: number, index: number): void {
    this.state().updateDefinition((definition) => removeRule(definition, group, index));
  }

  protected changeRule(group: number, change: { index: number; rule: DashboardRule }): void {
    this.state().updateDefinition((definition) =>
      updateRule(definition, group, change.index, change.rule),
    );
  }

  protected addColumn(fieldId: string): void {
    this.state().updateDefinition((definition) => addColumn(definition, fieldId));
  }

  protected removeColumn(index: number): void {
    this.state().updateDefinition((definition) => removeColumn(definition, index));
  }

  protected moveColumn(move: { index: number; offset: -1 | 1 }): void {
    this.state().updateDefinition((definition) => moveColumn(definition, move.index, move.offset));
  }

  protected onSortField(field: string): void {
    const direction = this.definition().sort?.direction ?? 'desc';
    this.state().updateDefinition((definition) =>
      setSort(definition, field ? { field, direction } : undefined),
    );
  }

  protected onSortDirection(direction: string): void {
    const sort = this.definition().sort;
    if (!sort) return;
    this.state().updateDefinition((definition) =>
      setSort(definition, { ...sort, direction: direction as DashboardSort.DirectionEnum }),
    );
  }

  protected retry(): void {
    this.retry$.next();
  }

  protected goToPage(page: number): void {
    this.page.set(page);
  }

  /** Saves when the title and rules are complete; else shows what is missing and focuses it. */
  submit(): void {
    if (!this.draft().title.trim()) {
      this.titleError.set($localize`:@@dashboard.save.titleRequired:Enter a title.`);
      this.focusAfterRender('#dashboard-title input');
      return;
    }
    this.submitted.set(true);
    if (this.rulesError()) {
      this.focusAfterRender('#dashboard-rules-error');
      return;
    }
    this.save.emit(toRequest(this.draft()));
  }

  /** Phones: jumps from the form to the result below it. */
  protected showResult(): void {
    const result = this.host.nativeElement.querySelector<HTMLElement>('#dashboard-result');
    result?.scrollIntoView?.({ block: 'start' });
    result?.focus({ preventScroll: true });
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(
      () => {
        const target = this.host.nativeElement.querySelector<HTMLElement>(selector);
        target?.scrollIntoView?.({ block: 'center' });
        target?.focus({ preventScroll: true });
      },
      { injector: this.injector },
    );
  }

  private unplacedProblems(belongsHere: (field: string) => boolean): string[] {
    return this.problems()
      .filter((problem) => problem.group == null && belongsHere(problem.field ?? ''))
      .map(problemMessage);
  }
}

type PreviewRows = Extract<PreviewState, { status: 'ready' }>['rows'];
