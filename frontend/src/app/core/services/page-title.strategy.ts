import { inject, Injectable } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { RouterStateSnapshot, TitleStrategy } from '@angular/router';

export const APP_NAME = $localize`:@@brand.name:The Ethereal Exchange`;

/** "<page> · The Ethereal Exchange", or the app name alone when there is no page title. */
export function composePageTitle(pageTitle: string | null | undefined): string {
  const trimmed = pageTitle?.trim();
  return trimmed ? `${trimmed} · ${APP_NAME}` : APP_NAME;
}

/**
 * Sets the document title from the route `title` plus the app name. Pages that know a better title
 * (the item name) override it with {@link setPageTitle}. Uses the `Title` service, so it also runs
 * during SSR.
 */
@Injectable({ providedIn: 'root' })
export class PageTitleStrategy extends TitleStrategy {
  private readonly title = inject(Title);
  private routeTitle: string | undefined;

  override updateTitle(snapshot: RouterStateSnapshot): void {
    this.routeTitle = this.buildTitle(snapshot);
    this.title.setTitle(composePageTitle(this.routeTitle));
  }

  setPageTitle(pageTitle: string): void {
    this.title.setTitle(composePageTitle(pageTitle));
  }

  restoreRouteTitle(): void {
    this.title.setTitle(composePageTitle(this.routeTitle));
  }
}
