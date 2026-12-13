const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const html = fs.readFileSync(path.join(__dirname, '../plugins/codm_performance/webroot/index.html'), 'utf8');
const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];

function createPage() {
  const buttons = Array.from(html.matchAll(/<button data-action="([^"]+)"/g), ([, action]) => ({
    dataset: { action }, disabled: false,
    addEventListener(type, handler) { this.click = handler; },
  }));
  const select = { value: 'com.activision.callofduty.shooter' };
  const result = { textContent: '' };
  const calls = [];
  let timeout;
  const context = {
    document: {
      getElementById(id) { return id === 'package' ? select : result; },
      querySelectorAll() { return buttons; },
    },
    setTimeout(fn) { timeout = fn; return 1; },
    clearTimeout() {},
  };
  context.window = context;
  context.ksu = { exec(command, options, callback) { calls.push({ command, callback }); } };
  vm.runInNewContext(script, context);
  return { buttons, select, result, calls, context, timeout: () => timeout() };
}

test('sends only a selected mode command and shows the result', () => {
  const page = createPage();
  page.buttons[1].click();
  assert.equal(page.calls[0].command, 'codm-mode enable com.activision.callofduty.shooter');
  assert.equal(page.buttons[1].disabled, true);
  page.context[page.calls[0].callback](0, 'confirmed', '');
  assert.equal(page.result.textContent, 'confirmed');
  assert.equal(page.buttons[1].disabled, false);
});

test('rejects manipulated package names and does not retry a timed-out command', () => {
  const page = createPage();
  page.select.value = 'com.activision.callofduty.shooter; touch /tmp/injected';
  page.buttons[1].click();
  assert.equal(page.calls.length, 0);
  page.select.value = 'com.activision.callofduty.shooter';
  page.buttons[1].click();
  page.timeout();
  assert.equal(page.calls.length, 1);
  assert.equal(page.buttons[1].disabled, false);
  assert.match(page.result.textContent, /وضعیت/);
});

test('launch button uses the chosen COD Mobile package', () => {
  const page = createPage();
  page.select.value = 'com.garena.game.codm';
  page.buttons[3].click();
  assert.equal(page.calls[0].command, 'codm-mode launch com.garena.game.codm');
});

test('configuration button queries the selected package', () => {
  const page = createPage();
  page.select.value = 'com.garena.game.codm';
  page.buttons[4].click();
  assert.equal(page.calls[0].command, 'codm-mode config com.garena.game.codm');
});

test('session button requests automatic restoration for the chosen package', () => {
  const page = createPage();
  page.select.value = 'com.garena.game.codm';
  page.buttons[5].click();
  assert.equal(page.calls[0].command, 'codm-mode session com.garena.game.codm');
});

test('display button makes a read-only query without a game package', () => {
  const page = createPage();
  page.select.value = 'not a package';
  page.buttons.find(button => button.dataset.action === 'display').click();
  assert.equal(page.calls[0].command, 'codm-mode display');
});

test('diagnostics uses the selected game and displays a partial result', () => {
  const page = createPage();
  page.select.value = 'com.garena.game.codm';
  page.buttons.find(button => button.dataset.action === 'diagnose').click();
  assert.equal(page.calls[0].command, 'codm-mode diagnose com.garena.game.codm');
  page.context[page.calls[0].callback](1, 'گرما: وضعیت نامشخص.', '');
  assert.match(page.result.textContent, /گرما: وضعیت نامشخص/);
  assert.match(page.result.textContent, /Exit: 1/);
});
