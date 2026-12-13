const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const vm = require('node:vm');
const { spawnSync } = require('node:child_process');

const moduleRoot = path.resolve(__dirname, '..');

for (const page of ['webroot/index.html', 'system/bin/webroot/index.html']) {
  test(`${page} passes paths literally to commands`, async (t) => {
    const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'axelden-test-'));
    t.after(() => fs.rmSync(temp, { recursive: true, force: true }));
    const marker = path.join(temp, 'injected');
    const moduleDir = path.join(temp, `module '$(touch ${marker})'`);
    const bin = path.join(moduleDir, 'system/bin');
    fs.mkdirSync(bin, { recursive: true });
    for (const name of ['ax-all', 'ax-cpu', 'ax-ram', 'ax-gpu', 'ax-app', 'axelden-scan']) {
      fs.writeFileSync(path.join(bin, name), '#!/bin/sh\nprintf "<%s>\\n" "$@"\n', { mode: 0o755 });
    }
    const elements = { bg: { clientWidth: 10, clientHeight: 10, getContext: () => ({ fillRect() {} }) }, st: {}, o: {}, a: {}, l: {}, path: {} };
    const commands = [];
    const context = {
      document: { getElementById: id => elements[id] },
      addEventListener() {}, requestAnimationFrame() {}, setTimeout() {},
    };
    context.window = context;
    context.ksu = {
      moduleInfo: () => JSON.stringify({ moduleDir }),
      exec(command, options, callback) {
        commands.push(command);
        const safeCommand = command.replaceAll('/data/local/tmp/axelden_mode', path.join(temp, 'mode'));
        const result = spawnSync('/bin/sh', ['-c', safeCommand], {
          env: { ...process.env, PATH: `${bin}:/usr/bin:/bin` }, encoding: 'utf8',
        });
        context[callback](result.status, result.stdout, result.stderr);
      },
    };
    const html = fs.readFileSync(path.join(moduleRoot, page), 'utf8');
    vm.runInNewContext(html.match(/<script>([\s\S]*?)<\/script>/)[1], context);
    const input = `file '"$(touch ${marker})\`touch ${marker}\` space`;
    elements.path.value = input;
    await context.runAll('old');
    assert.match(elements.o.innerText, /<old>/);
    assert.ok(elements.o.innerText.includes(`<${input}>`));
    assert.equal(fs.readFileSync(path.join(temp, 'mode'), 'utf8'), 'old\n');
    if (context.runParallel) {
      await context.runParallel();
      assert.ok(elements.o.innerText.includes(`<${input}>`));
    }
    await context.runApp("com.test'$(touch " + marker + ")", 'test');
    assert.ok(elements.a.innerText.includes(`<com.test'$(touch ${marker})>`));
    assert.equal(fs.existsSync(marker), false);
    assert.ok(commands.length >= 3);
  });
}

test('ax-all finds fallback scripts when its directory contains spaces', (t) => {
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'axelden fallback '));
  t.after(() => fs.rmSync(temp, { recursive: true, force: true }));
  fs.copyFileSync(path.join(moduleRoot, 'system/bin/ax-all'), path.join(temp, 'ax-all'));
  for (const name of ['ax-cpu', 'ax-ram', 'ax-gpu', 'ax-net', 'ax-rom', 'ax-ai']) {
    fs.writeFileSync(path.join(temp, name), `echo fallback-${name}-"$1"\n`);
  }
  const result = spawnSync('/bin/sh', [path.join(temp, 'ax-all'), 'old', 'data file'], {
    env: { PATH: '/usr/bin:/bin' }, encoding: 'utf8',
  });
  assert.equal(result.status, 0);
  for (const name of ['ax-cpu', 'ax-ram', 'ax-gpu', 'ax-net', 'ax-rom', 'ax-ai']) {
    assert.ok(result.stdout.includes(`fallback-${name}-`), result.stdout);
  }
  assert.ok(result.stdout.includes('fallback-ax-cpu-old'));
  assert.ok(result.stdout.includes('fallback-ax-ai-old'));
});
