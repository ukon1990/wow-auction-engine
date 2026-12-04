import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, effect, inject } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  GameDataApiService,
  type WorldDungeonDetailDropsInner,
  type WorldDungeonDetailMobsInner,
} from '@api/generated';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { toQuality } from '@core/utils/quality-order';
import { CurseforgeLinkComponent } from '@shared/curseforge-link/curseforge-link.component';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { npcName } from '@shared/map-picture/map.helpers';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import { TemplateTooltipDirective } from '@shared/template-tooltip/template-tooltip.directive';
import {
  BetaBadgeComponent,
  CopperToCurrencyPipe,
  CurrencyAmountComponent,
  PageFrameComponent,
} from '@ui';
import { NpcFactsComponent } from './npc-facts.component';
import { PlaceTipComponent } from './place-tip.component';
import { ProfessionPickerComponent } from './profession-picker.component';
import { WorldProfessionsService } from './world-professions';
import { dungeonName, injectWorldQuery, levelRange } from './world.helpers';
import { WorthSplitComponent } from './worth-split.component';

/** One dungeon players ran: runs, value per run with the chosen professions, its mobs and the combined drop table. */
@Component({
  selector: 'app-world-dungeon-page',
  imports: [
    BetaBadgeComponent,
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    CurseforgeLinkComponent,
    DataBuildComponent,
    DecimalPipe,
    ItemLinkComponent,
    NpcFactsComponent,
    PageFrameComponent,
    PlaceTipComponent,
    ProfessionPickerComponent,
    RouterLink,
    SORT_TABLE,
    TemplateTooltipDirective,
    WorthSplitComponent,
  ],
  templateUrl: './world-dungeon.page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorldDungeonPage {
  private readonly api = inject(GameDataApiService);
  private readonly query = injectWorldQuery();
  private readonly professions = inject(WorldProfessionsService);
  private readonly realm = inject(RealmSelectionService).selected;

  private readonly routeParams = toSignal(inject(ActivatedRoute).paramMap);
  protected readonly id = computed(() => Number(this.routeParams()?.get('instanceId')));
  private readonly validId = computed(() => Number.isInteger(this.id()) && this.id() > 0);

  protected readonly resource = rxResource({
    params: () => {
      const params = this.query.params();
      const request = this.professions.request();
      return params && request && this.validId()
        ? { ...params, ...request, id: this.id() }
        : undefined;
    },
    stream: ({ params: { gameVersion, id, locale, region, realmSlug, professions } }) =>
      this.api.getWorldDungeon(gameVersion, id, locale, region, realmSlug, professions),
  });
  /** An invalid id, or a 404; Angular wraps a non-Error failure (an HttpErrorResponse) and keeps it as the `cause`. */
  protected readonly notFound = computed(() => {
    const error = this.resource.error() as { status?: number; cause?: { status?: number } };
    return !this.validId() || (error?.status ?? error?.cause?.status) === 404;
  });
  protected readonly detail = computed(() =>
    this.resource.hasValue() ? this.resource.value() : null,
  );
  protected readonly name = computed(() => dungeonName(this.id(), this.detail()?.dungeon.name));
  protected readonly worldLink = computed(() => {
    const realm = this.realm();
    return realm ? ['/', realm.region, realm.slug, 'world'] : ['/'];
  });

  protected readonly mobColumns: SortColumns<WorldDungeonDetailMobsInner> = {
    name: (mob) => npcName(mob.npcId, mob.name),
    observed: (mob) => mob.observedPerRun,
    looted: (mob) => mob.lootedPerRun,
    perKill: (mob) => mob.valuePerKill,
    perRun: (mob) => mob.valuePerRun,
  };
  protected readonly dropColumns: SortColumns<WorldDungeonDetailDropsInner> = {
    item: (drop) => drop.name ?? `#${drop.itemId}`,
    way: (drop) => this.wayLabels[drop.sourceKind],
    perRun: (drop) => drop.perRun,
    value: (drop) => drop.valuePerRun,
  };
  protected readonly wayLabels: Record<WorldDungeonDetailDropsInner['sourceKind'], string> = {
    kill: $localize`:@@itemSources.dropKind.kill:Kill`,
    gather: $localize`:@@world.dungeon.way.gather:Gather`,
    pickpocket: $localize`:@@itemSources.dropKind.pickpocket:Pickpocket`,
  };
  protected readonly eyebrow = $localize`:@@world.dungeon.eyebrow:Dungeon · players' Tradewright data`;
  protected readonly npcName = npcName;
  protected readonly levels = levelRange;
  protected readonly quality = toQuality;

  constructor() {
    const pageTitle = inject(PageTitleStrategy);
    effect(() => {
      if (this.detail()) pageTitle.setPageTitle(this.name());
    });
  }
}
