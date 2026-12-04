import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { debounceTime, distinctUntilChanged, fromEvent, map, startWith } from 'rxjs';

import {
  FilterOptionChanged,
  FilterRangeChanged,
  MarketItemRow,
  PageFrameComponent,
  SortingState,
  TableComponent,
} from '@ui';

import {
  createMarketBrowserTableColumns,
  fittingMarketColumns,
  marketBrowserHeaderRowClass,
  marketBrowserRowClass,
  marketBrowserRowGridTemplateColumns,
  marketBrowserSkeletonRowClass,
} from './market-browser-table.columns';
import { AuctionItemService } from '@core/services/auction-item.service';
import { ItemDetailModalService } from '@core/services/item-detail-modal.service';
import { isClassicRealm } from '@core/utils/forever-realm';
import { dockedDetailWidth } from '@features/crafting/crafting-browser.helpers';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { FilterLayoutComponent } from '@shared/filter-layout/filter-layout.component';
import { FormControl } from '@angular/forms';

const DEFAULT_VIEWPORT_WIDTH = 1280;
/** Below this the six columns no longer fit and rows become cards. */
const CARD_VIEW_MAX_WIDTH = 899;
const PAGE_PADDING = 48;

@Component({
  selector: 'app-market-browser-page',
  host: {
    class: 'flex min-h-0 flex-1 overflow-hidden phone:flex-auto phone:overflow-visible',
  },
  imports: [FilterLayoutComponent, PageFrameComponent, TableComponent],
  templateUrl: 'market-browser.page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketBrowserPage {
  readonly searchField = new FormControl();
  protected readonly viewportWidth = signal(DEFAULT_VIEWPORT_WIDTH);
  private readonly realmSelection = inject(RealmSelectionService);
  private readonly itemDetail = inject(ItemDetailModalService);
  protected readonly cardView = computed(() => this.viewportWidth() <= CARD_VIEW_MAX_WIDTH);
  protected readonly marketColumns = computed(() => {
    const forever = this.realmSelection.isForever();
    const columns = createMarketBrowserTableColumns(forever, this.cardView());
    const width = this.viewportWidth();
    const docked = this.itemDetail.docked() ? dockedDetailWidth(width) : 0;
    const tableWidth = this.cardView() ? Infinity : width - PAGE_PADDING - docked;
    // MoP Classic has no destroy values.
    const classic = isClassicRealm(this.realmSelection.selected());
    return fittingMarketColumns(columns, classic ? 0 : tableWidth, forever);
  });
  protected readonly marketRowGridTemplate = computed(() =>
    marketBrowserRowGridTemplateColumns(this.marketColumns()),
  );
  protected readonly marketRowClass = marketBrowserRowClass;
  protected readonly marketTableMinWidth = 'min-w-0 w-full';
  protected readonly marketTableHeaderRow = marketBrowserHeaderRowClass();
  protected readonly marketSkeletonRowClass = marketBrowserSkeletonRowClass();
  protected readonly marketMobileSortOptions = computed(() => [
    { id: 'itemName', label: $localize`:@@market.column.item:Item` },
    { id: 'selectedPrice', label: $localize`:@@market.column.price:Price` },
    { id: 'selectedQuantity', label: $localize`:@@market.column.quantity:Quantity` },
    { id: 'saleRate', label: $localize`:@@market.column.saleRate:Sale rate` },
    { id: 'soldPerDay', label: $localize`:@@market.column.soldPerDay:Avg sold/day` },
    ...(isClassicRealm(this.realmSelection.selected())
      ? []
      : [{ id: 'destroyMargin', label: $localize`:@@destroy.column.margin:Destroy margin` }]),
    ...(this.realmSelection.isForever()
      ? [{ id: 'factionGap', label: $localize`:@@market.column.factionGap:Cross-faction gap` }]
      : []),
  ]);
  private readonly auctionService = inject(AuctionItemService);
  protected readonly marketTableSorting = computed<SortingState>(() => {
    const params = this.auctionService.queryParams();
    if (!params) return [];
    const { sortBy, sortDirection } = params;
    // MoP Classic sorts a shared destroyMargin link by name (the server's fallback), with no such option.
    const classic = sortBy === 'destroyMargin' && isClassicRealm(this.realmSelection.selected());
    return [{ id: classic ? 'itemName' : sortBy, desc: sortDirection === 'desc' }];
  });
  readonly currentRows = this.auctionService.currentRows;
  readonly filterSections = this.auctionService.filterSections;
  readonly pageSize = computed(() => this.auctionService.pageData()?.page?.pageSize ?? 25);
  readonly paginationState = this.auctionService.paginationState;
  readonly isLoading = this.auctionService.isLoading;
  readonly loadingMore = this.auctionService.loadingMore;
  readonly canLoadMore = this.auctionService.canLoadMore;
  readonly loadMoreLabel = $localize`:@@market.loadMore:Load 25 more`;
  readonly loadingPaginationSummary = $localize`:@@market.loadingItems:Loading market items...`;
  readonly emptyPaginationSummary = $localize`:@@market.pagination.empty:No market items available.`;
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly platformId = inject(PLATFORM_ID);

  constructor() {
    if (isPlatformBrowser(this.platformId)) {
      fromEvent(window, 'resize')
        .pipe(
          startWith(null),
          map(() => window.innerWidth),
          distinctUntilChanged(),
          takeUntilDestroyed(this.destroyRef),
        )
        .subscribe((width) => {
          this.viewportWidth.set(width);
        });
    }

    this.searchField.valueChanges
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe((query) => {
        this.auctionService.setSearchQuery(query ?? '');
      });

    effect(() => {
      const query = this.auctionService.queryParams()?.query ?? '';
      if (this.searchField.value !== query) {
        this.searchField.setValue(query, { emitEvent: false });
      }
    });
  }

  protected readonly marketRowId = (row: MarketItemRow) => row.id;

  protected pageTitle(): string {
    return $localize`:@@route.auctions:Auctions`;
  }

  protected onFilterToggled(optionId: string): void {
    this.auctionService.toggleFilter(optionId);
  }

  protected onFilterSelected(change: FilterOptionChanged): void {
    this.auctionService.selectFilter(change.sectionId, change.optionId);
  }

  protected onRangeChanged(change: FilterRangeChanged): void {
    this.auctionService.setRangeFilter(change.sectionId, change.bound, change.value);
  }

  protected onFiltersReset(): void {
    this.auctionService.resetFilters();
  }

  protected onLoadMore(): void {
    this.auctionService.loadMore();
  }

  protected onPageChange(page: number): void {
    this.auctionService.goToPage(page);
  }

  protected onTableSortingChange(sorting: SortingState): void {
    this.auctionService.upsertSorting(sorting);
  }
}
