import { IsActiveMatchOptions } from '@angular/router';

/** A nav link is active on its exact path, whatever query params, fragment or matrix params follow. */
export const NAV_ACTIVE_MATCH_OPTIONS: IsActiveMatchOptions = {
  paths: 'exact',
  queryParams: 'ignored',
  fragment: 'ignored',
  matrixParams: 'ignored',
};
