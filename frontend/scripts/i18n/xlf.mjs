/**
 * Lightweight XLIFF 1.2 helpers for Angular message catalogs.
 * Uses regex parsing because trans-unit structure is consistent in this repo.
 */

const TRANS_UNIT_RE = /<trans-unit\b([^>]*)>([\s\S]*?)<\/trans-unit>/g;
const SOURCE_RE = /<source>([\s\S]*?)<\/source>/;
const TARGET_RE = /<target>([\s\S]*?)<\/target>/;
const ID_RE = /\bid="([^"]+)"/;
const SOURCE_FILE_RE = /<context context-type="sourcefile">([^<]+)<\/context>/;
const LINE_NUMBER_RE = /<context context-type="linenumber">([^<]+)<\/context>/;

/**
 * @typedef {object} TransUnit
 * @property {string} id
 * @property {string} source
 * @property {string | null} target
 * @property {string | null} sourceFile
 * @property {string | null} lineNumber
 * @property {string} raw
 */

/**
 * @param {string} content
 * @returns {Map<string, TransUnit>}
 */
export const parseTransUnits = (content) => {
  /** @type {Map<string, TransUnit>} */
  const units = new Map();

  for (const match of content.matchAll(TRANS_UNIT_RE)) {
    const attrs = match[1];
    const body = match[2];
    const raw = match[0];
    const id = attrs.match(ID_RE)?.[1];
    if (!id) continue;

    const source = body.match(SOURCE_RE)?.[1] ?? '';
    const targetMatch = body.match(TARGET_RE);
    const target = targetMatch ? targetMatch[1] : null;

    units.set(id, {
      id,
      source,
      target,
      sourceFile: body.match(SOURCE_FILE_RE)?.[1] ?? null,
      lineNumber: body.match(LINE_NUMBER_RE)?.[1] ?? null,
      raw,
    });
  }

  return units;
};

/**
 * @param {string} content
 * @param {string} localeCode
 */
export const setTargetLanguage = (content, localeCode) => {
  if (content.includes('target-language=')) {
    return content.replace(/target-language="[^"]*"/g, `target-language="${localeCode}"`);
  }
  return content.replace(/<file\s+([^>]*?)>/, `<file $1 target-language="${localeCode}">`);
};

/**
 * Merge source catalog structure with existing locale targets.
 * Preserves targets when the source text is unchanged; drops obsolete units.
 *
 * @param {string} sourceContent
 * @param {string | null} localeContent
 * @param {string} localeCode
 */
export const mergeLocaleFromSource = (sourceContent, localeContent, localeCode) => {
  const sourceUnits = [...parseTransUnits(sourceContent).values()];
  const localeUnits = localeContent ? parseTransUnits(localeContent) : new Map();

  const mergedUnits = sourceUnits.map((sourceUnit) => {
    const existing = localeUnits.get(sourceUnit.id);
    let target = null;

    if (existing?.target != null && existing.source === sourceUnit.source) {
      target = existing.target;
    }

    return renderTransUnit(sourceUnit, target);
  });

  const header = sourceContent.slice(0, sourceContent.indexOf('<body>'));
  const withLocale = setTargetLanguage(header, localeCode);
  return `${withLocale}    <body>\n${mergedUnits.join('\n')}\n    </body>\n  </file>\n</xliff>\n`;
};

/**
 * @param {TransUnit} unit
 * @param {string | null} target
 */
const renderTransUnit = (unit, target) => {
  const sourceBlock = `<source>${unit.source}</source>`;
  const targetBlock = target == null ? '' : `<target>${target}</target>`;

  const bodyWithoutSourceTarget = unit.raw
    .replace(/<trans-unit\b[^>]*>/, '')
    .replace(/<\/trans-unit>/, '')
    .replace(SOURCE_RE, '')
    .replace(TARGET_RE, '');

  const openTag = unit.raw.match(/<trans-unit\b[^>]*>/)?.[0] ?? `<trans-unit id="${unit.id}">`;
  return `      ${openTag}${sourceBlock}${targetBlock}${bodyWithoutSourceTarget}</trans-unit>`;
};

/**
 * @param {TransUnit} unit
 */
export const formatLocation = (unit) => {
  if (!unit.sourceFile) return unit.id;
  const line = unit.lineNumber ? `:${unit.lineNumber}` : '';
  return `${unit.sourceFile}${line}`;
};

/**
 * @param {string} source
 */
export const previewText = (source) => {
  const singleLine = source.replace(/\s+/g, ' ').trim();
  return singleLine.length > 72 ? `${singleLine.slice(0, 69)}...` : singleLine;
};

/**
 * @param {TransUnit} unit
 * @param {string} target
 */
export const renderTransUnitWithTarget = (unit, target) => {
  const sourceBlock = `<source>${unit.source}</source>`;
  const targetBlock = `<target>${target}</target>`;

  const bodyWithoutSourceTarget = unit.raw
    .replace(/<trans-unit\b[^>]*>/, '')
    .replace(/<\/trans-unit>/, '')
    .replace(SOURCE_RE, '')
    .replace(TARGET_RE, '');

  const openTag = unit.raw.match(/<trans-unit\b[^>]*>/)?.[0] ?? `<trans-unit id="${unit.id}">`;
  return `      ${openTag}${sourceBlock}${targetBlock}${bodyWithoutSourceTarget}</trans-unit>`;
};

/**
 * Apply translation targets to an XLF catalog by trans-unit id.
 *
 * @param {string} content
 * @param {Map<string, string> | Record<string, string>} patches
 * @returns {{ content: string, applied: string[], skipped: string[] }}
 */
export const applyTargetPatches = (content, patches) => {
  const patchMap = patches instanceof Map ? patches : new Map(Object.entries(patches));
  let result = content;
  const applied = [];
  const skipped = [];

  for (const [unitId, target] of patchMap) {
    if (typeof target !== 'string' || target.trim() === '') {
      skipped.push(unitId);
      continue;
    }

    const units = parseTransUnits(result);
    const unit = units.get(unitId);
    if (!unit) {
      skipped.push(unitId);
      continue;
    }

    const newRaw = renderTransUnitWithTarget(unit, target);
    result = result.replace(unit.raw, newRaw);
    applied.push(unitId);
  }

  return { content: result, applied, skipped };
};
