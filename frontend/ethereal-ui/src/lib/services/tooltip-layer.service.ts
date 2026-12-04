import { NgTemplateOutlet } from '@angular/common';
import {
  afterRenderEffect,
  ApplicationRef,
  ChangeDetectionStrategy,
  Component,
  type ComponentRef,
  createComponent,
  DestroyRef,
  DOCUMENT,
  type ElementRef,
  EnvironmentInjector,
  inject,
  Injectable,
  signal,
  type TemplateRef,
  viewChild,
} from '@angular/core';
import type { SafeHtml } from '@angular/platform-browser';

import {
  placeTooltip,
  tooltipPointFromEvent,
  type TooltipPoint,
} from '../helpers/tooltip-position';

export interface TooltipLayerContent<Context = unknown> {
  /** Whoever showed the tooltip; only the same owner can hide it again. */
  readonly owner: object;
  /** Sanitised HTML, rendered first (Wowhead item tooltips). */
  readonly html?: SafeHtml | null;
  /** Template rendered below the HTML. */
  readonly template?: TemplateRef<Context> | null;
  readonly context?: Context;
  /** Element id, for `aria-describedby` on the trigger. */
  readonly id?: string;
  /** Classes for the tooltip box (frame, padding, max width). */
  readonly panelClass?: string;
}

/**
 * The one tooltip layer of the app: a fixed element at the end of `<body>`, above nav, modals and dropdowns
 * (z-index 1100) and below toasts (1200). It follows the pointer and stays inside the viewport.
 */
@Injectable({ providedIn: 'root' })
export class TooltipLayerService {
  private readonly appRef = inject(ApplicationRef);
  private readonly environmentInjector = inject(EnvironmentInjector);
  private readonly document = inject(DOCUMENT);
  private layerRef: ComponentRef<TooltipLayerComponent> | null = null;

  readonly content = signal<TooltipLayerContent | null>(null);
  readonly point = signal<TooltipPoint>({ x: 0, y: 0 });

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.layerRef?.location.nativeElement.remove();
      this.layerRef?.destroy();
    });
  }

  show<Context>(content: TooltipLayerContent<Context>, event?: MouseEvent | FocusEvent): void {
    if (event) this.move(event);
    this.mountLayer();
    this.content.set(content as TooltipLayerContent);
  }

  move(event: MouseEvent | FocusEvent): void {
    this.point.set(tooltipPointFromEvent(event));
  }

  hide(owner: object): void {
    if (this.content()?.owner === owner) this.content.set(null);
  }

  private mountLayer(): void {
    if (this.layerRef) return;
    this.layerRef = createComponent(TooltipLayerComponent, {
      environmentInjector: this.environmentInjector,
    });
    this.appRef.attachView(this.layerRef.hostView);
    this.document.body.appendChild(this.layerRef.location.nativeElement);
  }
}

@Component({
  selector: 'ee-tooltip-layer',
  imports: [NgTemplateOutlet],
  template: `
    @if (layer.content(); as content) {
      <div
        #tooltip
        class="pointer-events-none fixed left-0 top-0 z-[1100]"
        [class]="content.panelClass ?? ''"
        [attr.id]="content.id ?? null"
        [attr.role]="content.html || content.id ? 'tooltip' : null"
      >
        @if (content.html) {
          <div [innerHTML]="content.html"></div>
        }
        @if (content.template) {
          <ng-container
            [ngTemplateOutlet]="content.template"
            [ngTemplateOutletContext]="content.context ?? null"
          />
        }
      </div>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TooltipLayerComponent {
  protected readonly layer = inject(TooltipLayerService);
  private readonly tooltip = viewChild<ElementRef<HTMLElement>>('tooltip');
  /** Bumped when the tooltip's size changes (content loaded later), to place it again. */
  private readonly resized = signal(0);

  constructor() {
    const observer =
      typeof ResizeObserver === 'undefined'
        ? null
        : new ResizeObserver(() => this.resized.update((count) => count + 1));
    let observed: HTMLElement | null = null;
    inject(DestroyRef).onDestroy(() => observer?.disconnect());
    afterRenderEffect({
      write: () => {
        const point = this.layer.point();
        this.layer.content();
        this.resized();
        const element = this.tooltip()?.nativeElement;
        if (!element) return;
        if (element !== observed) {
          observer?.disconnect();
          observer?.observe(element);
          observed = element;
        }
        const viewport = element.ownerDocument.documentElement;
        const { leftPx, topPx } = placeTooltip(
          point,
          { width: element.offsetWidth, height: element.offsetHeight },
          { width: viewport.clientWidth, height: viewport.clientHeight },
        );
        element.style.left = `${leftPx}px`;
        element.style.top = `${topPx}px`;
      },
    });
  }
}
