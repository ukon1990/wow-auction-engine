import type express from 'express';

import { clearCookie, readCookie, shouldUseSecureCookie, writeCookie } from './auth-cookie';
import { decryptPayload, encryptPayload } from './auth-crypto';
import type { OAuthStatePayload, SessionPayload } from '../../app/api/auth/auth.model';

const sessionCookieName = '__Host-wae_session';
const refreshCookieName = '__Host-wae_refresh';
const oauthCookieName = '__Host-wae_oauth';
const localSessionCookieName = 'wae_session';
const localRefreshCookieName = 'wae_refresh';
const localOAuthCookieName = 'wae_oauth';
const cookieMaxAgeSeconds = 30 * 24 * 60 * 60;
const oauthCookieMaxAgeSeconds = 10 * 60;

// The access and refresh tokens are kept in separate cookies: together they exceed the
// browser's 4096-byte per-cookie limit once the access token carries Cognito groups,
// and an oversized Set-Cookie is silently dropped. A legacy combined cookie still carries
// its refreshToken inline, which is used when no separate refresh cookie exists.
export function readSession(req: express.Request, secret: string): SessionPayload | null {
  const raw = readCookie(req, sessionCookieName) ?? readCookie(req, localSessionCookieName);
  if (!raw) {
    return null;
  }
  const session = decryptPayload<SessionPayload>(raw, secret);
  if (!session) {
    return null;
  }
  const refreshToken = readRefreshToken(req, secret) ?? session.refreshToken;
  return refreshToken ? { ...session, refreshToken } : session;
}

export function writeSessionCookie(
  res: express.Response,
  req: express.Request,
  payload: SessionPayload,
  secret: string,
): void {
  const { refreshToken, ...session } = payload;
  writeCookie(
    res,
    req,
    resolvedCookieName(req, sessionCookieName, localSessionCookieName),
    encryptPayload(session, secret),
    cookieMaxAgeSeconds,
  );
  const refreshName = resolvedCookieName(req, refreshCookieName, localRefreshCookieName);
  if (refreshToken) {
    writeCookie(res, req, refreshName, encryptPayload(refreshToken, secret), cookieMaxAgeSeconds);
  } else {
    clearCookie(res, req, refreshName);
  }
}

export function clearSessionCookie(res: express.Response, req: express.Request): void {
  clearCookie(res, req, sessionCookieName);
  clearCookie(res, req, localSessionCookieName);
  clearCookie(res, req, refreshCookieName);
  clearCookie(res, req, localRefreshCookieName);
}

function readRefreshToken(req: express.Request, secret: string): string | null {
  const raw = readCookie(req, refreshCookieName) ?? readCookie(req, localRefreshCookieName);
  if (!raw) {
    return null;
  }
  const token = decryptPayload<unknown>(raw, secret);
  return typeof token === 'string' && token ? token : null;
}

export function writeOAuthStateCookie(
  res: express.Response,
  req: express.Request,
  payload: OAuthStatePayload,
  secret: string,
): void {
  writeCookie(
    res,
    req,
    resolvedCookieName(req, oauthCookieName, localOAuthCookieName),
    encryptPayload(payload, secret),
    oauthCookieMaxAgeSeconds,
  );
}

export function readOAuthState(req: express.Request, secret: string): OAuthStatePayload | null {
  const raw = readCookie(req, oauthCookieName) ?? readCookie(req, localOAuthCookieName);
  if (!raw) {
    return null;
  }
  return decryptPayload<OAuthStatePayload>(raw, secret);
}

export function clearOAuthStateCookie(res: express.Response, req: express.Request): void {
  clearCookie(res, req, oauthCookieName);
  clearCookie(res, req, localOAuthCookieName);
}

export function sessionNeedsRefresh(session: SessionPayload, now = Date.now()): boolean {
  return now >= session.expiresAt - 60_000;
}

function resolvedCookieName(req: express.Request, secureName: string, localName: string): string {
  return shouldUseSecureCookie(req) ? secureName : localName;
}
