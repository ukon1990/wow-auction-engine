import { DestroyRef, Directive, inject, input, signal, type TemplateRef } from '@angular/core';

import { TooltipLayerService } from '@ui';

let nextId = 0;

/** The tooltip card's frame in the tooltip layer, as Leaflet's map tooltips look. */
export const TOOLTIP_CARD_CLASS =
  'w-[380px] max-w-[90vw] whitespace-normal rounded-md border border-white/10 bg-surface-container-highest p-3 text-sm text-on-surface shadow-[0_18px_50px_rgb(0_0_0/0.55)]';

/**
 * Shows a template as a card in the app's tooltip layer, a moment after the host is hovered or focused; leaving,
 * blurring or Escape hides it. While it shows, the host is described by it.
 */
@Directive({
  selector: '[appTemplateTooltip]',
  host: {
    '(mouseenter)': 'open($event)',
    '(focusin)': 'open($event)',
    '(mousemove)': 'shown() && layer.move($event)',
    '(mouseleave)': 'close()',
    '(focusout)': 'close()',
    '(document:keydown.escape)': 'close()',
    '[attr.aria-describedby]': 'shown() ? id : null',
  },
})
export class TemplateTooltipDirective {
  readonly template = input.required<TemplateRef<unknown>>({ alias: 'appTemplateTooltip' });
  readonly context = input<unknown>(undefined, { alias: 'appTemplateTooltipContext' });

  protected readonly layer = inject(TooltipLayerService);
  protected readonly id = `app-template-tooltip-${nextId++}`;
  protected readonly shown = signal(false);
  private timer?: ReturnType<typeof setTimeout>;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.close());
  }

  protected open(event: MouseEvent | FocusEvent): void {
    // A tap fires mouseenter and focus but never mouseleave, so on touch the card would stick: hover and keyboard only.
    if (
      event instanceof FocusEvent
        ? !isFocusVisible(event.target)
        : !matchMedia('(hover: hover)').matches
    )
      return;
    clearTimeout(this.timer);
    this.timer = setTimeout(() => {
      this.layer.show(
        {
          owner: this,
          template: this.template(),
          context: this.context(),
          id: this.id,
          panelClass: TOOLTIP_CARD_CLASS,
        },
        event,
      );
      this.shown.set(true);
    }, 300);
  }

  protected close(): void {
    clearTimeout(this.timer);
    this.layer.hide(this);
    this.shown.set(false);
  }
}

function isFocusVisible(target: EventTarget | null): boolean {
  return target instanceof Element && target.matches(':focus-visible');
}
