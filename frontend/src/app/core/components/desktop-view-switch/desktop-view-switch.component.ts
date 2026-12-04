import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';

import { DesktopView, DesktopViewService } from '@core/services/desktop-view.service';
import { PillToggleComponent } from '@ui';

/** The desktop app's App | Website switch beside the wordmark; greyed out while signed out. */
@Component({
  selector: 'app-desktop-view-switch',
  imports: [PillToggleComponent],
  template: `
    <ee-pill-toggle
      label="View"
      i18n-label="@@desktopView.label"
      [options]="options"
      [value]="desktopView.view()"
      [disabled]="!desktopView.enabled()"
      [attr.title]="title()"
      (selected)="select($event)"
    />
  `,
  host: { class: 'flex shrink-0 items-center' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopViewSwitchComponent {
  protected readonly desktopView = inject(DesktopViewService);
  protected readonly options: readonly { id: DesktopView; label: string }[] = [
    { id: 'app', label: $localize`:@@desktopView.app:App` },
    { id: 'website', label: $localize`:@@desktopView.website:Website` },
  ];
  protected readonly title = computed(() =>
    this.desktopView.enabled()
      ? $localize`:@@desktopView.shortcuts:Ctrl+1 App · Ctrl+2 Website`
      : $localize`:@@desktopView.signIn:Sign in to use the app`,
  );

  protected select(view: string): void {
    this.desktopView.open(view === 'app' ? 'app' : 'website');
  }
}
