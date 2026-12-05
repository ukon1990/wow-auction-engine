import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import {
  AdminItem,
  AdminItemCreateRequest,
  AdminItemOverrideRequest,
  AdminRecipeAssociationRequest,
  AdminRecipeSearchResult,
} from '@api/generated';
import { AdminItemComparePanelComponent } from './admin-item-compare-panel.component';
import { AdminTab, AdminTabsComponent } from '../status/admin-tabs.component';
import { AdminItemDiscoveryPanelComponent } from './admin-item-discovery-panel.component';
import { AdminItemCreateFormComponent } from './admin-item-create-form.component';
import { AdminItemOverrideFormComponent } from './admin-item-override-form.component';
import { ITEM_CLASS_OPTIONS, ITEM_SUBCLASS_OPTIONS } from './admin-item-override-form.component';
import { AdminItemRecipeAssociationPanelComponent } from './admin-item-recipe-association-panel.component';
import { AdminItemService } from './admin-item.service';
import { createAdminItemColumns } from './admin-items-table.columns';
import {
  AdminItemFilterState,
  defaultAdminItemFilters,
  readAdminItemFilters,
  toAdminItemQueryParams,
} from './item-filters';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import {
  gameVersionOf,
  gameVersionOptions,
  hasExpansions,
  readGameVersion,
} from '@core/utils/forever-realm';
import { AdminExpansionService } from '@features/admin/expansions/admin-expansion.service';
import {
  PageFrameComponent,
  PaginationState,
  PillToggleComponent,
  SearchInputComponent,
  SelectInputComponent,
  SelectInputOption,
  SlideOverPanelComponent,
  TableComponent,
} from '@ui';
import { firstValueFrom, fromEvent, map, startWith } from 'rxjs';

type PanelMode = 'edit' | 'create' | 'compare' | 'recipe';

const DEFAULT_VIEWPORT_WIDTH = 1280;
const MOBILE_CARD_VIEW_MAX_WIDTH = 767;
const standaloneModel = { standalone: true };
const TABS: readonly AdminTab[] = [
  { id: 'items', label: 'Items' },
  { id: 'discovery', label: 'Discovery' },
];

@Component({
  selector: 'app-admin-items-page',
  imports: [
    FormsModule,
    AdminItemComparePanelComponent,
    AdminItemCreateFormComponent,
    AdminItemDiscoveryPanelComponent,
    AdminTabsComponent,
    AdminItemOverrideFormComponent,
    AdminItemRecipeAssociationPanelComponent,
    PageFrameComponent,
    PillToggleComponent,
    SearchInputComponent,
    SelectInputComponent,
    SlideOverPanelComponent,
    TableComponent,
  ],
  templateUrl: './items.page.html',
  styleUrl: './items.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemsPage {
  private readonly service = inject(AdminItemService);
  private readonly expansionService = inject(AdminExpansionService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly realmSelection = inject(RealmSelectionService);
  private recipeSearchSequence = 0;

  protected readonly loading = this.service.loading.asReadonly();
  protected readonly mutationLoading = this.service.mutationLoading.asReadonly();
  protected readonly detailLoading = this.service.detailLoading.asReadonly();
  protected readonly compareLoading = this.service.compareLoading.asReadonly();
  protected readonly items = this.service.items.asReadonly();
  protected readonly page = this.service.page.asReadonly();
  protected readonly selectedItem = this.service.selectedItem.asReadonly();
  protected readonly compare = this.service.compare.asReadonly();
  protected readonly error = this.service.error.asReadonly();
  protected readonly detailError = this.service.detailError.asReadonly();
  protected readonly compareError = this.service.compareError.asReadonly();
  protected readonly expansions = this.expansionService.expansions.asReadonly();

  protected readonly filters = signal<AdminItemFilterState>(defaultAdminItemFilters());
  protected readonly tabs = TABS;
  /** The open section, kept in `?tab=` so reloads and links keep it. */
  protected readonly tab = toSignal(
    this.route.queryParamMap.pipe(
      map((params) => (params.get('tab') === 'discovery' ? 'discovery' : 'items')),
    ),
    { initialValue: 'items' },
  );
  protected readonly panelMode = signal<PanelMode | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly recipeResults = signal<readonly AdminRecipeSearchResult[]>([]);
  protected readonly recipeSearching = signal(false);
  protected readonly viewportWidth = signal(DEFAULT_VIEWPORT_WIDTH);
  protected readonly cardView = computed(() => this.viewportWidth() <= MOBILE_CARD_VIEW_MAX_WIDTH);
  protected readonly standaloneModel = standaloneModel;
  protected readonly gameVersionOptions = gameVersionOptions();
  protected readonly hasExpansions = hasExpansions;

  protected readonly hasOverrideOptions = [
    { id: '', label: $localize`:@@admin.items.filter.anyOverride:All override states` },
    { id: 'true', label: $localize`:@@admin.items.filter.hasOverride:Has override` },
    { id: 'false', label: $localize`:@@admin.items.filter.noOverride:No override` },
  ];
  protected readonly hasRecipeOptions = [
    { id: '', label: $localize`:@@admin.items.filter.anyRecipe:All recipe states` },
    { id: 'true', label: $localize`:@@admin.items.filter.hasRecipe:Has recipe` },
    { id: 'false', label: $localize`:@@admin.items.filter.noRecipe:No recipe` },
  ];

  protected readonly pageSizeOptions = [
    { id: '25', label: '25' },
    { id: '50', label: '50' },
    { id: '100', label: '100' },
  ];
  protected readonly itemClassOptions: readonly SelectInputOption[] = [
    { id: '', label: $localize`:@@admin.items.filter.anyClass:All classes` },
    ...ITEM_CLASS_OPTIONS,
  ];
  protected readonly itemSubclassOptions = computed<readonly SelectInputOption[]>(() => [
    { id: '', label: $localize`:@@admin.items.filter.anySubclass:All subclasses` },
    ...(ITEM_SUBCLASS_OPTIONS[this.filters().classId] ?? []),
  ]);
  protected readonly expansionOptions = computed<readonly SelectInputOption[]>(() => [
    { id: '', label: $localize`:@@admin.items.filter.anyExpansion:All expansions` },
    ...this.expansions().map((expansion) => ({
      id: String(expansion.id),
      label: expansion.name,
    })),
  ]);
  protected readonly rowId = (item: AdminItem): string => String(item.id);

  protected readonly columns = signal(
    createAdminItemColumns({
      onEdit: (item) => void this.openEditPanel(item),
      onAssociateRecipe: (item) => void this.openRecipePanel(item),
      onCompare: (item) => void this.openComparePanel(item),
      onDeleteOverride: (item) => void this.deleteOverride(item),
    }),
  );

  protected readonly paginationState = computed<PaginationState>(() => {
    const page = this.page();
    return {
      page: Math.max(0, page.page - 1),
      pageSize: page.pageSize,
      totalItems: page.totalItems,
      totalPages: Math.max(1, page.totalPages),
    };
  });

  protected readonly panelTitle = computed(() => {
    switch (this.panelMode()) {
      case 'create':
        return $localize`:@@admin.items.panel.create:Create manual item`;
      case 'compare':
        return $localize`:@@admin.items.panel.compare:Compare Blizzard API`;
      case 'edit':
        return $localize`:@@admin.items.panel.edit:Edit item override`;
      case 'recipe':
        return $localize`:@@admin.items.panel.recipe:Associate recipe`;
      default:
        return '';
    }
  });

  constructor() {
    if (isPlatformBrowser(this.platformId)) {
      fromEvent(window, 'resize')
        .pipe(
          startWith(null),
          map(() => window.innerWidth),
          takeUntilDestroyed(this.destroyRef),
        )
        .subscribe((width) => {
          this.viewportWidth.set(width);
        });
    }

    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((paramMap) => {
      this.filters.set(
        readAdminItemFilters(paramMap, gameVersionOf(this.realmSelection.selected())),
      );
      // The Discovery tab shows no item rows, so it does not search them.
      if (paramMap.get('tab') !== 'discovery') void this.reload();
    });

    void firstValueFrom(this.expansionService.load()).catch(() => undefined);
  }

  protected updateFilter<K extends keyof AdminItemFilterState>(
    key: K,
    value: AdminItemFilterState[K],
  ): void {
    this.filters.update((current) => ({ ...current, [key]: value, page: 0 }));
  }

  protected updatePageSize(value: string): void {
    const pageSize = Number.parseInt(value, 10);
    this.syncFilters({
      ...this.filters(),
      page: 0,
      pageSize: Number.isFinite(pageSize) ? pageSize : 25,
    });
  }

  protected updateClassFilter(value: string): void {
    this.filters.update((current) => ({
      ...current,
      classId: value,
      subclassId: '',
      page: 0,
    }));
  }

  protected selectGameVersion(value: string): void {
    this.closePanel();
    const gameVersion = readGameVersion(value, this.filters().gameVersion);
    // Expansion ids only apply to retail; a hidden filter must not keep narrowing the list.
    this.syncFilters({ ...this.filters(), gameVersion, expansionId: '', page: 0 });
  }

  protected applyFilters(): void {
    this.syncFilters({ ...this.filters(), page: 0 });
  }

  protected resetFilters(): void {
    this.syncFilters({ ...defaultAdminItemFilters(), gameVersion: this.filters().gameVersion });
  }

  protected onPageChange(page: number): void {
    this.syncFilters({ ...this.filters(), page });
  }

  protected async openEditPanel(item: AdminItem): Promise<void> {
    this.formError.set(null);
    this.panelMode.set('edit');
    await this.loadItem(item.id);
  }

  protected openCreatePanel(): void {
    this.service.clearSelection();
    this.formError.set(null);
    this.panelMode.set('create');
  }

  protected async openComparePanel(item: AdminItem): Promise<void> {
    this.formError.set(null);
    this.panelMode.set('compare');
    await this.loadItem(item.id);
    await firstValueFrom(this.service.compareWithApi(item.id, this.filters().gameVersion)).catch(
      () => undefined,
    );
  }

  protected async openRecipePanel(item: AdminItem): Promise<void> {
    this.formError.set(null);
    this.recipeResults.set([]);
    this.panelMode.set('recipe');
    await this.loadItem(item.id);
  }

  protected closePanel(): void {
    this.panelMode.set(null);
    this.formError.set(null);
    this.recipeResults.set([]);
    this.service.clearSelection();
  }

  protected async submitOverride(request: AdminItemOverrideRequest): Promise<void> {
    const item = this.selectedItem();
    if (!item) return;
    this.formError.set(null);
    await firstValueFrom(this.service.upsertOverride(item.id, request, this.filters())).catch(
      (error: unknown) => {
        this.formError.set(error instanceof Error ? error.message : 'Unable to save override.');
      },
    );
  }

  protected async submitCreate(request: AdminItemCreateRequest): Promise<void> {
    this.formError.set(null);
    await firstValueFrom(this.service.createItem(request, this.filters()))
      .then((item) => {
        this.panelMode.set('edit');
        return this.loadItem(item.id);
      })
      .catch((error: unknown) => {
        this.formError.set(error instanceof Error ? error.message : 'Unable to create item.');
      });
  }

  protected async searchRecipes(query: string): Promise<void> {
    const normalized = query.trim();
    const sequence = ++this.recipeSearchSequence;
    if (normalized.length < 2) {
      this.recipeResults.set([]);
      this.recipeSearching.set(false);
      return;
    }
    this.recipeSearching.set(true);
    await firstValueFrom(this.service.searchRecipes(normalized, this.filters().gameVersion))
      .then((recipes) => {
        if (sequence === this.recipeSearchSequence) {
          this.recipeResults.set(recipes);
        }
      })
      .catch(() => {
        if (sequence === this.recipeSearchSequence) {
          this.recipeResults.set([]);
        }
      })
      .finally(() => {
        if (sequence === this.recipeSearchSequence) {
          this.recipeSearching.set(false);
        }
      });
  }

  protected async submitRecipeAssociation(event: {
    recipeId: number;
    request: AdminRecipeAssociationRequest;
  }): Promise<void> {
    const item = this.selectedItem();
    if (!item) return;
    this.formError.set(null);
    await firstValueFrom(
      this.service.upsertRecipeAssociation(item.id, event.recipeId, event.request, this.filters()),
    ).catch((error: unknown) => {
      this.formError.set(error instanceof Error ? error.message : 'Unable to update recipe.');
    });
  }

  protected async deleteOverride(item: AdminItem): Promise<void> {
    if (!item.hasOverride) return;
    const confirmed = window.confirm(
      $localize`:@@admin.items.deleteConfirm:Delete this item override? Base item data will be inherited again.`,
    );
    if (!confirmed) return;

    await firstValueFrom(this.service.deleteOverride(item.id, this.filters())).catch(
      () => undefined,
    );
  }

  protected pageSizeValue(): string {
    return String(this.filters().pageSize);
  }

  protected selectTab(tab: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { tab: tab === 'items' ? null : tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  private syncFilters(filters: AdminItemFilterState): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        ...toAdminItemQueryParams(filters),
        tab: this.tab() === 'items' ? null : this.tab(),
      },
      replaceUrl: true,
    });
  }

  private async reload(): Promise<void> {
    await firstValueFrom(this.service.search(this.filters())).catch(() => undefined);
  }

  private async loadItem(id: number): Promise<void> {
    await firstValueFrom(this.service.loadItem(id, this.filters().gameVersion)).catch(
      () => undefined,
    );
  }
}
