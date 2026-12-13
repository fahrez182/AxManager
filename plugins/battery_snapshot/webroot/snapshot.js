'use strict';
(() => {
    const byId = id => document.getElementById(id);
    const before = byId('before'), after = byId('after'), reset = byId('reset');
    const notice = byId('notice');
    const empty = 'هنوز ثبت نشده', unknown = 'نامشخص';
    const format = new Intl.NumberFormat('fa', { maximumFractionDigits: 1 });
    const signed = new Intl.NumberFormat('fa', { maximumFractionDigits: 1, signDisplay: 'exceptZero' });
    const statuses = new Map([[2, 'در حال شارژ'], [3, 'در حال تخلیه'], [4, 'در حال شارژ نیست'], [5, 'شارژ کامل']]);
    const sources = new Map([['ac', 'شارژر برق'], ['usb', 'USB'], ['wireless', 'شارژ بی‌سیم'], ['dock', 'داک'], ['battery', 'باتری']]);
    let initial = null, latest = null, busy = false, sequence = 0;

    function within(value, min, max) { return Number.isFinite(value) && value >= min && value <= max; }
    function parse(output) {
        const data = JSON.parse(output);
        const percent = within(data.percent, 0, 100) ? data.percent : null;
        const temp = within(data.temperatureTenths, -400, 1000) ? data.temperatureTenths / 10 : null;
        if (percent === null && temp === null) throw new Error('No battery readings');
        return { percent, temp, status: statuses.get(data.status), source: sources.get(data.source), at: new Date() };
    }

    function describe(snapshot) {
        if (!snapshot) return empty;
        return [
            'زمان ثبت: ' + snapshot.at.toLocaleTimeString('fa'),
            'شارژ: ' + (snapshot.percent === null ? unknown : format.format(snapshot.percent) + '٪'),
            'دمای باتری: ' + (snapshot.temp === null ? unknown : format.format(snapshot.temp) + ' درجهٔ سانتی‌گراد'),
            'وضعیت شارژ: ' + (snapshot.status ?? unknown),
            'منبع برق: ' + (snapshot.source ?? unknown),
        ].join('\n');
    }

    function render() {
        before.disabled = busy;
        after.disabled = busy || !initial;
        reset.disabled = busy || !initial;
        byId('first').textContent = describe(initial);
        byId('second').textContent = describe(latest);
        byId('change-card').hidden = !latest;
        if (!latest) return;
        function delta(key, unit) {
            if (initial[key] === null || latest[key] === null) return unknown;
            const change = Math.round((latest[key] - initial[key]) * 10) / 10;
            return signed.format(change) + ' ' + unit;
        }
        byId('change').textContent = 'شارژ: ' + delta('percent', 'واحد درصد') +
            '\nدمای باتری: ' + delta('temp', 'درجهٔ سانتی‌گراد');
    }

    function capture(isInitial) {
        if (busy || (!isInitial && !initial)) return;
        if (typeof window.ksu?.exec !== 'function') {
            notice.textContent = 'این افزونه را در AxManager باز کن.';
            return;
        }
        busy = true;
        render();
        notice.textContent = 'در حال خواندن وضعیت باتری…';
        const callback = 'axBatterySnapshot' + (++sequence);
        const timer = setTimeout(() => finish('پاسخی دریافت نشد. دوباره تلاش کن.'), 10000);
        function finish(message) {
            clearTimeout(timer);
            delete window[callback];
            busy = false;
            notice.textContent = message;
            render();
        }
        window[callback] = (code, stdout, stderr) => {
            if (code !== 0) {
                finish(stderr?.trim() === 'battery_frozen'
                    ? 'اندروید به‌روزرسانی داده‌های باتری را متوقف کرده است.'
                    : 'خواندن وضعیت باتری ممکن نشد. وضعیت سرویس AxManager را بررسی کن.');
                return;
            }
            try {
                const snapshot = parse(stdout);
                if (isInitial) {
                    initial = snapshot;
                    latest = null;
                } else {
                    latest = snapshot;
                }
                finish('وضعیت باتری ثبت شد.');
            } catch {
                finish('پاسخ باتری قابل خواندن نبود.');
            }
        };
        try { window.ksu.exec('ax-battery-snapshot', '{}', callback); }
        catch { finish('ارتباط با سرویس AxManager برقرار نشد.'); }
    }

    before.addEventListener('click', () => capture(true));
    after.addEventListener('click', () => capture(false));
    reset.addEventListener('click', () => {
        initial = latest = null;
        notice.textContent = 'برای شروع، وضعیت اولیه را ثبت کن.';
        render();
    });
})();
