import type { SyncPhase, SyncState } from './desktop-sync.service';

/** How a sync state looks: a green dot, a busy one, one asking for the player, or grey. */
export type SyncTone = 'ok' | 'busy' | 'attention' | 'off';

/** The states in the order the header shows the most important of them. */
const PRIORITY: readonly SyncPhase[] = [
  'conflict',
  'error',
  'needsAnswers',
  'uploading',
  'downloading',
  'reading',
  'downloaded',
  'uploaded',
  'inSync',
  'off',
  'idle',
];

/** The one state of all installs the header and the tray show. */
export function overallPhase(states: readonly SyncState[], syncOn: boolean): SyncPhase {
  const phases = new Set(states.map(({ phase }) => phase));
  const top = PRIORITY.find((phase) => phases.has(phase)) ?? 'idle';
  if (!syncOn && (top === 'inSync' || top === 'idle')) return 'off';
  return top;
}

export function phaseTone(phase: SyncPhase): SyncTone {
  switch (phase) {
    case 'conflict':
    case 'error':
    case 'needsAnswers':
      return 'attention';
    case 'uploading':
    case 'downloading':
    case 'reading':
      return 'busy';
    case 'off':
    case 'idle':
      return 'off';
    default:
      return 'ok';
  }
}

/** A short label of a sync state, for the header chip, the tray and the installs table. */
export function phaseLabel(phase: SyncPhase): string {
  switch (phase) {
    case 'conflict':
      return $localize`:@@desktopApp.state.conflict:Choose which data to keep`;
    case 'error':
      return $localize`:@@desktopApp.state.error:Sync failed`;
    case 'needsAnswers':
      return $localize`:@@desktopApp.state.needsAnswers:Needs your answers`;
    case 'uploading':
      return $localize`:@@desktopApp.state.uploading:Uploading…`;
    case 'downloading':
      return $localize`:@@desktopApp.state.downloading:Downloading…`;
    case 'reading':
      return $localize`:@@desktopApp.state.reading:Reading files…`;
    case 'downloaded':
      return $localize`:@@desktopApp.state.downloaded:Downloaded, applies at next login`;
    case 'uploaded':
      return $localize`:@@desktopApp.state.uploaded:Uploaded`;
    case 'inSync':
      return $localize`:@@desktopApp.state.inSync:In sync`;
    case 'off':
      return $localize`:@@desktopApp.state.off:Sync off`;
    default:
      return $localize`:@@desktopApp.state.idle:Not checked yet`;
  }
}

export const TONE_DOT: Readonly<Record<SyncTone, string>> = {
  ok: 'bg-success',
  busy: 'bg-primary animate-pulse',
  attention: 'bg-error',
  off: 'bg-outline',
};
