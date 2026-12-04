import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { ItemQuality } from '../../models/ui-models';
import { qualityToneClasses } from '../../helpers/quality';

@Component({
  selector: 'ee-badge',
  template: ` <span [class]="badgeClass()">
    <ng-content />
  </span>`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BadgeComponent {
  readonly quality = input<ItemQuality>('rare');

  protected badgeClass(): string {
    return `inline-flex rounded border px-2 py-1 ee-label ${qualityToneClasses(this.quality())}`;
  }
}

/** Marks a feature that is still being built; the text stays "Beta" for screen readers, the hint is a tooltip. */
@Component({
  selector: 'ee-beta-badge',
  imports: [BadgeComponent],
  host: { class: 'inline-flex shrink-0' },
  // `&ngsp;` keeps a space before the badge so screen readers say "World Beta", not "WorldBeta".
  template: `&ngsp;<ee-badge
      quality="epic"
      class="cursor-help"
      title="Based on data players submit; still being built and checked"
      i18n-title="@@badge.betaHint"
      i18n="@@badge.beta"
      >Beta</ee-badge
    >`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BetaBadgeComponent {}
