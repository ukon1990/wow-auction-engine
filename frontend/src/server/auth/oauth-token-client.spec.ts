import { describe, expect, it } from 'vitest';

import { getUserRoleFromAccessToken } from './oauth-token-client';

function token(payload: object): string {
  const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url');
  return `${encode({ alg: 'none' })}.${encode(payload)}.`;
}

describe('getUserRoleFromAccessToken', () => {
  it('gives normal users without a Cognito group no roles', () => {
    expect(getUserRoleFromAccessToken(token({ sub: 'user' }))).toEqual([]);
  });

  it('returns the Cognito groups as roles', () => {
    expect(getUserRoleFromAccessToken(token({ 'cognito:groups': ['admin'] }))).toEqual(['admin']);
  });
});
