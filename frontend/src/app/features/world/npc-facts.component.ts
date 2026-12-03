import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import type { NpcFacts, NpcReaction } from '@api/generated';

const REACTION_CLASSES: Record<NpcReaction, string> = {
  hostile: 'border-error/40 text-error',
  neutral: 'border-primary/40 text-primary',
  friendly: 'border-green-300/40 text-green-300',
};

/**
 * What players' addons read about an NPC: its title, a line of level, classification, creature type and family, race
 * and what its corpse gives, and how it stands to each faction. Only known facts show; nothing without any.
 */
@Component({
  selector: 'app-npc-facts',
  template: `
    @if (facts(); as facts) {
      @if (facts.title) {
        <p class="text-xs text-on-surface-variant">&lt;{{ facts.title }}&gt;</p>
      }
      <p class="npc-facts text-xs text-on-surface-variant">
        @if (level(); as level) {
          <span i18n="@@npcFacts.level">Level {{ level }}</span>
        }
        @if (facts.classification) {
          <!-- prettier-ignore -->
          <span class="font-semibold text-primary" i18n="@@npcFacts.classification">{facts.classification, select, elite {Elite} rare {Rare} rareElite {Rare elite} worldBoss {Boss} other {}}</span>
        }
        @if (facts.creatureTypeId || facts.creatureType || facts.family) {
          <span>
            @if (facts.creatureTypeId) {
              <!-- prettier-ignore -->
              <ng-container i18n="@@npcFacts.type">{facts.creatureTypeId, select, 1 {Beast} 2 {Dragonkin} 3 {Demon} 4 {Elemental} 5 {Giant} 6 {Undead} 7 {Humanoid} 8 {Critter} 9 {Mechanical} 11 {Totem} 12 {Non-combat pet} 13 {Gas cloud} 14 {Wild pet} 15 {Aberration} other {}}</ng-container>
            } @else {
              {{ facts.creatureType }}
            }
            @if (facts.family) {
              ({{ facts.family }})
            }
          </span>
        }
        @if (facts.race) {
          <span>{{ facts.race }}</span>
        }
        @if (facts.skin) {
          <!-- prettier-ignore -->
          <span i18n="@@npcFacts.skin">{facts.skin, select, leather {Skinnable} herb {Herbalism} ore {Mining} engineering {Engineering} other {}}</span>
        }
      </p>
      @if (facts.reactionAlliance || facts.reactionHorde) {
        <p class="mt-1 flex flex-wrap gap-1.5 text-[0.7rem]">
          @if (facts.reactionAlliance; as reaction) {
            <!-- prettier-ignore -->
            <span class="rounded-full border px-2" [class]="reactionClasses[reaction]"><ng-container i18n="@@npcFacts.alliance">Alliance</ng-container>: <ng-container i18n="@@npcFacts.reaction">{reaction, select, hostile {hostile} neutral {neutral} friendly {friendly} other {}}</ng-container></span>
          }
          @if (facts.reactionHorde; as reaction) {
            <!-- prettier-ignore -->
            <span class="rounded-full border px-2" [class]="reactionClasses[reaction]"><ng-container i18n="@@npcFacts.horde">Horde</ng-container>: <ng-container i18n="@@npcFacts.reaction">{reaction, select, hostile {hostile} neutral {neutral} friendly {friendly} other {}}</ng-container></span>
          }
        </p>
      }
    }
  `,
  styles: `
    .npc-facts > * + *::before {
      content: '·';
      margin-inline: 0.375rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NpcFactsComponent {
  readonly facts = input<NpcFacts | null | undefined>();

  protected readonly reactionClasses = REACTION_CLASSES;
  /** "12", "10–12", or "??" for a boss (level -1). */
  protected readonly level = computed(() => {
    const { levelMin, levelMax } = this.facts() ?? {};
    const low = levelMin ?? levelMax;
    const high = levelMax ?? levelMin;
    if (low == null || high == null) return null;
    if (low < 0 || high < 0) return '??';
    return low === high ? `${low}` : `${low}–${high}`;
  });
}
