import { isPlatformBrowser } from '@angular/common';
import { DestroyRef, inject, Injectable, PLATFORM_ID, signal } from '@angular/core';

/** The desktop app's bridge contract (`docs/desktop-app.md`, "Bridge"). */
export type DesktopGameVersion = 'retail' | 'forever' | 'classic';

export type DesktopStatus = Readonly<{
  appVersion: string;
  os: string;
  /** The chosen WoW folder per game version (never saved without the player's choice). */
  wowFolders: DesktopWowFolders;
  updateAvailable: boolean;
  latestAppVersion: string | null;
  /** This computer, for the uploads' "from <deviceName>". */
  deviceId: string;
  deviceName: string;
}>;

/** A WoW folder (the one that holds `_retail_`, …) per game version. */
export type DesktopWowFolders = Readonly<Partial<Record<DesktopGameVersion, string>>>;

/** A WoW folder found on this computer; `lastPlayedAt` (epoch seconds) is null when never played. */
export type DesktopWowFolderCandidate = Readonly<{
  path: string;
  installs: readonly Readonly<{ gameVersion: DesktopGameVersion; lastPlayedAt: number | null }>[];
  lastPlayedAt: number | null;
}>;

/** What the player's data looked like at the last two-way sync of an account. */
export type DesktopSyncBaseline = Readonly<{ importId: number; localModifiedAt: number }>;

/** A `WTF/Account` folder; `savedVariablesModifiedAt` (epoch seconds) is null without Tradewright files. */
export type DesktopAccount = Readonly<{
  name: string;
  savedVariablesModifiedAt: number | null;
  baseline: DesktopSyncBaseline | null;
}>;

export type DesktopInstall = Readonly<{
  id: string;
  gameVersion: DesktopGameVersion;
  path: string;
  supported: boolean;
  gameRunning: boolean;
  accounts: readonly DesktopAccount[];
  addon: Readonly<{
    installedVersion: string | null;
    latestVersion: string | null;
    dataAddon: boolean;
  }>;
}>;

/** A SavedVariables file and its text. */
export type SavedVariablesFile = Readonly<{
  name: string;
  size: number;
  text: string;
}>;

export type DesktopHouse = Readonly<{ region: string; auctionHouseId: number }>;

/** `auctionHouseId` null is the community file of the install's game version; times are epoch seconds. */
export type DesktopDataStatus = Readonly<{
  installId: string;
  region: string | null;
  auctionHouseId: number | null;
  updatedAt: number | null;
  checkedAt: number | null;
}>;

export type DesktopSettings = Readonly<{
  /** Two-way sync of the player's own addon data (bags, ledger, …). */
  syncPersonal: boolean;
  contribute: boolean;
  startWithSystem: boolean;
  /** Installs new addon versions while the game is closed. */
  autoUpdateAddons: boolean;
  /** Closing the window keeps the app in the tray. */
  closeToTray: boolean;
  /** System notifications for addon and app updates (sync questions always notify). */
  notifyUpdates: boolean;
  /** This computer's name in other computers' sync questions (at most 64 characters). */
  deviceName: string;
  /** The site language the app opens. */
  siteLocale: string;
}>;

export type DesktopEvent =
  | Readonly<{ type: 'ready' }>
  | Readonly<{ type: 'savedVariablesChanged'; installId: string; account: string }>
  | Readonly<{ type: 'dataUpdated'; installId: string }>
  | Readonly<{ type: 'updateAvailable'; kind: 'app' | 'addon'; version: string }>
  /** The tray's "Sync now". */
  | Readonly<{ type: 'syncRequested' }>
  | Readonly<{ type: 'addonsUpdated'; installId: string; version: string }>;

type Commands = {
  status: { args: Record<string, never>; result: DesktopStatus };
  detectWowFolders: { args: Record<string, never>; result: readonly DesktopWowFolderCandidate[] };
  setWowFolders: { args: { folders: DesktopWowFolders }; result: readonly DesktopInstall[] };
  chooseWowFolder: {
    args: { gameVersion?: DesktopGameVersion };
    result: readonly DesktopInstall[];
  };
  installs: { args: Record<string, never>; result: readonly DesktopInstall[] };
  readSavedVariables: {
    args: { installId: string; account: string };
    result: readonly SavedVariablesFile[];
  };
  setHouses: { args: { installId: string; houses: readonly DesktopHouse[] }; result: unknown };
  dataStatus: { args: Record<string, never>; result: readonly DesktopDataStatus[] };
  checkUpdates: { args: Record<string, never>; result: unknown };
  updateAddons: { args: { installId: string }; result: unknown };
  writePersonal: {
    args: { installId: string; gameVersion: string; exportedAt: number; payload: unknown };
    result: unknown;
  };
  clearPersonal: { args: Record<string, never>; result: unknown };
  installAppUpdate: { args: Record<string, never>; result: unknown };
  getSettings: { args: Record<string, never>; result: DesktopSettings };
  setSettings: { args: Partial<DesktopSettings>; result: DesktopSettings };
  session: { args: { signedIn: boolean }; result: unknown };
  setSyncBaseline: {
    args: { installId: string; account: string } & DesktopSyncBaseline;
    result: unknown;
  };
  notify: { args: { title: string; body: string }; result: unknown };
  trayStatus: { args: { text: string }; result: unknown };
};

export type DesktopCommand = keyof Commands;

/** What the desktop shell installs on `window`. */
export type TradewrightAppBridge = Readonly<{
  request: (message: Readonly<{ command: string } & Record<string, unknown>>) => Promise<unknown>;
}>;

declare global {
  interface Window {
    tradewrightApp?: TradewrightAppBridge;
  }
}

export const DESKTOP_EVENT = 'tradewright-app';

/** The HTTP-like `code` of a refused bridge request (`409` "not now" or declined by the player), else null. */
export function bridgeErrorCode(cause: unknown): number | null {
  const code = (cause as { code?: unknown } | null)?.code;
  return typeof code === 'number' ? code : null;
}
/** How long a navigation to the App page waits for the bridge before it gives up. */
const READY_TIMEOUT_MS = 3000;

/** Typed access to the desktop app's bridge; nothing happens on the server or in a normal browser. */
@Injectable({ providedIn: 'root' })
export class DesktopBridgeService {
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly availableSignal = signal(false);
  /** Whether this page runs inside the Tradewright desktop app. */
  readonly available = this.availableSignal.asReadonly();
  private readonly listeners = new Set<(event: DesktopEvent) => void>();

  constructor() {
    if (!this.browser) return;
    this.availableSignal.set(!!window.tradewrightApp);
    const onEvent = (event: Event) => {
      const detail = (event as CustomEvent<DesktopEvent>).detail;
      if (!detail || typeof detail.type !== 'string') return;
      if (detail.type === 'ready') this.availableSignal.set(!!window.tradewrightApp);
      for (const listener of this.listeners) listener(detail);
    };
    window.addEventListener(DESKTOP_EVENT, onEvent);
    inject(DestroyRef).onDestroy(() => window.removeEventListener(DESKTOP_EVENT, onEvent));
  }

  /** Resolves true once the bridge exists, false after a short wait without it (or on the server). */
  whenAvailable(timeoutMs = READY_TIMEOUT_MS): Promise<boolean> {
    if (!this.browser) return Promise.resolve(false);
    if (this.available()) return Promise.resolve(true);
    return new Promise((resolve) => {
      const timer = setTimeout(() => {
        unsubscribe();
        resolve(this.available());
      }, timeoutMs);
      const unsubscribe = this.onEvent((event) => {
        if (event.type !== 'ready') return;
        clearTimeout(timer);
        unsubscribe();
        resolve(this.available());
      });
    });
  }

  /** Calls [listener] for every bridge event; returns the unsubscribe function. */
  onEvent(listener: (event: DesktopEvent) => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  request<C extends DesktopCommand>(
    command: C,
    ...[args]: Commands[C]['args'] extends Record<string, never> ? [] : [Commands[C]['args']]
  ): Promise<Commands[C]['result']> {
    const bridge = this.browser ? window.tradewrightApp : undefined;
    if (!bridge) return Promise.reject(new Error('Tradewright desktop bridge is not available'));
    return bridge.request({ command, ...(args ?? {}) }) as Promise<Commands[C]['result']>;
  }

  status(): Promise<DesktopStatus> {
    return this.request('status');
  }

  installs(): Promise<readonly DesktopInstall[]> {
    return this.request('installs');
  }

  /** WoW folders found on this computer, the last played first; nothing is saved. */
  detectWowFolders(): Promise<readonly DesktopWowFolderCandidate[]> {
    return this.request('detectWowFolders');
  }

  /** Saves the player's folder per game version; only folders from the last detection are accepted. */
  setWowFolders(folders: DesktopWowFolders): Promise<readonly DesktopInstall[]> {
    return this.request('setWowFolders', { folders });
  }

  /** The native folder picker for one game version, or for every version the folder holds. */
  chooseWowFolder(gameVersion?: DesktopGameVersion): Promise<readonly DesktopInstall[]> {
    return this.request('chooseWowFolder', gameVersion ? { gameVersion } : {});
  }

  dataStatus(): Promise<readonly DesktopDataStatus[]> {
    return this.request('dataStatus');
  }

  getSettings(): Promise<DesktopSettings> {
    return this.request('getSettings');
  }

  /** Saves the given settings; the app answers with all of them. */
  setSettings(change: Partial<DesktopSettings>): Promise<DesktopSettings> {
    return this.request('setSettings', change);
  }

  setHouses(installId: string, houses: readonly DesktopHouse[]): Promise<unknown> {
    return this.request('setHouses', { installId, houses });
  }

  updateAddons(installId: string): Promise<unknown> {
    return this.request('updateAddons', { installId });
  }

  checkUpdates(): Promise<unknown> {
    return this.request('checkUpdates');
  }

  installAppUpdate(): Promise<unknown> {
    return this.request('installAppUpdate');
  }

  clearPersonal(): Promise<unknown> {
    return this.request('clearPersonal');
  }

  writePersonal(
    installId: string,
    gameVersion: string,
    exportedAt: number,
    payload: unknown,
  ): Promise<unknown> {
    return this.request('writePersonal', { installId, gameVersion, exportedAt, payload });
  }

  /** Tells the app whether the page is signed in; it downloads and writes nothing while signed out. */
  session(signedIn: boolean): Promise<unknown> {
    return this.request('session', { signedIn });
  }

  setSyncBaseline(
    installId: string,
    account: string,
    baseline: DesktopSyncBaseline,
  ): Promise<unknown> {
    return this.request('setSyncBaseline', { installId, account, ...baseline });
  }

  /** The tray icon's status line (at most 100 characters), the same text as the header's sync chip. */
  trayStatus(text: string): Promise<unknown> {
    return this.request('trayStatus', { text: text.slice(0, 100) });
  }

  /** A system notification, for what needs the player while the app is in the background. */
  notify(title: string, body: string): Promise<unknown> {
    return this.request('notify', { title, body });
  }

  /** The account's Tradewright files as `File`s for the parser. */
  async readSavedVariables(installId: string, account: string): Promise<File[]> {
    const entries = await this.request('readSavedVariables', { installId, account });
    return entries.map(({ name, text }) => new File([text], name));
  }
}
