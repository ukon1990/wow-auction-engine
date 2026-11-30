/**
 * Detect translation targets that leaked from another locale catalog.
 *
 * Primary check: non-German locale target identical to German target while
 * German actually translated the string (target !== English source).
 */
import fs from 'node:fs';
import path from 'node:path';
import { UNCHANGED_SOURCE_STRINGS, normalizeText } from './allowlist.mjs';
import { TARGET_LOCALES, localeDir, sourceFile } from './config.mjs';
import { parseTransUnits } from './xlf.mjs';

/** @typedef {'unit.cross_locale_de' | 'unit.cross_locale_other'} CrossLocaleCode */

/**
 * Strings that may legitimately match German across locales (brands, shared Latin).
 * @type {Set<string>}
 */
const SHARED_CROSS_LOCALE_TARGETS = new Set(['The Ethereal Exchange', 'TSM', 'SQL']);

/**
 * German-only markers — cognates shared with Norwegian/Dutch etc. are excluded.
 * @param {string} text
 */
const hasGermanLanguageMarkers = (text) => {
  if (/[äöüß]/i.test(text)) return true;
  return /\b(und|der|die|das|nicht|werden|nach|von|für|mit|zum|zur|wird|sind|haben|oder|Belieb|Zubereit|Gerichte|Schnelle|eingrenzen|verwenden|erstellen|warte|gespeichert|konnte|Standardwerte|Planeinstellungen|Entdeckung|Bewertung|Abzweig|Unterrezept|Stichwort|Zutaten|Rezepte|Dupliz|Vorlage|Zeitplan|Zeitphase|Zeitslot|Beliebige|Schätzung|Nährwert|Synchronisiere|Allgemein|Webseite|Fehlend|Neueste|Nicht mehr)\b/i.test(
    text,
  );
};

/**
 * @param {string} target
 */
const isAllowedSharedTarget = (target) => {
  const normalized = normalizeText(target);
  if (SHARED_CROSS_LOCALE_TARGETS.has(normalized)) return true;
  if (UNCHANGED_SOURCE_STRINGS.has(normalized)) return true;
  return false;
};

/**
 * @param {Map<string, import('./xlf.mjs').TransUnit>} sourceUnits
 * @param {Map<string, import('./xlf.mjs').TransUnit>} referenceUnits
 * @param {string} localeCode
 * @param {string} referenceLocale
 * @param {CrossLocaleCode} code
 */
const findCrossLocaleMatches = (
  sourceUnits,
  localeUnits,
  referenceUnits,
  localeCode,
  referenceLocale,
  code,
) => {
  /** @type {Array<{ unitId: string, source: string, target: string, referenceTarget: string, referenceLocale: string, code: CrossLocaleCode }>} */
  const matches = [];

  for (const [id, sourceUnit] of sourceUnits) {
    const localeUnit = localeUnits.get(id);
    const referenceUnit = referenceUnits.get(id);
    if (!localeUnit?.target || !referenceUnit?.target) continue;

    const englishSource = sourceUnit.source;
    const localeTarget = localeUnit.target;
    const referenceTarget = referenceUnit.target;

    if (localeTarget !== referenceTarget) continue;
    if (localeTarget === englishSource) continue;
    if (referenceTarget === englishSource) continue;
    if (isAllowedSharedTarget(localeTarget)) continue;
    if (!hasGermanLanguageMarkers(localeTarget)) continue;

    matches.push({
      unitId: id,
      source: englishSource,
      target: localeTarget,
      referenceTarget,
      referenceLocale,
      code,
    });
  }

  return matches;
};

/**
 * @param {string} [localeFilter]
 */
export const auditCrossLocaleLeaks = (localeFilter) => {
  if (!fs.existsSync(sourceFile)) {
    throw new Error(`Source catalog missing: ${sourceFile}. Run bun run extract-i18n`);
  }

  const sourceUnits = parseTransUnits(fs.readFileSync(sourceFile, 'utf8'));
  const dePath = path.join(localeDir, 'messages.de.xlf');
  const localesToCheck = localeFilter
    ? TARGET_LOCALES.filter((l) => l.code === localeFilter)
    : TARGET_LOCALES;

  /** @type {Array<ReturnType<typeof findCrossLocaleMatches>[number] & { locale: string }>} */
  const issues = [];

  // German reference catalog is optional.
  if (!fs.existsSync(dePath)) {
    return {
      issues,
      byLocale: Object.fromEntries(
        localesToCheck.filter((l) => l.code !== 'de').map(({ code }) => [code, 0]),
      ),
    };
  }

  const deUnits = parseTransUnits(fs.readFileSync(dePath, 'utf8'));

  for (const { code, file } of localesToCheck) {
    if (code === 'de') continue;

    const localePath = path.join(localeDir, file);
    if (!fs.existsSync(localePath)) continue;

    const localeUnits = parseTransUnits(fs.readFileSync(localePath, 'utf8'));
    const deMatches = findCrossLocaleMatches(
      sourceUnits,
      localeUnits,
      deUnits,
      code,
      'de',
      'unit.cross_locale_de',
    );

    for (const match of deMatches) {
      issues.push({ locale: code, ...match });
    }
  }

  return {
    issues,
    byLocale: Object.fromEntries(
      localesToCheck
        .filter((l) => l.code !== 'de')
        .map(({ code }) => [code, issues.filter((i) => i.locale === code).length]),
    ),
  };
};
