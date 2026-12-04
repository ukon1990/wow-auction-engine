import { LiveAnnouncer } from '@angular/cdk/a11y';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { IconButtonComponent } from '@ui';

/** A path split before its last folder: the head may be cut with an ellipsis, the tail always shows. */
export function splitPath(path: string): Readonly<{ head: string; tail: string }> {
  const trimmed = path.replace(/[\\/]+$/, '');
  const cut = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
  return cut <= 0
    ? { head: '', tail: trimmed }
    : { head: trimmed.slice(0, cut), tail: trimmed.slice(cut) };
}

/** A long folder path on one line, shortened in the middle, with the full path in the tooltip and a copy button. */
@Component({
  selector: 'app-folder-path',
  imports: [IconButtonComponent],
  template: `
    <span class="flex min-w-0 flex-1 whitespace-nowrap ee-data text-sm" [title]="path()">
      <span class="min-w-0 truncate">{{ parts().head }}</span>
      <span class="shrink-0">{{ parts().tail }}</span>
    </span>
    <ee-icon-button
      icon="content_copy"
      label="Copy full path"
      i18n-label="@@desktopApp.path.copy"
      (pressed)="copy()"
    />
  `,
  host: { class: 'flex min-w-0 items-center gap-2' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FolderPathComponent {
  private readonly announcer = inject(LiveAnnouncer);
  readonly path = input.required<string>();
  protected readonly parts = computed(() => splitPath(this.path()));

  protected async copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.path());
      this.announcer.announce($localize`:@@desktopApp.path.copied:Path copied.`, 'polite');
    } catch {
      this.announcer.announce(
        $localize`:@@desktopApp.path.copyFailed:The path could not be copied.`,
        'assertive',
      );
    }
  }
}
