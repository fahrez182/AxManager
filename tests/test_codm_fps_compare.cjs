const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const script = fs.readFileSync(path.join(__dirname, '../plugins/codm_performance/webroot/compare-fps.js'), 'utf8');

function compare(values, mode = 'br') {
  const listeners = {};
  const fields = Object.fromEntries(['currentFirst', 'currentSecond', 'lowerFirst', 'lowerSecond']
    .map((name, i) => [name, { value: values[i], focus() { this.focused = true; } }]));
  const modeField = { value: mode, addEventListener(_type, fn) { this.change = fn; } };
  const result = {};
  const report = {};
  const reportBox = { hidden: true };
  const elements = {
    'compare-fps': {
      elements: { namedItem: name => name === 'mode' ? modeField : fields[name] },
      addEventListener: (type, listener) => { listeners[type] = listener; },
    },
    'compare-result': result,
    'compare-report': report,
    'compare-report-box': reportBox,
  };
  vm.runInNewContext(script, { document: { getElementById: id => elements[id] } });
  let prevented = false;
  listeners.submit({ preventDefault: () => { prevented = true; } });
  assert.equal(prevented, true);
  return { fields, result, report, reportBox, modeField };
}

test('recommends lower graphics when both trials beat current quality; accepts Persian and Arabic digits', () => {
  const page = compare(['۶۰', '٦١', '٨٣', '۸۴']);
  assert.match(page.result.textContent, /کیفیت پایین‌تر/);
  assert.match(page.report.value, /بتل رویال/);
  assert.match(page.report.value, /60، 61/);
  assert.match(page.report.value, /83، 84/);
  assert.equal(page.reportBox.hidden, false);
});

test('keeps current graphics if both of its samples are better', () => {
  const page = compare(['120', '110', '90', '95'], 'mp');
  assert.match(page.result.textContent, /کیفیت فعلی کمترین FPS بالاتری داشت/);
  assert.match(page.report.value, /مولتی‌پلیر/);
});

test('overlapping or equal measurements do not produce a winner', () => {
  for (const values of [['60', '90', '85', '92'], ['90', '90', '90', '90']]) {
    assert.match(compare(values).result.textContent, /نتیجهٔ قطعی نیست/);
  }
});

test('incomplete and invalid measurements cannot produce a report', () => {
  for (const value of ['', '90.5', '-1', '1e2', '1000']) {
    const page = compare(['60', value, '83', '84']);
    assert.equal(page.fields.currentSecond.focused, true);
    assert.equal(page.reportBox.hidden, true);
    assert.equal(page.report.value, '');
  }
});

test('switching game modes clears the previous mode’s samples and report', () => {
  const page = compare(['60', '61', '83', '84']);
  page.modeField.change();
  assert.ok(Object.values(page.fields).every(input => input.value === ''));
  assert.equal(page.reportBox.hidden, true);
  assert.equal(page.report.value, '');
});
