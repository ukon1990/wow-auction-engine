import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  OnInit,
  output,
  signal,
} from '@angular/core';

import {
  DesktopGameVersion,
  DesktopWowFolderCandidate,
  DesktopWowFolders,
} from '@core/services/desktop-bridge.service';
import { LocaleService } from '@core/services/locale.service';
import { gameVersionLabel } from '@core/utils/forever-realm';
import { relativeTime } from '@core/utils/relative-time';
import { PillToggleComponent, SelectInputComponent } from '@ui';
import { DesktopActionsService } from './desktop-actions.service';
import { FolderPathComponent } from './folder-path.component';

const GAME_VERSIONS: readonly DesktopGameVersion[] = ['retail', 'forever', 'classic'];

/** The game versions found in any folder, in the app's order. */
export function foundVersions(
  candidates: readonly DesktopWowFolderCandidate[],
): DesktopGameVersion[] {
  return GAME_VERSIONS.filter((version) =>
    candidates.some((candidate) => candidate.installs.some((it) => it.gameVersion === version)),
  );
}

function installOf(candidate: DesktopWowFolderCandidate, version: DesktopGameVersion) {
  return candidate.installs.find((install) => install.gameVersion === version);
}

function holding(
  candidates: readonly DesktopWowFolderCandidate[],
  version: DesktopGameVersion,
): DesktopWowFolderCandidate[] {
  return candidates.filter((candidate) => installOf(candidate, version));
}

/** Per game version, the folder where it was played last (the first folder holding it when never played). */
export function lastPlayedFolders(
  candidates: readonly DesktopWowFolderCandidate[],
): DesktopWowFolders {
  const playedAt = (candidate: DesktopWowFolderCandidate, version: DesktopGameVersion) =>
    installOf(candidate, version)?.lastPlayedAt ?? -1;
  return Object.fromEntries(
    foundVersions(candidates).map((version) => [
      version,
      holding(candidates, version).reduce((best, next) =>
        playedAt(next, version) > playedAt(best, version) ? next : best,
      ).path,
    ]),
  );
}

const BUTTON =
  'inline-flex min-h-11 items-center rounded-md border border-outline bg-surface-container px-4 text-on-surface hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60';
const PRIMARY =
  'inline-flex min-h-11 items-center rounded-md bg-primary px-5 font-semibold text-on-primary focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60';
const CHIP =
  'rounded-full bg-surface-container-highest px-2.5 py-0.5 text-xs text-on-surface-variant';

/** Lists the WoW folders found on this computer; nothing is saved until the player confirms. */
@Component({
  selector: 'app-wow-folder-choice',
  imports: [FolderPathComponent, PillToggleComponent, SelectInputComponent],
  template: `
    @if (loading()) {
      <p class="text-on-surface-variant" i18n="@@desktopApp.folders.searching">
        Looking for World of Warcraft folders…
      </p>
    } @else if (!candidates().length) {
      <p class="text-on-surface-variant" i18n="@@desktopApp.folders.none">
        No World of Warcraft folder found.
      </p>
    } @else {
      @if (candidates().length > 1) {
        <ee-pill-toggle
          label="How to use the folders"
          i18n-label="@@desktopApp.folders.mode"
          [options]="modes"
          [value]="mode()"
          (selected)="mode.set($event === 'perGame' ? 'perGame' : 'all')"
        />
      }
      @if (mode() === 'all') {
        <fieldset class="flex flex-col gap-2">
          <legend class="mb-2 ee-label text-outline" i18n="@@desktopApp.folders.found">
            Folders found
          </legend>
          @for (candidate of candidates(); track candidate.path; let index = $index) {
            <div
              class="flex flex-wrap items-center gap-3 rounded-md border border-white/10 px-3 py-2"
            >
              <input
                type="radio"
                name="wow-folder"
                class="h-5 w-5 accent-primary"
                [id]="'wow-folder-' + index"
                [checked]="candidate.path === selected()"
                (change)="selected.set(candidate.path)"
              />
              <label class="flex flex-wrap items-center gap-2" [for]="'wow-folder-' + index">
                <span class="sr-only">{{ candidate.path }}</span>
                @for (install of candidate.installs; track install.gameVersion) {
                  <span [class]="chip">{{ versionLabel(install.gameVersion) }}</span>
                }
                <span class="text-xs text-on-surface-variant">{{
                  played(candidate.lastPlayedAt)
                }}</span>
              </label>
              <app-folder-path
                class="min-w-0 flex-[1_1_100%] text-on-surface-variant"
                [path]="candidate.path"
              />
            </div>
          }
        </fieldset>
      } @else {
        @for (version of versions(); track version) {
          <ee-select-input
            [label]="versionLabel(version)"
            [hint]="version === 'classic' ? notSupported : ''"
            [options]="versionOptions(version)"
            [value]="perGame()[version] ?? ''"
            (valueChanged)="choose(version, $event)"
          />
        }
      }
      <div>
        <button
          type="button"
          [class]="primary"
          [disabled]="actions.choosingFolder()"
          [attr.aria-busy]="actions.choosingFolder()"
          (click)="confirm()"
        >
          @if (mode() === 'all') {
            <ng-container i18n="@@desktopApp.folders.use">Use this folder</ng-container>
          } @else {
            <ng-container i18n="@@desktopApp.folders.usePerGame">Use these folders</ng-container>
          }
        </button>
      </div>
    }
    <div>
      <button
        type="button"
        [class]="button"
        [disabled]="actions.choosingFolder()"
        (click)="chooseOther()"
        i18n="@@desktopApp.folders.other"
      >
        Choose another folder…
      </button>
    </div>
  `,
  host: { class: 'flex flex-col gap-3' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WowFolderChoiceComponent implements OnInit {
  protected readonly actions = inject(DesktopActionsService);
  private readonly locale = inject(LocaleService);
  /** The player saved a choice. */
  readonly saved = output<void>();

  protected readonly button = BUTTON;
  protected readonly primary = PRIMARY;
  protected readonly chip = CHIP;
  protected readonly versionLabel = gameVersionLabel;
  protected readonly notSupported = $localize`:@@desktopApp.install.notSupported:Not supported yet`;
  protected readonly modes = [
    { id: 'all', label: $localize`:@@desktopApp.folders.all:Use one folder for all` },
    { id: 'perGame', label: $localize`:@@desktopApp.folders.perGame:Choose per game` },
  ];

  protected readonly loading = signal(true);
  protected readonly candidates = signal<readonly DesktopWowFolderCandidate[]>([]);
  protected readonly mode = signal<'all' | 'perGame'>('all');
  protected readonly selected = signal('');
  protected readonly perGame = signal<DesktopWowFolders>({});
  protected readonly versions = computed(() => foundVersions(this.candidates()));

  async ngOnInit(): Promise<void> {
    const candidates = await this.actions.detectFolders();
    this.candidates.set(candidates);
    this.selected.set(candidates[0]?.path ?? '');
    this.perGame.set(lastPlayedFolders(candidates));
    this.loading.set(false);
  }

  protected played(at: number | null): string {
    if (at === null) return $localize`:@@desktopApp.folders.neverPlayed:Never played`;
    const ago = relativeTime(at * 1000, Date.now(), this.locale.activeLocale());
    return $localize`:@@desktopApp.folders.lastPlayed:Last played ${ago}:ago:`;
  }

  protected versionOptions(version: DesktopGameVersion): { id: string; label: string }[] {
    return holding(this.candidates(), version).map((candidate) => ({
      id: candidate.path,
      label: `${candidate.path} · ${this.played(installOf(candidate, version)?.lastPlayedAt ?? null)}`,
    }));
  }

  protected choose(version: DesktopGameVersion, path: string): void {
    this.perGame.update((folders) => ({ ...folders, [version]: path }));
  }

  protected async confirm(): Promise<void> {
    const folders: DesktopWowFolders =
      this.mode() === 'all' ? this.allIn(this.selected()) : this.perGame();
    if (await this.actions.saveFolders(folders)) this.saved.emit();
  }

  protected async chooseOther(): Promise<void> {
    if (await this.actions.chooseFolder()) this.saved.emit();
  }

  private allIn(path: string): DesktopWowFolders {
    const candidate = this.candidates().find((it) => it.path === path);
    return Object.fromEntries((candidate?.installs ?? []).map((it) => [it.gameVersion, path]));
  }
}
