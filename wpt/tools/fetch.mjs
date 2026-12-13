import { digest } from './corpus.mjs';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('..', import.meta.url)));
const { revision, archiveSha256, corpusSha256, modules } = JSON.parse(readFileSync('source.json'));
if (existsSync('corpus')) {
  if (await digest('corpus') !== corpusSha256) throw Error('Existing corpus does not match source.json');
  console.log('Verified WPT ' + revision);
  process.exit(0);
}
mkdirSync('cache', { recursive: true });
const archive = 'cache/' + revision + '.tar.gz';
if (!existsSync(archive)) {
  execFileSync('curl', ['--retry', '4', '--retry-all-errors', '-fLsS',
    'https://codeload.github.com/web-platform-tests/wpt/tar.gz/' + revision, '-o', archive + '.part'], { stdio: 'inherit' });
  renameSync(archive + '.part', archive);
}
if (createHash('sha256').update(readFileSync(archive)).digest('hex') !== archiveSha256)
  throw Error('WPT archive digest mismatch. Check the pin and cached download.');
const stage = 'cache/unpack-' + process.pid;
mkdirSync(stage);
const paths = ['LICENSE.md', 'fonts', 'images', 'resources', 'common', 'css/support', ...modules.map(m => 'css/' + m)];
execFileSync('tar', ['-xf', archive, '-C', stage, '--strip-components=1',
  ...paths.map(p => 'wpt-' + revision + '/' + p)], { stdio: 'inherit' });
writeFileSync(stage + '/REVISION', revision);
if (await digest(stage) !== corpusSha256) throw Error('Extracted WPT corpus digest mismatch');
renameSync(stage, 'corpus');
console.log('Extracted WPT ' + revision);
