import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { SymbolIconComponent } from '@ui';

import { DASHBOARD_BUTTON, DASHBOARD_PRIMARY_BUTTON } from './dashboard-styles';

/** The editor's header row beside the page title: projected content (admin "Test on"), Unsaved, Back, Save. */
@Component({
  selector: 'app-dashboard-editor-actions',
  host: { class: 'flex flex-wrap items-end gap-3' },
  imports: [RouterLink, SymbolIconComponent],
  template: `
    <ng-content />
    @if (dirty()) {
      <span
        class="inline-flex min-h-11 items-center rounded-full border border-primary/40 bg-primary/10 px-3 ee-label text-primary"
        i18n="@@dashboard.editor.unsaved"
        >Unsaved changes</span
      >
    }
    <a [routerLink]="backLink()" [class]="buttonClass">
      <ee-symbol-icon name="chevron_left" />
      <ng-container i18n="@@dashboard.editor.backShort">Back</ng-container>
    </a>
    <button
      type="button"
      [class]="primaryButtonClass"
      [disabled]="saving()"
      (click)="save.emit()"
      i18n="@@dashboard.editor.save"
    >
      Save
    </button>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardEditorActionsComponent {
  readonly dirty = input(false);
  readonly saving = input(false);
  readonly backLink = input.required<readonly string[]>();
  readonly save = output<void>();

  protected readonly buttonClass = DASHBOARD_BUTTON;
  protected readonly primaryButtonClass = DASHBOARD_PRIMARY_BUTTON;
}
