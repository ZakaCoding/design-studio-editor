// Writes a .gz and a .br next to the editor's large static files, at build time.
//
// nginx has `gzip_static on`, but no bundle ever shipped a .gz, so it compressed
// every file again for every request (the renderer alone is 10 MB of wasm).
// nginx-precompressed.conf serves the .br to clients that accept Brotli.
//
// Usage: node precompress.mjs <web root>
import {existsSync, readdirSync, readFileSync, statSync, utimesSync, writeFileSync} from 'node:fs';
import {join, relative} from 'node:path';
import {brotliCompressSync, constants, gzipSync} from 'node:zlib';

const root = process.argv[2];
if (!root || !existsSync(join(root, 'index.html'))) {
  console.error('usage: node precompress.mjs <web root with index.html>');
  process.exit(2);
}
const DIRS = ['js', 'css'], TYPES = /\.(?:js|css|wasm)$/, MIN_BYTES = 1024;
// The entrypoint rewrites config.js on every start: a compressed copy would be stale.
const SKIP = new Set(['js/config.js']);

const total = {files: 0, raw: 0, gz: 0, br: 0};
for (const dir of DIRS) {
  for (const entry of readdirSync(join(root, dir), {recursive: true, withFileTypes: true})) {
    const file = join(entry.parentPath ?? entry.path, entry.name), name = relative(root, file);
    if (!entry.isFile() || !TYPES.test(name) || SKIP.has(name)) continue;
    const raw = readFileSync(file);
    if (raw.length < MIN_BYTES) continue;
    const {atime, mtime} = statSync(file);
    const gz = gzipSync(raw, {level: 9});
    const br = brotliCompressSync(raw, {params: {
      [constants.BROTLI_PARAM_QUALITY]: 11,
      [constants.BROTLI_PARAM_LGWIN]: 24,
      [constants.BROTLI_PARAM_SIZE_HINT]: raw.length,
    }});
    for (const [suffix, data] of [['.gz', gz], ['.br', br]]) {
      writeFileSync(file + suffix, data);
      utimesSync(file + suffix, atime, mtime);
    }
    total.files++; total.raw += raw.length; total.gz += gz.length; total.br += br.length;
  }
}
if (!existsSync(join(root, 'js/render-wasm.wasm.br'))) {
  console.error('js/render-wasm.wasm was not compressed; did its name change?');
  process.exit(1);
}
const mib = n => (n / 1048576).toFixed(2);
console.log(`precompressed ${total.files} files: ${mib(total.raw)} MiB raw, ${mib(total.gz)} MiB gzip, ${mib(total.br)} MiB brotli`);
