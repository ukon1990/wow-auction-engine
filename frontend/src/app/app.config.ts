import {
  ApplicationConfig,
  ErrorHandler,
  LOCALE_ID,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { provideRouter, TitleStrategy, withRouterConfig } from '@angular/router';
import { provideClientHydration, withEventReplay } from '@angular/platform-browser';
import { EE_FORMAT_LOCALE, provideHighchartsTheme } from '@ui';

import { provideApi } from './api/generated/provide-api';
import { routes } from './app.routes';
import { LocaleService, selectedRealmFormatLocale } from './core/services/locale.service';
import { RealmSelectionService } from './core/services/realm-selection.service';
import { PageTitleStrategy } from './core/services/page-title.strategy';
import { desktopSessionInterceptor } from './core/http/desktop-session.interceptor';
import { requestIdentifiersInterceptor } from './core/http/request-identifiers.interceptor';
import { ClientSessionIdService } from './core/http/client-session-id.service';
import { AnalyticsService } from './core/analytics/analytics.service';
import { analyticsInterceptor } from './core/analytics/analytics.interceptor';
import { AnalyticsErrorHandler } from './core/analytics/analytics-error-handler';
import { startDesktopSyncWhenAvailable } from './features/desktop-app/desktop-sync.initializer';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    { provide: ErrorHandler, useClass: AnalyticsErrorHandler },
    provideAppInitializer(() => inject(AnalyticsService).start()),
    provideAppInitializer(() => inject(ClientSessionIdService).initialize()),
    {
      provide: LOCALE_ID,
      useFactory: selectedRealmFormatLocale,
    },
    {
      provide: EE_FORMAT_LOCALE,
      useFactory: () => {
        const locale = inject(LocaleService);
        return () => locale.formatLocale();
      },
    },
    provideAppInitializer(() => inject(RealmSelectionService).hydrateStoredSelectionFromApi()),
    provideAppInitializer(startDesktopSyncWhenAvailable),
    provideHttpClient(
      withFetch(),
      withInterceptors([
        requestIdentifiersInterceptor,
        analyticsInterceptor,
        desktopSessionInterceptor,
      ]),
    ),
    provideApi('/api'),
    provideRouter(
      routes,
      withRouterConfig({
        onSameUrlNavigation: 'reload',
      }),
    ),
    { provide: TitleStrategy, useExisting: PageTitleStrategy },
    provideClientHydration(withEventReplay()),
    provideHighchartsTheme(),
  ],
};
