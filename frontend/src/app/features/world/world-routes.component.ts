import { DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { type WorldRoutesRoutesInnerDropsInner } from '@api/generated';
import { toQuality } from '@core/utils/quality-order';
import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { ItemLinkComponent } from '@shared/item-link/item-link.component';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import { CopperToCurrencyPipe, CurrencyAmountComponent } from '@ui';
import { RouteStopComponent } from './route-stop.component';
import { WORLD_PROFESSION_LABELS } from './world-professions';
import { type RouteGoal, targetName, type WorldRoute, type WorldRoutesState } from './world-routes';

type RouteDrop = WorldRoutesRoutesInnerDropsInner;

const RATING_LABELS: Record<WorldRoute['rating'], string> = {
  good: $localize`:@@world.routes.rating.good:Good`,
  ok: $localize`:@@world.routes.rating.ok:OK`,
  fewLoots: $localize`:@@world.routes.rating.fewLoots:Few loots`,
};

const WAY_LABELS: Record<RouteDrop['way'], string> = {
  ...WORLD_PROFESSION_LABELS,
  kill: $localize`:@@itemSources.dropKind.kill:Kill`,
  chest: $localize`:@@world.routes.way.chest:Chest`,
};

/**
 * The World page's farming routes: goal (gold, or the item picked in the search), character level, the ranked routes
 * (one per map, best first) and the selected route's stops in walk order, as the keyboard path to the map's loop, with
 * its expected loot.
 */
@Component({
  selector: 'app-world-routes',
  imports: [
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DataBuildComponent,
    DecimalPipe,
    ItemLinkComponent,
    PercentPipe,
    RouteStopComponent,
    RouterLink,
    SORT_TABLE,
  ],
  templateUrl: './world-routes.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorldRoutesComponent {
  readonly state = input.required<WorldRoutesState>();
  /** The item picked in the search, for the item goal. */
  readonly itemName = input<string | null>(null);
  /** A map id, or null to clear the route. */
  readonly routeSelected = output<number | null>();
  /** A stop's index, to open its card on the map. */
  readonly stopSelected = output<number>();

  protected readonly ratingLabels = RATING_LABELS;
  protected readonly name = targetName;
  protected readonly quality = toQuality;
  protected readonly wayLabels = WAY_LABELS;
  protected readonly dropColumns: SortColumns<RouteDrop> = {
    item: (drop) => drop.name ?? `#${drop.itemId}`,
    chance: (drop) => drop.chance,
    perLoot: (drop) => drop.amountPerLoot,
    perLap: (drop) => drop.amountPerLoot,
    value: (drop) => drop.valuePerLoot,
    way: (drop) => WAY_LABELS[drop.way],
  };
  protected readonly goals: readonly { id: RouteGoal; label: string }[] = [
    { id: 'gold', label: $localize`:@@world.routes.goal.gold:Gold` },
    { id: 'item', label: $localize`:@@world.routes.goal.item:Item` },
  ];

  protected showStopLabel(number: number): string {
    return $localize`:@@world.routes.showStop:Show stop ${number}:number: on the map`;
  }

  protected levelChanged(input: HTMLInputElement): void {
    this.state().setLevel(Number(input.value));
    input.value = String(this.state().level() ?? '');
  }
}
