import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  inject,
  input,
  output,
} from '@angular/core';

export interface AdminTab {
  readonly id: string;
  readonly label: string;
}

/**
 * WAI-ARIA tab list. The owner renders the panel with `role="tabpanel"`, id `<idPrefix>-panel` and
 * `aria-labelledby="<idPrefix>-<selected id>"`.
 */
@Component({
  selector: 'app-admin-tabs',
  template: `
    <div
      role="tablist"
      class="flex flex-wrap gap-1 border-b border-white/10"
      [attr.aria-label]="label()"
      (keydown)="onKeydown($event)"
    >
      @for (tab of tabs(); track tab.id) {
        <button
          type="button"
          role="tab"
          class="min-h-11 border-b-2 px-4 text-sm font-semibold transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary-container"
          [class.border-primary]="tab.id === selected()"
          [class.text-primary]="tab.id === selected()"
          [class.border-transparent]="tab.id !== selected()"
          [class.text-outline]="tab.id !== selected()"
          [id]="idPrefix() + '-' + tab.id"
          [attr.aria-selected]="tab.id === selected()"
          [attr.aria-controls]="idPrefix() + '-panel'"
          [attr.tabindex]="tab.id === selected() ? 0 : -1"
          (click)="selectedChange.emit(tab.id)"
        >
          {{ tab.label }}
        </button>
      }
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminTabsComponent {
  readonly tabs = input.required<readonly AdminTab[]>();
  readonly selected = input.required<string>();
  readonly label = input.required<string>();
  readonly idPrefix = input.required<string>();
  readonly selectedChange = output<string>();

  private readonly host = inject(ElementRef<HTMLElement>);

  protected onKeydown(event: KeyboardEvent): void {
    const tabs = this.tabs();
    const index = tabs.findIndex((tab) => tab.id === this.selected());
    const next =
      event.key === 'ArrowRight'
        ? (index + 1) % tabs.length
        : event.key === 'ArrowLeft'
          ? (index - 1 + tabs.length) % tabs.length
          : event.key === 'Home'
            ? 0
            : event.key === 'End'
              ? tabs.length - 1
              : -1;
    if (next < 0) return;
    event.preventDefault();
    this.selectedChange.emit(tabs[next].id);
    const buttons = this.host.nativeElement.querySelectorAll('[role="tab"]');
    queueMicrotask(() => (buttons[next] as HTMLElement | undefined)?.focus());
  }
}
