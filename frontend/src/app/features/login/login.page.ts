import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import {
  email,
  form,
  FormField,
  required,
  submit as submitForm,
  validate,
} from '@angular/forms/signals';
import type { ValidationError } from '@angular/forms/signals';
import { ActivatedRoute, Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { TextInputComponent } from '@ui';
import { AuthErrorResponse } from '@api/auth/auth.model';
import { AuthService } from '@core/services/auth.service';
import { validatePasswordRules } from '@core/utils/auth-validation';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';
import { LoginAndRegistrationModel, LoginMode } from '@features/login/login.model';

@Component({
  selector: 'app-login-page',
  imports: [FormsModule, FormField, TextInputComponent],
  templateUrl: './login.page.html',
  host: {
    class: 'flex min-h-0 flex-1 flex-col',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoginPage {
  private readonly authService = inject(AuthService);
  private readonly activatedRoute = inject(ActivatedRoute);
  private readonly router = inject(Router);
  /** Inside the desktop app, a line says what the app does before sign-in. */
  protected readonly inApp = inject(DesktopBridgeService).available;
  protected readonly mode = signal<LoginMode>('login');
  protected readonly loading = signal(false);
  protected readonly notice = signal<string | null>(null);

  private readonly passwordLabelText = $localize`:@@login.password:Password`;
  private readonly newPasswordLabel = $localize`:@@login.newPassword:New password`;
  private readonly confirmPasswordLabelText = $localize`:@@login.confirmPassword:Confirm password`;
  private readonly confirmNewPasswordLabel = $localize`:@@login.confirmNewPassword:Confirm new password`;

  protected readonly passwordRulesHint = $localize`:@@login.passwordRulesHint:At least 8 characters with an uppercase letter, a lowercase letter, a number and a symbol.`;

  /** Sign-up and password reset set a new password, so it must follow the password rules. */
  protected choosesNewPassword(): boolean {
    return this.mode() === 'signup' || this.mode() === 'reset';
  }

  protected passwordLabel(): string {
    return this.mode() === 'reset' ? this.newPasswordLabel : this.passwordLabelText;
  }

  protected confirmPasswordLabel(): string {
    return this.mode() === 'reset' ? this.confirmNewPasswordLabel : this.confirmPasswordLabelText;
  }

  private getMessage(message: string) {
    return { message };
  }
  private readonly registerModel = signal<LoginAndRegistrationModel>({
    email: '',
    password: '',
    confirmPassword: '',
    confirmationCode: '',
  });
  readonly loginForm = form<LoginAndRegistrationModel>(this.registerModel, (schemaPath) => {
    required(
      schemaPath.email,
      this.getMessage($localize`:@@login.validation.email:Email is required`),
    );
    email(
      schemaPath.email,
      this.getMessage($localize`:@@auth.email.invalid:Enter a valid email address`),
    );
    required(schemaPath.password, {
      message: $localize`:@@login.validation.password:Password is required`,
      when: () => this.mode() !== 'confirm' && this.mode() !== 'forgot',
    });
    validate(schemaPath.password, ({ value }) => {
      if (!this.choosesNewPassword()) {
        return undefined;
      }
      if (!value()) {
        return undefined;
      }
      const message = validatePasswordRules(value(), this.passwordLabel());
      return message ? { kind: 'password_rules', message } : undefined;
    });

    required(schemaPath.confirmPassword, {
      message: $localize`:@@login.validation.passwordsMatch:The passwords must match`,
      when: ({ value, valueOf }) =>
        this.choosesNewPassword() && valueOf(schemaPath.password) !== value(),
    });

    required(schemaPath.confirmationCode, {
      message: $localize`:@@login.validation.confirmationCode:Confirmation Code is required`,
      when: () => this.mode() === 'confirm' || this.mode() === 'reset',
    });
  });

  protected setMode(mode: LoginMode): void {
    this.mode.set(mode);
    this.notice.set(null);
  }

  protected async submit(event: SubmitEvent): Promise<void> {
    event.preventDefault();

    this.notice.set(null);
    this.registerModel.update((value) => ({ ...value }));
    this.loading.set(true);
    try {
      await submitForm(this.loginForm, async () => {
        try {
          if (this.mode() === 'signup') {
            await this.signup();
          } else if (this.mode() === 'confirm') {
            await this.confirm();
          } else if (this.mode() === 'forgot') {
            await this.requestPasswordReset();
          } else if (this.mode() === 'reset') {
            await this.resetPassword();
          } else {
            await this.login();
          }
          return undefined;
        } catch (error) {
          return this.toAuthValidationErrors(error);
        }
      });
    } finally {
      this.loading.set(false);
    }
  }

  private async login(): Promise<void> {
    const { email, password } = this.loginForm().value() as LoginAndRegistrationModel;
    await firstValueFrom(this.authService.login(email, password));
    await this.router.navigateByUrl(this.returnTo());
  }

  private async signup(): Promise<void> {
    const { email, password } = this.loginForm().value() as LoginAndRegistrationModel;
    const response = await firstValueFrom(
      this.authService.requestVerificationCode(email, password),
    );

    if (response.confirmed) {
      await this.login();
      return;
    }

    this.notice.set(
      $localize`:@@login.notice.enterConfirmation:Enter the confirmation code sent to your email.`,
    );
    this.mode.set('confirm');
  }

  private async confirm(): Promise<void> {
    const { email, confirmationCode: code } = this.loginForm().value() as LoginAndRegistrationModel;
    await firstValueFrom(this.authService.confirmEmailCode(email, code));
    await this.login();
  }

  private async requestPasswordReset(): Promise<void> {
    const { email } = this.loginForm().value() as LoginAndRegistrationModel;
    await firstValueFrom(this.authService.requestPasswordReset(email));
    this.notice.set(
      $localize`:@@login.notice.resetSent:If an account exists for this email, a password reset code has been sent.`,
    );
    this.mode.set('reset');
  }

  private async resetPassword(): Promise<void> {
    const {
      email,
      confirmationCode: code,
      password,
    } = this.loginForm().value() as LoginAndRegistrationModel;
    await firstValueFrom(this.authService.resetPassword(email, code, password));
    this.registerModel.update((value) => ({
      ...value,
      password: '',
      confirmPassword: '',
      confirmationCode: '',
    }));
    this.mode.set('login');
    this.notice.set(
      $localize`:@@login.notice.passwordReset:Password reset. Sign in with your new password.`,
    );
  }

  private toAuthValidationErrors(error: unknown): ValidationError.WithOptionalFieldTree[] {
    const authError = this.getAuthErrorResponse(error);
    const message =
      authError?.error ??
      $localize`:@@login.error.generic:Unable to complete the request. Please try again.`;

    if (!authError) {
      this.notice.set(message);
      return [{ kind: 'server', message }];
    }

    this.notice.set(message);
    switch (authError.code) {
      case 'invalid_credentials':
        return [{ kind: authError.code, message }];
      case 'user_exists':
      case 'user_not_confirmed':
        if (authError.code === 'user_not_confirmed') {
          this.notice.set(
            $localize`:@@login.notice.enterConfirmation:Enter the confirmation code sent to your email.`,
          );
          this.mode.set('confirm');
        }
        return [{ kind: authError.code, message }];
      case 'weak_password':
        return [{ kind: authError.code, message }];
      case 'code_mismatch':
      case 'expired_code':
        return [{ kind: authError.code, message }];
      default:
        return [{ kind: authError.code, message }];
    }
  }

  private getAuthErrorResponse(error: unknown): AuthErrorResponse | null {
    if (!(error instanceof HttpErrorResponse)) return null;

    const value = error.error;
    if (!value || typeof value !== 'object') return null;
    if (!('error' in value) || !('code' in value)) return null;
    if (typeof value.error !== 'string' || typeof value.code !== 'string') return null;

    return value as AuthErrorResponse;
  }

  private returnTo(): string {
    const value = this.activatedRoute.snapshot.queryParamMap.get('returnTo');
    if (!value || !value.startsWith('/') || value.startsWith('//') || value.startsWith('/auth/')) {
      return '/';
    }
    return value;
  }
}
