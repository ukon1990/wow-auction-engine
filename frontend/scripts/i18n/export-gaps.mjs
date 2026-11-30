#!/usr/bin/env node
/**
 * Export untranslated / fixable XLF trans-units for agent batch translation.
 *
 * Usage:
 *   node scripts/i18n/export-gaps.mjs --locale es --format json
 *   node scripts/i18n/export-gaps.mjs --locale es --codes untranslated,missing_target
 */
import fs from 'node:fs';
import path from 'node:path';
import { isUntranslated } from './allowlist.mjs';
import { auditCrossLocaleLeaks } from './cross-locale.mjs';
import { TARGET_LOCALES, localeDir, sourceFile, targetLocaleCodes } from './config.mjs';
import { formatLocation, parseTransUnits } from './xlf.mjs';

const args = process.argv.slice(2);

const hasFlag = (flag) => args.includes(flag);
const readOption = (flag) => {
  const index = args.indexOf(flag);
  return index >= 0 ? args[index + 1] : undefined;
};

if (hasFlag('--help')) {
  console.log(`Usage: node scripts/i18n/export-gaps.mjs [options]

Options:
  --locale <code>     Target locale (required), e.g. es, pt-BR
  --format <fmt>      Output format: json (default) | ndjson
  --codes <list>      Gap codes to export (comma-separated):
                      untranslated, missing_target, stale_source, missing,
                      cross_locale_de, all
                      Default: untranslated,missing_target
  --out <file>        Write to file instead of stdout
  --help              Show this help

Examples:
  bun run i18n:export-gaps -- --locale es
  bun run i18n:export-gaps -- --locale es --codes all --out /tmp/es-gaps.json
`);
  process.exit(0);
}

const locale = readOption('--locale');
const format = readOption('--format') ?? 'json';
const outFile = readOption('--out');
const codesOption = readOption('--codes') ?? 'untranslated,missing_target';

if (!locale) {
  console.error('Missing required --locale <code>');
  process.exit(2);
}

if (!targetLocaleCodes().includes(locale)) {
  console.error(`Unknown locale "${locale}". Expected one of: ${targetLocaleCodes().join(', ')}`);
  process.exit(2);
}

const requestedCodes = new Set(
  codesOption === 'all'
    ? ['untranslated', 'missing_target', 'stale_source', 'missing', 'cross_locale_de']
    : codesOption
        .split(',')
        .map((c) => c.trim())
        .filter(Boolean),
);

const localeEntry = TARGET_LOCALES.find((l) => l.code === locale);
if (!localeEntry) {
  console.error(`Locale config missing for "${locale}"`);
  process.exit(2);
}

if (!fs.existsSync(sourceFile)) {
  console.error(`Source catalog missing: ${sourceFile}. Run bun run extract-i18n`);
  process.exit(2);
}

const localePath = path.join(localeDir, localeEntry.file);
if (!fs.existsSync(localePath)) {
  console.error(
    `Locale file missing: src/locale/${localeEntry.file}. Run bun run i18n:scaffold-locales`,
  );
  process.exit(2);
}

const sourceUnits = parseTransUnits(fs.readFileSync(sourceFile, 'utf8'));
const localeUnits = parseTransUnits(fs.readFileSync(localePath, 'utf8'));

/** @type {Array<{ unitId: string, source: string, target?: string | null, code: string, location?: string }>} */
const gaps = [];

for (const [id, sourceUnit] of sourceUnits) {
  const localeUnit = localeUnits.get(id);

  if (!localeUnit) {
    if (requestedCodes.has('missing')) {
      gaps.push({
        unitId: id,
        source: sourceUnit.source,
        target: null,
        code: 'unit.missing',
        location: formatLocation(sourceUnit),
      });
    }
    continue;
  }

  if (localeUnit.target == null && requestedCodes.has('missing_target')) {
    gaps.push({
      unitId: id,
      source: sourceUnit.source,
      target: null,
      code: 'unit.missing_target',
      location: formatLocation(sourceUnit),
    });
    continue;
  }

  if (localeUnit.source !== sourceUnit.source && requestedCodes.has('stale_source')) {
    gaps.push({
      unitId: id,
      source: sourceUnit.source,
      target: localeUnit.target,
      code: 'unit.stale_source',
      location: formatLocation(sourceUnit),
    });
    continue;
  }

  if (
    requestedCodes.has('untranslated') &&
    localeUnit.target != null &&
    isUntranslated(sourceUnit.source, localeUnit.target)
  ) {
    gaps.push({
      unitId: id,
      source: sourceUnit.source,
      target: localeUnit.target,
      code: 'unit.untranslated',
      location: formatLocation(sourceUnit),
    });
  }
}

if (requestedCodes.has('cross_locale_de') && locale !== 'de') {
  const { issues: leaks } = auditCrossLocaleLeaks(locale);
  for (const leak of leaks) {
    gaps.push({
      unitId: leak.unitId,
      source: leak.source,
      target: leak.target,
      code: leak.code,
      location: formatLocation(sourceUnits.get(leak.unitId) ?? { contexts: [] }),
      referenceLocale: leak.referenceLocale,
      referenceTarget: leak.referenceTarget,
    });
  }
}

const payload = {
  locale,
  file: `src/locale/${localeEntry.file}`,
  exportedAt: new Date().toISOString(),
  codes: [...requestedCodes],
  count: gaps.length,
  gaps: gaps.map(({ unitId, source, target, code, location }) => ({
    unitId,
    source,
    ...(target != null ? { target } : {}),
    code,
    ...(location ? { location } : {}),
  })),
};

let output;
if (format === 'ndjson') {
  output = gaps
    .map(({ unitId, source, target }) =>
      JSON.stringify({
        unitId,
        source,
        ...(target != null ? { target } : {}),
      }),
    )
    .join('\n');
} else if (format === 'json') {
  output = JSON.stringify(payload, null, 2);
} else {
  console.error(`Unknown format "${format}". Use json or ndjson.`);
  process.exit(2);
}

if (outFile) {
  fs.writeFileSync(outFile, `${output}\n`, 'utf8');
  if (format === 'json') {
    console.error(`Wrote ${gaps.length} gaps to ${outFile}`);
  }
} else {
  console.log(output);
}
