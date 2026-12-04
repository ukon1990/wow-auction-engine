/** Elements a Wowhead tooltip uses; others are unwrapped (their text stays). */
const ALLOWED_TAGS = new Set([
  'a',
  'b',
  'br',
  'div',
  'em',
  'i',
  'li',
  'p',
  'small',
  'span',
  'strong',
  'table',
  'tbody',
  'td',
  'th',
  'tr',
  'u',
  'ul',
]);
/** Elements dropped with everything inside them. */
const DROPPED_TAGS = new Set([
  'script',
  'style',
  'iframe',
  'object',
  'embed',
  'template',
  'noscript',
  'svg',
  'math',
  'link',
  'meta',
  'base',
  'form',
  'input',
  'button',
  'textarea',
  'select',
]);
const ALLOWED_ATTRIBUTES = new Set(['class', 'width', 'colspan', 'rowspan']);
/** Only plain text colours, e.g. `color: #ffd100`. */
const SAFE_STYLE = /^\s*color\s*:\s*(#[0-9a-f]{3,8}|[a-z]+)\s*;?\s*$/i;

/**
 * Wowhead's tooltip HTML reduced to inert text markup: an allow-list of elements, `class` and table attributes, plain
 * colours. Scripts, event handlers, links, images and everything else are removed. Empty on the server.
 */
export function sanitizeTooltipHtml(html: string): string {
  if (typeof document === 'undefined') return '';
  // A template's content belongs to an inert document: nothing in it runs or loads while it is parsed.
  const template = document.createElement('template');
  template.innerHTML = html;
  const output = document.createElement('div');
  copyChildren(template.content, output);
  return output.innerHTML;
}

function copyChildren(source: Node, target: Node): void {
  for (const child of Array.from(source.childNodes)) {
    if (child.nodeType === Node.TEXT_NODE) {
      target.appendChild(document.createTextNode(child.textContent ?? ''));
      continue;
    }
    if (!(child instanceof Element)) continue;
    const tag = child.tagName.toLowerCase();
    if (DROPPED_TAGS.has(tag)) continue;
    if (!ALLOWED_TAGS.has(tag)) {
      copyChildren(child, target);
      continue;
    }
    // Links keep their element (and styling) but never an href: a tooltip is not clickable.
    const copy = document.createElement(tag);
    for (const { name, value } of Array.from(child.attributes)) {
      const attribute = name.toLowerCase();
      if (ALLOWED_ATTRIBUTES.has(attribute) || (attribute === 'style' && SAFE_STYLE.test(value))) {
        copy.setAttribute(attribute, value);
      }
    }
    copyChildren(child, copy);
    target.appendChild(copy);
  }
}
