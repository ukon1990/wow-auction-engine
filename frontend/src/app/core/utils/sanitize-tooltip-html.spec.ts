import { describe, expect, it } from 'vitest';

import { sanitizeTooltipHtml } from './sanitize-tooltip-html';

describe('sanitizeTooltipHtml', () => {
  it('removes images with event handlers and scripts', () => {
    const html = sanitizeTooltipHtml(
      '<b>Ok</b><img src=x onerror="alert(1)"><script>alert(2)</script><span onclick="x()">t</span>',
    );

    expect(html).toBe('<b>Ok</b><span>t</span>');
  });

  it('keeps the tooltip table markup, classes and plain colours', () => {
    const tooltip =
      '<table><tbody><tr><td><b class="q4">Sword</b><br><!--bo-->Binds when picked up' +
      '<table width="100%"><tbody><tr><td>One-Hand</td><th><span class="q1">Sword</span></th></tr></tbody></table>' +
      '<span style="color: #FFD100">Use:</span></td></tr></tbody></table>';

    expect(sanitizeTooltipHtml(tooltip)).toBe(
      '<table><tbody><tr><td><b class="q4">Sword</b><br>Binds when picked up' +
        '<table width="100%"><tbody><tr><td>One-Hand</td><th><span class="q1">Sword</span></th></tr></tbody></table>' +
        '<span style="color: #FFD100">Use:</span></td></tr></tbody></table>',
    );
  });

  it('drops links targets, other styles and unknown elements but keeps their text', () => {
    const html = sanitizeTooltipHtml(
      '<a href="javascript:alert(1)" class="q2">Set</a><span style="background:url(x)">bg</span><font>f</font>',
    );

    expect(html).toBe('<a class="q2">Set</a><span>bg</span>f');
  });
});
