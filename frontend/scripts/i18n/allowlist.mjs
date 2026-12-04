/**
 * Source strings that are intentionally identical across locales
 * (brand names, acronyms, loanwords, etc.).
 */
export const UNCHANGED_SOURCE_STRINGS = new Set([
  'Tradewright',
  'Admin',
  'Email',
  'ID',
  'SQL',
  'TSM',
  'Forever',
  'Blackwater',
  'PvP',
  'RP',
  'Forever · <x id="ruleset" equiv-text="ruleset"/> · <x id="faction" equiv-text="faction"/>',
  'MoP Classic',
  'MoP Classic · <x id="name" equiv-text="name"/>',
  'Privacy',
  'Beta',
  '<x id="action" equiv-text="this.verb(row)"/>: <x id="value" equiv-text="formatCopperCurrency(row.destroyValue)"/>',
]);

/**
 * Normalize source text for comparisons (trim outer whitespace).
 * @param {string} text
 */
export const normalizeText = (text) => text.trim();

/**
 * @param {string} source
 * @param {string | undefined | null} target
 */
export const isUntranslated = (source, target) => {
  if (target == null || target === '') return true;
  const normalizedSource = normalizeText(source);
  if (UNCHANGED_SOURCE_STRINGS.has(normalizedSource)) return false;
  return normalizeText(target) === normalizedSource;
};
