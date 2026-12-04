import { isPlatformBrowser } from '@angular/common';
import { computed, DestroyRef, inject, Injectable, PLATFORM_ID, signal } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';

import { AuthService } from '@core/services/auth.service';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';

export type DesktopView = 'app' | 'website';

const LAST_WEBSITE_URL_KEY = 'tw.desktop.lastWebsiteUrl';
const APP_URL = /^\/app(?:[/?#]|$)/;
/** Pages that belong to neither view: they are never remembered as "the website". */
const TRANSIENT_URL = /^\/(?:login|privacy)(?:[/?#]|$)/;

export function isAppUrl(url: string): boolean {
  return APP_URL.test(url);
}

/**
 * Inside the desktop app the header switches between the App view (`/app/...`) and the website. The website
 * returns to the last page visited there (this window's session), else the last realm's dashboards, else `/realms`.
 * Ctrl+1 opens the App view and Ctrl+2 the website, except while typing.
 */
@Injectable({ providedIn: 'root' })
export class DesktopViewService {
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  private readonly realmSelection = inject(RealmSelectionService);
  private readonly bridge = inject(DesktopBridgeService);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));

  private readonly url = signal(this.router.url);
  /** Whether this page runs inside the desktop app. */
  readonly inApp = this.bridge.available;
  readonly view = computed<DesktopView>(() => (isAppUrl(this.url()) ? 'app' : 'website'));
  /** The switch works only signed in: signed out, the app shows only the sign-in page. */
  readonly enabled = computed(() => !!this.auth.user());

  constructor() {
    if (!this.browser) return;
    const subscription = this.router.events
      .pipe(filter((event): event is NavigationEnd => event instanceof NavigationEnd))
      .subscribe((event) => {
        this.url.set(event.urlAfterRedirects);
        if (!isAppUrl(event.urlAfterRedirects) && !TRANSIENT_URL.test(event.urlAfterRedirects)) {
          writeSession(event.urlAfterRedirects);
        }
      });
    const onKey = (event: KeyboardEvent) => this.onKey(event);
    window.addEventListener('keydown', onKey);
    inject(DestroyRef).onDestroy(() => {
      subscription.unsubscribe();
      window.removeEventListener('keydown', onKey);
    });
  }

  /** Where the Website button goes. */
  websiteUrl(): string {
    const remembered = readSession();
    if (remembered) return remembered;
    const [last] = this.realmSelection.recent();
    return last ? `/${last.region}/${last.slug}/dashboards` : '/realms';
  }

  open(view: DesktopView): void {
    if (!this.enabled() || view === this.view()) return;
    void this.router.navigateByUrl(view === 'app' ? '/app' : this.websiteUrl());
  }

  private onKey(event: KeyboardEvent): void {
    if (!this.inApp() || !(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey) {
      return;
    }
    const view: DesktopView | null =
      event.key === '1' ? 'app' : event.key === '2' ? 'website' : null;
    if (!view || isTyping(event.target)) return;
    event.preventDefault();
    this.open(view);
  }
}

function isTyping(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  return (
    target.isContentEditable ||
    ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName.toUpperCase())
  );
}

function readSession(): string | null {
  try {
    return sessionStorage.getItem(LAST_WEBSITE_URL_KEY);
  } catch {
    return null;
  }
}

function writeSession(url: string): void {
  try {
    sessionStorage.setItem(LAST_WEBSITE_URL_KEY, url);
  } catch {
    // Without storage the Website button opens the last realm's dashboards.
  }
}
