/** Shared locale configuration for Angular XLF i18n tooling. */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptsDir = path.dirname(fileURLToPath(import.meta.url));
export const frontendRoot = path.resolve(scriptsDir, '..', '..');
export const localeDir = path.join(frontendRoot, 'src', 'locale');
export const sourceFile = path.join(localeDir, 'messages.xlf');
export const angularJsonPath = path.join(frontendRoot, 'angular.json');

/** English source locale (not stored as a separate XLF target file). */
export const SOURCE_LOCALE = 'en';

/** Non-English locales with their XLF filenames. */
export const TARGET_LOCALES = ['de', 'es', 'fr', 'it', 'ko', 'pt', 'ru', 'zh'].map((code) => ({
  code,
  file: `messages.${code}.xlf`,
}));

export const ALL_LOCALE_CODES = [SOURCE_LOCALE, ...TARGET_LOCALES.map((locale) => locale.code)];

export const targetLocaleCodes = () => TARGET_LOCALES.map((locale) => locale.code);

export const localeFilePath = (file) => path.join(localeDir, file);

/** Locale codes registered in angular.json (excluding source locale). */
export const readAngularLocaleCodes = () => {
  const angularJson = JSON.parse(fs.readFileSync(angularJsonPath, 'utf8'));
  return Object.keys(angularJson.projects.EE.i18n.locales).sort();
};
