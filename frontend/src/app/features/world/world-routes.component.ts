import { DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DataBuildComponent } from '@shared/data-build/data-build.component';
import { CopperToCurrencyPipe, CurrencyAmountComponent } from '@ui';
import { RouteStopComponent } from './route-stop.component';
import { type RouteGoal, targetName, type WorldRoute, type WorldRoutesState } from './world-routes';

const RATING_LABELS: Record<WorldRoute['rating'], string> = {
  good: $localize`:@@world.routes.rating.good:Good`,
  ok: $localize`:@@world.routes.rating.ok:OK`,
  fewLoots: $localize`:@@world.routes.rating.fewLoots:Few loots`,
};

/**
 * The World page's farming routes: goal (gold, or the item picked in the search), character level, the ranked routes
 * (one per map, best first) and the selected route's stops in walk order, as the keyboard path to the map's loop.
 */
@Component({
  selector: 'app-world-routes',
  imports: [
    CopperToCurrencyPipe,
    CurrencyAmountComponent,
    DataBuildComponent,
    DecimalPipe,
    PercentPipe,
    RouteStopComponent,
    RouterLink,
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
