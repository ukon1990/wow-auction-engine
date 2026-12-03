import { GAME_VERSION_ERRORS } from './auction-helper-file-processor';

/** The translated message for a game version error from the SavedVariables parser, or null for other errors. */
export function gameVersionErrorMessage(cause: unknown): string | null {
  switch (cause instanceof Error ? cause.message : null) {
    case GAME_VERSION_ERRORS.missing:
      return $localize`:@@addonFiles.gameVersion.missing:These files do not say which game version they come from. Log in to each character with the current Tradewright, then try again.`;
    case GAME_VERSION_ERRORS.unsupported:
      return $localize`:@@addonFiles.gameVersion.unsupported:Only retail and WoW Forever files are supported. Classic files are not supported yet.`;
    case GAME_VERSION_ERRORS.mixed:
      return $localize`:@@addonFiles.gameVersion.mixed:These files mix retail and WoW Forever characters. Upload one game version at a time.`;
    default:
      return null;
  }
}
