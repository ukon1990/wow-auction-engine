import { DecimalPipe, PercentPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  DOCUMENT,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import {
  ChartPanelComponent,
  copperToCurrencyAmount,
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  HeatmapGridComponent,
  type HeatmapCell,
  ItemStatCardComponent,
  PaginationComponent,
  PillToggleComponent,
  type PillToggleOption,
  qualityToneClasses,
  SkeletonDirective,
  SymbolIconComponent,
  TooltipCardComponent,
  type TooltipRow,
} from '@ui';
import {
  AuctionMarketItemCraftingAnalyticsResponse,
  AuctionMarketItemCraftingDetail,
  AuctionMarketItemDetailPoint,
  AuctionMarketItemDetailResponse,
  AuctionMarketItemHourlyPoint,
} from '@api/generated';
import { catchError, distinctUntilChanged, finalize, of, switchMap } from 'rxjs';
import type Highcharts from 'highcharts/esm/highcharts';
import {
  type HistoryDays,
  ItemDetailScope,
  ItemDetailVariantParams,
  MarketItemDetailService,
} from '@core/services/market-item-detail.service';
import { LocaleService } from '@core/services/locale.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { toQuality } from '@core/utils/filter';
import { getWowheadPageUrl } from '@core/utils/wowhead-tooltip-url';
import type { CraftingTableRow } from '@features/crafting/crafting-browser.models';
import { AddonItemSummaryComponent } from '@features/profile/addon-data/addon-item-summary.component';
import { ItemLinkComponent, type ItemLinkMode } from '@shared/item-link/item-link.component';
import {
  PriceSourceComponent,
  PriceSourceLegendComponent,
} from '@shared/price-source/price-source.component';
import { FactionComparisonComponent } from './faction-comparison.component';
import { ItemSaleStatsComponent } from './item-sale-stats.component';
import { destroySection, injectItemDestroy, ItemDestroyComponent } from './item-destroy.component';
import { ItemSourcesComponent } from './item-sources.component';
import { injectItemSources, itemSourceSections } from './item-sources.helpers';
import {
  bestAndWorstProfitCells,
  craftCostSeries,
  craftingAnalyticsToChartSeries,
  dailyPointsToChartSeries,
  dayOfMonthLabel,
  formatRealmLabel,
  hourOfDayLabel,
  hourlyPointsToChartSeries,
  hourlyPriceHeatmapCellsFromPoints,
  sortHourlyPoints,
  type RegionCode,
} from './market-item-detail.helpers';
import {
  activeScopePrice,
  activeScopePriceCaption,
  activeScopeQuantity,
  currentListingsPagination,
  dailyTooltipRows,
  hourlyTooltipRows,
  marketDetailChartOptions,
  marketDetailPanelContextsEqual,
  pagedCurrentListings,
  profitTone,
  shareOfCost,
  usedInProfessionOptions,
} from './market-item-detail-panel.helpers';

type PriceRange = 'hourly' | '14' | '30' | '90';

let nextPanelId = 0;

@Component({
  selector: 'app-market-item-detail-panel',
  // Layout follows the panel's own width, so it also fits the narrow pane beside a table.
  host: { class: '@container block' },
  imports: [
    FactionComparisonComponent,
    AddonItemSummaryComponent,
    ChartPanelComponent,
    CopperToCurrencyPipe,
    HeatmapGridComponent,
    CurrencyAmountComponent,
    ItemStatCardComponent,
    ItemLinkComponent,
    ItemSaleStatsComponent,
    ItemDestroyComponent,
    ItemSourcesComponent,
    PaginationComponent,
    PriceSourceComponent,
    PriceSourceLegendComponent,
    PillToggleComponent,
    SkeletonDirective,
    SymbolIconComponent,
    TooltipCardComponent,
  ],
  templateUrl: './market-item-detail.panel.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketItemDetailPanelComponent {
  readonly region = input.required<RegionCode>();
  readonly realmSlug = input.required<string>();
  readonly itemId = input.required<number>();
  readonly variant = input<ItemDetailVariantParams>({
    bonusKey: '',
    modifierKey: '',
    petSpeciesId: 0,
  });
  /** A hint from the link (the market list knows commodities); `auto` lets the server decide. */
  readonly initialScope = input<ItemDetailScope>('auto');
  readonly recipeId = input<number | null>(null);
  readonly linkMode = input<ItemLinkMode>('modal');

  readonly titleChange = output<string>();

  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);
  private readonly detailService = inject(MarketItemDetailService);
  private readonly locale = inject(LocaleService);
  private readonly decimalPipe = new DecimalPipe(this.locale.formatLocale());
  private readonly percentPipe = new PercentPipe(this.locale.formatLocale());

  protected readonly sectionIdPrefix = `item-detail-${nextPanelId++}`;
  protected readonly toQuality = toQuality;
  protected readonly profitTone = profitTone;
  protected readonly shareOfCost = shareOfCost;
  protected readonly saleRateStatLabel = $localize`:@@market.column.saleRate:Sale rate`;
  protected readonly soldPerDayStatLabel = $localize`:@@itemDetail.soldPerDay:Sold per day`;

  protected readonly loading = signal(true);
  protected readonly error = signal(false);
  protected readonly detail = signal<AuctionMarketItemDetailResponse | null>(null);
  private readonly realmSelection = inject(RealmSelectionService);
  protected readonly isForever = this.realmSelection.isForever;
  protected readonly sources = injectItemSources(this.itemId);
  protected readonly itemDestroy = injectItemDestroy(this.itemId, this.region, this.realmSlug);
  protected readonly contentLoading = computed(() => this.loading() || !this.detail());
  protected readonly currentListingsPage = signal(0);
  protected readonly currentListingsPageSize = 10;
  protected readonly priceRange = signal<PriceRange>('14');
  protected readonly historyLoading = signal(false);
  protected readonly priceRangeOptions: readonly PillToggleOption[] = [
    { id: 'hourly', label: $localize`:@@itemDetail.range48Hours:Hourly` },
    { id: '14', label: $localize`:@@itemDetail.range14Days:14 days` },
    { id: '30', label: $localize`:@@itemDetail.range30Days:30 days` },
    { id: '90', label: $localize`:@@itemDetail.range90Days:90 days` },
  ];
  protected readonly priceRangeLabel = computed(
    () => this.priceRangeOptions.find((option) => option.id === this.priceRange())?.label ?? '',
  );
  protected readonly selectedRecipeId = signal<number | null>(null);
  protected readonly craftingAnalytics = signal<AuctionMarketItemCraftingAnalyticsResponse | null>(
    null,
  );
  protected readonly analyticsLoading = signal(false);
  protected readonly analyticsError = signal(false);
  private analyticsRequestId = 0;
  protected readonly usedIn = signal<readonly CraftingTableRow[] | null>(null);
  protected readonly usedInError = signal(false);
  protected readonly usedInProfession = signal('all');
  protected readonly heatmapRowLabels = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'] as const;
  protected readonly heatmapColumnLabels = Array.from({ length: 24 }, (_, hour) =>
    String(hour).padStart(2, '0'),
  );
  protected readonly notEnoughHistoryMessage = $localize`:@@itemDetail.chartNotEnoughHistory:Not enough price history yet`;
  protected readonly currentListingsRowLabel = $localize`:@@itemDetail.listingsCount:listings`;
  protected readonly currentListingsEmptySummary = $localize`:@@itemDetail.noCurrentListings:No current listings for this item.`;

  private readonly panelCtx = computed(() => ({
    region: this.region(),
    realmSlug: this.realmSlug(),
    itemId: this.itemId(),
    variant: this.variant(),
    initialScope: this.initialScope(),
    recipeId: this.recipeId(),
  }));

  protected readonly reagentLinkMode = computed<ItemLinkMode>(() =>
    this.linkMode() === 'page' ? 'page' : 'modal',
  );

  protected readonly scope = computed(() => this.detail()?.resolvedScope ?? 'realm');

  protected readonly marketLabel = computed(() => {
    if (this.isForever()) return $localize`:@@itemDetail.market.forever:Forever auction house`;
    if (this.scope() === 'commodity') {
      const region = this.region().toUpperCase();
      return $localize`:@@itemDetail.market.commodity:Commodity · ${region}:region: region`;
    }
    const realm = formatRealmLabel(this.realmSlug());
    return $localize`:@@itemDetail.market.realm:${realm}:realm: realm`;
  });

  protected readonly qualityClass = computed(() => {
    const quality = this.detail()?.item.quality;
    return qualityToneClasses(toQuality(quality?.type ?? quality?.name));
  });

  protected readonly wowheadUrl = computed(() =>
    getWowheadPageUrl(this.realmSelection.selected()?.gameVersion, this.itemId()),
  );

  protected readonly selectedCrafting = computed<AuctionMarketItemCraftingDetail | null>(() => {
    const craftings = this.detail()?.craftings ?? [];
    if (!craftings.length) return null;
    return (
      craftings.find((crafting) => crafting.recipeId === this.selectedRecipeId()) ?? craftings[0]
    );
  });

  protected readonly recipeOptions = computed<readonly PillToggleOption[]>(() =>
    (this.detail()?.craftings ?? []).map((crafting) => ({
      id: String(crafting.recipeId),
      label: crafting.recipeRank
        ? $localize`:@@itemDetail.recipeWithRank:${crafting.recipeName}:name: · Rank ${crafting.recipeRank}:rank:`
        : crafting.recipeName,
    })),
  );

  protected readonly sections = computed(() => {
    const detail = this.detail();
    const sections = [
      { id: 'overview', label: $localize`:@@itemDetail.section.overview:Overview` },
      ...(detail?.factionComparison?.length
        ? [{ id: 'factions', label: $localize`:@@itemDetail.section.factions:Across factions` }]
        : []),
      { id: 'history', label: $localize`:@@itemDetail.section.history:Price history` },
    ];
    if (detail?.craftings.length) {
      const count = detail.craftings.length;
      sections.push({
        id: 'crafting',
        label: $localize`:@@itemDetail.section.crafting:Crafting · ${count}:count:`,
      });
    }
    sections.push(...destroySection(this.itemDestroy.data()));
    if (detail?.reagentInRecipeCount) {
      const count = detail.reagentInRecipeCount;
      sections.push({
        id: 'used-in',
        label: $localize`:@@itemDetail.section.usedIn:Used in · ${count}:count:`,
      });
    }
    const listings = detail?.currentListings.length ?? 0;
    sections.push({
      id: 'listings',
      label: $localize`:@@itemDetail.section.listings:Listings · ${listings}:count:`,
    });
    return [...sections, ...itemSourceSections(this.sources())];
  });

  private readonly dailyPoints = computed<readonly AuctionMarketItemDetailPoint[]>(() => {
    const detail = this.detail();
    if (!detail) return [];
    return this.scope() === 'commodity' ? detail.dailySeriesCommodity : detail.dailySeriesRealm;
  });

  private readonly hourlyPoints = computed<AuctionMarketItemHourlyPoint[]>(() => {
    const detail = this.detail();
    if (!detail) return [];
    return sortHourlyPoints(
      this.scope() === 'commodity' ? detail.hourlySeriesCommodity : detail.hourlySeriesRealm,
    );
  });

  protected readonly priceChartSeries = computed(() => {
    if (this.priceRange() === 'hourly') return hourlyPointsToChartSeries(this.hourlyPoints());
    const series = dailyPointsToChartSeries(this.dailyPoints());
    const crafting = this.selectedCrafting();
    const analytics = this.craftingAnalytics();
    if (!series.length || !crafting || !analytics) return series;
    return [...series, ...craftCostSeries(this.dailyPoints(), analytics, crafting.craftedQuantity)];
  });

  protected readonly priceChartOptions = computed<Highcharts.Options>(() => {
    if (this.priceRange() === 'hourly') {
      const points = this.hourlyPoints();
      return this.chartOptionsForSeries(this.priceChartSeries(), {
        xLabelAt: (index) => hourOfDayLabel(points[index]?.hourOfDay),
      });
    }
    const points = this.dailyPoints();
    return this.chartOptionsForSeries(this.priceChartSeries(), {
      xLabelAt: (index) => dayOfMonthLabel(points[index]?.statDate),
    });
  });

  protected readonly craftingAnalyticsSeries = computed(() => {
    const analytics = this.craftingAnalytics();
    return analytics ? craftingAnalyticsToChartSeries(analytics) : [];
  });

  protected readonly craftingAnalyticsChartOptions = computed<Highcharts.Options>(() => {
    const points = this.craftingAnalytics()?.dailySeries ?? [];
    return this.chartOptionsForSeries(this.craftingAnalyticsSeries(), {
      xLabelAt: (index) => dayOfMonthLabel(points[index]?.statDate),
    });
  });

  protected craftingTooltipTitle(domainValue: number): string {
    return this.craftingAnalytics()?.dailySeries[Math.round(domainValue)]?.statDate ?? '';
  }

  protected craftingTooltipRows(domainValue: number): TooltipRow[] {
    const point = this.craftingAnalytics()?.dailySeries[Math.round(domainValue)];
    if (!point) return [];
    return [
      {
        label: $localize`:@@itemDetail.legend.profit:Profit`,
        amount: copperToCurrencyAmount(point.profit),
      },
      { label: $localize`:@@itemDetail.legend.roi:ROI`, value: this.formatRoi(point.roiPercent) },
      {
        label: $localize`:@@itemDetail.reagentCost:Reagent cost`,
        amount: copperToCurrencyAmount(point.reagentCost),
      },
      {
        label: $localize`:@@itemDetail.sellsFor:Sells for (each)`,
        amount: copperToCurrencyAmount(point.outputUnitPrice),
      },
    ];
  }

  protected readonly craftingHeatmapCells = computed<HeatmapCell[]>(() =>
    (this.craftingAnalytics()?.heatmap ?? []).map((cell) =>
      this.withCellTitle({
        row: cell.dayOfWeek,
        col: cell.hourOfDay,
        value: cell.profit,
        rows: [
          {
            label: $localize`:@@itemDetail.legend.profit:Profit`,
            amount: copperToCurrencyAmount(cell.profit),
          },
          {
            label: $localize`:@@itemDetail.tooltip.price:price`,
            amount: copperToCurrencyAmount(cell.outputUnitPrice),
          },
          {
            label: $localize`:@@itemDetail.legend.roi:ROI`,
            value: this.formatRoi(cell.roiPercent),
          },
          { label: $localize`:@@itemDetail.tooltip.samples:samples`, value: cell.sampleCount },
        ],
      }),
    ),
  );

  protected readonly bestTimes = computed(() =>
    bestAndWorstProfitCells(this.craftingAnalytics()?.heatmap ?? []).map((cell) => ({
      label: `${this.heatmapRowLabels[cell.dayOfWeek]} ${this.heatmapColumnLabels[cell.hourOfDay]}:00`,
      profit: cell.profit,
    })),
  );

  protected readonly hourlyPriceHeatmapCells = computed<HeatmapCell[]>(() =>
    hourlyPriceHeatmapCellsFromPoints(this.hourlyPoints()).map((cell) => this.withCellTitle(cell)),
  );

  /** "Mon · 17:00": the grid's column labels are bare hours to keep the axis readable. */
  private withCellTitle(cell: HeatmapCell): HeatmapCell {
    return {
      ...cell,
      title: `${this.heatmapRowLabels[cell.row]} · ${this.heatmapColumnLabels[cell.col]}:00`,
    };
  }

  protected readonly currentListingsPagination = computed(() =>
    currentListingsPagination(
      this.detail()?.currentListings.length ?? 0,
      this.currentListingsPage(),
      this.currentListingsPageSize,
    ),
  );

  /** Each listing with the cost of buying it and every cheaper listing. */
  protected readonly pagedCurrentListings = computed(() => {
    let cumulative = 0;
    const withCumulative = (this.detail()?.currentListings ?? []).map((listing) => {
      cumulative += listing.price * listing.quantity;
      return { ...listing, cumulative };
    });
    return pagedCurrentListings(withCumulative, this.currentListingsPagination());
  });

  protected readonly usedInProfessionOptions = computed(() =>
    usedInProfessionOptions(this.usedIn() ?? []),
  );

  protected readonly usedInRows = computed(() => {
    const profession = this.usedInProfession();
    const rows = this.usedIn() ?? [];
    return profession === 'all' ? rows : rows.filter((row) => row.professionName === profession);
  });

  protected readonly mostProfitableUse = computed(
    () => this.usedIn()?.find((row) => row.profitCopper != null) ?? null,
  );

  constructor() {
    toObservable(this.panelCtx)
      .pipe(
        distinctUntilChanged(marketDetailPanelContextsEqual),
        switchMap((ctx) => {
          if (!Number.isFinite(ctx.itemId)) {
            this.loading.set(false);
            this.error.set(true);
            this.detail.set(null);
            return of(null);
          }
          this.loading.set(true);
          this.error.set(false);
          this.currentListingsPage.set(0);
          this.craftingAnalytics.set(null);
          this.analyticsError.set(false);
          this.selectedRecipeId.set(null);
          this.usedIn.set(null);
          this.usedInError.set(false);
          this.usedInProfession.set('all');
          this.priceRange.set('14');
          const preferredRecipeId =
            ctx.recipeId != null && Number.isFinite(ctx.recipeId) ? ctx.recipeId : undefined;
          return this.detailService
            .loadItemDetail(
              ctx.region,
              ctx.realmSlug,
              ctx.itemId,
              ctx.variant,
              ctx.initialScope,
              undefined,
              preferredRecipeId,
            )
            .pipe(
              finalize(() => this.loading.set(false)),
              catchError(() => {
                this.error.set(true);
                this.detail.set(null);
                return of(null);
              }),
            );
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((response) => {
        if (!response) return;
        this.detail.set(response);
        this.titleChange.emit(response.item.name);
        this.selectedRecipeId.set(response.craftings[0]?.recipeId ?? null);
        this.loadSelectedRecipeAnalytics();
        if (response.reagentInRecipeCount > 0) this.loadUsedIn();
      });
  }

  protected selectRecipe(recipeId: string): void {
    const id = Number(recipeId);
    if (this.selectedRecipeId() === id) return;
    this.selectedRecipeId.set(id);
    this.loadSelectedRecipeAnalytics();
  }

  /** Hourly and 14 days are in the first response; 30 and 90 days fetch the longer daily history. */
  protected selectPriceRange(range: string): void {
    const detail = this.detail();
    if (!detail || !this.priceRangeOptions.some((option) => option.id === range)) return;
    this.priceRange.set(range as PriceRange);
    if (range === 'hourly') return;
    this.historyLoading.set(true);
    this.detailService
      .loadItemDetail(
        this.region(),
        this.realmSlug(),
        this.itemId(),
        this.variant(),
        detail.resolvedScope,
        undefined,
        this.recipeId() ?? undefined,
        Number(range) as HistoryDays,
      )
      .pipe(
        finalize(() => this.historyLoading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((longer) =>
        this.detail.update((current) =>
          current && current.item.id === longer.item.id
            ? {
                ...current,
                dailySeriesRealm: longer.dailySeriesRealm,
                dailySeriesCommodity: longer.dailySeriesCommodity,
              }
            : current,
        ),
      );
  }

  protected scrollToSection(id: string): void {
    this.document
      .getElementById(`${this.sectionIdPrefix}-${id}`)
      ?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  private loadUsedIn(): void {
    const itemId = this.itemId();
    this.detailService
      .loadUsedIn(this.region(), this.realmSlug(), itemId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (rows) => {
          if (this.itemId() === itemId) this.usedIn.set(rows);
        },
        error: () => this.usedInError.set(true),
      });
  }

  private loadSelectedRecipeAnalytics(): void {
    const recipeId = this.selectedRecipeId();
    if (recipeId == null) return;
    const reqId = ++this.analyticsRequestId;
    this.analyticsLoading.set(true);
    this.analyticsError.set(false);
    this.craftingAnalytics.set(null);
    this.detailService
      .loadCraftingAnalytics(
        this.region(),
        this.realmSlug(),
        this.itemId(),
        recipeId,
        this.variant(),
      )
      .pipe(
        finalize(() => {
          if (reqId === this.analyticsRequestId) {
            this.analyticsLoading.set(false);
          }
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (analytics) => {
          if (reqId !== this.analyticsRequestId) return;
          this.craftingAnalytics.set(analytics);
        },
        error: () => {
          if (reqId !== this.analyticsRequestId) return;
          this.analyticsError.set(true);
        },
      });
  }

  protected formatRoi(pct: number | null | undefined): string {
    if (pct == null || !Number.isFinite(pct)) return '—';
    const sign = pct > 0 ? '+' : '';
    return `${sign}${this.formatDecimal(pct, '1.1-1')}%`;
  }

  protected quantityLabel(quantity: number | null | undefined): string {
    if (quantity == null || !Number.isFinite(quantity)) return '—';
    return this.formatDecimal(Math.round(quantity), '1.0-0');
  }

  /** MoP Classic has no contributed sale stats, so its sold-per-day card keeps the snapshot sale rate. */
  protected readonly isClassic = computed(
    () => this.realmSelection.selected()?.gameVersion === 'classic',
  );

  protected saleRateCaption(rate: number | null | undefined): string {
    if (rate == null || !Number.isFinite(rate)) return '';
    const percent = this.percentPipe.transform(rate, '1.0-1', this.locale.formatLocale()) ?? '';
    return `${this.saleRateStatLabel} ${percent}`;
  }

  protected soldPerDayLabel(value: number | null | undefined): string {
    if (value == null || !Number.isFinite(value)) return '—';
    return this.formatDecimal(value, '1.0-0');
  }

  protected onCurrentListingsPageChange(page: number): void {
    this.currentListingsPage.set(page);
  }

  protected priceTooltipTitle(domainValue: number): string {
    if (this.priceRange() === 'hourly') {
      const point = this.hourlyTooltipPoint(domainValue);
      const prefix = `${String(point?.hourOfDay ?? 0).padStart(2, '0')}:00`;
      return point?.timestamp ? `${point.timestamp} · ${prefix}` : prefix;
    }
    const point = this.dailyPoints()[Math.round(domainValue)];
    return point?.statDate ?? $localize`:@@itemDetail.dayLabel:Day ${Math.round(domainValue) + 1}`;
  }

  protected priceTooltipRows(domainValue: number): TooltipRow[] {
    const display = (value: number | null | undefined) => this.numberDisplay(value);
    if (this.priceRange() === 'hourly') {
      return hourlyTooltipRows(this.hourlyTooltipPoint(domainValue), display);
    }
    return dailyTooltipRows(this.dailyPoints()[Math.round(domainValue)], display);
  }

  protected activePrice(detail: AuctionMarketItemDetailResponse) {
    return activeScopePrice(detail.summary, this.scope());
  }

  protected activeQuantity(detail: AuctionMarketItemDetailResponse) {
    return activeScopeQuantity(detail.summary, this.scope());
  }

  protected activePriceCaption(detail: AuctionMarketItemDetailResponse): string {
    return activeScopePriceCaption(detail.summary, this.scope());
  }

  protected readonly activeMetrics = computed(() => {
    const detail = this.detail();
    if (!detail) return null;
    return this.scope() === 'commodity' ? detail.commodity : detail.selectedRealm;
  });

  private chartOptionsForSeries(
    series: Parameters<typeof marketDetailChartOptions>[0],
    labels: { readonly xLabelAt?: (index: number) => string } = {},
  ): Highcharts.Options {
    return marketDetailChartOptions(series, this.locale.formatLocale(), labels);
  }

  private hourlyTooltipPoint(domainValue: number): AuctionMarketItemHourlyPoint | undefined {
    const points = this.hourlyPoints();
    if (points.length === 0) return undefined;
    return points[Math.max(0, Math.min(points.length - 1, Math.round(domainValue)))];
  }

  private numberDisplay(value: number | null | undefined): string {
    if (value == null || !Number.isFinite(value)) return '—';
    return this.formatDecimal(Math.round(value), '1.0-0');
  }

  private formatDecimal(value: number, digitsInfo: string): string {
    return (
      this.decimalPipe.transform(value, digitsInfo, this.locale.formatLocale()) ?? String(value)
    );
  }
}
