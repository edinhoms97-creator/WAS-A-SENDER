import { copyFile, mkdir, readFile } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const source = resolve(root, 'index.html');
const destination = resolve(root, 'www/index.html');
const sourceBytes = await readFile(source);
if (!sourceBytes.length || !sourceBytes.toString('utf8').includes('<title>Was a Sender Mobile</title>')) {
  throw new Error('index.html não parece ser o preview Was a Sender Mobile.');
}
await mkdir(dirname(destination), { recursive: true });
await copyFile(source, destination);
console.log(`Web client synchronized: ${destination}`);
