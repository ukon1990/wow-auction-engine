import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { WorldProfession } from '@api/generated';
import { WORLD_PROFESSION_LABELS, WorldProfessionsService } from './world-professions';

/** Toggle chips for the professions World values count; shows the applied ones until a pick is made. */
@Component({
  selector: 'app-profession-picker',
  template: `
    <div
      class="flex flex-wrap items-center gap-2 text-xs"
      role="group"
      aria-labelledby="profession-picker-label"
    >
      <span
        id="profession-picker-label"
        class="text-on-surface-variant"
        i18n="@@world.professions.label"
        >Your professions</span
      >
      @for (option of options; track option.id) {
        @let on = selected().includes(option.id);
        <button
          type="button"
          class="min-h-8 rounded-full border border-white/10 px-3 py-1 text-on-surface-variant focus:outline-none focus-visible:ring-2 focus-visible:ring-primary/60"
          [class.border-primary]="on"
          [class.text-primary]="on"
          [attr.aria-pressed]="on"
          (click)="toggle(option.id)"
        >
          {{ option.label }}
        </button>
      }
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProfessionPickerComponent {
  /** The professions the shown values count (the response's). */
  readonly applied = input.required<readonly WorldProfession[]>();
  private readonly professions = inject(WorldProfessionsService);
  protected readonly selected = computed(
    () => this.professions.request()?.professions ?? this.applied(),
  );
  protected readonly options = Object.values(WorldProfession).map((id) => ({
    id,
    label: WORLD_PROFESSION_LABELS[id],
  }));

  protected toggle(id: WorldProfession): void {
    const selected = this.selected();
    this.professions.set(
      selected.includes(id) ? selected.filter((other) => other !== id) : [...selected, id],
    );
  }
}
