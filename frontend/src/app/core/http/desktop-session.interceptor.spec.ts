import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { AuthService } from '@core/services/auth.service';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';
import { desktopSessionInterceptor } from './desktop-session.interceptor';

function setup({ inApp = true, signedIn = true } = {}) {
  const auth = {
    user: signal(signedIn ? { email: 'a@b.c', roles: [] } : null),
    refresh: vi.fn().mockResolvedValue(null),
  };
  TestBed.configureTestingModule({
    providers: [
      { provide: AuthService, useValue: auth },
      { provide: DesktopBridgeService, useValue: { available: signal(inApp) } },
      provideHttpClient(withInterceptors([desktopSessionInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  const http = TestBed.inject(HttpClient);
  const controller = TestBed.inject(HttpTestingController);
  const fail = (url: string, status: number) => {
    http.get(url).subscribe({ error: () => undefined });
    controller.expectOne(url).flush({}, { status, statusText: 'Error' });
  };
  return { auth, fail };
}

describe('desktopSessionInterceptor', () => {
  it('checks the session again after an API 401 inside the app', () => {
    const { auth, fail } = setup();

    fail('/api/profile/addon-imports', 401);

    expect(auth.refresh).toHaveBeenCalledWith({ force: true });
  });

  it.each([
    ['outside the app', { inApp: false }, '/api/profile/addon-imports', 401],
    ['when signed out already', { signedIn: false }, '/api/profile/addon-imports', 401],
    ['for the auth routes', {}, '/auth/me', 401],
    ['for other errors', {}, '/api/profile/addon-imports', 500],
  ] as const)('leaves the session alone %s', (_case, options, url, status) => {
    const { auth, fail } = setup(options);

    fail(url, status);

    expect(auth.refresh).not.toHaveBeenCalled();
  });
});
