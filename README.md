# zzoNotif

**پل سریع، سبک و امن اعلان‌ها و پیامک‌های اندروید → بله و تلگرام**

zzoNotif روی یک گوشی اندروید که همیشه در خانه و روی شارژر است نصب می‌شود و اعلان‌ها و پیامک‌های مهم (به‌خصوص کدهای تأیید) را فوراً به **بله** (مستقیم) و **تلگرام** (از طریق یک Cloudflare Worker کاملاً بی‌حافظه) می‌فرستد. گیرنده می‌تواند آیفون، مک‌بوک یا ویندوز باشد.

```
گوشی اندروید (zzoNotif)
 ├─ NotificationListenerService ─┐
 └─ SmsReceiver (OTP extractor) ─┤
                                 ├─► بله (مستقیم)  https://tapi.bale.ai/bot<TOKEN>/sendMessage
                                 └─► Cloudflare Worker (HMAC) ─► Telegram Bot API
                                        ▲ fallback خودکار به بله اگر تلگرام خطا داد
```

## ویژگی‌ها

- **سرعت**: ارسال هم‌زمان به بله و Worker، تایم‌اوت‌های سخت‌گیرانه (اتصال ۵ ثانیه، خواندن ۸ ثانیه، کل ۱۰ ثانیه)، بدون هیچ وابستگی سنگین.
- **امنیت**:
  - توکن بله، Chat ID، آدرس Worker و `RELAY_SECRET` فقط در `EncryptedSharedPreferences` (AES256-GCM) ذخیره می‌شوند؛ هیچ توکنی در کد نیست.
  - `usesCleartextTraffic="false"` و اجبار `https://` برای آدرس Worker.
  - امضای HMAC-SHA256 روی درخواست Worker: `X-Timestamp` و `X-Signature = hex(HMAC(secret, "${timestamp}.${rawBody}"))` با پنجرهٔ ±۳۰۰ ثانیه علیه Replay.
  - هیچ توکن، متن SMS یا کد OTP در Logcat چاپ نمی‌شود.
  - Worker **۱۰۰٪ بی‌حالت** است: بدون KV، D1 یا Durable Object → هیچ محدودیت نوشتن روزانهٔ Cloudflare ندارد.
- **بهینه برای باتری**: فیلتر سریع اعلان‌های جاری/گروهی/بی‌صدا، حذف تکراری‌ها در ۵ ثانیه، کش برچسب اپ‌ها در حافظه، صف آفلاین محدود (۱۰۰ آیتم، حذف خودکار بعد از ۲۴ ساعت) + `WorkManager` با backoff نمایی و قید شبکه.
- **کد تأیید (OTP)**: نرمال‌سازی ارقام فارسی (۰-۹) و عربی (٠-٩)، تشخیص کد ۴ تا ۸ رقمی نزدیک کلمات کلیدی، بدون اشتباه‌گرفتن تاریخ/مبلغ/شماره کارت/شماره تلفن. OTP در تلگرام داخل `<code>` می‌آید تا با یک لمس کپی شود.
- **رابط کاربری**: بومی، تمیز، فارسی و RTL با Material 3.

## ساختار پروژه

```
android/   اپ نیتیو Kotlin (minSdk 24, targetSdk 35) + تست‌های JUnit
worker/    Cloudflare Worker بدون وابستگی (ES modules) + تست‌های node:test
.github/workflows/build.yml   تست Worker + تست و ساخت APK + آپلود آرتیفکت/ریلیز
```

---

## ۱) ساخت ربات بله و گرفتن توکن / Chat ID

1. در بله، ربات **BotFather** (همان ربات رسمی ساخت ربات) را باز کن و با `/newbot` یک ربات بساز. توکنی که می‌دهد را کپی کن (شبیه `123456789:AA...`).
2. به ربات تازه‌ساختهٔ خودت یک پیام بده (مثلاً `/start`).
3. Chat ID را از API بله بگیر — این آدرس را در مرورگر باز کن (توکن خودت را جایگزین کن):
   ```
   https://tapi.bale.ai/bot<TOKEN>/getUpdates
   ```
   در پاسخ JSON مقدار `result[].message.chat.id` همان Chat ID توست (عدد).
4. این دو مقدار را در اپ وارد کن: «توکن ربات بله» و «Chat ID بله».

> اگر بعداً ربات را در کانال/گروهی اضافه کردی، Chat ID همان گروه/کانال (`-100...`) را بگذار.

## ۲) ربات تلگرام + استقرار Cloudflare Worker

### ۲-۱) ربات تلگرام
1. در تلگرام به **@BotFather** پیام بده: `/newbot` → توکن را بردار.
2. به ربات خودت یک پیام بده (یا آن را ادمین کانال/گروهی کن) و Chat ID را از این آدرس بگیر:
   ```
   https://api.telegram.org/bot<BOT_TOKEN>/getUpdates
   ```
   مقدار `result[].message.chat.id` (یا از @userinfobot برای چت شخصی).

### ۲-۲) استقرار Worker (بدون KV، فقط سه Secret)
پیش‌نیاز: Node.js 18+ (برای `wrangler`) و یک حساب Cloudflare (پلن رایگان کافی است).

```bash
cd worker
npx wrangler login

# Secretها را تنظیم کن (مقادیر با prompt از تو پرسیده می‌شود)
npx wrangler secret put TELEGRAM_BOT_TOKEN   # توکن ربات تلگرام
npx wrangler secret put TELEGRAM_CHAT_ID     # Chat ID تلگرام
npx wrangler secret put RELAY_SECRET         # یک کلید تصادفی ۳۲ بایتی — مثلاً: openssl rand -hex 32

npx wrangler deploy
```
خروجی deploy یک آدرس مثل `https://zzonotif-relay.<subdomain>.workers.dev` می‌دهد.

### ۲-۳) بررسی سلامت Worker
```bash
curl https://zzonotif-relay.<subdomain>.workers.dev/health
# {"ok":true,"service":"zzonotif-relay"}
```

### ۲-۴) تنظیم در اپ
- سوییچ «ارسال به تلگرام از طریق Worker» را روشن کن.
- **آدرس Worker**: همان `https://zzonotif-relay.<subdomain>.workers.dev` (بدون `/relay` انتهایی).
- **کلید مشترک RELAY_SECRET**: دقیقاً همان مقدار secret.
- دکمهٔ «تست اتصال تلگرام» را بزن؛ باید پیام تست در تلگرام بیاید.
- سوییچ «فال‌بک خودکار به بله» را روشن بگذار تا اگر Worker/تلگرام در دسترس نبود، همان پیام فوراً به بله برود.

> Worker فقط سه secret از env می‌خواند و هیچ داده‌ای ذخیره نمی‌کند (stateless). پیام‌ها فقط در حافظهٔ همان درخواست پردازش و به Telegram API پاس داده می‌شوند.

---

## ۳) نصب و راه‌اندازی اپ اندروید

### گرفتن APK
- از تب **Actions** ریپو، آخرین اجرای موفق ورک‌فلو «Build zzoNotif» → آرتیفکت **`zzonotif-debug-apk`** → فایل `app-debug.apk`.
- یا از **Releases** (تگ‌های `v*`) همان فایل `app-debug.apk` را دانلود کن.

### نصب روی گوشی (حدود ۱ دقیقه)
1. فایل APK را روی گوشی باز کن و اجازهٔ «نصب از این منبع» را بده.
2. اپ **zzoNotif** را باز کن.
3. کارت «وضعیت دسترسی‌ها»:
   - **دسترسی خواندن اعلان‌ها** → دکمه را بزن، در صفحهٔ تنظیمات اندروید گزینهٔ **zzoNotif** را روشن کن.
   - **دسترسی پیامک** → دکمه را بزن و اجازهٔ SMS را تأیید کن.
   - **معافیت از بهینه‌سازی باتری** → دکمه را بزن و «اجازه دادن» را تأیید کن.
4. در بخش «بله»: توکن و Chat ID را وارد کن و «تست اتصال بله» را بزن.
5. در بخش «تلگرام»: آدرس Worker، کلید `RELAY_SECRET` را وارد کن و «تست اتصال تلگرام» را بزن.
6. سوییچ‌های کانال را روشن کن و در پایان **«ذخیرهٔ تنظیمات»** را بزن.

### نکته‌های سازگاری گوشی‌ها
- **شیائومی/MIUI، سامسونگ، هواوی، Oppo**: علاوه بر معافیت باتری، در تنظیمات گوشی گزینهٔ **Autostart / اجرای خودکار** را برای zzoNotif روشن کن و Battery را روی **Unrestricted** بگذار تا سرویس اعلان‌ها پس از ری‌استارت یا پاک‌شدن از RAM متوقف نشود.
- بعضی ROMها پس از به‌روزرسانی اپ، دسترسی Notification Access را باید دوباره تأیید کنی.
- اپ فقط SMS معمولی را می‌بیند؛ RCS/پیام‌های داخل اپ‌ها از مسیر اعلان‌ها می‌آیند (اگر اعلانشان فعال باشد).

## ۴) فیلترها و تنظیمات

| تنظیم | کار |
|---|---|
| ارسال همهٔ پیام‌ها به بله | کانال اصلی بله؛ هر پیام (پیامک و اعلان) مستقیم به بله می‌رود. |
| فال‌بک خودکار به بله | اگر Worker/تلگرام خطا داد و توکن/چت‌آیدی بله ذخیره شده باشد، همان پیام فوراً با نشان «↩️ فال‌بک» به بله می‌رود — حتی اگر کانال اصلی بله خاموش باشد. |
| نادیده‌گرفتن اعلان‌های جاری/گروهی/بی‌صدا | اعلان‌های Ongoing، Group Summary، نوتیفیکیشن پیشرفت (دانلود/تایمر) و اعلان‌های بی‌صدا با اولویت پایین حذف می‌شوند. |
| محدودهٔ ارسال | «همه (پیامک + اعلان‌ها)» یا «فقط پیامک». |
| فقط پیامک‌های دارای OTP | اگر روشن باشد، فقط پیامک‌هایی ارسال می‌شوند که کد تأیید در آن‌ها پیدا شود. |
| پنهان‌کردن پیش‌نمایش در تاریخچه | در «فعالیت اخیر» فقط وضعیت و فرستنده دیده می‌شود، نه متن پیام. |
| فیلتر اپ‌ها | لیست مسدود یا لیست مجاز (فقط اعلان‌ها)؛ جست‌وجوی نام اپ و تیک زدن. |

تاریخچهٔ محلی ۳۰ مورد آخر را نگه می‌دارد و مانند تنظیمات در حافظهٔ رمزنگاری‌شده است.

## ۵) اجرای تست‌ها و ساخت از سورس

```bash
# تست‌های Worker (بدون npm install — فقط Node 22+)
cd worker && node --test test/*.test.js

# تست‌های واحد اندروید (JUnit) و ساخت APK
cd android && ./gradlew testDebugUnitTest assembleDebug
# خروجی: android/app/build/outputs/apk/debug/app-debug.apk
```
نیاز: JDK 17، Android SDK Platform 35 + Build-Tools 35.

### ریلیز امضاشده (اختیاری)
APK آرتیفکت CI با کلید **debug** امضا می‌شود و مستقیماً قابل نصب است. برای ریلیز رسمی، keystore خودت را بساز و در `android/app/build.gradle.kts` یک `signingConfigs.release` (با مقادیر از متغیرهای محیطی/سکرت‌های CI) اضافه کن:
```bash
keytool -genkeypair -keystore zzonotif-release.jks -storepass <PASS> -alias zzonotif \
  -keypass <PASS> -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=zzoNotif"
```

## ۶) ورک‌فلو CI
فایل ورک‌فلو در `ci/build.yml` نگه داشته شده است (اتصال GitHub این پروژه اجازهٔ پوش مستقیم فایل‌های `.github/workflows/` را نمی‌دهد). برای فعال‌کردن CI، آن را به مسیر استاندارد کپی کن و پوش کن:

```bash
mkdir -p .github/workflows
cp ci/build.yml .github/workflows/build.yml
git add .github/workflows/build.yml && git commit -m "ci: enable build workflow" && git push
```

ورک‌فلو شامل این دو Job است:
- **worker**: `node --test test/*.test.js`
- **android**: `testDebugUnitTest` → `assembleDebug` → آپلود آرتیفکت `zzonotif-debug-apk` → روی تگ‌های `v*` پیوست فایل به GitHub Release.

## ۷) API ورکر (برای مرجع)

- `GET /health` → `200 {"ok":true,"service":"zzonotif-relay"}`
- `POST /relay`
  - هدرها: `X-Timestamp` (ثانیهٔ یونیکس)، `X-Signature` = hex HMAC-SHA256 با کلید `RELAY_SECRET` روی رشتهٔ `${timestamp}.${rawBody}`
  - بدنه (JSON، حداکثر ۱۶KB): `{ "source": "sms"|"notification", "appName": "...", "title": "...", "text": "...", "otp": "123456"|null, "timestamp": 1730000000000 }`
  - پاسخ‌ها: `200 {"ok":true}`، `401` (امضا/زمان نامعتبر)، `413` (حجم زیاد)، `400` (JSON/فیلد نامعتبر)، `502` (خطای تلگرام) — بدون افشای توکن یا stack trace.

## امنیت در یک نگاه
- هیچ secretی در ریپو یا در `BuildConfig` نیست؛ همه چیز در `EncryptedSharedPreferences` دستگاه است.
- درخواست Worker با HMAC و timestamp امضا می‌شود؛ Worker فقط `https://` و پنجرهٔ ۵ دقیقه‌ای را می‌پذیرد.
- اپ با `usesCleartextTraffic="false"` فقط HTTPS حرف می‌زند و آدرس Worker را قبل از ذخیره بررسی می‌کند.
- سرویس اعلان‌ها و گیرندهٔ پیامک هیچ محتوایی را log نمی‌کنند.
- `allowBackup="false"` تا داده‌های رمزنگاری‌شده در بکاپ ابری جابه‌جا نشوند.
