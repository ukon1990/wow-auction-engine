import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import type { DestroyFields } from '@ui';

export type DestroyAction = NonNullable<DestroyFields['destroyAction']>;
export type DestroySource = NonNullable<DestroyFields['destroySource']>;

/** Own and community yields give a value from this many casts. */
export const MIN_DESTROY_CASTS = 20;

export function destroyActionVerb(action: DestroyAction): string {
  switch (action) {
    case 'mill':
      return $localize`:@@destroy.action.mill:Mill`;
    case 'prospect':
      return $localize`:@@destroy.action.prospect:Prospect`;
    default:
      return $localize`:@@destroy.action.disenchant:Disenchant`;
  }
}

/** The destroy columns of a search row; the margin percent is of [base], the listing price or reagent cost. */
export function toDestroyFields(
  row: Omit<DestroyFields, 'destroyMarginPercent'>,
  base: number | null | undefined,
): DestroyFields {
  const margin = row.destroyMargin ?? null;
  return {
    destroyAction: row.destroyAction ?? null,
    destroyValue: row.destroyValue ?? null,
    destroyMargin: margin,
    destroyMarginPercent: margin != null && base ? (100 * margin) / base : null,
    destroySource: row.destroySource ?? null,
    destroyCasts: row.destroyCasts ?? null,
  };
}

const ACTION_CLASS: Record<DestroyAction, string> = {
  disenchant: 'bg-secondary-container/60 text-secondary',
  mill: 'bg-green-900/60 text-green-300',
  prospect: 'bg-primary/15 text-primary',
};

/** The destroy action as a coloured letter (D, M or P); screen readers hear the verb. */
@Component({
  selector: 'app-destroy-action',
  template: `<span
      aria-hidden="true"
      class="inline-flex h-[18px] w-[18px] items-center justify-center rounded text-[11px] font-bold"
      [class]="actionClass()"
      [title]="verb()"
      >{{ verb().charAt(0) }}</span
    ><span class="sr-only">{{ verb() }}</span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DestroyActionComponent {
  readonly action = input.required<DestroyAction>();
  protected readonly verb = computed(() => destroyActionVerb(this.action()));
  protected readonly actionClass = computed(() => ACTION_CLASS[this.action()]);
}

const SOURCE_CLASS: Record<DestroySource, string> = {
  own: 'border-primary/50 text-primary',
  community: 'border-tertiary/50 text-tertiary',
  researched: 'border-white/15 text-outline',
};

/** Where a destroy value comes from: the player's own destroys, players' counted ones or the researched table. */
@Component({
  selector: 'app-destroy-source',
  template: `<span
    class="inline-block rounded-full border px-1.5 text-[11px] font-semibold whitespace-nowrap"
    [class]="sourceClass()"
    [title]="title()"
    ><span class="sr-only" i18n="@@destroySource.prefix">Destroy value from:</span>&ngsp;
    @switch (source()) {
      @case ('own') {
        <ng-container i18n="@@saleStats.source.own">Yours</ng-container>
      }
      @case ('community') {
        <ng-container i18n="@@saleStats.source.community">Community</ng-container>
      }
      @default {
        <ng-container i18n="@@destroySource.researched">Researched</ng-container>
      }
    }
  </span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DestroySourceComponent {
  readonly source = input.required<DestroySource>();
  protected readonly sourceClass = computed(() => SOURCE_CLASS[this.source()]);
  protected readonly title = computed(() => {
    switch (this.source()) {
      case 'own':
        return $localize`:@@destroySource.ownHint:From your own destroys`;
      case 'community':
        return $localize`:@@destroySource.communityHint:From players' counted destroys`;
      default:
        return $localize`:@@destroySource.researchedHint:From the addon's researched disenchant table`;
    }
  });
}
