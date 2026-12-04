import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

@Component({
  selector: 'app-crafting-shell',
  host: {
    class:
      'flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden phone:flex-auto phone:overflow-visible',
  },
  imports: [RouterOutlet],
  template: ` <router-outlet /> `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CraftingShellPage {}
