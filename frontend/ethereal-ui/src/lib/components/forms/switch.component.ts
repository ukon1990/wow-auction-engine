import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

let nextSwitchId = 0;

/**
 * An on/off switch (`role="switch"`). With `label` it renders its own label and `description`; without, it points
 * at text elsewhere through `labelledBy`/`describedBy`. A disabled switch shows `disabledReason` and reads as off.
 */
@Component({
  selector: 'ee-switch',
  host: { class: 'flex min-w-0 items-start gap-3' },
  template: `
    <button
      type="button"
      role="switch"
      class="flex min-h-11 shrink-0 items-start focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
      [id]="switchId()"
      [disabled]="disabled()"
      [attr.aria-checked]="on()"
      [attr.aria-labelledby]="labelledByIds()"
      [attr.aria-describedby]="describedByIds()"
      (click)="checkedChange.emit(!checked())"
    >
      <span class="relative h-6 w-11 rounded-full transition" [class]="trackClass()">
        <span
          class="absolute top-[3px] h-[18px] w-[18px] rounded-full transition-all"
          [class]="thumbClass()"
        ></span>
      </span>
    </button>
    @if (label() || (disabled() && disabledReason())) {
      <span class="grid min-w-0 gap-1 pt-0.5">
        @if (label()) {
          <span [id]="labelId()" class="font-semibold text-on-surface">{{ label() }}</span>
        }
        @if (description()) {
          <span [id]="descriptionId()" class="text-sm text-on-surface-variant">{{
            description()
          }}</span>
        }
        @if (disabled() && disabledReason()) {
          <span [id]="reasonId()" class="text-sm text-outline">{{ disabledReason() }}</span>
        }
      </span>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SwitchComponent {
  readonly checked = input(false);
  readonly disabled = input(false);
  /** Visible label beside the switch; leave empty and set `labelledBy` when the label is elsewhere. */
  readonly label = input('');
  readonly description = input('');
  /** Why the switch is disabled; shown under the label and read with the switch. */
  readonly disabledReason = input('');
  /** Ids of a label rendered outside the component. */
  readonly labelledBy = input('');
  /** Ids of descriptions rendered outside the component. */
  readonly describedBy = input('');
  readonly switchId = input(`ee-switch-${nextSwitchId++}`);
  readonly checkedChange = output<boolean>();

  protected readonly labelId = computed(() => `${this.switchId()}-label`);
  protected readonly descriptionId = computed(() => `${this.switchId()}-description`);
  protected readonly reasonId = computed(() => `${this.switchId()}-reason`);

  protected readonly on = computed(() => this.checked() && !this.disabled());
  protected readonly labelledByIds = computed(
    () => this.labelledBy() || (this.label() ? this.labelId() : null),
  );
  protected readonly describedByIds = computed(() => {
    const ids = [
      this.describedBy(),
      this.label() && this.description() ? this.descriptionId() : '',
      this.disabled() && this.disabledReason() ? this.reasonId() : '',
    ].filter(Boolean);
    return ids.length ? ids.join(' ') : null;
  });
  protected readonly trackClass = computed(() => (this.on() ? 'bg-primary' : 'bg-outline-variant'));
  protected readonly thumbClass = computed(() =>
    this.on() ? 'left-[23px] bg-on-primary' : 'left-[3px] bg-on-surface',
  );
}
