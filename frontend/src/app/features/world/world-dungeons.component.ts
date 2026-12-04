import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { GameDataApiService, type WorldDungeon } from '@api/generated';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import { WorldProfessionsService } from './world-professions';
import { dungeonName, injectWorldQuery, levelRange } from './world.helpers';
import { WorthSplitComponent } from './worth-split.component';

/** The World page's dungeons players ran: searchable by name, sortable, most valuable per run first. */
@Component({
  selector: 'app-world-dungeons',
  imports: [DataBuildComponent, DecimalPipe, RouterLink, SORT_TABLE, WorthSplitComponent],
  template: `
    <label class="flex flex-col gap-1 text-xs text-outline">
      <span class="ee-label" i18n="@@world.dungeons.search">Search dungeons</span>
      <input
        type="search"
        class="min-h-9 rounded-md border border-outline bg-surface-container-lowest px-3 text-sm text-on-surface focus:outline-none focus-visible:ring-2 focus-visible:ring-primary/60"
        [value]="term()"
        (input)="term.set($any($event.target).value)"
      />
    </label>
    @if (resource.isLoading()) {
      <p class="text-sm text-on-surface-variant" role="status" i18n="@@world.dungeons.loading">
        Loading dungeons…
      </p>
    } @else if (resource.error()) {
      <p class="text-sm text-error" role="alert" i18n="@@world.dungeons.error">
        Dungeons could not be loaded. Try again later.
      </p>
    } @else if (resource.hasValue()) {
      @let data = resource.value();
      @if (rows().length) {
        <div class="overflow-x-auto rounded-lg border border-white/10">
          <table
            class="w-full border-collapse text-left text-sm text-on-surface"
            aria-label="Dungeons"
            i18n-aria-label="@@world.dungeons.title"
            [appSortTable]="rows()"
            [sortColumns]="columns"
            sortBy="value"
            #table="sortTable"
          >
            <thead>
              <tr class="border-b border-white/10 bg-surface-container-high ee-label text-outline">
                <th class="px-2 py-1" appSortHeader="name" i18n="@@world.dungeons.column.dungeon">
                  Dungeon
                </th>
                <th
                  class="px-2 py-1 text-right"
                  appSortHeader="runs"
                  i18n="@@world.dungeons.column.runs"
                >
                  Runs
                </th>
                <th
                  class="px-2 py-1 text-right"
                  appSortHeader="value"
                  i18n="@@world.dungeons.column.valuePerRun"
                >
                  Value per run
                </th>
              </tr>
            </thead>
            <tbody>
              @for (dungeon of table.rows(); track dungeon.instanceId) {
                <tr class="border-b border-white/5 align-top">
                  <td class="px-2 py-2">
                    <a
                      class="font-semibold text-on-surface underline"
                      [routerLink]="['dungeon', dungeon.instanceId]"
                      >{{ name(dungeon.instanceId, dungeon.name) }}</a
                    >
                    <span
                      class="flex flex-wrap items-center gap-x-2 text-xs text-on-surface-variant"
                    >
                      <!-- prettier-ignore -->
                      <span i18n="@@world.dungeons.players">{dungeon.players, plural, =1 {1 player} other {{{ dungeon.players | number }} players} }</span>
                      <span i18n="@@world.dungeons.mobsPerRun"
                        >{{ dungeon.mobsPerRun | number: '1.0-1' }} mobs per run</span
                      >
                      @if (dungeon.levelMin != null) {
                        <span i18n="@@world.dungeons.levels">Level {{ levels(dungeon) }}</span>
                      }
                      <app-data-build [dataBuild]="dungeon.dataBuild" />
                    </span>
                  </td>
                  <td class="ee-data px-2 py-2 text-right">{{ dungeon.runs | number }}</td>
                  <td class="px-2 py-2 text-right">
                    @if (dungeon.valuePerRun != null) {
                      <app-worth-split
                        [total]="dungeon.valuePerRun"
                        [worth]="dungeon.worthByProfession"
                        [professions]="data.professions"
                      />
                    } @else {
                      —
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else if (term().trim()) {
        <p class="text-sm text-on-surface-variant" role="status" i18n="@@world.search.none">
          Nothing found.
        </p>
      } @else {
        <p class="text-sm text-on-surface-variant" i18n="@@world.dungeons.none">
          No one has shared dungeon runs for this game version yet.
        </p>
      }
      <p class="text-xs text-outline" i18n="@@world.dungeons.note">
        Based on submitted data: value per run is each mob's value per kill times how often players
        observed it per run, with your professions. Runs vary between players.
      </p>
    }
  `,
  host: { class: 'flex flex-col gap-2' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorldDungeonsComponent {
  private readonly api = inject(GameDataApiService);
  private readonly query = injectWorldQuery();
  private readonly professions = inject(WorldProfessionsService);

  protected readonly resource = rxResource({
    params: () => {
      const params = this.query.params();
      const request = this.professions.request();
      return params && request ? { ...params, ...request } : undefined;
    },
    stream: ({ params: { gameVersion, locale, region, realmSlug, professions } }) =>
      this.api.listWorldDungeons(gameVersion, locale, region, realmSlug, professions),
  });
  protected readonly term = signal('');
  protected readonly rows = computed(() => {
    const term = this.term().trim().toLocaleLowerCase();
    const dungeons = this.resource.hasValue() ? this.resource.value().dungeons : [];
    return dungeons.filter((dungeon) =>
      dungeonName(dungeon.instanceId, dungeon.name).toLocaleLowerCase().includes(term),
    );
  });
  protected readonly columns: SortColumns<WorldDungeon> = {
    name: (dungeon) => dungeonName(dungeon.instanceId, dungeon.name),
    runs: (dungeon) => dungeon.runs,
    value: (dungeon) => dungeon.valuePerRun,
  };
  protected readonly name = dungeonName;
  protected readonly levels = levelRange;
}
