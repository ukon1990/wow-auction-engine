import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';
import { SymbolIconComponent } from '@ui';

/** One line of id-like text (correlation id, hash) with a small button that copies it. Usable as a table cell. */
@Component({
  selector: 'app-admin-copy-text',
  imports: [SymbolIconComponent],
  template: `
    @if (text()) {
      <span class="flex min-w-0 items-center gap-1">
        <span class="ee-data truncate" [title]="text()">{{ text() }}</span>
        <button
          type="button"
          class="inline-flex h-6 w-6 shrink-0 items-center justify-center rounded text-outline transition hover:bg-white/5 hover:text-on-surface focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container"
          [attr.aria-label]="copied() ? 'Copied' : 'Copy ' + text()"
          [title]="copied() ? 'Copied' : 'Copy'"
          (click)="copy($event)"
        >
          <ee-symbol-icon class="text-[14px]" [name]="copied() ? 'check' : 'content_copy'" />
        </button>
      </span>
    } @else {
      –
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminCopyTextComponent {
  readonly text = input<string | null | undefined>('');

  protected readonly copied = signal(false);

  protected async copy(event: Event): Promise<void> {
    // Copying never opens a clickable row.
    event.stopPropagation();
    try {
      await navigator.clipboard.writeText(this.text() ?? '');
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 2000);
    } catch {
      // Clipboard access can fail outside secure contexts.
    }
  }
}
