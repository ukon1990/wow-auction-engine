import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { DataBuild } from '@api/generated';

/** Which game patches a community statistic comes from; warns (gold) when it has no current-patch data. */
@Component({
  selector: 'app-data-build',
  template: `
    @if (shown(); as data) {
      @let build = data.build;
      @if (data.scope === 'olderOnly') {
        <span
          class="relative inline-flex rounded-full border border-primary/40 bg-primary/10 px-2 py-0.5 text-xs text-primary"
          ><span class="sr-only" i18n="@@dataBuild.prefix">Data: </span>
          <ng-container i18n="@@dataBuild.olderOnly"
            >Only from an older patch ({{ build }})</ng-container
          >
        </span>
      } @else if (!warningOnly()) {
        <span
          class="relative inline-flex rounded-full border border-white/10 px-2 py-0.5 text-xs text-on-surface-variant"
          ><span class="sr-only" i18n="@@dataBuild.prefix">Data: </span>
          @if (data.scope === 'mixed') {
            <span
              title="Not enough data from patch {{ build }} yet, so older patches are included"
              i18n-title="@@dataBuild.mixedHint"
              i18n="@@dataBuild.mixed"
              >Includes older patches</span
            >
            <span class="sr-only"
              >(<ng-container i18n="@@dataBuild.mixedHint"
                >Not enough data from patch {{ build }} yet, so older patches are
                included</ng-container
              >)</span
            >
          } @else {
            <ng-container i18n="@@dataBuild.current">Patch {{ build }}</ng-container>
          }
        </span>
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DataBuildComponent {
  readonly dataBuild = input<DataBuild | null | undefined>();
  /** Compact rows show only the older-patch warning. */
  readonly warningOnly = input(false);
  /** Nothing to say without a build: all data predates the uploads that name their patch. */
  protected readonly shown = computed(() => (this.dataBuild()?.build ? this.dataBuild() : null));
}
