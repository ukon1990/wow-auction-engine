import { formatNumber, isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  LOCALE_ID,
  output,
  PLATFORM_ID,
  signal,
  viewChild,
} from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { ItemDetailModalService } from '@core/services/item-detail-modal.service';
import {
  activeFilterChips,
  FilterBarComponent,
  FilterChipsComponent,
  FilterOptionChanged,
  FilterPanelComponent,
  FilterRangeChanged,
  FilterSection,
  SearchInputComponent,
  SymbolIconComponent,
} from '@ui';

/** From this width an opened item shows beside the table instead of in a modal. */
const DOCK_DETAIL_QUERY = '(min-width: 1680px)';

/**
 * Search field with the filters beside it as dropdowns, the active filters as chips, then the projected
 * table. Below the `lg` breakpoint the dropdowns give way to a Filters button that opens a drawer.
 */
@Component({
  selector: 'app-filter-layout',
  host: {
    class: 'flex min-h-0 min-w-0 flex-1 flex-col gap-element-gap phone:flex-auto',
    '(document:keydown.escape)': 'drawerOpen.set(false)',
  },
  imports: [
    FilterBarComponent,
    FilterChipsComponent,
    FilterPanelComponent,
    ReactiveFormsModule,
    SearchInputComponent,
    SymbolIconComponent,
  ],
  template: `
    <div
      class="flex flex-wrap items-center gap-2 phone:sticky phone:top-16 phone:z-20 phone:-mx-container-padding phone:flex-nowrap phone:border-b phone:border-white/10 phone:bg-background phone:px-container-padding phone:py-2"
    >
      <ee-search-input
        [formControl]="searchField()"
        class="min-w-0 flex-1 basis-64 phone:basis-0"
      />
      <ee-filter-bar
        class="hidden lg:flex"
        [sections]="sections()"
        (optionSelected)="optionSelected.emit($event)"
        (optionToggled)="optionToggled.emit($event)"
        (rangeChanged)="rangeChanged.emit($event)"
      />
      <button
        type="button"
        class="inline-flex h-10 shrink-0 items-center gap-2 rounded border border-white/10 bg-surface-container-high px-3 phone:h-12 ee-label text-on-surface transition hover:bg-surface-container-highest focus-visible:ring-2 focus-visible:ring-primary/60 lg:hidden"
        aria-haspopup="dialog"
        aria-label="Open filters"
        i18n-aria-label="@@filters.open"
        [attr.aria-expanded]="drawerOpen()"
        (click)="drawerOpen.set(true)"
      >
        <ee-symbol-icon aria-hidden="true" class="text-base" name="filter_alt" />
        <span i18n="@@filters.titleShort">Filters</span>
        @if (activeCount() > 0) {
          <span
            class="rounded-full bg-primary px-1.5 text-[11px] font-bold leading-4 text-on-primary"
            >{{ activeCount() }}</span
          >
        }
      </button>
    </div>
    <ee-filter-chips
      [sections]="sections()"
      (optionSelected)="optionSelected.emit($event)"
      (optionToggled)="optionToggled.emit($event)"
      (rangeChanged)="rangeChanged.emit($event)"
      (reset)="reset.emit()"
    />
    <div class="flex min-h-0 min-w-0 flex-1 gap-element-gap phone:flex-auto">
      <ng-content />
      <aside
        #dock
        class="min-h-0 w-[clamp(42rem,40%,72rem)] shrink-0"
        [class.hidden]="!detailDocked()"
      ></aside>
    </div>
    <div
      class="fixed inset-0 z-50 flex transition-opacity duration-300 phone:flex-col lg:hidden"
      [attr.aria-hidden]="!drawerOpen()"
      [attr.aria-label]="drawerOpen() ? drawerLabel : null"
      [attr.aria-modal]="drawerOpen() ? 'true' : null"
      [attr.inert]="drawerOpen() ? null : ''"
      [attr.role]="drawerOpen() ? 'dialog' : null"
      [class.opacity-0]="!drawerOpen()"
      [class.pointer-events-none]="!drawerOpen()"
    >
      <button
        type="button"
        class="flex-1 bg-black/60"
        aria-label="Close filters"
        i18n-aria-label="@@filters.close"
        (click)="drawerOpen.set(false)"
      ></button>
      <ee-filter-panel
        class="flex h-full w-[min(22rem,90vw)] transition-transform duration-300 ease-out phone:h-[85dvh] phone:w-full phone:translate-x-0"
        panelClass="flex min-h-0 w-full flex-1 flex-col overflow-hidden border-l border-white/10 bg-surface phone:rounded-t-2xl phone:border-l-0 phone:border-t"
        [applyLabel]="applyLabel()"
        [class.translate-x-full]="!drawerOpen()"
        [class.phone:translate-y-full]="!drawerOpen()"
        [sections]="sections()"
        (closed)="drawerOpen.set(false)"
        (optionSelected)="optionSelected.emit($event)"
        (optionToggled)="optionToggled.emit($event)"
        (rangeChanged)="rangeChanged.emit($event)"
        (reset)="reset.emit(); drawerOpen.set(false)"
      />
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FilterLayoutComponent {
  readonly sections = input.required<readonly FilterSection[]>();
  readonly searchField = input.required<FormControl>();
  readonly optionToggled = output<string>();
  readonly optionSelected = output<FilterOptionChanged>();
  readonly rangeChanged = output<FilterRangeChanged>();
  readonly reset = output<void>();
  /** The number of results, for the filter sheet's "Show N items" button. */
  readonly resultCount = input<number | undefined>(undefined);
  private readonly locale = inject(LOCALE_ID);
  protected readonly applyLabel = computed(() => {
    const count = this.resultCount();
    if (count === undefined) return '';
    const items = formatNumber(count, this.locale, '1.0-0');
    return $localize`:@@filters.showResults:Show ${items}:count: items`;
  });

  protected readonly drawerLabel = $localize`:@@filters.options:Filter options`;
  protected readonly drawerOpen = signal(false);

  private readonly itemDetail = inject(ItemDetailModalService);
  private readonly dock = viewChild<ElementRef<HTMLElement>>('dock');
  private readonly wide = signal(false);
  protected readonly detailDocked = this.itemDetail.docked;

  constructor() {
    const media = isPlatformBrowser(inject(PLATFORM_ID))
      ? window.matchMedia?.(DOCK_DETAIL_QUERY)
      : undefined;
    if (!media) return;
    const sync = () => this.wide.set(media.matches);
    sync();
    media.addEventListener('change', sync);
    effect(() =>
      this.itemDetail.setDockTarget(this.wide() ? (this.dock()?.nativeElement ?? null) : null),
    );
    inject(DestroyRef).onDestroy(() => {
      media.removeEventListener('change', sync);
      // A docked detail belongs to this page; it must not reopen as a modal over the next one.
      if (this.itemDetail.docked()) this.itemDetail.close();
      this.itemDetail.setDockTarget(null);
    });
  }
  protected readonly activeCount = computed(() => activeFilterChips(this.sections()).length);
}
