import { provideHttpClient } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { AddonDataApiService } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { ToastService } from '@core/services/toast.service';
import { ProfilePage } from './profile.page';

async function setup() {
  const user = { email: 'player@example.com' };
  const api = { deleteAddonPersonalData: vi.fn(() => of(undefined)) };
  const confirm = vi.fn<ConfirmDialogService['confirm']>(() => Promise.resolve(true));
  const toast = { success: vi.fn(), error: vi.fn() };
  TestBed.configureTestingModule({
    imports: [ProfilePage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      {
        provide: AuthService,
        useValue: { user: signal(user), whenReady: () => Promise.resolve(user) },
      },
      { provide: AddonDataApiService, useValue: api },
      { provide: ConfirmDialogService, useValue: { confirm } },
      { provide: ToastService, useValue: toast },
    ],
  });
  const fixture = TestBed.createComponent(ProfilePage);
  await fixture.whenStable();
  const element = fixture.nativeElement as HTMLElement;
  const deleteButton = [...element.querySelectorAll('button')].find((button) =>
    button.textContent?.includes('Delete all my personal data'),
  )!;
  return { api, confirm, toast, fixture, deleteButton };
}

describe('ProfilePage', () => {
  it('splits the page into labelled sections with the danger zone last', async () => {
    const { fixture } = await setup();
    const sections = [...(fixture.nativeElement as HTMLElement).querySelectorAll('section')];

    expect(sections.map((section) => section.querySelector('h2')?.textContent?.trim())).toEqual([
      'Account',
      'Your game data',
      'Security',
      'Danger zone',
    ]);
    expect(sections[0].textContent).toContain('player@example.com');
    expect(sections[0].textContent).toContain('Sign out');
    expect(sections[3].textContent).toContain('Delete all my personal data');
  });

  it('deletes all personal data only after the destructive confirm', async () => {
    const { api, confirm, toast, fixture, deleteButton } = await setup();
    confirm.mockResolvedValueOnce(false);

    deleteButton.click();
    await fixture.whenStable();
    expect(confirm).toHaveBeenCalledWith(
      expect.objectContaining({
        destructive: true,
        message: expect.stringContaining('This cannot be undone'),
      }),
    );
    expect(api.deleteAddonPersonalData).not.toHaveBeenCalled();

    deleteButton.click();
    await fixture.whenStable();
    expect(api.deleteAddonPersonalData).toHaveBeenCalledOnce();
    expect(toast.success).toHaveBeenCalledWith('Your personal data was deleted.');
  });

  it('says when deleting fails', async () => {
    const { api, toast, fixture, deleteButton } = await setup();
    api.deleteAddonPersonalData.mockReturnValueOnce(throwError(() => new Error('offline')));

    deleteButton.click();
    await fixture.whenStable();
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('could not be deleted'));
  });
});
