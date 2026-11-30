#!/usr/bin/env node
/**
 * Validate Angular XLF translation catalogs.
 *
 * Usage:
 *   node scripts/i18n/check.mjs [options]
 *
 * Options:
 *   --json            Machine-readable report (for agents/CI)
 *   --locale <code>   Limit checks to one target locale
 *   --summary         One-line summary per locale
 *   --fail-on <mode>  When to exit non-zero: errors | untranslated | all (default: errors)
 *   --help            Show help
 */
import fs from 'node:fs';
import path from 'node:path';
import { isUntranslated, normalizeText } from './allowlist.mjs';
import {
  SOURCE_LOCALE,
  TARGET_LOCALES,
  localeDir,
  readAngularLocaleCodes,
  sourceFile,
  targetLocaleCodes,
} from './config.mjs';
import { auditCrossLocaleLeaks } from './cross-locale.mjs';
import { formatLocation, parseTransUnits, previewText } from './xlf.mjs';

const args = process.argv.slice(2);

const hasFlag = (flag) => args.includes(flag);
const readOption = (flag) => {
  const index = args.indexOf(flag);
  return index >= 0 ? args[index + 1] : undefined;
};

if (hasFlag('--help')) {
  console.log(`Usage: node scripts/i18n/check.mjs [options]

Options:
  --json              Output JSON report
  --locale <code>     Check a single target locale (e.g. es, pt-BR)
  --summary           Compact human-readable summary
  --fail-on <mode>    Exit 1 when issues at level: errors | untranslated | all
                      Default: errors (structural problems only)
  --help              Show this help

Examples:
  bun run i18n:check
  bun run i18n:check -- --json
  bun run i18n:check -- --locale es --fail-on all
`);
  process.exit(0);
}

const outputJson = hasFlag('--json');
const outputSummary = hasFlag('--summary');
const failOn = readOption('--fail-on') ?? 'errors';
const localeFilter = readOption('--locale');

if (localeFilter && !targetLocaleCodes().includes(localeFilter)) {
  console.error(
    `Unknown locale "${localeFilter}". Expected one of: ${targetLocaleCodes().join(', ')}`,
  );
  process.exit(2);
}

/** @typedef {'error' | 'warning'} IssueSeverity */
/** @typedef {object} Issue
 * @property {IssueSeverity} severity
 * @property {string} code
 * @property {string} locale
 * @property {string} message
 * @property {string} [unitId]
 * @property {string} [location]
 * @property {string} [sourcePreview]
 */

/** @type {Issue[]} */
const issues = [];

const addIssue = (issue) => {
  issues.push(issue);
};

const readFileIfExists = (filePath) => {
  if (!fs.existsSync(filePath)) return null;
  return fs.readFileSync(filePath, 'utf8');
};

const checkRegistry = () => {
  const configured = targetLocaleCodes().sort();
  const angularLocales = readAngularLocaleCodes();

  const missingInAngular = configured.filter((code) => !angularLocales.includes(code));
  const extraInAngular = angularLocales.filter((code) => !configured.includes(code));

  for (const code of missingInAngular) {
    addIssue({
      severity: 'error',
      code: 'registry.missing_in_angular',
      locale: code,
      message: `Locale "${code}" is in scripts/i18n/config.mjs but missing from angular.json`,
    });
  }

  for (const code of extraInAngular) {
    addIssue({
      severity: 'error',
      code: 'registry.extra_in_angular',
      locale: code,
      message: `Locale "${code}" is in angular.json but missing from scripts/i18n/config.mjs`,
    });
  }

  for (const { code, file } of TARGET_LOCALES) {
    const filePath = path.join(localeDir, file);
    if (!fs.existsSync(filePath)) {
      addIssue({
        severity: 'error',
        code: 'registry.missing_locale_file',
        locale: code,
        message: `Expected locale file missing: src/locale/${file}`,
      });
    }
  }

  return {
    configured,
    angularLocales,
    ok: missingInAngular.length === 0 && extraInAngular.length === 0,
  };
};

const checkCrossLocaleLeaks = (localeFilter, sourceUnits) => {
  const { issues: leaks } = auditCrossLocaleLeaks(localeFilter);

  for (const leak of leaks) {
    const sourceUnit = sourceUnits.get(leak.unitId);
    addIssue({
      severity: 'warning',
      code: leak.code,
      locale: leak.locale,
      unitId: leak.unitId,
      location: sourceUnit ? formatLocation(sourceUnit) : undefined,
      sourcePreview: previewText(leak.source),
      message:
        `${leak.locale} copied ${leak.referenceLocale} translation ` +
        `for "${previewText(leak.source)}" → "${previewText(leak.target)}"`,
    });
  }
};

const checkLocale = (localeCode, localeFileName, sourceUnits) => {
  const localePath = path.join(localeDir, localeFileName);
  const localeContent = readFileIfExists(localePath);

  /** @type {import('./check.mjs').LocaleReport} */
  const report = {
    locale: localeCode,
    file: `src/locale/${localeFileName}`,
    totalUnits: sourceUnits.size,
    translated: 0,
    missingTarget: 0,
    untranslated: 0,
    stale: 0,
    missingIds: [],
    extraIds: [],
    ok: true,
  };

  if (!localeContent) {
    addIssue({
      severity: 'error',
      code: 'locale.file_missing',
      locale: localeCode,
      message: `Locale file not found: src/locale/${localeFileName}. Run bun run i18n:scaffold-locales`,
    });
    report.ok = false;
    return report;
  }

  const localeUnits = parseTransUnits(localeContent);

  for (const [id, sourceUnit] of sourceUnits) {
    const localeUnit = localeUnits.get(id);

    if (!localeUnit) {
      report.missingIds.push(id);
      report.ok = false;
      addIssue({
        severity: 'error',
        code: 'unit.missing',
        locale: localeCode,
        unitId: id,
        location: formatLocation(sourceUnit),
        sourcePreview: previewText(sourceUnit.source),
        message: `Missing trans-unit in ${localeCode} for "${previewText(sourceUnit.source)}"`,
      });
      continue;
    }

    if (localeUnit.target == null) {
      report.missingTarget += 1;
      report.ok = false;
      addIssue({
        severity: 'error',
        code: 'unit.missing_target',
        locale: localeCode,
        unitId: id,
        location: formatLocation(sourceUnit),
        sourcePreview: previewText(sourceUnit.source),
        message: `No <target> in ${localeCode} for "${previewText(sourceUnit.source)}"`,
      });
      continue;
    }

    if (localeUnit.source !== sourceUnit.source) {
      report.stale += 1;
      report.ok = false;
      addIssue({
        severity: 'error',
        code: 'unit.stale_source',
        locale: localeCode,
        unitId: id,
        location: formatLocation(sourceUnit),
        sourcePreview: previewText(sourceUnit.source),
        message: `Stale translation in ${localeCode}: source text changed; re-translate "${previewText(sourceUnit.source)}"`,
      });
    }

    if (isUntranslated(sourceUnit.source, localeUnit.target)) {
      report.untranslated += 1;
      addIssue({
        severity: 'warning',
        code: 'unit.untranslated',
        locale: localeCode,
        unitId: id,
        location: formatLocation(sourceUnit),
        sourcePreview: previewText(sourceUnit.source),
        message: `Untranslated in ${localeCode}: "${previewText(sourceUnit.source)}"`,
      });
    } else {
      report.translated += 1;
    }
  }

  for (const [id, localeUnit] of localeUnits) {
    if (!sourceUnits.has(id)) {
      report.extraIds.push(id);
      report.ok = false;
      addIssue({
        severity: 'error',
        code: 'unit.obsolete',
        locale: localeCode,
        unitId: id,
        location: formatLocation(localeUnit),
        sourcePreview: previewText(localeUnit.source),
        message: `Obsolete trans-unit in ${localeCode} (removed from source): "${previewText(localeUnit.source)}"`,
      });
    }
  }

  return report;
};

const run = () => {
  if (!fs.existsSync(sourceFile)) {
    const message = `Source catalog missing: src/locale/messages.xlf. Run bun run extract-i18n`;
    if (outputJson) {
      console.log(JSON.stringify({ ok: false, error: message }, null, 2));
    } else {
      console.error(message);
    }
    process.exit(2);
  }

  const sourceContent = fs.readFileSync(sourceFile, 'utf8');
  const sourceUnits = parseTransUnits(sourceContent);
  const registry = checkRegistry();

  const localesToCheck = localeFilter
    ? TARGET_LOCALES.filter((l) => l.code === localeFilter)
    : TARGET_LOCALES;

  const localeReports = localesToCheck.map(({ code, file }) =>
    checkLocale(code, file, sourceUnits),
  );

  checkCrossLocaleLeaks(localeFilter, sourceUnits);

  const errorCount = issues.filter((i) => i.severity === 'error').length;
  const warningCount = issues.filter((i) => i.severity === 'warning').length;

  const shouldFail =
    (failOn === 'all' && (errorCount > 0 || warningCount > 0)) ||
    (failOn === 'untranslated' && (errorCount > 0 || warningCount > 0)) ||
    (failOn === 'errors' && errorCount > 0);

  const result = {
    ok: !shouldFail,
    sourceLocale: SOURCE_LOCALE,
    sourceUnits: sourceUnits.size,
    registry,
    summary: {
      errors: errorCount,
      warnings: warningCount,
      localesChecked: localeReports.length,
    },
    locales: Object.fromEntries(localeReports.map((r) => [r.locale, r])),
    issues,
  };

  if (outputJson) {
    console.log(JSON.stringify(result, null, 2));
  } else if (outputSummary) {
    console.log(`Source: ${sourceUnits.size} trans-units in messages.xlf`);
    for (const report of localeReports) {
      const pct = report.totalUnits ? Math.round((report.translated / report.totalUnits) * 100) : 0;
      console.log(
        `${report.locale}: ${report.translated}/${report.totalUnits} translated (${pct}%), ` +
          `${report.untranslated} untranslated, ${report.stale} stale, ` +
          `${report.missingTarget} missing targets`,
      );
    }
    console.log(`Errors: ${errorCount}, warnings: ${warningCount}`);
  } else {
    console.log(
      `i18n check — ${sourceUnits.size} source strings, ${localeReports.length} locales\n`,
    );

    if (!registry.ok) {
      console.log('Registry problems:');
      for (const issue of issues.filter((i) => i.code.startsWith('registry.'))) {
        console.log(`  [error] ${issue.message}`);
      }
      console.log('');
    }

    for (const report of localeReports) {
      const localeIssues = issues.filter((i) => i.locale === report.locale);
      const errors = localeIssues.filter((i) => i.severity === 'error');
      const warnings = localeIssues.filter((i) => i.severity === 'warning');

      console.log(
        `${report.locale}: ${report.translated} translated, ${report.untranslated} untranslated, ` +
          `${report.stale} stale, ${report.missingTarget} missing targets, ` +
          `${report.missingIds.length} missing ids, ${report.extraIds.length} obsolete`,
      );

      const showDetails = localeFilter != null || errors.length > 0;
      if (showDetails && errors.length > 0) {
        console.log('  Errors:');
        for (const issue of errors.slice(0, 25)) {
          const loc = issue.location ? ` @ ${issue.location}` : '';
          console.log(`    - ${issue.message}${loc}`);
        }
        if (errors.length > 25) {
          console.log(`    ... and ${errors.length - 25} more`);
        }
      }

      if (localeFilter && warnings.length > 0) {
        console.log('  Untranslated:');
        for (const issue of warnings.slice(0, 25)) {
          const loc = issue.location ? ` @ ${issue.location}` : '';
          console.log(`    - ${issue.message}${loc}`);
        }
        if (warnings.length > 25) {
          console.log(`    ... and ${warnings.length - 25} more`);
        }
      }
    }

    console.log(`\nTotal: ${errorCount} errors, ${warningCount} warnings`);
    if (warningCount > 0 && failOn === 'errors') {
      console.log(
        'Tip: use --fail-on untranslated (or all) to treat untranslated strings as failures.',
      );
    }
    console.log('Run with --json for agent-friendly output.');
  }

  // exitCode (not process.exit) so piped --json output is fully flushed.
  process.exitCode = shouldFail ? 1 : 0;
};

run();
