import { readFile, writeFile } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const output = resolve(root, 'vendor/capacitor-clipboard.mjs');
await build({
  entryPoints: [resolve(root, 'src/capacitor-clipboard-entry.mjs')],
  outfile: output,
  bundle: true,
  format: 'esm',
  platform: 'browser',
  target: ['es2020'],
  legalComments: 'eof'
});

const licenseFiles = [
  ['@capacitor/clipboard', resolve(root, 'node_modules/@capacitor/clipboard/LICENSE')],
  ['@capacitor/core', resolve(root, 'node_modules/@capacitor/core/LICENSE')]
];
const licenseText = [];
for (const [name, path] of licenseFiles) {
  licenseText.push(`===== ${name} =====\n${await readFile(path, 'utf8')}`);
}
await writeFile(resolve(root, 'vendor/CAPACITOR-PLUGINS-LICENSES.txt'), `${licenseText.join('\n\n')}\n`, 'utf8');
console.log(`Capacitor Clipboard bundle created: ${output}`);
