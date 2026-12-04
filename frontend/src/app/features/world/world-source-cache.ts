import { inject, Injectable, type Signal, signal, untracked } from '@angular/core';

import { GameDataApiService, type WorldSource } from '@api/generated';
import { WorldProfessionsService } from './world-professions';
import { injectWorldQuery } from './world.helpers';

/**
 * NPC and object pages' data for the place tooltips, fetched on first use and kept per source, house, locale and
 * professions. A source reads undefined while it loads and null when it failed or has no data; the lookup is
 * undefined until the house and sign-in state are known.
 */
@Injectable({ providedIn: 'root' })
export class WorldSourceCache {
  private readonly api = inject(GameDataApiService);
  private readonly query = injectWorldQuery();
  private readonly professions = inject(WorldProfessionsService);
  private readonly sources = new Map<string, Signal<WorldSource | null | undefined>>();

  get(kind: 'npc' | 'object', id: number): Signal<WorldSource | null | undefined> | undefined {
    const params = this.query.params();
    const request = this.professions.request();
    if (!params || !request) return undefined;
    const key = JSON.stringify([kind, id, params, request.professions]);
    // Started outside the caller's reactive context: a cached response may arrive at once.
    return untracked(() => {
      let source = this.sources.get(key);
      if (!source) {
        const value = signal<WorldSource | null | undefined>(undefined);
        const { gameVersion, locale, region, realmSlug } = params;
        const args = [gameVersion, id, locale, region, realmSlug, request.professions] as const;
        (kind === 'npc'
          ? this.api.getWorldNpc(...args)
          : this.api.getWorldObject(...args)
        ).subscribe({ next: (data) => value.set(data), error: () => value.set(null) });
        source = value.asReadonly();
        this.sources.set(key, source);
      }
      return source;
    });
  }
}
