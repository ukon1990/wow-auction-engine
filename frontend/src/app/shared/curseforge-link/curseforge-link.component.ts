import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Where players get the Tradewright addon. */
export const TRADEWRIGHT_CURSEFORGE_URL = 'https://www.curseforge.com/wow/addons/tradewright';

/** "Get Tradewright on CurseForge", opening in a new tab; used wherever players are invited to contribute. */
@Component({
  selector: 'app-curseforge-link',
  template: `<a
    class="font-semibold text-primary underline"
    [href]="url"
    target="_blank"
    rel="noopener noreferrer"
    ><ng-container i18n="@@tradewright.curseforge">Get Tradewright on CurseForge</ng-container
    ><span class="sr-only" i18n="@@common.opensInNewTab"> (opens in a new tab)</span
    ><span aria-hidden="true"> ↗</span></a
  >`,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CurseforgeLinkComponent {
  protected readonly url = TRADEWRIGHT_CURSEFORGE_URL;
}
