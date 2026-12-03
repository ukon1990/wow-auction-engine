import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import {
  AdminProfessionApiService,
  NormalizedAuctionHelperProfessionInspection,
  NormalizedAuctionHelperTalentTree,
  NormalizedAuctionHelperTalents,
} from '@api/generated';
import { ToastService } from '@core/services/toast.service';
import { gameVersionOptions } from '@core/utils/forever-realm';
import {
  PageFrameComponent,
  PaginationState,
  SearchInputComponent,
  SelectInputComponent,
  TableComponent,
} from '@ui';
import {
  ProfessionSkillTreeEditor,
  SkillTreeGraphTree,
} from '../../profile/professions/profession-skill-tree-editor.component';
import {
  AuctionHelperLocalPreview,
  CORE_FILE_NAMES,
  PROFESSIONS_FILE_NAMES,
  gameVersionErrorMessage,
  processAuctionHelperFilesInWorker,
} from '../../../utilities/process';
import {
  createProfessionRecipeColumns,
  ProfessionRecipeRow,
} from './profession-recipe-table.columns';

const RECIPE_PAGE_SIZE = 50;

export type SavedVariablesFiles = {
  auctionHelper: File | null;
  professions: File | null;
  ignoredCount: number;
};

type SavedVariablesSelection =
  { files: SavedVariablesFiles; error: null } | { files: SavedVariablesFiles; error: 'duplicate' };

export type ProfessionRecipeOverview = Readonly<{
  professionId: number;
  name: string;
  characterCount: number;
  recipeCount: number;
  talents: NormalizedAuctionHelperTalents | null;
  recipes: readonly Readonly<{
    recipeId: number;
    name: string;
    craftedItemId?: number;
    reagentSlotCount: number;
    baseDifficulty?: number;
  }>[];
}>;

@Component({
  selector: 'app-profession-talent-trees-page',
  imports: [
    PageFrameComponent,
    SearchInputComponent,
    SelectInputComponent,
    TableComponent,
    ProfessionSkillTreeEditor,
  ],
  templateUrl: './profession-talent-trees.page.html',
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProfessionTalentTreesPage {
  private readonly adminApi = inject(AdminProfessionApiService);
  private readonly toast = inject(ToastService);
  private readonly folderInput = viewChild<ElementRef<HTMLInputElement>>('folderInput');
  private readonly auctionHelperInput =
    viewChild<ElementRef<HTMLInputElement>>('auctionHelperInput');
  private readonly professionsInput = viewChild<ElementRef<HTMLInputElement>>('professionsInput');

  protected readonly files = signal<SavedVariablesFiles>(emptySelection());
  protected readonly processing = signal(false);
  protected readonly region = signal('eu');
  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly preview = signal<AuctionHelperLocalPreview | null>(null);
  protected readonly result = signal<NormalizedAuctionHelperProfessionInspection | null>(null);
  protected readonly activeProfessionId = signal<number | null>(null);
  protected readonly recipeSearch = signal('');
  protected readonly recipePage = signal(0);
  protected readonly cardView = signal(false);
  protected readonly professionSection = signal<'recipes' | 'skillTree'>('recipes');
  protected readonly activeTalentTreeId = signal<number | null>(null);
  protected readonly recipeColumns = createProfessionRecipeColumns();
  protected readonly gameVersionLabel = computed(() => {
    const version = this.preview()?.payload.source.gameVersion ?? 'retail';
    return gameVersionOptions().find((option) => option.id === version)?.label;
  });
  protected readonly professionOverview = computed(() => {
    const preview = this.preview();
    return preview ? buildProfessionRecipeOverview(preview) : [];
  });
  protected readonly activeProfession = computed(() => {
    const overview = this.professionOverview();
    return (
      overview.find((profession) => profession.professionId === this.activeProfessionId()) ??
      overview[0] ??
      null
    );
  });
  protected readonly filteredRecipes = computed(() => {
    const recipes = this.activeProfession()?.recipes ?? [];
    const query = this.recipeSearch().trim().toLocaleLowerCase();
    if (!query) return recipes;
    return recipes.filter(
      (recipe) =>
        recipe.name.toLocaleLowerCase().includes(query) ||
        String(recipe.recipeId).includes(query) ||
        (recipe.craftedItemId !== undefined && String(recipe.craftedItemId).includes(query)),
    );
  });
  protected readonly recipePagination = computed<PaginationState>(() => {
    const totalItems = this.filteredRecipes().length;
    return {
      page: Math.min(this.recipePage(), Math.max(0, Math.ceil(totalItems / RECIPE_PAGE_SIZE) - 1)),
      pageSize: RECIPE_PAGE_SIZE,
      totalItems,
      totalPages: Math.max(1, Math.ceil(totalItems / RECIPE_PAGE_SIZE)),
    };
  });
  protected readonly visibleRecipes = computed(() => {
    const page = this.recipePagination().page;
    return this.filteredRecipes().slice(page * RECIPE_PAGE_SIZE, (page + 1) * RECIPE_PAGE_SIZE);
  });
  protected readonly activeTalentTree = computed(() => {
    const trees = this.activeProfession()?.talents?.trees ?? [];
    return (
      trees.find((tree) => tree.treeId === this.activeTalentTreeId()) ?? highestTalentTree(trees)
    );
  });
  protected readonly talentTreeOptions = computed(() =>
    (this.activeProfession()?.talents?.trees ?? [])
      .slice()
      .sort((left, right) => right.treeId - left.treeId)
      .map((tree) => ({ id: String(tree.treeId), label: tree.name || `#${tree.treeId}` })),
  );
  protected readonly activeTalentGraph = computed(() => {
    const tree = this.activeTalentTree();
    return tree ? normalizedTalentTreeGraph(tree) : null;
  });
  protected readonly talentAllocations = computed(
    () =>
      new Map(
        (this.activeProfession()?.talents?.allocations ?? []).map((allocation) => [
          allocation.entryId,
          allocation.rank,
        ]),
      ),
  );
  protected readonly recipeRowId = (recipe: ProfessionRecipeRow): string => String(recipe.recipeId);

  protected talentNodeCount(talents: NonNullable<ProfessionRecipeOverview['talents']>): number {
    return talents.trees.reduce(
      (count, tree) => count + tree.tabs.reduce((tabCount, tab) => tabCount + tab.nodes.length, 0),
      0,
    );
  }

  protected onFolderSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (this.selectFiles(input.files ?? [])) void this.processLocally();
  }

  protected onFallbackFileSelected(kind: 'auctionHelper' | 'professions', event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.item(0) ?? null;
    const current = this.files();
    if (
      this.selectFiles([
        kind === 'auctionHelper' ? file : current.auctionHelper,
        kind === 'professions' ? file : current.professions,
      ])
    )
      void this.processLocally();
  }

  protected clearSelection(): void {
    const folderInput = this.folderInput();
    const auctionHelperInput = this.auctionHelperInput();
    const professionsInput = this.professionsInput();
    if (folderInput) folderInput.nativeElement.value = '';
    if (auctionHelperInput) auctionHelperInput.nativeElement.value = '';
    if (professionsInput) professionsInput.nativeElement.value = '';
    this.files.set(emptySelection());
    this.error.set(null);
    this.preview.set(null);
    this.result.set(null);
    this.resetRecipeBrowser();
  }

  protected hasSelection(): boolean {
    return canProcessSelection(this.files(), this.region());
  }

  protected onRegionInput(event: Event): void {
    this.region.set((event.target as HTMLInputElement).value.trim().toLowerCase());
    this.preview.set(null);
    this.result.set(null);
  }

  protected async processLocally(): Promise<void> {
    const { professions } = this.files();
    if (!professions) {
      this.error.set(
        $localize`:@@professionTalentTrees.error.fileRequired:Choose a folder containing Tradewright_Professions.lua first.`,
      );
      return;
    }

    this.processing.set(true);
    this.error.set(null);
    this.preview.set(null);
    this.result.set(null);
    try {
      this.preview.set(
        await processAuctionHelperFilesInWorker(
          selectedFilesForProcessing(this.files()),
          this.region(),
        ),
      );
      this.activeProfessionId.set(this.professionOverview()[0]?.professionId ?? null);
      this.selectHighestTalentTree();
    } catch (cause) {
      this.error.set(
        gameVersionErrorMessage(cause) ??
          $localize`:@@professionTalentTrees.error.inspect:Unable to process these SavedVariables files locally. Check the region and choose a valid Tradewright_Professions.lua file, then try again.`,
      );
    } finally {
      this.processing.set(false);
    }
  }

  protected async submitNormalizedData(): Promise<void> {
    const preview = this.preview();
    if (!preview) return;
    this.submitting.set(true);
    this.error.set(null);
    try {
      this.result.set(
        await firstValueFrom(
          this.adminApi.inspectNormalizedAuctionHelperProfessionData(preview.payload),
        ),
      );
      this.toast.success(
        $localize`:@@professionTalentTrees.success.submit:Normalized profession data was accepted by the server.`,
      );
    } catch (cause) {
      this.toast.error(
        savedVariablesInspectionError(cause) ??
          $localize`:@@professionTalentTrees.error.submit:Unable to submit the normalized profession data. The selected files remain available to retry.`,
      );
    } finally {
      this.submitting.set(false);
    }
  }

  protected fileSize(file: File): string {
    if (file.size < 1024 * 1024) return `${Math.ceil(file.size / 1024)} KiB`;
    return `${(file.size / (1024 * 1024)).toFixed(1)} MiB`;
  }

  protected diagnosticDetail(code: string): string {
    switch (code) {
      case 'CRAFTED_ITEM_MISSING':
        return $localize`:@@professionTalentTrees.diagnostic.craftedItemMissing:One or more item-producing recipes do not include a crafted item ID.`;
      case 'CRAFTING_SKILL_DATA_MISSING':
        return $localize`:@@professionTalentTrees.diagnostic.craftingSkillMissing:One or more quality recipes do not include crafting difficulty or skill data.`;
      case 'TALENT_SCOPE_UNSUPPORTED':
        return $localize`:@@professionTalentTrees.diagnostic.talentScopeUnsupported:The saved export does not contain a supported profession talent scope.`;
      case 'TALENT_EXPORT_INVALID':
        return $localize`:@@professionTalentTrees.diagnostic.talentExportInvalid:The saved profession talent export could not be decoded safely.`;
      default:
        return $localize`:@@professionTalentTrees.diagnostic.generic:Some addon data could not be associated safely and was omitted.`;
    }
  }

  protected selectProfession(professionId: number): void {
    this.activeProfessionId.set(professionId);
    this.recipeSearch.set('');
    this.recipePage.set(0);
    this.professionSection.set('recipes');
    this.selectHighestTalentTree();
  }

  protected selectTalentTree(value: string): void {
    this.activeTalentTreeId.set(Number(value));
  }

  protected onRecipeSearch(value: string): void {
    this.recipeSearch.set(value);
    this.recipePage.set(0);
  }

  protected onProfessionTabKeydown(event: KeyboardEvent, index: number): void {
    const professions = this.professionOverview();
    if (professions.length === 0) return;
    let target = index;
    if (event.key === 'ArrowRight') target = (index + 1) % professions.length;
    else if (event.key === 'ArrowLeft')
      target = (index - 1 + professions.length) % professions.length;
    else if (event.key === 'Home') target = 0;
    else if (event.key === 'End') target = professions.length - 1;
    else return;
    event.preventDefault();
    const nextProfession = professions[target];
    this.selectProfession(nextProfession.professionId);
    document.getElementById(`profession-tab-${nextProfession.professionId}`)?.focus();
  }

  protected onProfessionSectionKeydown(event: KeyboardEvent): void {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    const section = event.key === 'ArrowLeft' || event.key === 'Home' ? 'recipes' : 'skillTree';
    this.professionSection.set(section);
    document
      .getElementById(
        section === 'recipes' ? 'profession-section-recipes' : 'profession-section-skill-tree',
      )
      ?.focus();
  }

  private resetRecipeBrowser(): void {
    this.activeProfessionId.set(null);
    this.recipeSearch.set('');
    this.recipePage.set(0);
    this.activeTalentTreeId.set(null);
  }

  private selectHighestTalentTree(): void {
    this.activeTalentTreeId.set(
      highestTalentTree(this.activeProfession()?.talents?.trees ?? [])?.treeId ?? null,
    );
  }

  private selectFiles(files: Iterable<File | null>): boolean {
    const selection = selectSavedVariablesFiles(files);
    this.files.set(selection.files);
    this.preview.set(null);
    this.result.set(null);

    if (selection.error === 'duplicate') {
      this.error.set(
        $localize`:@@professionTalentTrees.error.duplicateFiles:Choose only one copy of each required SavedVariables file.`,
      );
      return false;
    }
    this.error.set(null);
    return canProcessSelection(selection.files, this.region());
  }
}

export function highestTalentTree<T extends Pick<NormalizedAuctionHelperTalentTree, 'treeId'>>(
  trees: readonly T[],
): T | null {
  return trees.reduce<T | null>(
    (highest, tree) => (highest === null || tree.treeId > highest.treeId ? tree : highest),
    null,
  );
}

export function normalizedTalentTreeGraph(
  tree: NormalizedAuctionHelperTalentTree,
): SkillTreeGraphTree {
  return {
    id: tree.treeId,
    name: tree.name,
    tabs: tree.tabs.map((tab) => ({
      id: tab.tabId,
      name: tab.name,
      description: tab.description,
      nodes: tab.nodes.map((node, nodeIndex) => ({
        id: node.nodeId,
        externalNodeId: node.nodeId,
        nodeKind: (node as { nodeKind?: 'path' | 'milestone' }).nodeKind,
        name: node.name,
        description: node.description,
        maxRanks: node.maxRanks ?? 1,
        requiredRank: node.requiredRank ?? 0,
        displayOrder: nodeIndex,
        prerequisites: (node.parentNodeIds ?? []).map((parentNodeId) => ({
          parentNodeId,
          requiredParentRanks: 1,
        })),
        entries: node.entries.map((entry, entryIndex) => ({
          id: entry.entryId,
          name: entry.name,
          description: entry.description,
          rankLimit: entry.rankLimit ?? node.maxRanks ?? 1,
          displayOrder: entryIndex,
        })),
      })),
    })),
  };
}

function emptySelection(): SavedVariablesFiles {
  return { auctionHelper: null, professions: null, ignoredCount: 0 };
}

/**
 * Picks the addon's core and professions files from a SavedVariables folder. Tradewright names win over
 * the AuctionHelper names the addon used before its rename, and both files come from the same addon so a
 * leftover file from before the rename is never paired with a current one.
 */
export function selectSavedVariablesFiles(files: Iterable<File | null>): SavedVariablesSelection {
  const selected = [...files].filter((file): file is File => file !== null);
  const named = (name: string) =>
    selected.filter((file) => file.name.toLowerCase() === name.toLowerCase());
  const families = PROFESSIONS_FILE_NAMES.map((professionsName, index) => ({
    professions: named(professionsName),
    core: named(CORE_FILE_NAMES[index]),
  }));

  if (families.some((family) => family.professions.length > 1 || family.core.length > 1)) {
    return { files: emptySelection(), error: 'duplicate' };
  }

  const family =
    families.find((candidate) => candidate.professions.length > 0) ??
    families.find((candidate) => candidate.core.length > 0);
  const auctionHelper = family?.core[0] ?? null;
  const professions = family?.professions[0] ?? null;
  const chosenCount = (auctionHelper ? 1 : 0) + (professions ? 1 : 0);

  return {
    files: { auctionHelper, professions, ignoredCount: selected.length - chosenCount },
    error: null,
  };
}

export function selectedFilesForProcessing(files: SavedVariablesFiles): File[] {
  return [files.auctionHelper, files.professions].filter((file): file is File => file !== null);
}

export function canProcessSelection(files: SavedVariablesFiles, region: string): boolean {
  return files.professions !== null && region.trim().length > 0;
}

export function savedVariablesInspectionError(cause: unknown): string | null {
  if (!(cause instanceof HttpErrorResponse)) return null;
  if (cause.status === 0) {
    return $localize`:@@professionTalentTrees.error.apiUnavailable:The local API could not be reached. Start the backend, then try again.`;
  }
  if (!cause.error || typeof cause.error !== 'object') return null;
  const detail = (cause.error as { detail?: unknown }).detail;
  return typeof detail === 'string' && detail.trim() ? detail : null;
}

export function buildProfessionRecipeOverview(
  preview: AuctionHelperLocalPreview,
): ProfessionRecipeOverview[] {
  const professions = new Map<number, ProfessionOverviewAggregate>();
  for (const character of preview.payload.characters) {
    for (const profession of character.professions) {
      const aggregate =
        professions.get(profession.professionId) ?? createOverviewAggregate(profession);
      addProfessionToAggregate(aggregate, profession, character.characterKey);
      professions.set(profession.professionId, aggregate);
    }
  }
  return [...professions.entries()]
    .map(([professionId, profession]) => ({
      professionId,
      name: profession.name,
      characterCount: profession.characters.size,
      recipeCount: profession.recipes.size,
      talents: profession.talents,
      recipes: [...profession.recipes.values()].sort((left, right) =>
        left.name.localeCompare(right.name),
      ),
    }))
    .sort((left, right) => left.name.localeCompare(right.name));
}

type PreviewProfession =
  AuctionHelperLocalPreview['payload']['characters'][number]['professions'][number];
type ProfessionOverviewAggregate = {
  name: string;
  characters: Set<string>;
  recipes: Map<number, ProfessionRecipeOverview['recipes'][number]>;
  talents: ProfessionRecipeOverview['talents'];
};

function createOverviewAggregate(profession: PreviewProfession): ProfessionOverviewAggregate {
  return {
    name: profession.name,
    characters: new Set<string>(),
    recipes: new Map(),
    talents: null,
  };
}

function addProfessionToAggregate(
  aggregate: ProfessionOverviewAggregate,
  profession: PreviewProfession,
  characterKey: string,
): void {
  aggregate.characters.add(characterKey);
  profession.recipes.forEach((recipe) => {
    if (aggregate.recipes.has(recipe.recipeId)) return;
    aggregate.recipes.set(recipe.recipeId, {
      recipeId: recipe.recipeId,
      name: recipe.name,
      ...(recipe.craftedItemId !== undefined ? { craftedItemId: recipe.craftedItemId } : {}),
      reagentSlotCount: recipe.reagentSlots.length,
      ...(recipe.baseDifficulty !== undefined ? { baseDifficulty: recipe.baseDifficulty } : {}),
    });
  });
  if (!aggregate.talents && profession.talents) aggregate.talents = profession.talents;
}
