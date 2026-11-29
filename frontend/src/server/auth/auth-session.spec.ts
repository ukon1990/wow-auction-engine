import type express from 'express';
import { describe, expect, it } from 'vitest';

import {
  AuthError,
  authErrorResponse,
  buildLoginUrl,
  decryptPayload,
  encryptPayload,
  readAuthConfig,
  readSession,
  sessionNeedsRefresh,
  writeSessionCookie,
  type SessionPayload,
} from './auth-session';
import { UserRole } from '../../app/api/auth/auth.model';

describe('auth session helpers', () => {
  const config = {
    clientId: 'client-123',
    hostedUiBaseUrl: 'https://auth.example.test',
    sessionSecret: 'test-secret',
  };

  it('builds a Cognito hosted UI login URL with PKCE parameters', () => {
    const url = new URL(
      buildLoginUrl({
        config,
        redirectUri: 'https://eu.example.test/auth/callback',
        state: 'state-123',
        codeChallenge: 'challenge-123',
      }),
    );

    expect(url.origin).toBe('https://auth.example.test');
    expect(url.pathname).toBe('/oauth2/authorize');
    expect(url.searchParams.get('client_id')).toBe('client-123');
    expect(url.searchParams.get('response_type')).toBe('code');
    expect(url.searchParams.get('redirect_uri')).toBe('https://eu.example.test/auth/callback');
    expect(url.searchParams.get('state')).toBe('state-123');
    expect(url.searchParams.get('code_challenge')).toBe('challenge-123');
    expect(url.searchParams.get('code_challenge_method')).toBe('S256');
  });

  it('can request the Cognito sign-up screen', () => {
    const url = new URL(
      buildLoginUrl({
        config,
        redirectUri: 'http://localhost:4000/auth/callback',
        state: 'state-123',
        codeChallenge: 'challenge-123',
        screenHint: 'signup',
      }),
    );

    expect(url.searchParams.get('screen_hint')).toBe('signup');
    expect(url.searchParams.get('redirect_uri')).toBe('http://localhost:4000/auth/callback');
  });

  it('round trips encrypted cookie payloads', () => {
    const payload = { accessToken: 'access', expiresAt: 123 };
    const encrypted = encryptPayload(payload, config.sessionSecret);

    expect(encrypted).not.toContain('access');
    expect(decryptPayload(encrypted, config.sessionSecret)).toEqual(payload);
    expect(decryptPayload(encrypted, 'wrong-secret')).toBeNull();
  });

  it('writes and reads encrypted session cookies', () => {
    const payload = {
      accessToken: 'access',
      idToken: 'id',
      refreshToken: 'refresh',
      expiresAt: 123,
      roles: [],
    };
    const setCookies = writeSession(payload, { headers: {}, protocol: 'http', secure: false });

    expect(setCookies.map(cookieName)).toEqual(['wae_session', 'wae_refresh']);
    expect(readSession(requestWithCookies(setCookies), config.sessionSecret)).toEqual(payload);
  });

  it('keeps each session cookie under the browser size limit for realistic Cognito tokens', () => {
    const payload = {
      accessToken: 'a'.repeat(1_600),
      refreshToken: 'r'.repeat(1_800),
      expiresAt: Date.now(),
      roles: [UserRole.Admin],
    };
    const setCookies = writeSession(payload, {
      headers: { 'x-forwarded-proto': 'https' },
      protocol: 'http',
      secure: false,
    });

    expect(setCookies.map(cookieName)).toEqual(['__Host-wae_session', '__Host-wae_refresh']);
    for (const cookie of setCookies) {
      expect(cookie.length).toBeLessThan(4_096);
    }
    expect(readSession(requestWithCookies(setCookies), config.sessionSecret)).toEqual(payload);
  });

  it('clears a stale refresh cookie when the session has no refresh token', () => {
    const setCookies = writeSession(
      { accessToken: 'access', expiresAt: 123, roles: [] },
      { headers: {}, protocol: 'http', secure: false },
    );

    expect(setCookies[1]).toMatch(/^wae_refresh=;.*Max-Age=0/);
  });

  it('reads the refresh token from a legacy combined session cookie', () => {
    const payload = { accessToken: 'access', refreshToken: 'refresh', expiresAt: 123, roles: [] };
    const legacyCookie = `wae_session=${encryptPayload(payload, config.sessionSecret)}`;

    expect(readSession(requestWithCookies([legacyCookie]), config.sessionSecret)).toEqual(payload);
  });

  it('maps auth errors to frontend-safe response payloads', () => {
    expect(
      authErrorResponse(new AuthError('weak_password', 'Password is too weak'), {
        code: 'unknown',
        message: 'Fallback',
      }),
    ).toEqual({
      error: 'Password is too weak',
      code: 'weak_password',
    });
  });

  it('reads auth config only when all required values are present', () => {
    expect(
      readAuthConfig({
        WAE_COGNITO_CLIENT_ID: 'client-123',
        WAE_COGNITO_HOSTED_UI_BASE_URL: 'https://auth.example.test/',
        WAE_AUTH_SESSION_SECRET: 'secret',
      }),
    ).toEqual({
      clientId: 'client-123',
      hostedUiBaseUrl: 'https://auth.example.test',
      sessionSecret: 'secret',
    });

    expect(readAuthConfig({ WAE_COGNITO_CLIENT_ID: 'client-123' })).toBeNull();
  });

  it('refreshes sessions before access token expiry', () => {
    expect(
      sessionNeedsRefresh({ accessToken: 'a', idToken: 'i', expiresAt: 120_000, roles: [] }, 1_000),
    ).toBe(false);
    expect(
      sessionNeedsRefresh({ accessToken: 'a', idToken: 'i', expiresAt: 60_000, roles: [] }, 1_000),
    ).toBe(true);
  });
});

function writeSession(
  payload: SessionPayload,
  request: { headers: Record<string, string>; protocol: string; secure: boolean },
): string[] {
  const headers = new Map<string, number | string | string[]>();
  const res = {
    getHeader: (name: string) => headers.get(name),
    setHeader: (name: string, value: number | string | string[]) => headers.set(name, value),
  } as unknown as express.Response;

  writeSessionCookie(res, request as unknown as express.Request, payload, 'test-secret');

  const setCookie = headers.get('Set-Cookie');
  return Array.isArray(setCookie) ? setCookie : [];
}

function cookieName(setCookie: string): string {
  return setCookie.slice(0, setCookie.indexOf('='));
}

function requestWithCookies(setCookies: string[]): express.Request {
  const cookie = setCookies.map((value) => value.split(';')[0]).join('; ');
  return { headers: { cookie } } as unknown as express.Request;
}
