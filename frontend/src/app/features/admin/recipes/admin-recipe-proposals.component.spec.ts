import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AddonDataApiService, RecipeProposal, RecipeProposalDetail } from '@api/generated';
import { ToastService } from '@core/services/toast.service';
import { of } from 'rxjs';
import { AdminRecipeProposalsComponent } from './admin-recipe-proposals.component';

const proposal = (recipeId: number, players: number, agreeing: number): RecipeProposal => ({
  recipeId,
  name: `Recipe ${recipeId}`,
  differsIn: ['missing'],
  players,
  agreeing,
  lastReported: '2026-12-01T10:00:00Z',
});

const detail: RecipeProposalDetail = {
  recipeId: 3,
  name: 'Recipe 3',
  gameVersion: 'forever',
  players: 3,
  fields: [{ field: 'reagent 2840', catalogue: '6', reported: '5', players: 2 }],
};

describe('AdminRecipeProposalsComponent', () => {
  let fixture: ComponentFixture<AdminRecipeProposalsComponent>;
  let api: Record<
    'getRecipeProposal' | 'applyRecipeProposal' | 'dismissRecipeProposal',
    ReturnType<typeof vitest.fn>
  >;
  let changed: ReturnType<typeof vitest.fn<() => void>>;

  beforeEach(async () => {
    api = {
      getRecipeProposal: vitest.fn().mockReturnValue(of(detail)),
      applyRecipeProposal: vitest.fn().mockReturnValue(of(null)),
      dismissRecipeProposal: vitest.fn().mockReturnValue(of(null)),
    };
    await TestBed.configureTestingModule({
      imports: [AdminRecipeProposalsComponent],
      providers: [
        { provide: AddonDataApiService, useValue: api },
        { provide: ToastService, useValue: { error: vitest.fn() } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(AdminRecipeProposalsComponent);
    fixture.componentRef.setInput('proposals', [
      proposal(1, 1, 1),
      proposal(2, 3, 3),
      proposal(3, 3, 2),
    ]);
    fixture.componentRef.setInput('gameVersion', 'forever');
    changed = vitest.fn<() => void>();
    fixture.componentInstance.changed.subscribe(changed);
    fixture.detectChanges();
  });

  afterEach(() => vitest.restoreAllMocks());

  it('lists how many players report each proposal and whether they agree', () => {
    const text = fixture.nativeElement.textContent;
    expect(text).toContain('○ 1 player');
    expect(text).toContain('● All agree');
    expect(text).toContain('◐ 2 of 3');
    expect(text).toContain('Missing in catalogue');
  });

  it('lists the most reported first and sorts by the clicked header', async () => {
    const recipes = () =>
      Array.from(
        fixture.nativeElement.querySelectorAll(
          'tbody tr td:first-child',
        ) as NodeListOf<HTMLElement>,
      ).map((cell) => cell.textContent?.replace(/\s+/g, ' ').trim());
    const header = Array.from(
      fixture.nativeElement.querySelectorAll('th') as NodeListOf<HTMLElement>,
    ).find((th) => th.textContent?.replace(/[↑↓↕]/, '').trim() === 'Recipe')!;
    expect(recipes()).toEqual(['Recipe 2 #2', 'Recipe 3 #3', 'Recipe 1 #1']);

    header.querySelector('button')!.click();
    await fixture.whenStable();

    expect(recipes()).toEqual(['Recipe 1 #1', 'Recipe 2 #2', 'Recipe 3 #3']);
    expect(header.getAttribute('aria-sort')).toBe('ascending');
  });

  it('shows the catalogue and game client values field by field', async () => {
    await openDetail();

    expect(api.getRecipeProposal).toHaveBeenCalledWith('forever', 3);
    const cells = Array.from(
      fixture.nativeElement.querySelectorAll('section td') as NodeListOf<HTMLElement>,
    ).map((cell) => cell.textContent?.trim());
    expect(cells).toEqual(['6', '5', '2']);
    expect(fixture.nativeElement.textContent).toContain(
      'Apply writes an override for Forever only',
    );
  });

  it('applies the proposal only after confirmation and reports the change', async () => {
    await openDetail();
    const confirm = vitest.spyOn(window, 'confirm').mockReturnValueOnce(false);

    button('Apply as override').click();
    expect(api.applyRecipeProposal).not.toHaveBeenCalled();

    confirm.mockReturnValueOnce(true);
    button('Apply as override').click();
    await fixture.whenStable();

    expect(api.applyRecipeProposal).toHaveBeenCalledWith('forever', 3);
    expect(changed).toHaveBeenCalledOnce();
  });

  it('dismisses the proposal after confirmation', async () => {
    await openDetail();
    vitest.spyOn(window, 'confirm').mockReturnValue(true);

    button('Dismiss').click();
    await fixture.whenStable();

    expect(api.dismissRecipeProposal).toHaveBeenCalledWith('forever', 3);
    expect(changed).toHaveBeenCalledOnce();
  });

  async function openDetail(): Promise<void> {
    button('Recipe 3 #3').click();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function button(text: string): HTMLButtonElement {
    return Array.from(
      fixture.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>,
    ).find((candidate) => candidate.textContent?.replace(/\s+/g, ' ').trim() === text)!;
  }
});
