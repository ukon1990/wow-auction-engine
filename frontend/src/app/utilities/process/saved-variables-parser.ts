import { LuaAssignments, LuaValue } from './lua-assignment-processor';

/** Path of table keys from the global name down, e.g. `['TradewrightAuctionDB', 'auction', 'snapshot']`. */
export type SavedVariablesPath = readonly string[];

const MAX_DEPTH = 64;
const NUMBER = /-?(?:0[xX][0-9a-fA-F]+|(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)/y;
const NAME = /[A-Za-z_][A-Za-z0-9_]*/y;
const KEYWORDS = new Set(['true', 'false', 'nil']);
const LONG_BRACKET = /\[(=*)\[/y;
const BYTE_ESCAPES = /(?:\\\d{1,3})+/y;
const UTF8 = new TextDecoder();
const ESCAPES: Record<string, string> = {
  n: '\n',
  t: '\t',
  r: '\r',
  a: '\x07',
  b: '\b',
  f: '\f',
  v: '\v',
  '\\': '\\',
  '"': '"',
  "'": "'",
  '\n': '\n',
  '\r': '\n',
};

/**
 * Reads WoW SavedVariables (`Name = { ... }` assignments of tables, strings, numbers, booleans and nil) without
 * building a syntax tree, so 60 MB files fit in a browser worker. Never evaluates Lua. `skip(path)` drops a value
 * and everything under it without converting it; tables whose keys are exactly 1..n become arrays.
 */
export function parseSavedVariables(
  source: string,
  skip: (path: SavedVariablesPath) => boolean = () => false,
): LuaAssignments {
  let at = 0;
  const result: Record<string, LuaValue> = Object.create(null) as Record<string, LuaValue>;

  const fail = (message: string): never => {
    throw new Error(`Malformed SavedVariables at character ${at}: ${message}`);
  };
  const space = (): void => {
    for (;;) {
      const code = source.charCodeAt(at);
      if (code === 32 || code === 9 || code === 10 || code === 13) at++;
      else if (code === 45 && source.charCodeAt(at + 1) === 45) comment();
      else return;
    }
  };
  /** A `--` line comment or a `--[[ ... ]]` / `--[==[ ... ]==]` long comment. */
  const comment = (): void => {
    LONG_BRACKET.lastIndex = at + 2;
    const open = LONG_BRACKET.exec(source);
    const close = open ? `]${open[1]}]` : '\n';
    const end = source.indexOf(close, at + 2);
    if (end < 0 && open) fail('unterminated comment');
    at = end < 0 ? source.length : end + close.length;
  };
  const expect = (char: string): void => {
    space();
    if (source[at] !== char) fail(`expected "${char}"`);
    at++;
  };
  const match = (pattern: RegExp): string | null => {
    pattern.lastIndex = at;
    const found = pattern.exec(source);
    if (!found) return null;
    at = pattern.lastIndex;
    return found[0];
  };

  const string = (): string => {
    const quote = source[at++];
    let text = '';
    for (;;) {
      let end = at;
      while (end < source.length && source[end] !== quote && source[end] !== '\\') end++;
      text += source.slice(at, end);
      if (end >= source.length) fail('unterminated string');
      at = end + 1;
      if (source[end] === quote) return text;
      BYTE_ESCAPES.lastIndex = end;
      const bytes = BYTE_ESCAPES.exec(source);
      if (bytes) {
        // `\ddd` escapes are bytes; WoW writes UTF-8 text as runs of them.
        text += UTF8.decode(new Uint8Array(bytes[0].split('\\').slice(1).map(Number)));
        at = BYTE_ESCAPES.lastIndex;
      } else if (source.startsWith('\r\n', at)) {
        text += '\n';
        at += 2;
      } else {
        text += ESCAPES[source[at]!] ?? fail('unknown escape');
        at++;
      }
    }
  };

  const skipValue = (): void => {
    space();
    if (source[at] !== '{') return void value([], 0);
    let depth = 0;
    do {
      const char = source[at];
      if (char === '"' || char === "'") string();
      else if (char === '-' && source[at + 1] === '-') space();
      else {
        if (char === '{') depth++;
        else if (char === '}') depth--;
        at++;
      }
      if (at >= source.length && depth > 0) fail('unterminated table');
    } while (depth > 0);
  };

  /** The key of the next table field; a positional field gets `position` and is left unread. */
  const fieldKey = (path: string[], depth: number, position: number): string => {
    if (source[at] === '[') {
      at++;
      const key = value(path, depth);
      if (typeof key !== 'string' && typeof key !== 'number') {
        fail('table key must be a string or number');
      }
      expect(']');
      expect('=');
      return String(key);
    }
    const start = at;
    const name = match(NAME);
    space();
    if (name !== null && !KEYWORDS.has(name) && source[at] === '=') {
      at++;
      return name;
    }
    at = start;
    return String(position);
  };

  const fieldSeparator = (): void => {
    space();
    if (source[at] === ',' || source[at] === ';') at++;
    else if (source[at] !== '}') fail('expected "," or "}"');
  };

  const table = (path: string[], depth: number): LuaValue => {
    if (depth > MAX_DEPTH) fail('tables nested too deep');
    at++;
    const entries: Record<string, LuaValue> = Object.create(null) as Record<string, LuaValue>;
    let next = 1;
    let sequential = true;
    let count = 0;
    for (space(); source[at] !== '}'; space()) {
      const key = fieldKey(path, depth, next);
      if (key === String(next)) next++;
      else sequential = false;
      path.push(key);
      if (skip(path)) skipValue();
      else {
        entries[key] = value(path, depth);
        count++;
      }
      path.pop();
      fieldSeparator();
    }
    at++;
    return sequential && count === next - 1 ? Object.values(entries) : entries;
  };

  function value(path: string[], depth: number): LuaValue {
    space();
    const char = source[at];
    if (char === '{') return table(path, depth + 1);
    if (char === '"' || char === "'") return string();
    const number = match(NUMBER);
    if (number !== null) return Number(number);
    const name = match(NAME);
    if (name === 'true') return true;
    if (name === 'false') return false;
    if (name === 'nil') return null;
    return fail('unsupported value');
  }

  for (space(); at < source.length; space()) {
    const name = match(NAME) ?? fail('expected a variable name');
    expect('=');
    const path = [name];
    if (skip(path)) skipValue();
    else result[name] = value(path, 0);
  }
  return result;
}
