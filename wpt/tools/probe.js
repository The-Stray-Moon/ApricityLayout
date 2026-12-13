// Runs inside Chromium. The input writer has no access to the oracle object.
(() => {
  const defaults = {
    display: 'block', position: 'static', 'box-sizing': 'content-box', float: 'none', clear: 'none',
    width: 'auto', height: 'auto', 'min-width': 'auto', 'min-height': 'auto',
    'max-width': 'none', 'max-height': 'none', 'aspect-ratio': 'auto',
    'flex-direction': 'row', 'flex-wrap': 'nowrap', 'flex-grow': '0', 'flex-shrink': '1',
    'flex-basis': 'auto', order: '0', 'align-items': 'normal', 'align-self': 'auto',
    'align-content': 'normal', 'justify-self': 'auto', 'justify-content': 'normal',
    'justify-items': 'normal', 'column-gap': 'normal', 'row-gap': 'normal',
    'grid-template-columns': 'none', 'grid-template-rows': 'none', 'grid-auto-flow': 'row',
    'grid-column-start': 'auto', 'grid-column-end': 'auto', 'grid-row-start': 'auto', 'grid-row-end': 'auto',
    'overflow-x': 'visible', 'overflow-y': 'visible', direction: 'ltr', 'table-layout': 'auto',
    'writing-mode': 'horizontal-tb', 'grid-auto-columns': 'auto', 'grid-auto-rows': 'auto'
  };
  for (const side of ['top', 'right', 'bottom', 'left']) {
    defaults[side] = 'auto';
    defaults['margin-' + side] = defaults['padding-' + side] = defaults['border-' + side + '-width'] = '0px';
  }
  const unsupported = {
    transform: 'none', translate: 'none', rotate: 'none', scale: 'none',
    'will-change': 'auto', contain: 'none', 'container-type': 'normal', 'content-visibility': 'visible',
    'column-count': 'auto', 'column-width': 'auto', 'shape-outside': 'none', zoom: '1',
    'column-span': 'none', 'box-decoration-break': 'slice', 'perspective': 'none',
    'offset-path': 'none', 'text-wrap-style': 'auto', '-webkit-line-clamp': 'none',
    'grid-template-areas': 'none',
    'animation-name': 'none', 'scrollbar-gutter': 'auto', 'text-box-trim': 'none'
  };
  const fail = (reason, status = 'UNSUPPORTED') => { throw { reason, status }; };
  const read = (map, key) => String(map.get(key));
  function input(element, parent) {
    const map = element.computedStyleMap();
    const get = key => read(map, key);
    const tag = element.localName;
    if (!/^(body|div|span|p|section|article|main|header|footer|aside|nav|b|i|strong|em|a|pre|table|tr|td|thead|tbody|tfoot|th|img|grid|item|container|flexbox|[a-z]+-[a-z-]+)$/.test(tag))
      fail('element <' + tag + '>');
    if (get('display') === 'none') return { parent, tag, style: { display: 'none' } };
    for (const [key, initial] of Object.entries(unsupported)) {
      if (get(key) !== initial) fail(key + '=' + get(key));
    }
    for (const pseudo of ['::before', '::after']) {
      if (!['none', 'normal'].includes(getComputedStyle(element, pseudo).content)) fail('generated content');
    }
    if (get('display').startsWith('inline') && get('vertical-align') !== 'baseline')
      fail('vertical-align=' + get('vertical-align'));
    if (element.scrollTop || element.scrollLeft) fail('active scrolling');
    const style = {};
    for (const [key, initial] of Object.entries(defaults)) {
      const value = get(key);
      if (value !== initial) style[key] = value;
    }
    if (get('display').includes('table')) {
      if (get('border-collapse') !== 'separate' || !/^0px( 0px)?$/.test(get('border-spacing')))
        fail('table border collapse or spacing');
    }
    const node = { parent, tag, style };
    if (element.id) node.id = element.id;
    if (/^t[dh]$/.test(tag)) {
      node.colSpan = element.colSpan;
      node.rowSpan = element.rowSpan;
    }
    if (tag === 'img') {
      if (!element.naturalWidth || !element.naturalHeight) fail('image has no intrinsic size', 'CONVERSION_FAILED');
      node.intrinsic = [element.naturalWidth, element.naturalHeight];
    }
    const children = [...element.childNodes];
    // A collapsed space between atomic inline siblings is still a text run.
    if (children.some(n => n.nodeType === Node.TEXT_NODE && n.data && n.previousSibling && n.nextSibling &&
        [n.previousSibling, n.nextSibling].every(s => s.nodeType === Node.ELEMENT_NODE &&
          read(s.computedStyleMap(), 'display').startsWith('inline')))) fail('inline separator text');
    const raw = children.filter(n => n.nodeType === Node.TEXT_NODE).map(n => n.data).join('');
    if (/[^\t\n\f\r ]/.test(raw) || (raw && /^(pre|break-spaces)/.test(get('white-space')))) {
      if (get('writing-mode') !== 'horizontal-tb') fail('vertical text metrics');
      if (element.children.length) fail('mixed inline content');
      if (get('font-weight') !== '400' || get('font-style') !== 'normal') fail('font variant');
      if (parseFloat(get('font-size')) === 0) fail('zero-size font metrics');
      if (!/^["']?ahem["']?(,|$)/i.test(get('font-family')) || /[^\x20-\x7e\r\n]/.test(raw))
        fail('text requires non-Ahem font metrics');
      if (!document.fonts.check(get('font-size') + ' Ahem') || ![...document.fonts].some(f => f.family === 'Ahem' && f.status === 'loaded'))
        fail('Ahem not loaded', 'CONVERSION_FAILED');
      for (const [key, normal] of Object.entries({'word-break':'normal', 'letter-spacing':'normal',
        'word-spacing':'0px', 'overflow-wrap':'normal', 'text-transform':'none', 'text-indent':'0px'})) {
        if (key === 'word-spacing' && get(key) === 'normal') continue;
        if (get(key) !== normal) fail(key + '=' + get(key));
      }
      const line = get('line-height');
      if (line === 'normal' || !['start', 'left'].includes(get('text-align'))) fail('implicit line height or text alignment');
      const font = parseFloat(get('font-size'));
      const lineHeight = parseFloat(line) * (line.endsWith('px') ? 1 : font);
      const ctx = document.createElement('canvas').getContext('2d');
      ctx.font = font + 'px Ahem';
      const metrics = ctx.measureText('X');
      if (Math.abs(metrics.width - font) > 0.02) fail('Ahem metrics mismatch', 'CONVERSION_FAILED');
      node.text = { value: raw, mode: get('white-space'), advance: metrics.width, lineHeight,
        baseline: (lineHeight + metrics.fontBoundingBoxAscent - metrics.fontBoundingBoxDescent) / 2 };
    }
    return node;
  }

  // Match the pinned helper's traversal, including parent assertions and repeated targets.
  function assertions(selector, indexes) {
    const checks = [];
    for (const subject of document.querySelectorAll(selector)) {
      for (const el of [subject.parentElement, subject, ...subject.querySelectorAll('*')]) {
        if (!el) continue;
        for (const name of el.getAttributeNames()) {
          if (!/^data-(expected-|offset-|total-)/.test(name) || !el.getAttribute(name)) continue;
          const check = { node: indexes.get(el) ?? -1, attribute: name, expected: el.getAttribute(name) };
          const key = name.slice(5);
          const props = { 'expected-width':'offsetWidth', 'expected-height':'offsetHeight',
            'offset-x':'offsetLeft', 'offset-y':'offsetTop', 'expected-client-width':'clientWidth',
            'expected-client-height':'clientHeight', 'expected-scroll-width':'scrollWidth',
            'expected-scroll-height':'scrollHeight' };
          if (props[key]) check.browser = el[props[key]];
          else if (key === 'total-x') check.browser = el.clientLeft + el.offsetLeft;
          else if (key === 'total-y') check.browser = el.clientTop + el.offsetTop;
          else if (key.startsWith('expected-bounding-client-rect-')) check.browser = el.getBoundingClientRect()[key.split('-').pop()];
          else check.browser = getComputedStyle(el).getPropertyValue(key.slice(9)).replace(/px$/, '');
          if (/^(offset|total)-/.test(key)) {
            const ref = el.offsetParent;
            check.relativeTo = !ref || (ref === document.body && read(ref.computedStyleMap(), 'position') === 'static')
              ? -1 : indexes.get(ref);
          }
          checks.push(check);
        }
      }
    }
    if (!checks.length) fail('checkLayout has no geometric assertions', 'CONVERSION_FAILED');
    return checks;
  }

  function lineMetrics(elements, nodes) {
    const owners = new Set(nodes.filter(n => n.style.display?.startsWith('inline')).map(n => n.parent));
    const metrics = {};
    for (const [index, el] of elements.entries()) {
      if (el.isContentEditable && !el.hasChildNodes()) owners.add(index);
    }
    const middle = [];
    for (const [i, node] of nodes.entries()) {
      if (node.style.display === 'table-cell' && getComputedStyle(elements[i]).verticalAlign === 'middle') middle.push(i);
    }
    if (middle.length) metrics.middle = middle;
    const before = getComputedStyle(document.documentElement, '::before');
    if (before.content === '""' && before.display === 'block' && before.position === 'static') {
      const props = ['width', 'height', 'margin-top', 'margin-right', 'margin-bottom', 'margin-left'];
      if (props.every(key => before.getPropertyValue(key).endsWith('px')))
        metrics.before = Object.fromEntries(props.map(key => [key, before.getPropertyValue(key)]));
    }
    for (const index of owners) {
      if (index < 0 || nodes[index].text) continue;
      const style = getComputedStyle(elements[index]);
      const vertical = style.writingMode !== 'horizontal-tb';
      const align = style.textAlign;
      const end = align === 'end' || align === (style.direction === 'rtl' ? 'left' : 'right');
      const fraction = end ? 1 : align === 'center' ? 0.5 : 0;
      if (parseFloat(style.lineHeight) === 0) {
        if (fraction) metrics[index] = [0, 0, fraction];
        continue;
      }
      if (style.display.includes('grid') || style.display.includes('flex')) continue;
      const create = name => document.createElementNS('http://www.w3.org/1999/xhtml', name);
      const host = create('div');
      host.style.cssText = 'all:inherit!important;display:block!important;position:fixed!important;visibility:hidden!important';
      const shadow = host.attachShadow({mode:'closed'});
      const line = create('div');
      const marker = create('span');
      marker.style.cssText = vertical ? 'display:inline-block;width:0;height:1px'
        : 'display:inline-block;width:1px;height:1px';
      line.append('M', marker);
      shadow.append(line);
      elements[index].append(host);
      const rect = line.getBoundingClientRect();
      const mark = marker.getBoundingClientRect();
      metrics[index] = vertical
        ? [rect.width, style.writingMode === 'vertical-rl' ? rect.right - mark.right : mark.left - rect.left]
        : [rect.height, mark.bottom - rect.top];
      if (fraction || elements[index].isContentEditable) metrics[index].push(fraction);
      if (elements[index].isContentEditable) metrics[index].push(true);
      host.remove();
    }
    return metrics;
  }

  function snapshot(selector) {
    const result = {};
    try {
      const elements = [];
      const indexes = new Map();
      function visit(el) {
        const hidden = read(el.computedStyleMap(), 'display') === 'none';
        if (hidden && !el.hasAttributes()) return;
        if (hidden && ![...el.getAttributeNames()].some(name => /^data-(expected-|offset-|total-)/.test(name))) return;
        indexes.set(el, elements.length);
        elements.push(el);
        if (!hidden) for (const child of el.children) visit(child);
      }
      visit(document.body);
      result.checks = selector ? assertions(selector, indexes) : [];
      if (result.checks.some(c => c.node < 0 || ('relativeTo' in c && c.relativeTo == null)))
        fail('assertion outside projected tree', 'CONVERSION_FAILED');
      if (document.compatMode !== 'CSS1Compat') fail('quirks mode');
      if (document.documentElement.localName !== 'html') fail('non-HTML root');
      const root = document.documentElement.computedStyleMap();
      for (const [key, value] of Object.entries({...defaults, ...unsupported})) {
        if (read(root, key) !== value) fail('styled document root: ' + key);
      }
      if (elements.length < 2) fail('no layout subject below body', 'CONVERSION_FAILED');
      if (scrollX || scrollY) fail('scrolled document');
      const nodes = elements.map(el => input(el, indexes.get(el.parentElement) ?? -1));
      const rectangles = elements.map(el => {
        const r = el.getBoundingClientRect();
        return [r.x, r.y, r.width, r.height];
      });
      result.nodes = nodes;
      result.rectangles = rectangles;
      if (window.__measureInlineMetrics) result.metrics = lineMetrics(elements, nodes);
    } catch (error) {
      result.status = error.status || 'CONVERSION_FAILED';
      result.reason = error.reason || String(error);
    }
    return result;
  }
  const probe = window.__layoutProbe = { calls: [], snapshot };
  let helper;
  Object.defineProperty(window, 'checkLayout', {
    configurable: true, get: () => helper,
    set(fn) {
      if (typeof window.add_completion_callback === 'function') {
        window.add_completion_callback((tests, status) => {
          probe.harness = { status: status.status, tests: tests.length,
            failed: tests.filter(test => test.status !== 0).length };
        });
      }
      helper = function (selector, ...args) {
        window.__layoutProbe.calls.push({ selector, ...snapshot(selector) });
        return fn.call(this, selector, ...args);
      };
    }
  });
})();
