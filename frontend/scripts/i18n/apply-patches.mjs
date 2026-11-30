#!/usr/bin/env node
/**
 * Apply agent-produced translation targets back into a locale XLF catalog.
 *
 * Usage:
 *   node scripts/i18n/apply-patches.mjs --locale es --file patches.json
 *
 * Patch file formats:
 *   - Array: [{ "unitId": "...", "target": "..." }, ...]
 *   - Object: { "gaps": [...] } or { "patches": [...] } from export-gaps output
 */
import fs from 'node:fs';
import path from 'node:path';
import { TARGET_LOCALES, localeDir, targetLocaleCodes } from './config.mjs';
import { applyTargetPatches } from './xlf.mjs';

const args = process.argv.slice(2);

const hasFlag = (flag) => args.includes(flag);
const readOption = (flag) => {
  const index = args.indexOf(flag);
  return index >= 0 ? args[index + 1] : undefined;
};

if (hasFlag('--help')) {
  console.log(`Usage: node scripts/i18n/apply-patches.mjs [options]

Options:
  --locale <code>     Target locale (required)
  --file <path>       JSON patch file (required)
  --dry-run           Report changes without writing the XLF file
  --help              Show this help

Examples:
  bun run i18n:apply-patches -- --locale es --file /tmp/es-patches.json
  bun run i18n:apply-patches -- --locale es --file patches.json --dry-run
`);
  process.exit(0);
}

const locale = readOption('--locale');
const patchFile = readOption('--file');
const dryRun = hasFlag('--dry-run');

if (!locale || !patchFile) {
  console.error('Required: --locale <code> and --file <path>');
  process.exit(2);
}

if (!targetLocaleCodes().includes(locale)) {
  console.error(`Unknown locale "${locale}". Expected one of: ${targetLocaleCodes().join(', ')}`);
  process.exit(2);
}

const localeEntry = TARGET_LOCALES.find((l) => l.code === locale);
if (!localeEntry) {
  console.error(`Locale config missing for "${locale}"`);
  process.exit(2);
}

const localePath = path.join(localeDir, localeEntry.file);
if (!fs.existsSync(localePath)) {
  console.error(
    `Locale file missing: src/locale/${localeEntry.file}. Run bun run i18n:scaffold-locales`,
  );
  process.exit(2);
}

if (!fs.existsSync(patchFile)) {
  console.error(`Patch file not found: ${patchFile}`);
  process.exit(2);
}

/** @param {unknown} raw */
const normalizePatches = (raw) => {
  if (Array.isArray(raw)) return raw;
  if (raw && typeof raw === 'object') {
    const obj = /** @type {Record<string, unknown>} */ (raw);
    if (Array.isArray(obj.gaps)) return obj.gaps;
    if (Array.isArray(obj.patches)) return obj.patches;
  }
  throw new Error('Patch file must be a JSON array or an object with gaps[] / patches[]');
};

let parsed;
try {
  parsed = JSON.parse(fs.readFileSync(patchFile, 'utf8'));
} catch (error) {
  console.error(`Invalid JSON in ${patchFile}: ${error.message}`);
  process.exit(2);
}

let entries;
try {
  entries = normalizePatches(parsed);
} catch (error) {
  console.error(error.message);
  process.exit(2);
}

/** @type {Record<string, string>} */
const patches = {};
let invalid = 0;

for (const entry of entries) {
  if (!entry || typeof entry !== 'object') {
    invalid += 1;
    continue;
  }
  const { unitId, target } = /** @type {{ unitId?: string, target?: string }} */ (entry);
  if (!unitId || typeof target !== 'string' || target.trim() === '') {
    invalid += 1;
    continue;
  }
  patches[unitId] = target;
}

if (Object.keys(patches).length === 0) {
  console.error('No valid patches with unitId + non-empty target found.');
  process.exit(2);
}

const localeContent = fs.readFileSync(localePath, 'utf8');
const { content, applied, skipped } = applyTargetPatches(localeContent, patches);

const result = {
  locale,
  file: `src/locale/${localeEntry.file}`,
  dryRun,
  requested: Object.keys(patches).length,
  applied: applied.length,
  skipped: skipped.length,
  invalid,
  appliedUnitIds: applied,
  skippedUnitIds: skipped,
};

if (dryRun) {
  console.log(JSON.stringify(result, null, 2));
  process.exit(0);
}

fs.writeFileSync(localePath, content, 'utf8');
console.log(JSON.stringify(result, null, 2));
