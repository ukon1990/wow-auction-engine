import { CognitoIdentityProviderClient } from '@aws-sdk/client-cognito-identity-provider';
import { beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import {
  AuthError,
  confirmPasswordReset,
  requestPasswordReset,
  type AuthConfig,
} from './auth-session';

describe('Cognito password reset helpers', () => {
  const config: AuthConfig = {
    clientId: 'client-123',
    hostedUiBaseUrl: 'https://example.auth.eu-west-1.amazoncognito.com',
    sessionSecret: 'secret',
  };

  // Spy on the real client instead of vi.mock: the module mock was not applied in CI and requests reached AWS.
  let send: MockInstance;

  beforeEach(() => {
    vi.restoreAllMocks();
    send = vi.spyOn(CognitoIdentityProviderClient.prototype, 'send');
  });

  it('does not reveal missing users when requesting a password reset', async () => {
    send.mockRejectedValueOnce(namedError('UserNotFoundException'));

    await expect(requestPasswordReset({ config, email: 'missing@example.test' })).resolves.toBe(
      undefined,
    );
  });

  it('maps password reset request rate limits', async () => {
    send.mockRejectedValueOnce(namedError('LimitExceededException'));

    await expect(
      requestPasswordReset({ config, email: 'user@example.test' }),
    ).rejects.toMatchObject({
      code: 'rate_limited',
      status: 429,
    } satisfies Partial<AuthError>);
  });

  it.each([
    ['CodeMismatchException', 'code_mismatch', 400],
    ['ExpiredCodeException', 'expired_code', 400],
    ['InvalidPasswordException', 'weak_password', 400],
    ['TooManyRequestsException', 'rate_limited', 429],
  ])('maps %s while confirming a password reset', async (name, code, status) => {
    send.mockRejectedValueOnce(namedError(name));

    await expect(
      confirmPasswordReset({
        config,
        email: 'user@example.test',
        code: '123456',
        password: 'New-password1',
      }),
    ).rejects.toMatchObject({
      code,
      status,
    });
  });
});

function namedError(name: string): Error {
  const error = new Error(name);
  error.name = name;
  return error;
}
