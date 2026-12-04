import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { DesktopBridgeService } from '@core/services/desktop-bridge.service';
import { LocaleService } from '@core/services/locale.service';
import { relativeTime } from '@core/utils/relative-time';
import { phaseLabel, phaseTone, TONE_DOT } from './desktop-status';
import { DesktopSyncService } from './desktop-sync.service';

/** The header's sync state ("In sync · 2 min ago"); opens the Sync page and mirrors into the tray. */
@Component({
  selector: 'app-desktop-sync-chip',
  imports: [RouterLink],
  template: `
    <a
      routerLink="/app/sync"
      class="flex min-h-9 items-center gap-2 rounded-full border border-white/10 bg-surface-container px-3.5 text-sm text-on-surface hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container"
      [attr.aria-label]="text()"
    >
      <span aria-hidden="true" class="h-2 w-2 rounded-full" [class]="dot()"></span>
      <span aria-hidden="true">{{ label() }}</span>
      @if (ago()) {
        <span aria-hidden="true" class="ee-data text-xs text-outline">{{ ago() }}</span>
      }
    </a>
  `,
  host: { class: 'hidden md:flex' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopSyncChipComponent {
  private readonly sync = inject(DesktopSyncService);
  private readonly bridge = inject(DesktopBridgeService);
  private readonly locale = inject(LocaleService);
  private readonly now = signal(Date.now());

  private readonly phase = this.sync.overallPhase;
  protected readonly label = computed(() => phaseLabel(this.phase()));
  protected readonly dot = computed(() => TONE_DOT[phaseTone(this.phase())]);
  protected readonly ago = computed(() => {
    const at = this.sync.lastSyncAt();
    return phaseTone(this.phase()) === 'ok' && at !== null
      ? relativeTime(at, this.now(), this.locale.activeLocale())
      : '';
  });
  protected readonly text = computed(() =>
    this.ago() ? `${this.label()} · ${this.ago()}` : this.label(),
  );

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
    effect(() => void this.bridge.trayStatus(this.text()).catch(() => undefined));
  }
}
