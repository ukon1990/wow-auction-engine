import { parseSavedVariables } from './saved-variables-parser';

describe('parseSavedVariables', () => {
  it('reads tables, strings, numbers, booleans and nil without evaluating Lua', () => {
    const source = `
      -- a comment
      ExampleDB = {
        ["enabled"] = true,
        count = -3.5e1,
        hex = 0x1F,
        label = "say \\"hi\\"\\n\\65",
        single = 'it\\'s',
        values = { "one", "two", },
        flags = { true , false },
        [42] = { nested = false; gone = nil },
        empty = {},
      }
      OtherDB = nil
    `;

    expect(parseSavedVariables(source)).toEqual({
      ExampleDB: {
        enabled: true,
        count: -35,
        hex: 31,
        label: 'say "hi"\nA',
        single: "it's",
        values: ['one', 'two'],
        flags: [true, false],
        '42': { nested: false, gone: null },
        empty: [],
      },
      OtherDB: null,
    });
  });

  it('reads long comments, escaped line breaks and UTF-8 byte escapes', () => {
    const source =
      'DB = { --[==[ a } "long" ]] comment ]==]\r\n' +
      '  name = "\\195\\164\\226\\130\\172!", lines = "a\\\r\nb", -- tail\r\n}';

    expect(parseSavedVariables(source)).toEqual({ DB: { name: 'ä€!', lines: 'a\nb' } });
  });

  it('keeps tables with gaps or extra keys as objects', () => {
    expect(parseSavedVariables('A = { [1] = "a", [3] = "c" } B = { "a", x = 1 }')).toEqual({
      A: { '1': 'a', '3': 'c' },
      B: { '1': 'a', x: 1 },
    });
  });

  it('skips values by path without converting them', () => {
    const skipped: string[] = [];
    const result = parseSavedVariables(
      'DB = { keep = 1, settings = { deep = { "}", 2 } }, after = "ok" } Other = { 1 }',
      (path) => {
        skipped.push(path.join('.'));
        return path.join('.') === 'DB.settings' || path[0] === 'Other';
      },
    );

    expect(result).toEqual({ DB: { keep: 1, after: 'ok' } });
    expect(skipped).not.toContain('DB.settings.deep');
  });

  it('never writes to the object prototype', () => {
    const result = parseSavedVariables('DB = { ["__proto__"] = { polluted = true } }');

    expect(Object.prototype).not.toHaveProperty('polluted');
    expect(Object.keys(result['DB'] as object)).toEqual(['__proto__']);
  });

  it.each([
    ['DB = { 1, 2', /expected "," or "}"/],
    ['DB = "open', /unterminated string/],
    ['DB = function() end', /unsupported value/],
    ['= 1', /expected a variable name/],
    [`DB = ${'{'.repeat(70)}${'}'.repeat(70)}`, /nested too deep/],
  ])('reports malformed input %#', (source, message) => {
    expect(() => parseSavedVariables(source)).toThrowError(message);
  });
});
