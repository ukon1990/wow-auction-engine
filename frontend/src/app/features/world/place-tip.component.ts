import { DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import type { WorldPlace, WorldProfession } from '@api/generated';
import { toQuality } from '@core/utils/quality-order';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { formatCopperCurrency } from '@ui';
import { NpcFactsComponent } from './npc-facts.component';
import { PlaceSummaryComponent } from './place-summary.component';
import { professionParts, WORLD_PROFESSION_LABELS } from './world-professions';
import { WorldSourceCache } from './world-source-cache';
import { targetName, type WorldRouteTarget } from './world-routes';

/** How many items each loot table of the tip lists, most worth first. */
const TOP_DROPS = 5;
/** The profession that gathers from a corpse, by what the corpse gives. */
const GATHERING: Record<string, WorldProfession> = {
  leather: 'skinning',
  herb: 'herbalism',
  ore: 'mining',
};
/** The tip's loot tables: the kill's (or object's) first. */
const SECTION_ORDER = ['kill', 'object', 'pickpocket', 'gather'];
const GATHER_LABEL = $localize`:@@world.drops.gather:Skinning and gathering`;

/**
 * An NPC or object at a glance, for the map's pin tooltips and cards, the place list and route stops: the place's
 * summary, facts and sightings when the list has it (else its name, facts and worth with the professions' parts from
 * its page), then its top drops with drop chance and worth per kill, and per pickpocket or gather when that
 * profession is chosen, fetched on first show.
 */
@Component({
  selector: 'app-place-tip',
  imports: [
    DataBuildComponent,
    DecimalPipe,
    ItemLinkComponent,
    NpcFactsComponent,
    PercentPipe,
    PlaceSummaryComponent,
  ],
  host: { class: 'block' },
  template: `
    @let source = this.source();
    @if (row(); as row) {
      @let place = row.place;
      <app-place-summary
        [place]="place"
        [name]="row.name"
        [link]="link()"
        [professions]="row.professions"
      />
      @if (place.facts || place.players) {
        <div class="mt-2 border-t border-white/10 pt-2">
          <app-npc-facts [facts]="place.facts" />
          <!-- Kills and items are already in the summary's subtitle above. -->
          <p class="text-xs text-on-surface-variant">
            <!-- prettier-ignore -->
            <ng-container i18n="@@world.seenBy">{place.players ?? 0, plural, =1 {seen by 1 player} other {seen by {{ place.players ?? 0 | number }} players} }</ng-container>
            @if (place.facts?.seenAtOnce; as most) {
              ·
              <ng-container i18n="@@npcFacts.seenAtOnce"
                >up to {{ most | number }} at once</ng-container
              >
            }
            @if (place.facts?.seenInWindow; as most) {
              ·
              <ng-container i18n="@@npcFacts.seenInWindow"
                >{{ most | number }} within 10 minutes</ng-container
              >
            }
          </p>
          <app-data-build class="mt-1 block" [dataBuild]="place.dataBuild" />
        </div>
      }
    } @else {
      <p class="font-semibold text-on-surface">{{ name() }}</p>
      @if (source) {
        <app-npc-facts [facts]="source.facts" />
        @if (worth(); as worth) {
          <p class="text-xs text-on-surface-variant">
            @if (perKill()) {
              <ng-container i18n="@@world.valuePerKill"
                >Value per kill {{ copper(worth) }}</ng-container
              >
            } @else {
              <ng-container i18n="@@world.valuePerLoot"
                >Value per loot {{ copper(worth) }}</ng-container
              >
            }
            @if (parts().length) {
              ·
              <ng-container i18n="@@world.worthBase"
                >Base {{ copper(source.worthByProfession?.base) }}</ng-container
              >
              @for (part of parts(); track part.label) {
                &ngsp;<span class="text-secondary"
                  >+ {{ part.label }} {{ copper(part.value) }}</span
                >
              }
            }
          </p>
        }
        <app-data-build class="mt-1 block" [dataBuild]="source.dataBuild" />
      }
    }
    @if (source === undefined) {
      <p class="mt-2 text-xs text-outline" i18n="@@world.tip.loading">Loading drops…</p>
    } @else {
      @for (section of sections(); track section.kind) {
        <table class="mt-2 w-full table-fixed border-t border-white/10 text-xs">
          <caption class="ee-label pt-2 text-left text-outline">
            @if (section.label) {
              {{ section.label }}
            } @else {
              <ng-container i18n="@@world.tip.topDrops">Top drops</ng-container>
            }
          </caption>
          <thead class="text-outline">
            <tr>
              <th class="sr-only" i18n="@@world.column.item">Item</th>
              <th class="w-20 pl-2 text-right font-normal" i18n="@@itemSources.column.dropChance">
                Drop chance
              </th>
              <!-- prettier-ignore -->
              <th class="w-20 pl-2 text-right font-normal" i18n="@@world.tip.per">{section.kind, select, kill {Per kill} object {Per loot} pickpocket {Per pickpocket} other {Per gather}}</th>
            </tr>
          </thead>
          <tbody>
            @for (drop of section.drops; track drop.item.itemId) {
              @let item = drop.item;
              <tr>
                <td class="py-0.5">
                  <app-item-link
                    size="small"
                    [itemId]="item.itemId"
                    [name]="item.name ?? '#' + item.itemId"
                    [quality]="quality(item.quality ?? undefined)"
                    [iconUrl]="item.mediaUrl"
                    [showIcon]="true"
                  />
                </td>
                <td class="ee-data pl-2 text-right">{{ drop.chance | percent: '1.0-1' }}</td>
                <td class="ee-data pl-2 text-right">
                  {{ drop.worth == null ? '—' : copper(drop.worth) }}
                </td>
              </tr>
            }
          </tbody>
        </table>
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlaceTipComponent {
  readonly target = input.required<Pick<WorldRouteTarget, 'kind' | 'refId' | 'name'>>();
  /** The place list's row, when it has one: its summary leads the tip. */
  readonly row = input<{
    readonly place: WorldPlace;
    readonly name: string;
    readonly professions: readonly WorldProfession[];
  }>();
  /** The place's page; the name links there (outside a button only). */
  readonly link = input<readonly (string | number)[]>();

  private readonly cache = inject(WorldSourceCache);
  protected readonly source = computed(() => {
    const { kind, refId } = this.target();
    return this.cache.get(kind, refId)?.();
  });
  protected readonly name = computed(() => targetName(this.target()));
  protected readonly perKill = computed(() => this.target().kind === 'npc');
  /** Worth per kill (per loot for objects) with the applied professions. */
  protected readonly worth = computed(() => {
    const source = this.source();
    return source?.worthWithProfessions ?? source?.worthByProfession?.base;
  });
  /** The applied professions' parts of the worth, when any adds something. */
  protected readonly parts = computed(() =>
    professionParts(this.source()?.worthByProfession, this.source()?.professions),
  );
  /**
   * The kill (or object) loot, and the pickpocket and corpse-gathering loot when their profession is applied: each
   * with its items worth most per loot first (the item's value times its share per loot); tables without items hide.
   */
  protected readonly sections = computed(() => {
    const source = this.source();
    if (!source) return [];
    const applied = source.professions;
    const gathered = GATHERING[source.facts?.skin ?? ''];
    const gathers = gathered ? [gathered] : Object.values(GATHERING);
    return source.drops
      .filter(
        ({ sourceKind: kind, opened }) =>
          opened > 0 &&
          (kind === 'kill' ||
            kind === 'object' ||
            (kind === 'pickpocket' && applied.includes('pickpocket')) ||
            (kind === 'gather' && gathers.some((profession) => applied.includes(profession)))),
      )
      .map((table) => ({
        kind: table.sourceKind,
        label:
          table.sourceKind === 'pickpocket'
            ? WORLD_PROFESSION_LABELS.pickpocket
            : table.sourceKind === 'gather'
              ? gathered
                ? WORLD_PROFESSION_LABELS[gathered]
                : GATHER_LABEL
              : null,
        drops: table.items
          .map((item) => ({
            item,
            chance: item.held / table.opened,
            worth: item.value == null ? null : (item.value * item.amount) / table.opened,
          }))
          .sort((first, second) => (second.worth ?? -1) - (first.worth ?? -1))
          .slice(0, TOP_DROPS),
      }))
      .filter((section) => section.drops.length)
      .sort(
        (first, second) => SECTION_ORDER.indexOf(first.kind) - SECTION_ORDER.indexOf(second.kind),
      );
  });

  protected readonly quality = toQuality;
  protected readonly copper = formatCopperCurrency;
}
