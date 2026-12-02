import { signal } from '@angular/core';

import { Dashboard, Realm } from '@api/generated';
import { AuthService, AuthUser } from '@core/services/auth.service';

/** Test factories for the dashboard specs. */
export function dashboard(overrides: Partial<Dashboard> = {}): Dashboard {
  return {
    id: 1,
    kind: 'user',
    title: 'Cheap herbs',
    description: null,
    tags: [],
    isPublic: false,
    isHidden: false,
    parentId: null,
    parentChanged: false,
    copyCount: 0,
    gameVersions: ['retail', 'forever', 'classic'],
    position: 0,
    definition: { source: 'market', ruleGroups: [], columns: ['item', 'price'] },
    createdAt: '2026-11-01T10:00:00Z',
    updatedAt: '2026-11-01T10:00:00Z',
    ...overrides,
  };
}

export const testRealm: Realm = {
  region: 'eu',
  slug: 'draenor',
  name: 'Draenor',
  category: '',
  gameVersion: 'retail',
  locale: 'en_GB',
  timezone: 'Europe/Paris',
};

export function authStub(user: AuthUser | null) {
  return {
    provide: AuthService,
    useValue: { user: signal(user), loaded: signal(true), whenReady: () => Promise.resolve(user) },
  };
}

export const signedInUser: AuthUser = { email: 'mage@example.test', roles: [] };
