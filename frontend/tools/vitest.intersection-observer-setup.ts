ensureIntersectionObserver();

/**
 * jsdom has no IntersectionObserver, which `@defer (on viewport)` needs. This stand-in reports every observed
 * element as visible, so viewport-deferred blocks render in specs as they would on screen.
 */
export function ensureIntersectionObserver(): void {
  if (typeof globalThis.IntersectionObserver === 'function') return;
  globalThis.IntersectionObserver = class {
    readonly root = null;
    readonly rootMargin = '0px';
    readonly thresholds = [0];
    constructor(private readonly callback: IntersectionObserverCallback) {}
    observe(target: Element): void {
      queueMicrotask(() =>
        this.callback(
          [{ target, isIntersecting: true, intersectionRatio: 1 } as IntersectionObserverEntry],
          this,
        ),
      );
    }
    unobserve(): void {}
    disconnect(): void {}
    takeRecords(): IntersectionObserverEntry[] {
      return [];
    }
  };
}
