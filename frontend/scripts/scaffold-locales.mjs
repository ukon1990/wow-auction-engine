#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import { localeDir, sourceFile, TARGET_LOCALES } from './i18n/config.mjs';
import { mergeLocaleFromSource } from './i18n/xlf.mjs';

if (!fs.existsSync(sourceFile)) {
  console.error(`Source XLF not found: ${sourceFile}. Run "bun run extract-i18n" first.`);
  process.exit(1);
}

const sourceContent = fs.readFileSync(sourceFile, 'utf8');

for (const { code, file } of TARGET_LOCALES) {
  const destPath = path.join(localeDir, file);
  const existing = fs.existsSync(destPath) ? fs.readFileSync(destPath, 'utf8') : null;
  const merged = mergeLocaleFromSource(sourceContent, existing, code);
  fs.writeFileSync(destPath, merged, 'utf8');
  console.log(`Merged ${destPath}`);
}

console.log('Locale scaffolding complete (existing translations preserved).');
