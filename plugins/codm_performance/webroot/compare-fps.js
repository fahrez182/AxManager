'use strict';

(() => {
  const form = document.getElementById('compare-fps');
  const result = document.getElementById('compare-result');
  const reportBox = document.getElementById('compare-report-box');
  const report = document.getElementById('compare-report');
  const fields = ['currentFirst', 'currentSecond', 'lowerFirst', 'lowerSecond'];

  function parseFps(value) {
    const digits = value.trim()
      .replace(/[۰-۹]/g, digit => String(digit.charCodeAt(0) - '۰'.charCodeAt(0)))
      .replace(/[٠-٩]/g, digit => String(digit.charCodeAt(0) - '٠'.charCodeAt(0)));
    return /^[0-9]{1,3}$/.test(digits) ? Number(digits) : NaN;
  }

  function clearResult() {
    result.textContent = '';
    report.value = '';
    reportBox.hidden = true;
  }

  form.addEventListener('input', clearResult);
  form.elements.namedItem('mode').addEventListener('change', () => {
    fields.forEach(name => { form.elements.namedItem(name).value = ''; });
    clearResult();
  });
  form.addEventListener('submit', event => {
    event.preventDefault();
    clearResult();
    const inputs = fields.map(name => form.elements.namedItem(name));
    const values = inputs.map(input => parseFps(input.value));
    const invalid = values.findIndex(Number.isNaN);
    if (invalid !== -1) {
      result.textContent = 'در هر چهار کادر کمترین FPS را با عدد صحیح بین ۰ و ۹۹۹ وارد کنید.';
      inputs[invalid].focus();
      return;
    }

    const current = values.slice(0, 2);
    const lower = values.slice(2, 4);
    let recommendation = 'نتیجهٔ قطعی نیست؛ بازه‌ها هم‌پوشانی دارند. با شرایط یکسان دوباره امتحان کنید.';
    if (Math.min(...lower) > Math.max(...current)) {
      recommendation = 'در هر دو آزمون، کیفیت پایین‌تر کمترین FPS بالاتری داشت.';
    } else if (Math.min(...current) > Math.max(...lower)) {
      recommendation = 'در هر دو آزمون، کیفیت فعلی کمترین FPS بالاتری داشت.';
    }

    const mode = form.elements.namedItem('mode').value === 'br' ? 'بتل رویال' : 'مولتی‌پلیر';
    result.textContent = recommendation;
    report.value = [
      'دو پیشنهاد کوتاه برای کاهش افت فریم کالاف موبایل بده. فقط از اعداد زیر استفاده کن و سایر علت‌ها را به‌عنوان احتمال مطرح کن.',
      `حالت: ${mode}`,
      `کمترین FPS دو آزمون در کیفیت فعلی: ${current.join('، ')}`,
      `کمترین FPS دو آزمون در کیفیت یک پله پایین‌تر: ${lower.join('، ')}`,
      recommendation,
    ].join('\n');
    reportBox.hidden = false;
  });
})();
