import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { tap } from 'rxjs';

import { AuthService } from '@core/services/auth.service';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';

/**
 * Inside the desktop app, an API 401 while signed in means the session ended (the app runs for days): the session is
 * checked again, so the sync tells the app, the tray says "Sign in to Tradewright" and the page goes to `/login`.
 */
export const desktopSessionInterceptor: HttpInterceptorFn = (request, next) => {
  const bridge = inject(DesktopBridgeService);
  const auth = inject(AuthService);
  return next(request).pipe(
    tap({
      error: (error: unknown) => {
        if (
          error instanceof HttpErrorResponse &&
          error.status === 401 &&
          bridge.available() &&
          !!auth.user() &&
          !isAuthRequest(request.url)
        ) {
          void auth.refresh({ force: true });
        }
      },
    }),
  );
};

function isAuthRequest(url: string): boolean {
  try {
    return new URL(url, 'http://localhost').pathname.startsWith('/auth/');
  } catch {
    return false;
  }
}
