import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { SymbolIconComponent, TextInputComponent } from '@ui';

import { DASHBOARD_LIMITS } from './dashboard-editor.state';
import { DASHBOARD_CHIP } from './dashboard-styles';

const MAX_TAG_LENGTH = 32;

/** Tags as removable chips; Enter or a comma adds the typed tag. */
@Component({
  selector: 'app-dashboard-tag-input',
  imports: [SymbolIconComponent, TextInputComponent],
  template: `
    <div class="flex flex-col gap-2">
      <ee-text-input
        i18n-label="@@dashboard.tags.label"
        label="Tags"
        [hint]="hint()"
        [error]="error() || serverError()"
        [value]="text()"
        (valueChanged)="onText($event)"
        (keydown.enter)="$event.preventDefault(); addTyped()"
      />
      @if (tags().length > 0) {
        <ul class="flex flex-wrap gap-2" i18n-aria-label="@@dashboard.tags.list" aria-label="Tags">
          @for (tag of tags(); track tag) {
            <li [class]="chipClass">
              {{ tag }}
              <button
                type="button"
                class="-mr-1 inline-flex h-6 w-6 items-center justify-center rounded-full hover:bg-white/10"
                [attr.aria-label]="removeLabel(tag)"
                (click)="remove(tag)"
              >
                <ee-symbol-icon name="close" />
              </button>
            </li>
          }
        </ul>
      }
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardTagInputComponent {
  readonly tags = input.required<readonly string[]>();
  readonly serverError = input('');
  readonly tagsChange = output<string[]>();

  protected readonly chipClass = DASHBOARD_CHIP;
  protected readonly text = signal('');
  protected readonly error = signal('');
  protected readonly full = computed(() => this.tags().length >= DASHBOARD_LIMITS.tags);
  private readonly fullMessage = $localize`:@@dashboard.tags.full:A dashboard has at most 8 tags.`;
  /** Stays focusable when full; the hint (or, after Enter, the error) says no more tags fit. */
  protected readonly hint = computed(() => {
    if (!this.full()) {
      return $localize`:@@dashboard.tags.hint:Press Enter to add a tag (up to 8, 32 characters each).`;
    }
    return this.error() ? '' : this.fullMessage;
  });

  protected onText(text: string): void {
    this.error.set('');
    if (text.includes(',')) {
      this.text.set(text.replace(/,/g, ''));
      this.addTyped();
      return;
    }
    this.text.set(text);
  }

  protected addTyped(): void {
    const tag = this.text().trim();
    if (!tag) return;
    if (this.full()) {
      this.error.set(this.fullMessage);
      return;
    }
    if (tag.length > MAX_TAG_LENGTH) {
      this.error.set($localize`:@@dashboard.tags.tooLong:A tag has at most 32 characters.`);
      return;
    }
    if (this.tags().some((existing) => existing.toLowerCase() === tag.toLowerCase())) {
      this.error.set($localize`:@@dashboard.tags.duplicate:This tag is already added.`);
      return;
    }
    this.tagsChange.emit([...this.tags(), tag]);
    this.text.set('');
  }

  protected remove(tag: string): void {
    this.tagsChange.emit(this.tags().filter((existing) => existing !== tag));
  }

  protected removeLabel(tag: string): string {
    return $localize`:@@dashboard.tags.remove:Remove tag ${tag}:tag:`;
  }
}
