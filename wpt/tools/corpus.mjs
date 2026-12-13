import { createHash } from 'node:crypto';
import { readdir, readFile } from 'node:fs/promises';
import path from 'node:path';

async function filesUnder(root, current, files) {
  for (const entry of await readdir(current, { withFileTypes: true })) {
    const file = path.join(current, entry.name);
    if (entry.isDirectory()) await filesUnder(root, file, files);
    else if (entry.isFile()) files.push(path.relative(root, file).split(path.sep).join('/'));
  }
}

export async function digest(root) {
  const files = [];
  await filesUnder(root, root, files);
  const hash = createHash('sha256');
  for (const file of files.sort()) {
    hash.update(file + '\0');
    hash.update(createHash('sha256').update(await readFile(path.join(root, file))).digest());
  }
  return hash.digest('hex');
}
