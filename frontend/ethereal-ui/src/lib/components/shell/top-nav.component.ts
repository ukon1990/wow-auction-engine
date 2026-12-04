import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  effect,
  HostListener,
  inject,
  input,
  OnDestroy,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { Params, RouterLink, RouterLinkActive } from '@angular/router';

import { CharacterSummary, LocaleOption, NavItem } from '../../models/ui-models';
import { BetaBadgeComponent } from '../primitives/badge.component';
import { SymbolIconComponent } from '../primitives/symbol-icon.component';
import { NAV_ACTIVE_MATCH_OPTIONS } from './nav-active-match';
import { TopNavDropdownItemComponent } from './top-nav-dropdown-item.component';
import { TopNavItemComponent } from './top-nav-item.component';

@Component({
  selector: 'ee-top-nav',
  // On phones the document scrolls, so the host (not just the header inside it) has to stick.
  host: { class: 'phone:sticky phone:top-0 phone:z-50' },
  imports: [
    BetaBadgeComponent,
    NgTemplateOutlet,
    RouterLinkActive,
    SymbolIconComponent,
    RouterLink,
    TopNavDropdownItemComponent,
    TopNavItemComponent,
  ],
  templateUrl: './top-nav.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TopNavComponent implements OnDestroy {
  private static readonly FIT_BUFFER_PX = 12;
  private static readonly MIN_DESKTOP_WIDTH_PX = 768;

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly header = viewChild<ElementRef<HTMLElement>>('header');
  private readonly leftCluster = viewChild<ElementRef<HTMLElement>>('leftCluster');
  private readonly brandBlock = viewChild<ElementRef<HTMLElement>>('brandBlock');
  private readonly brandLink = viewChild<ElementRef<HTMLElement>>('brandLink');
  private readonly realmRow = viewChild<ElementRef<HTMLElement>>('realmRow');
  private readonly actionCluster = viewChild<ElementRef<HTMLElement>>('actionCluster');
  private readonly measureNav = viewChild<ElementRef<HTMLElement>>('measureNav');

  readonly items = input.required<readonly NavItem[]>();
  readonly activeId = input.required<string>();
  readonly character = input.required<CharacterSummary>();
  /** Shows `character().realm` as a link back to the realm picker. */
  readonly showRealm = input(false);
  readonly accountRouterLink = input<string | readonly unknown[]>('/login');
  readonly accountQueryParams = input<Params | null>(null);
  readonly accountLabel = input('Account');
  readonly localeOptions = input<readonly LocaleOption[]>([]);
  readonly activeLocale = input('en');
  readonly mobileDrawerOpen = input(false);
  readonly navSelected = output<string>();
  readonly localeSelected = output<string>();
  readonly toggleMobileDrawer = output<void>();
  readonly subText = input<string>('');
  /** Tooltip of the sub text; defaults to the sub text itself (it may be truncated). */
  readonly subTextTitle = input<string>('');
  /** A short form of the sub text ("37 min"), shown as a badge on phones in place of the sub text. */
  readonly subTextShort = input<string>('');

  protected readonly navActiveMatchOptions = NAV_ACTIVE_MATCH_OPTIONS;
  protected readonly openDropdownId = signal<string | null>(null);
  protected readonly useMobileNavigation = signal(true);

  /** Width of the language and account buttons, kept while they are hidden so the fit check cannot flip-flop. */
  private actionClusterWidth = 0;
  private resizeObserver: ResizeObserver | null = null;
  private measureFrame = 0;

  constructor() {
    afterNextRender(() => {
      this.resizeObserver = new ResizeObserver(() => {
        this.scheduleNavigationMeasurement();
      });
      for (const element of this.observedElements()) {
        this.resizeObserver.observe(element);
      }
      this.scheduleNavigationMeasurement();
    });

    effect(() => {
      this.items();
      this.localeOptions();
      this.activeLocale();
      this.subText();
      this.showRealm();
      this.character();
      this.accountLabel();
      this.scheduleNavigationMeasurement();
    });
  }

  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: MouseEvent): void {
    const target = event.target;
    if (target instanceof Node && this.host.nativeElement.contains(target)) {
      return;
    }
    this.closeDropdown();
  }

  @HostListener('document:keydown.escape')
  protected onDocumentEscape(): void {
    this.closeDropdown();
  }

  @HostListener('window:resize')
  protected onWindowResize(): void {
    this.scheduleNavigationMeasurement();
  }

  protected onPrimaryButton(id: string): void {
    this.navSelected.emit(id);
  }

  protected hasChildren(item: NavItem): boolean {
    return Boolean(item.children?.length);
  }

  protected isDropdownOpen(id: string): boolean {
    return this.openDropdownId() === id;
  }

  protected toggleDropdown(id: string): void {
    this.openDropdownId.update((openId) => (openId === id ? null : id));
  }

  protected closeDropdown(): void {
    this.openDropdownId.set(null);
  }

  protected onDropdownButton(id: string): void {
    this.navSelected.emit(id);
    this.closeDropdown();
  }

  protected onMobilePrimaryButton(id: string): void {
    this.navSelected.emit(id);
    this.closeMobileNavigation();
  }

  protected onMobileLinkSelected(): void {
    this.closeMobileNavigation();
  }

  protected onLocaleChange(event: Event): void {
    const select = event.target as HTMLSelectElement | null;
    if (select?.value) {
      this.localeSelected.emit(select.value);
    }
  }

  protected onMobileLocaleChange(event: Event): void {
    this.onLocaleChange(event);
    this.closeMobileNavigation();
  }

  ngOnDestroy(): void {
    this.resizeObserver?.disconnect();
    if (this.measureFrame) {
      cancelAnimationFrame(this.measureFrame);
    }
  }

  private scheduleNavigationMeasurement(): void {
    if (typeof requestAnimationFrame !== 'function') {
      return;
    }
    cancelAnimationFrame(this.measureFrame);
    this.measureFrame = requestAnimationFrame(() => {
      this.measureFrame = 0;
      this.updateNavigationMode();
    });
  }

  private updateNavigationMode(): void {
    const header = this.header()?.nativeElement;
    const leftCluster = this.leftCluster()?.nativeElement;
    const brandBlock = this.brandBlock()?.nativeElement;
    const actionCluster = this.actionCluster()?.nativeElement;
    const measureNav = this.measureNav()?.nativeElement;
    if (!header || !leftCluster || !brandBlock || !actionCluster || !measureNav) {
      return;
    }

    const nextUseMobileNavigation = this.shouldUseMobileNavigation(
      header,
      leftCluster,
      brandBlock,
      actionCluster,
      measureNav,
    );
    this.applyNavigationMode(nextUseMobileNavigation);
  }

  private shouldUseMobileNavigation(
    header: HTMLElement,
    leftCluster: HTMLElement,
    brandBlock: HTMLElement,
    actionCluster: HTMLElement,
    measureNav: HTMLElement,
  ): boolean {
    if (actionCluster.offsetWidth) this.actionClusterWidth = actionCluster.offsetWidth;
    const headerStyles = getComputedStyle(header);
    const leftStyles = getComputedStyle(leftCluster);
    const headerHorizontalPadding =
      this.cssPixels(headerStyles.paddingLeft) + this.cssPixels(headerStyles.paddingRight);
    const headerGap = this.cssPixels(headerStyles.columnGap || headerStyles.gap);
    const leftGap = this.cssPixels(leftStyles.columnGap || leftStyles.gap);

    const availableWidth =
      header.clientWidth -
      headerHorizontalPadding -
      this.actionClusterWidth -
      headerGap -
      TopNavComponent.FIT_BUFFER_PX;
    // The sub text truncates, so only the brand link and the realm link must fit beside the nav.
    const brandWidth = Math.max(
      this.brandLink()?.nativeElement.scrollWidth ?? brandBlock.scrollWidth,
      this.realmRow()?.nativeElement.scrollWidth ?? 0,
    );
    const requiredWidth = brandWidth + measureNav.scrollWidth + leftGap;
    return (
      header.clientWidth < TopNavComponent.MIN_DESKTOP_WIDTH_PX || requiredWidth > availableWidth
    );
  }

  private applyNavigationMode(nextUseMobileNavigation: boolean): void {
    if (this.useMobileNavigation() !== nextUseMobileNavigation) {
      this.useMobileNavigation.set(nextUseMobileNavigation);
      if (nextUseMobileNavigation) {
        this.closeDropdown();
      } else if (this.mobileDrawerOpen()) {
        this.toggleMobileDrawer.emit();
      }
    }
  }

  protected closeMobileNavigation(): void {
    if (this.mobileDrawerOpen()) {
      this.toggleMobileDrawer.emit();
    }
  }

  private observedElements(): HTMLElement[] {
    return [
      this.header()?.nativeElement,
      this.leftCluster()?.nativeElement,
      this.brandBlock()?.nativeElement,
      this.actionCluster()?.nativeElement,
      this.measureNav()?.nativeElement,
    ].filter((element): element is HTMLElement => Boolean(element));
  }

  private cssPixels(value: string): number {
    const parsed = Number.parseFloat(value);
    return Number.isFinite(parsed) ? parsed : 0;
  }
}
