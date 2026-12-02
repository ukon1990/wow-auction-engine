import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DashboardProblem } from '@api/generated';
import { SymbolIconComponent } from '@ui';

import { problemMessage } from './dashboard-labels';

/** Rules of a saved dashboard that cannot run on this realm, instead of a silent "no items match". */
@Component({
  selector: 'app-dashboard-problems-notice',
  imports: [RouterLink, SymbolIconComponent],
  template: `
    <div class="flex flex-col items-start gap-2 rounded-lg border border-error/40 p-4 text-sm">
      <p class="flex items-start gap-2 text-error">
        <ee-symbol-icon class="mt-0.5 shrink-0" name="info" />
        <span i18n="@@dashboard.problems.intro">This dashboard has rules that can't run here:</span>
      </p>
      <ul class="list-disc pl-10 text-on-surface-variant">
        @for (message of messages(); track $index) {
          <li>{{ message }}</li>
        }
      </ul>
      @if (editLink(); as link) {
        <a class="text-primary underline" [routerLink]="link" i18n="@@dashboard.problems.edit"
          >Edit the rules</a
        >
      }
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardProblemsNoticeComponent {
  readonly problems = input.required<readonly DashboardProblem[]>();
  /** The editor, for viewers who may change the dashboard. */
  readonly editLink = input<readonly (string | number)[] | null>(null);
  protected readonly messages = computed(() => this.problems().map(problemMessage));
}
