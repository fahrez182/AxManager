<!-- coderabbit-ai-generated:v1 -->

# ساخت و نصب AxManager از GitHub

در مخزن GitHub وارد **Actions → Build AxManager APK → Run workflow** شوید و شاخهٔ `codespace-silver-garbanzo-gxpq7wwx6jg5h9x9` را انتخاب کنید.

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:dcf23e6386bec615e616d033a0d94e7387a8d8473745161ea809a247a732085a -->

- **debug**: بدون Secret همچنان کلید آزمایشی تازه در هر اجرا ساخته می‌شود. برای داشتن امضای ثابت در اجراهای بعدی، هر چهار Secret زیر را در **Settings → Secrets and variables → Actions** تنظیم کنید. از یک کلید اختصاصی Debug استفاده کنید و کلید Release را به آن ندهید:

  | نام | مقدار |
  |---|---|
  | `AXMANAGER_DEBUG_SIGNING_KEY_BASE64` | محتوای Base64 فایل keystore اختصاصی Debug |
  | `AXMANAGER_DEBUG_STORE_PASSWORD` | رمز keystore |
  | `AXMANAGER_DEBUG_KEY_ALIAS` | نام alias کلید |
  | `AXMANAGER_DEBUG_KEY_PASSWORD` | رمز کلید |

  اگر فقط بخشی از این چهار Secret تنظیم شود ساخت متوقف می‌شود. برای ایجاد کلید جدید می‌توانید خارج از مخزن `keytool -genkeypair -keystore axmanager-debug.keystore -storetype JKS -alias axmanager-debug -keyalg RSA -keysize 2048 -validity 10000` را اجرا کنید. `keytool` رمز را از شما می‌پرسد. محتوای `base64 -w 0 axmanager-debug.keystore` را فقط در Secret مربوط قرار دهید و کلید و رمزها را در جای امن نگه دارید؛ آن‌ها را داخل مخزن یا گفتگو نفرستید. پس از موفقیت، `AxManager-debug` را از Artifacts دانلود و APK داخل آن را نصب کنید. نصب روی نسخهٔ قبلی فقط با امضای سازگار ممکن است؛ پیش از هر حذف از اطلاعات موردنیاز پشتیبان بگیرید.

<!-- /coderabbit-ai-generated:v1 -->
- **release**: خروجی بهینه‌شدهٔ ARM64 با کلید خودتان است. در **Settings → Secrets and variables → Actions** چهار Secret زیر را ایجاد کنید و سپس نوع ساخت `release` را انتخاب کنید:

  | نام | مقدار |
  |---|---|
  | `AXMANAGER_SIGNING_KEY_BASE64` | محتوای Base64 فایل keystore، نه مسیر فایل |
  | `AXMANAGER_STORE_PASSWORD` | رمز keystore |
  | `AXMANAGER_KEY_ALIAS` | نام alias کلید |
  | `AXMANAGER_KEY_PASSWORD` | رمز کلید |

  کلید و رمزها را فقط در GitHub Secrets وارد کنید و نسخهٔ پشتیبان کلید را نگه دارید. برای به‌روزرسانی نصب قبلی باید از امضای سازگار با آن استفاده کنید. اگر کلید قبلی در دسترس نیست، کلید جدید فقط برای نصب تازه مناسب است.

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:0812138c4f94aebf614cade94a6ffd38aed6ebdb67104485530b88b4d6f80052 -->

## اگر گوشی گفت بسته معتبر نیست

گوشی را با USB و اشکال‌زدایی USB به رایانه وصل کن. با JDK و ابزارهای Android SDK در رایانه، این فرمان را در ریشهٔ مخزن اجرا کن:

```bash
python3 tools/verify_apk_identity.py ./AxManager-Codespace-ARM64-test.apk --device
```

فرمان فقط APK نصب‌شده را برای مقایسهٔ امضا و شماره نسخه می‌خواند. روی گوشی نصب یا حذف انجام نمی‌دهد. اگر دو امضا متفاوت باشند، برای نصب روی نسخهٔ موجود به کلید اصلی همان نسخه نیاز داری؛ داشتن APK قدیمی برای بررسی کافی است، اما برای امضا کافی نیست. اگر اصلاً AxManager نصب نیست، متن کامل خطای نصب را برای بررسی نگه دار.

APK دارای نام بستهٔ `frb.axeron.manager` است.

<!-- /coderabbit-ai-generated:v1 --> گردش‌کار امضا، وجود ورودی اجرای برنامه، و ABI را پیش از بارگذاری بررسی می‌کند. چهار فایل بومی خراب شاخه در مخزن برای بازیابی باقی می‌مانند؛ در APK بسته نمی‌شوند. قابلیت‌های وابسته به آن‌ها، از جمله تغییرات گرافیکی قدیمی، در این خروجی ارائه نمی‌شوند. بررسی وضعیت گرمای گوشی و مسیر افزونهٔ حالت بازی در برنامه وجود دارند. افزونه را جداگانه در AxManager نصب کنید.
