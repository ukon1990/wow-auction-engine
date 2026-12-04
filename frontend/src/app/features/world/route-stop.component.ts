import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PLACE_KIND_COLORS } from '@shared/map-picture/map.helpers';
import { TemplateTooltipDirective } from '@shared/template-tooltip/template-tooltip.directive';
import { PlaceTipComponent } from './place-tip.component';
import { targetName, type WorldRouteStop } from './world-routes';

/**
 * One stop of a farming route: its number and the NPCs and nodes there with their kills per lap, the links (outside
 * buttons) with the place's tip on hover and focus.
 */
@Component({
  selector: 'app-route-stop',
  imports: [PlaceTipComponent, RouterLink, TemplateTooltipDirective],
  template: `
    <p class="ee-label mb-1 text-outline" i18n="@@world.routes.stop">Stop {{ number() }}</p>
    <ul class="flex flex-col gap-1">
      @for (target of stop().targets; track target.kind + target.refId) {
        <li class="flex items-center gap-2 text-sm">
          @if (target.portraitUrl) {
            <img
              class="size-6 shrink-0 rounded-full bg-surface-container object-cover"
              [src]="target.portraitUrl"
              alt=""
              loading="lazy"
            />
          } @else {
            <span
              class="mx-1.5 size-2.5 shrink-0 rounded-full"
              [class]="target.kind === 'npc' ? colors.mob : colors.node"
              aria-hidden="true"
            ></span>
          }
          @if (links()) {
            <a
              class="truncate font-semibold text-on-surface underline"
              [routerLink]="[target.kind, target.refId]"
              [appTemplateTooltip]="tip"
              [appTemplateTooltipContext]="{ $implicit: target }"
              >{{ name(target) }}</a
            >
          } @else {
            <span class="truncate font-semibold text-on-surface">{{ name(target) }}</span>
          }
          <!-- prettier-ignore -->
          <span class="ee-data ml-auto shrink-0 text-on-surface-variant" i18n="@@world.routes.perLapCount">{target.kills, plural, =1 {1 per lap} other {{{ target.kills }} per lap} }</span>
        </li>
      }
    </ul>
    <ng-template #tip let-target><app-place-tip [target]="target" /></ng-template>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RouteStopComponent {
  readonly stop = input.required<WorldRouteStop>();
  readonly number = input.required<number>();
  readonly links = input(false);
  protected readonly colors = PLACE_KIND_COLORS;
  protected readonly name = targetName;
}
