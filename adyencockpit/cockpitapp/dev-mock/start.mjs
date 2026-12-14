// `npm run start:mock`: the mock API and `ng serve --configuration mock` as one command, with no extra
// dependency. Ctrl+C (or either process ending) stops both.

import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const here = (file) => fileURLToPath(new URL(file, import.meta.url));
const root = here('..');

const children = [
  spawn(process.execPath, [here('server.mjs')], { cwd: root, stdio: 'inherit' }),
  spawn(process.execPath, [here('../node_modules/@angular/cli/bin/ng.js'), 'serve', '--configuration', 'mock', ...process.argv.slice(2)], {
    cwd: root,
    stdio: 'inherit',
  }),
];

let stopping = false;
function stop(code) {
  if (stopping) {
    return;
  }
  stopping = true;
  for (const child of children) {
    child.kill('SIGTERM');
  }
  process.exitCode = code;
}

for (const child of children) {
  child.on('exit', (code) => stop(code ?? 0));
}
for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => stop(0));
}
