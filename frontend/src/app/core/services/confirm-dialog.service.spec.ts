import { InteractivityChecker } from '@angular/cdk/a11y';
import { TestBed } from '@angular/core/testing';

import { ConfirmDialogService } from './confirm-dialog.service';

describe('ConfirmDialogService', () => {
  const dialogButton = (name: string) =>
    Array.from(document.querySelectorAll<HTMLButtonElement>('app-confirm-dialog button')).find(
      (button) => button.textContent?.trim() === name,
    )!;

  beforeEach(() =>
    // jsdom has no layout, so the CDK would treat every button as hidden and not focus one.
    TestBed.configureTestingModule({
      providers: [
        {
          provide: InteractivityChecker,
          useValue: {
            isFocusable: (element: Element) => element.tagName === 'BUTTON',
            isTabbable: (element: Element) => element.tagName === 'BUTTON',
            isVisible: () => true,
            isDisabled: () => false,
          },
        },
      ],
    }),
  );

  async function open() {
    const result = TestBed.inject(ConfirmDialogService).confirm({
      message: 'Delete it?',
      confirmLabel: 'Delete',
      destructive: true,
    });
    TestBed.tick();
    await new Promise((resolve) => setTimeout(resolve));
    return result;
  }

  afterEach(() => document.querySelectorAll('.cdk-overlay-container').forEach((el) => el.remove()));

  it('names the dialog by its message and focuses Cancel', async () => {
    void open();
    await new Promise((resolve) => setTimeout(resolve));

    const dialog = document.querySelector('[role="alertdialog"]')!;
    expect(document.getElementById(dialog.getAttribute('aria-labelledby')!)?.textContent).toBe(
      'Delete it?',
    );
    expect(document.activeElement).toBe(dialogButton('Cancel'));
    dialogButton('Cancel').click();
  });

  it('resolves true on confirm', async () => {
    const result = open();
    await new Promise((resolve) => setTimeout(resolve));
    dialogButton('Delete').click();

    await expect(result).resolves.toBe(true);
  });

  it('resolves false on Cancel', async () => {
    const result = open();
    await new Promise((resolve) => setTimeout(resolve));
    dialogButton('Cancel').click();

    await expect(result).resolves.toBe(false);
  });

  it('resolves false on Escape', async () => {
    const result = open();
    await new Promise((resolve) => setTimeout(resolve));
    document.body.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', keyCode: 27, bubbles: true }),
    );

    await expect(result).resolves.toBe(false);
  });
});
