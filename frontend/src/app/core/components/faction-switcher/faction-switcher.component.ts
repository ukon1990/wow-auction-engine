import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { CdkMenu, CdkMenuItemRadio, CdkMenuTrigger } from '@angular/cdk/menu';
import { PillToggleComponent, SymbolIconComponent } from '@ui';

import { Realm } from '@api/generated';
import { AnalyticsService } from '@core/analytics/analytics.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { factionLabel, factionOptions } from '@core/utils/forever-realm';

/** Tailwind classes of a faction badge: fill plus readable text. */
export const FACTION_BADGE_CLASS: Record<Realm.FactionEnum, string> = {
  alliance: 'bg-faction-alliance text-on-faction-alliance',
  horde: 'bg-faction-horde text-on-faction-horde',
  blackwater: 'bg-faction-blackwater text-on-faction-blackwater',
};

/**
 * Switches the selected WoW Forever house to another faction of its ruleset. `menu`: a badge with a menu (header
 * realm line); `toggle`: three buttons (mobile drawer). Renders nothing outside Forever.
 */
@Component({
  selector: 'app-faction-switcher',
  imports: [CdkMenu, CdkMenuItemRadio, CdkMenuTrigger, PillToggleComponent, SymbolIconComponent],
  template: `
    @if (faction(); as current) {
      @if (variant() === 'menu') {
        <button
          type="button"
          class="inline-flex h-6 shrink-0 items-center gap-0.5 rounded-full border border-primary pl-2 pr-1 text-xs font-semibold focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container {{
            badgeClass(current)
          }}"
          [cdkMenuTriggerFor]="menu"
          [attr.aria-label]="triggerLabel()"
        >
          {{ label(current) }}
          <ee-symbol-icon class="text-[16px]" name="expand_more" />
        </button>
        <ng-template #menu>
          <div
            cdkMenu
            class="mt-1 w-64 rounded-arcane border border-white/10 bg-surface-container-high p-1.5 shadow-[0_18px_50px_rgba(0,0,0,0.55)]"
          >
            @for (option of options; track option.id) {
              <button
                type="button"
                cdkMenuItemRadio
                [cdkMenuItemChecked]="option.id === current"
                class="flex w-full items-center gap-2.5 rounded-md px-2.5 py-2 text-left text-sm text-on-surface hover:bg-white/5 focus:bg-white/5 focus:outline-none aria-checked:bg-surface-container-highest aria-checked:font-semibold"
                (cdkMenuItemTriggered)="switchTo(option.id)"
              >
                <span
                  class="inline-flex h-5 w-5 items-center justify-center rounded-full text-[11px] font-semibold {{
                    badgeClass(option.id)
                  }}"
                  aria-hidden="true"
                  >{{ option.label.charAt(0) }}</span
                >
                {{ option.label }}
                @if (option.id === current) {
                  <ee-symbol-icon class="ml-auto text-[18px] text-primary" name="check" />
                } @else if (option.id === 'blackwater') {
                  <span class="ml-auto text-xs text-on-surface-variant" i18n="@@faction.neutral"
                    >neutral</span
                  >
                }
              </button>
            }
            <p
              class="px-2.5 py-1.5 text-xs leading-snug text-on-surface-variant"
              i18n="@@faction.switchHint"
            >
              Opens this page on that house. Your search and filters stay.
            </p>
          </div>
        </ng-template>
      } @else {
        <div class="flex flex-col gap-2 border-b border-white/10 px-4 py-3">
          <ee-pill-toggle
            i18n-label="@@faction.label"
            label="Faction"
            [options]="options"
            [value]="current"
            (selected)="switchTo($any($event))"
          />
          <p class="text-xs leading-snug text-on-surface-variant" i18n="@@faction.neutralHint">
            Blackwater is neutral: Alliance and Horde characters can both use it.
          </p>
        </div>
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FactionSwitcherComponent {
  private readonly selection = inject(RealmSelectionService);
  private readonly analytics = inject(AnalyticsService);

  readonly variant = input<'menu' | 'toggle'>('menu');
  /** After a switch started, so a drawer can close like its other links do. */
  readonly switched = output<void>();

  protected readonly options = factionOptions();
  protected readonly faction = computed(() =>
    this.selection.isForever() ? this.selection.selected()?.faction : undefined,
  );
  protected readonly triggerLabel = computed(() => {
    const faction = this.label(this.faction());
    return $localize`:@@faction.switchLabel:Faction: ${faction}:faction:. Switch faction`;
  });
  protected readonly label = factionLabel;

  protected badgeClass(faction: Realm.FactionEnum): string {
    return FACTION_BADGE_CLASS[faction];
  }

  protected switchTo(faction: Realm.FactionEnum): void {
    if (faction === this.faction()) return;
    this.analytics.track('faction_switched');
    void this.selection.switchFaction(faction);
    this.switched.emit();
  }
}
