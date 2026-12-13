import { digest } from './corpus.mjs';
import { chromium } from 'playwright';
import { createHash } from 'node:crypto';
import { readFile, writeFile, rename, mkdir, readdir } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('..', import.meta.url)));
const source = JSON.parse(await readFile('source.json'));
const { environment: env, revision, modules } = source;
const sha = data => createHash('sha256').update(data).digest('hex');
const smoke = process.argv.includes('--smoke');
const inlineMetrics = process.argv.includes('--inline-metrics');
const verify = process.argv.includes('--verify');
const dir = smoke ? 'output/smoke' : 'fixtures';
if (smoke && inlineMetrics || process.argv.slice(2).some(arg => !['--smoke', '--verify', '--inline-metrics'].includes(arg)))
  throw Error('Usage: capture.mjs [--smoke|--inline-metrics] [--verify]');
const seed = JSON.parse(await readFile('smoke.json'));
const origin = 'http://127.0.0.1:8000';
const corpus = path.resolve('corpus');
const timeout = Number(source.environment.captureTimeoutMs || 10000);
const probe = await readFile('tools/probe.js', 'utf8');
if (JSON.parse(await readFile('node_modules/playwright/package.json')).version !== env.playwright)
  throw Error('Playwright version mismatch');
if (await digest('corpus') !== source.corpusSha256 || await readFile('corpus/REVISION', 'utf8') !== revision ||
    sha(await readFile('corpus/fonts/Ahem.ttf')) !== env.fontSha256)
  throw Error('Unexpected WPT revision or Ahem font');

async function write(file, contents) {
  if (verify) {
    if (await readFile(file, 'utf8') !== contents) throw Error('Capture differs from ' + file);
    return;
  }
  const tmp = file + '.' + process.pid + '.tmp';
  await writeFile(tmp, contents);
  await rename(tmp, file);
}

function classify(id, html, reference = false) {
  html = html.replace(/<!--[\s\S]*?-->|<title\b[^>]*>[\s\S]*?<\/title>/gi, '');
  const helper = /check-layout-th\.js/.test(html);
  const ref = /<link\b[^>]*rel\s*=\s*["']?(?:mis)?match\b/i.test(html);
  const type = helper ? 'check-layout-th' : ref ? 'reftest' : reference ? 'reference' : /testharness\.js/.test(html) ? 'testharness' : 'other';
  const skip = reason => ({ type, status: 'UNSUPPORTED', reason });
  const limit = reason => helper ? { type, limitation: reason } : skip(reason);
  if (!helper && !ref && !reference) return skip('scope: no declarative layout oracle');
  if (/\.sub\.|\.manual\.|[-.]manual[.-]/.test(id) || /testdriver\.js|\{\{|\?pipe=/.test(html))
    return skip('scope: WPT server or user input required');
  if (/\bflex-wrap\s*:[^;}]*\bbalance\b/i.test(html)) return limit('flex-wrap balance');
  if (/-print\.(?:html?|xht|xhtml)$/.test(id) || /<meta\b[^>]*content=["'][^"']*\bpaged\b/i.test(html))
    return limit('paged media');
  if (/\bmargin-trim\s*:/.test(html)) return limit('margin-trim');
  if (/\b(?:grid-lanes|masonry)\b/.test(html)) return limit('grid-lanes or masonry');
  if (/\b(?:text-box-trim|text-box-edge|initial-letter|anchor-name|position-anchor)\s*:/.test(html))
    return limit('text box, initial letter or anchor positioning');
  if (/<(?:iframe|svg|video|canvas|object|select|button|input|textarea|math|fieldset)\b/i.test(html))
    return limit('native control, embedded or replaced content');
  if (!helper) {
    if (/<script\b|reftest-wait/i.test(html)) return skip('scope: scripted reftest');
    if (!/ahem/i.test(html)) {
      const text = html.replace(/<!--[\s\S]*?-->|<(style|title)\b[^>]*>[\s\S]*?<\/\1>|<[^>]*>/gi, '');
      if (/\S/.test(text)) return skip('text requires non-Ahem font metrics');
    }
  }
  return { type };
}

async function inventory() {
  const cases = [];
  const references = new Map();
  for (const module of modules) {
    const folder = 'css/' + module;
    const files = (await readdir('corpus/' + folder, { recursive: true })).filter(f => /\.(html?|xhtm?l?)$/i.test(f))
      .map(f => folder + '/' + f.replaceAll('\\', '/'));
    for (const id of files.sort()) {
      const bytes = await readFile('corpus/' + id);
      const html = bytes.toString('utf8');
      for (const [link] of html.matchAll(/<link\b[^>]*\brel\s*=\s*["']?(?:mis)?match\b[^>]*>/gi)) {
        const href = link.match(/\bhref\s*=\s*["']([^"']+)["']/i)?.[1];
        if (!href) continue;
        const target = new URL(href, origin + '/' + id);
        if (target.origin === origin && !target.search && !target.hash) {
          const name = decodeURIComponent(target.pathname.slice(1));
          if (!references.has(name)) references.set(name, []);
          references.get(name).push(id);
        }
      }
      if (!smoke || seed.includes(id)) cases.push({ id, hash: sha(bytes), ...classify(id, html) });
    }
  }
  for (const entry of cases) {
    if (entry.type !== 'other' || !references.has(entry.id)) continue;
    const html = await readFile('corpus/' + entry.id, 'utf8');
    delete entry.status;
    delete entry.reason;
    Object.assign(entry, classify(entry.id, html, true), { referencedBy: references.get(entry.id) });
  }
  if (seed.some(id => !cases.some(c => c.id === id))) throw Error('Incomplete smoke inventory');
  return cases;
}

const mime = { '.html':'text/html', '.htm':'text/html', '.xht':'application/xhtml+xml',
  '.xhtml':'application/xhtml+xml', '.js':'text/javascript', '.css':'text/css', '.ttf':'font/ttf',
  '.png':'image/png', '.jpg':'image/jpeg', '.gif':'image/gif', '.svg':'image/svg+xml' };

async function capture(browser, entry) {
  const errors = [];
  const page = await browser.newPage({ viewport: env.viewport, deviceScaleFactor: env.dpr, locale: env.locale,
    timezoneId: env.timezone, colorScheme: env.colorScheme, reducedMotion: env.reducedMotion, serviceWorkers: 'block' });
  let timedOut = false;
  const closeTimer = setTimeout(() => {
    timedOut = true;
    page.close().catch(() => {});
  }, timeout);
  try {
    await page.emulateMedia({ media: env.media });
    await page.addInitScript({ content: inlineMetrics ? 'window.__measureInlineMetrics=true;\n' + probe : probe });
    page.on('pageerror', err => errors.push(err.message));
    await page.route('**/*', async route => {
      const url = new URL(route.request().url());
      const file = path.resolve(corpus, '.' + decodeURIComponent(url.pathname));
      if (url.origin !== origin || !file.startsWith(corpus + path.sep)) {
        errors.push('external resource ' + url.pathname);
        return route.abort();
      }
      try {
        const body = await readFile(file);
        await route.fulfill({ body, contentType: mime[path.extname(file)] || 'application/octet-stream' });
      } catch {
        errors.push('resource unavailable ' + url.pathname);
        await route.abort();
      }
    });
    await page.goto(origin + '/' + entry.id, { timeout });
    const captured = await page.evaluate(async ({ helper, env }) => {
      await document.fonts.ready;
      await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
      const probe = window.__layoutProbe;
      if (!probe) throw Error('probe missing');
      if (innerWidth !== env.viewport.width || innerHeight !== env.viewport.height || devicePixelRatio !== env.dpr)
        throw Error('viewport mismatch');
      if (!helper) return probe.snapshot(null);
      for (let i = 0; !probe.harness && i < 50; i++) await new Promise(resolve => setTimeout(resolve, 20));
      const { calls, harness } = probe;
      const checks = calls.flatMap(call => call.checks || []);
      const meta = { checks, harness, calls: calls.map(c => ({ selector:c.selector, count:c.checks?.length || 0 })) };
      if (!calls.length || !harness || !harness.tests || harness.status !== 0)
        return { ...meta, status:'CONVERSION_FAILED', reason:'incomplete testharness or missing checkLayout' };
      const failed = calls.find(c => c.status);
      if (failed) return { ...meta, status:failed.status, reason:failed.reason };
      const { nodes, rectangles } = calls[0];
      if (calls.some(c => JSON.stringify(c.nodes) !== JSON.stringify(nodes) ||
          JSON.stringify(c.rectangles) !== JSON.stringify(rectangles)))
        return { ...meta, status:'UNSUPPORTED', reason:'multiple distinct checkLayout states' };
      return { ...meta, nodes, rectangles, metrics:calls[0].metrics };
    }, { helper:entry.type === 'check-layout-th', env });
    if (errors.length || entry.limitation) {
      const { checks, calls, harness } = captured;
      if (errors.length) return { checks, calls, harness, status:'CONVERSION_FAILED', reason:errors.sort()[0].slice(0, 180) };
      return { checks, calls, harness, status:'UNSUPPORTED', reason:entry.limitation };
    }
    return captured;
  } catch (error) {
    if (timedOut) throw Error('capture timeout');
    throw error;
  } finally {
    clearTimeout(closeTimer);
    await page.close();
  }
}

async function checkInputs(browser) {
  const page = await browser.newPage({ viewport: env.viewport, deviceScaleFactor: env.dpr });
  try {
    await page.addInitScript({ content: probe });
    await page.goto('data:text/html,<!doctype html><body><div></div>');
    const styles = await page.evaluate(() => {
      const el = document.querySelector('div');
      el.style.cssText = 'display:grid;width:auto;height:50%;min-width:min-content;' +
        'margin-left:calc(25% + 3px);grid-template-columns:30% 1fr';
      return [getComputedStyle(document.body).fontSize, window.__layoutProbe.snapshot(null).nodes[1].style];
    });
    const [font, style] = styles;
    if (font !== env.defaultFontSize + 'px' || 'width' in style || style.height !== '50%' ||
        style['min-width'] !== 'min-content' || style['margin-left'] !== 'calc(25% + 3px)' ||
        style['grid-template-columns'] !== '30% 1fr') throw Error('Typed CSS inputs lost their layout semantics');
  } finally {
    await page.close();
  }
}

async function inlineCases() {
  const entries = [];
  for (const module of modules) {
    const fixtures = JSON.parse(await readFile('fixtures/' + module + '.json'));
    for (const entry of fixtures) {
      if (!entry.nodes) continue;
      const inline = entry.nodes.some(n => n.style.display?.startsWith('inline') || n.style.display === 'table-cell');
      if (inline || /contenteditable|::before/i.test(await readFile('corpus/' + entry.id, 'utf8')))
        entries.push({id:entry.id, type:entry.type, hash:entry.hash, original:entry.nodes});
    }
  }
  return entries;
}
const cases = inlineMetrics ? await inlineCases() : await inventory();
const requested = cases.filter(c => !c.status);
console.log(cases.length + ' documents, ' + requested.length + ' browser candidates');
const browser = await chromium.launch();
let cursor = 0;
async function worker() {
  while (cursor < requested.length) {
    const entry = requested[cursor++];
    try {
      Object.assign(entry, await capture(browser, entry));
    } catch (err) {
      entry.status = /timeout/i.test(err.message) ? 'TIMEOUT' : 'INFRA_ERROR';
      entry.reason = err.message.split('\n')[0];
    }
    if (smoke || cursor % 500 === 0) console.log(cursor, entry.id, entry.reason || entry.nodes.length);
  }
}
try {
  if (browser.version() !== env.chromium) throw Error('Chromium version mismatch ' + browser.version());
  await checkInputs(browser);
  await Promise.all(Array.from({ length: 6 }, worker));
} finally {
  await browser.close();
}
const errors = cases.filter(c => c.status === 'INFRA_ERROR' || c.status === 'TIMEOUT');
if (errors.length) {
  for (const entry of errors) console.error(entry.status, entry.id, entry.reason);
  throw Error('Capture interrupted before writing fixtures, failed pages: ' + errors.length);
}
if (inlineMetrics) {
  const metrics = {};
  for (const entry of cases) {
    if (entry.status || JSON.stringify(entry.nodes) !== JSON.stringify(entry.original))
      throw Error('Inline input mismatch in ' + entry.id);
    if (Object.keys(entry.metrics).length) metrics[entry.hash] = entry.metrics;
  }
  await write('inline-metrics.json', JSON.stringify({revision, metrics}) + '\n');
  console.log(Object.keys(metrics).length + ' documents with inline font metrics');
  process.exit(0);
}
if (smoke && verify) {
  const manifest = JSON.parse(await readFile('fixtures/manifest.json'));
  if (manifest.schema !== 2 || JSON.stringify(manifest.source) !== JSON.stringify(source))
    throw Error('Unexpected manifest or source pin');
  for (const module of modules) {
    const data = await readFile('fixtures/' + module + '.json');
    if (sha(data) !== manifest.files[module].sha256) throw Error('Fixture digest mismatch in ' + module);
    const expected = JSON.parse(data).filter(c => seed.includes(c.id));
    const actual = cases.filter(c => c.id.startsWith('css/' + module + '/'));
    if (JSON.stringify(expected) !== JSON.stringify(actual)) throw Error('Smoke capture differs in ' + module);
  }
  console.log(cases.length + ' smoke cases match versioned fixtures');
  process.exit(0);
}
await mkdir(dir, { recursive:true });
const manifest = { schema:2, source, files:{} };
for (const module of modules) {
  const rows = cases.filter(c => c.id.startsWith('css/' + module + '/'));
  const data = '[\n' + rows.map(row => JSON.stringify(row)).join(',\n') + '\n]\n';
  await write(dir + '/' + module + '.json', data);
  manifest.files[module] = { count:rows.length, sha256:sha(data) };
  console.log(module, rows.filter(r => r.nodes).length, '/', rows.length);
}
await write(dir + '/manifest.json', JSON.stringify(manifest, null, 2) + '\n');
