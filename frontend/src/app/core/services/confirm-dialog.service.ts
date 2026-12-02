import { Dialog, DIALOG_DATA, DialogRef } from '@angular/cdk/dialog';
import { ChangeDetectionStrategy, Component, inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export interface ConfirmRequest {
  readonly message: string;
  /** The confirming button, such as "Delete". */
  readonly confirmLabel: string;
  /** Styles the confirming button as destructive. */
  readonly destructive?: boolean;
}

const BUTTON =
  'inline-flex min-h-11 items-center justify-center rounded-md px-4 text-sm font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-primary/60';

/** The app's confirm dialog (CDK dialog: focus trap, Escape, focus restored to the opener). */
@Component({
  selector: 'app-confirm-dialog',
  template: `
    <div
      class="ee-glass flex w-[min(28rem,calc(100vw-2rem))] flex-col gap-5 rounded-lg border border-white/10 bg-surface-container-high p-5"
    >
      <p id="confirm-dialog-message" class="text-on-surface">{{ request.message }}</p>
      <div class="flex flex-wrap justify-end gap-3">
        <button
          type="button"
          [class]="cancelClass"
          (click)="dialog.close(false)"
          i18n="@@common.cancel"
        >
          Cancel
        </button>
        <button
          type="button"
          [class]="request.destructive ? destructiveClass : confirmClass"
          (click)="dialog.close(true)"
        >
          {{ request.confirmLabel }}
        </button>
      </div>
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConfirmDialogComponent {
  protected readonly request = inject<ConfirmRequest>(DIALOG_DATA);
  protected readonly dialog = inject<DialogRef<boolean>>(DialogRef);
  protected readonly cancelClass = `${BUTTON} border border-white/10 bg-surface-container-highest text-on-surface hover:bg-white/10`;
  protected readonly confirmClass = `${BUTTON} bg-primary text-on-primary hover:opacity-90`;
  protected readonly destructiveClass = `${BUTTON} bg-error text-surface hover:opacity-90`;
}

@Injectable({ providedIn: 'root' })
export class ConfirmDialogService {
  private readonly dialog = inject(Dialog);

  /** Resolves true when the user confirms; Cancel, Escape and a backdrop click resolve false. */
  async confirm(request: ConfirmRequest): Promise<boolean> {
    const ref = this.dialog.open<boolean, ConfirmRequest>(ConfirmDialogComponent, {
      data: request,
      role: 'alertdialog',
      ariaDescribedBy: 'confirm-dialog-message',
      ariaLabel: request.confirmLabel,
      backdropClass: 'bg-black/70',
      autoFocus: 'first-tabbable',
    });
    return (await firstValueFrom(ref.closed)) === true;
  }
}
