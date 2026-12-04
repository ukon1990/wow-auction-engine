import { HouseEntry } from './desktop-houses';
import { DesktopAccount, DesktopInstall } from '@core/services/desktop-bridge.service';

/**
 * What this browser remembers per install folder (localStorage, `tw.desktop.install:<path>`): another WoW folder of
 * the same game version has its own accounts, region and houses.
 */
export type InstallPrefs = Readonly<{
  /** The account whose files are synced and whose characters pick the houses. */
  account?: string;
  /** The region the player chose; the scans' region wins when the files have one. */
  region?: string;
  /** The region the account's latest auction scans come from. */
  scanRegion?: string;
  /** Forever ruleset per realm the player chose. */
  rulesets?: Readonly<Record<string, string>>;
  /** The Forever house the scans come from, when the files do not say. */
  foreverHouse?: string;
  /** Houses of the synced account's characters, from the latest parse. */
  derived?: readonly HouseEntry[];
  /** Houses the player added. */
  manual?: readonly HouseEntry[];
  /** Keys (`houseKey`) of character houses the player removed. */
  excluded?: readonly string[];
}>;

const PREFIX = 'tw.desktop.install:';

export function readInstallPrefs(installPath: string): InstallPrefs {
  try {
    const stored = localStorage.getItem(PREFIX + installPath);
    const parsed: unknown = stored ? JSON.parse(stored) : null;
    return parsed && typeof parsed === 'object' ? (parsed as InstallPrefs) : {};
  } catch {
    return {};
  }
}

export function writeInstallPrefs(installPath: string, prefs: InstallPrefs): void {
  try {
    localStorage.setItem(PREFIX + installPath, JSON.stringify(prefs));
  } catch {
    // Storage can be full or blocked; the choice then lasts for this page only.
  }
}

/** The account to sync: the stored choice while it still exists, else the first the app lists (newest first). */
export function syncedAccount(install: DesktopInstall, prefs: InstallPrefs): DesktopAccount | null {
  return install.accounts.find(({ name }) => name === prefs.account) ?? install.accounts[0] ?? null;
}
