import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { SkeletonDirective } from '../../directives/skeleton.directive';

/** How the frame uses vertical space under the header. */
export type PageFrameBodyLayout = 'scroll' | 'fill';

@Component({
  selector: 'ee-page-frame',
  imports: [SkeletonDirective],
  host: {
    class: 'flex min-h-0 min-w-0 flex-1 flex-col phone:flex-auto',
  },
  template: `
    <main id="page-main" [class]="mainClass()" tabindex="-1">
      <div [class]="innerClass()">
        <header
          class="flex flex-wrap items-end justify-between gap-x-6 gap-y-3"
          [eeSkeleton]="loading()"
        >
          <div class="flex min-w-0 flex-col gap-2">
            @if (eyebrow()) {
              <p
                class="ee-label text-outline"
                [attr.id]="titleId() ? titleId() + '-eyebrow' : null"
                i18n="@@pageFrame.eyebrow"
              >
                {{ eyebrow() }}
              </p>
            }
            <div class="flex flex-wrap items-center gap-3">
              <h1
                class="font-cinzel text-3xl font-bold text-primary sm:text-4xl"
                [attr.id]="titleId()"
                i18n="@@pageFrame.title"
              >
                {{ title() }}
              </h1>
              <ng-content select="[eePageTitleAddon]" />
            </div>
          </div>
          <ng-content select="[eePageActions]" />
        </header>
        <ng-content />
      </div>
    </main>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
/**
 * Page header and scroll area. Content marked `eePageActions` sits beside the title (below it when narrow);
 * `eePageTitleAddon` (a badge) sits right after the heading.
 */
export class PageFrameComponent {
  readonly title = input.required<string>();
  readonly eyebrow = input('');
  readonly loading = input(false);
  /**
   * `scroll` (default): this frame is the vertical scroll container for long pages (Codex, docs).
   * `fill`: clip to the viewport height; use with nested `min-h-0` + internal scroll (e.g. data tables).
   */
  readonly bodyLayout = input<PageFrameBodyLayout>('scroll');

  /** Optional id for the `<h1>` (eyebrow gets `{id}-eyebrow`) — for `aria-labelledby` / anchors. */
  readonly titleId = input<string | undefined>(undefined);

  protected readonly mainClass = computed(() => {
    const base =
      'relative flex min-h-0 min-w-0 flex-1 flex-col scroll-mt-20 outline-none focus:outline-none p-container-padding';
    // On phones the document scrolls instead, and clip (not hidden) keeps sticky children tied to the viewport.
    const phone = 'phone:flex-auto phone:overflow-x-clip phone:overflow-y-visible';
    return this.bodyLayout() === 'fill'
      ? `${base} overflow-x-hidden overflow-y-hidden ${phone}`
      : `${base} overflow-x-hidden overflow-y-auto overscroll-y-contain ${phone}`;
  });

  protected readonly innerClass = computed(() => {
    const base = 'mx-auto flex w-full flex-col gap-element-gap';
    return this.bodyLayout() === 'fill'
      ? `${base} h-full min-h-0 flex-1 phone:h-auto phone:flex-auto`
      : `${base} max-w-[1500px] min-h-min pb-8 sm:pb-10`;
  });
}
