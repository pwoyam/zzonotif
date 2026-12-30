<h1 align="center">zzoNotif</h1>

<p align="center">
  <b>نوتیفیکیشن، پیامک و کدهای یک‌بارمصرف گوشی اندرویدت رو مستقیم و بدون نیاز به سرور یا فیلترشکن بفرست به بله!</b>
</p>

<p align="center">
  <a href="https://github.com/pwoyam/zzonotif/releases/latest">
    <img alt="Latest Release" src="https://img.shields.io/github/v/release/pwoyam/zzonotif?style=for-the-badge&color=2ea44f&label=Release">
  </a>
  <a href="https://github.com/pwoyam/zzonotif/releases/download/v1.2.1/zzonotif-v1.2.1.apk">
    <img alt="Download APK v1.2.1" src="https://img.shields.io/badge/APK-v1.2.1_~2_MB-brightgreen?style=for-the-badge&logo=android&logoColor=white">
  </a>
  <a href="LICENSE">
    <img alt="License: MIT" src="https://img.shields.io/badge/License-MIT-blue?style=for-the-badge">
  </a>
</p>

<p align="center">
  یک گوشی اندروید (مثلاً گوشی قدیمی که همیشه به شارژر وصله) رو می‌ذاری کنار و zzoNotif رو نصب می‌کنی.
  از این به بعد اعلان‌های مهم، پیامک‌ها و کدهای تأیید مستقیم می‌آن توی بله — روی آیفون، مک یا ویندوزت.
</p>

---

## ✨ ویژگی‌ها

- **📨 مستقیم به بله، بدون سرور واسطه** — اپ مستقیم به Bot API بله وصل می‌شه؛ نه سرور شخصی می‌خواد، نه فیلترشکن.
- **🔐 تشخیص خودکار کدهای تأیید (OTP)** — هم فارسی هم انگلیسی؛ ارقام فارسی/عربی رو هم می‌شناسه و کد رو توی یک خط جدا و واضح می‌فرسته.
- **🛡️ رمزنگاری محلی AES-256-GCM + صف آفلاین** — توکن، Chat ID و پیام‌های در صف (تا ۱۰۰ پیام، ۲۴ ساعت) روی خود گوشی رمزنگاری‌شده ذخیره می‌شن.
- **🪶 سبک و کم‌مصرف** — فقط حدود **۲ مگابایت**؛ بهینه برای باتری و اجرای همیشگی در پس‌زمینه.
- **🎯 فیلتر اپ‌ها و جلوگیری از ارسال تکراری** — فقط اپ‌های دلخواهت رو رد کن یا مسدود کن؛ پیام تکراری دو بار نمی‌آد.
- **📩 پیامک کامل و بدون کوتاه‌شدن** — پیام بلند به چند بخش ترتیبی تقسیم می‌شه تا هیچ بخشی از پیامک بانکی جا نمونه.
- **🌙 رابط فارسی و راست‌به‌چپ با حالت شب** — سه تب ساده: خانه، فیلترها، تاریخچه.

---

## 🚀 راهنمای نصب و راه‌اندازی (قدم‌به‌قدم، بدون کدنویسی!)

کل کار حدود ۵ دقیقه طول می‌کشه و به هیچ ترمینال یا دانش فنی نیاز نداری.

### قدم ۱ — دانلود و نصب اپ

1. از بخش [**Releases**](https://github.com/pwoyam/zzonotif/releases/latest) فایل [`zzonotif-v1.2.1.apk`](https://github.com/pwoyam/zzonotif/releases/download/v1.2.1/zzonotif-v1.2.1.apk) رو دانلود کن (حجم حدود ۲ مگابایت، امضاشده).
2. فایل رو روی گوشی باز کن. اگه اندروید اجازهٔ نصب نداد، گزینهٔ **«نصب از منابع ناشناس»** (Install unknown apps) رو برای برنامه‌ای که فایل رو باز می‌کنه (مرورگر یا Files) روشن کن و دوباره روی APK بزن.
3. ممکنه **Play Protect** پیام بده که این برنامه از گوگل‌پلی نیامده؛ روی **More details ← Install anyway** بزن. (طبیعیه، چون از گیت‌هاب نصب می‌کنی.)

### قدم ۲ — ساخت ربات در بله (۳۰ ثانیه)

1. در بله ربات **`@BotFather`** رو باز کن.
2. دستور **`/newbot`** رو بفرست.
3. یک **اسم** و یک **یوزرنیم** (که آخرش باید `bot` باشه) انتخاب کن.
4. ربات یک **توکن** بهت می‌ده شبیه `123456789:AA...` — کپی‌اش کن و یه جا امن نگهش دار. (توکن رو به کسی نده!)

### قدم ۳ — پیدا کردن Chat ID (۱۰ ثانیه)

1. به همون ربات تازه‌ساخته‌ات **`/start`** بفرست.
2. در مرورگر گوشی یا کامپیوتر این آدرس رو باز کن و `<TOKEN>` رو با توکن خودت عوض کن:

   ```
   https://tapi.bale.ai/bot<TOKEN>/getUpdates
   ```

3. توی متن JSONی که می‌آد، دنبال **`"chat":{"id":`** بگرد؛ عددی که کنارش هست همون **Chat ID** توست.

> 💡 اگه بعداً ربات رو به یک گروه یا کانال اضافه کردی، Chat ID همون گروه/کانال رو بذار (معمولاً با `-100` شروع می‌شه).

### قدم ۴ — وصل کردن اپ به بله

1. اپ **zzoNotif** رو باز کن.
2. در کارت **«دسترسی‌ها»** این سه مورد رو یکی‌یکی فعال کن (دکمهٔ **«فعال‌سازی»**):
   - **دسترسی خواندن اعلان‌ها** → در صفحهٔ تنظیمات اندروید، **zzoNotif** رو روشن کن و برگرد.
   - **دسترسی پیامک** → اجازهٔ SMS رو بده.
   - **معافیت از بهینه‌سازی باتری** → «اجازه دادن» رو بزن.
3. در کارت **«اتصال به بله»** توکن ربات و Chat ID رو وارد کن و **«ذخیره»** رو بزن.
4. روی **«تست اتصال بله»** بزن؛ چند لحظه بعد باید یک پیام تست در بله بیاد. ✅
5. اگه برچسب بالای صفحه روی **«آماده»** با نقطهٔ سبز باشه، همه‌چیز آماده‌ست. تمام!

---

## 🎛 تب‌ها و تنظیمات

اپ سه تب ساده داره: **خانه**، **فیلترها** و **تاریخچه**.

| تنظیم (تب «فیلترها») | کار |
|---|---|
| **ارسال به بله** | کلید اصلی روشن/خاموش کردن ارسال |
| **نادیده‌گرفتن اعلان‌های جاری، گروهی و بی‌صدا** | حذف اعلان‌های دانلود/تایمر، خلاصهٔ گروه‌ها و اعلان‌های کم‌اهمیت برای کمتر شدن مصرف باتری |
| **محدودهٔ ارسال** | «همه (پیامک + اعلان‌ها)» یا «فقط پیامک» |
| **برای پیامک فقط پیام‌های دارای کد تأیید (OTP) ارسال شوند** | اگه روشن باشه، فقط پیامک‌هایی می‌آن که کد تأیید دارن |
| **پنهان‌کردن پیش‌نمایش متن در تاریخچهٔ محلی** | در تاریخچه فقط وضعیت و فرستنده دیده می‌شه، نه متن پیام |
| **فیلتر اپ‌ها (اعلان‌ها)** | «لیست مسدود» (این اپ‌ها ارسال نشوند) یا «لیست مجاز» (فقط این اپ‌ها ارسال شوند) + جست‌وجوی اسم اپ |

تغییرات این تب خودکار ذخیره می‌شن (نیاز به زدن «ذخیره» ندارن). تب **تاریخچه** هم ۳۰ مورد آخر ارسال رو با برچسب «کد تأیید» و وضعیت ✅ / ❌ / ⏳ نشون می‌ده.

---

## 🩺 رفع مشکلات رایج (FAQ)

**گوشی‌های شیائومی/ردمی، سامسونگ، هواوی یا اوپو برنامه رو می‌بندن و پیام‌ها نمی‌آد.**
علاوه بر «معافیت از بهینه‌سازی باتری» توی خود اپ، در تنظیمات گوشی این‌ها رو هم بررسی کن:
- **شیائومی/MIUI**: تنظیمات ← اپ‌ها ← zzoNotif ← **Autostart** رو روشن کن و Battery saver رو روی **No restrictions** بذار; در Recents اپ رو قفل کن (آیکن قفل).
- **سامسونگ**: تنظیمات ← اپ‌ها ← zzoNotif ← Battery ← **Unrestricted**; و در Device care ← Battery ← Background usage limits، zzoNotif رو از «Sleeping apps» خارج کن.
- **هواوی/آنر**: Phone Manager ← Protected apps ← zzoNotif رو روشن کن و در App launch دستی (Manage manually) همهٔ گزینه‌ها رو فعال کن.
- **اوپو/رئال‌می/وان‌پلاس**: Battery optimization ← **Don't optimize** و در Startup manager اجازهٔ اجرای خودکار رو روشن کن.

**کد پیامک (OTP) یا پیام‌ها نمی‌آد.** این‌ها رو به‌ترتیب چک کن:
1. برچسب بالای تب «خانه» باید **«آماده»** باشه.
2. توی کارت «اتصال به بله» روی **«تست اتصال بله»** بزن؛ اگه پیام تست نیامد، توکن و Chat ID رو دوباره بررسی کن.
3. توی تب «فیلترها»، «محدودهٔ ارسال» روی «فقط پیامک» نباشه (اگه اعلان‌ها رو هم می‌خوای)، و «فیلتر اپ‌ها» جلوی اپ موردنظر رو نگرفته باشه. حواست باشه اگه «لیست مجاز» خالیه، هیچ اعلانی ارسال نمی‌شه!
4. اگه «برای پیامک فقط پیام‌های دارای کد تأیید (OTP) ارسال شوند» روشنه، فقط پیامک‌های کددار می‌آن.
5. در برخی گوشی‌ها بعد از آپدیت اندروید یا اپ، دسترسی «خواندن اعلان‌ها» باید دوباره روشن بشه.

**آپدیت روی نسخهٔ قبلی.**
نسخه‌های رسمی تب Releases با یک کلید امضای ثابت امضا می‌شن، پس نسخهٔ جدید روی نسخهٔ رسمی قبلی بدون حذف نصب می‌شه و توکن/Chat ID و تنظیمات سر جاشون می‌مونن. اگه قبلاً نسخهٔ **debug** (از تب Actions) نصب کرده بودی، چون کلید امضاش فرق داره نصب روی اون رد می‌شه: اول نسخهٔ debug رو حذف کن، بعد نسخهٔ رسمی رو نصب کن و توکن/Chat ID رو دوباره وارد کن.

**امنیت و حریم خصوصی.**
همه‌چیز **مستقیم بین گوشی خودت و سرور بله** (`tapi.bale.ai`) رد و بدل می‌شه؛ هیچ سرور واسطه یا شخص ثالثی در کار نیست. توکن ربات، Chat ID و پیام‌های صف آفلاین فقط روی خود گوشی و با **AES-256-GCM** رمزنگاری می‌شن، هیچ متن پیام یا کدی در لاگ‌ها چاپ نمی‌شه، ارتباط فقط با HTTPS هست و بکاپ ابری هم غیرفعاله. توکن ربات رو هم مثل رمز عبور پیش خودت نگه دار.

**پیامک بانکی ناقص می‌آد؟**
نباید بیاد؛ متن پیامک کامل می‌رود و پیام‌های بلند چندبخشی و به ترتیب می‌آن (با برچسب «بخش ۱ از ...»).

**اینترنت قطع شد چی می‌شه؟**
پیام‌ها توی صف رمزنگاری‌شدهٔ گوشی می‌مونن (حداکثر ۱۰۰ مورد یا ۲۴ ساعت) و به محض برگشتن اینترنت خودکار ارسال می‌شن.

---

## 📸 اسکرین‌شات‌ها

پوشهٔ [`docs/screenshots/`](docs/screenshots/) برای عکس‌های اپ آماده شده. تا وقتی عکس‌ها اضافه نشده‌اند، اینجا هیچ لینک شکسته‌ای نیست.

<!--
وقتی عکس‌ها رو در docs/screenshots/ گذاشتی (home.png، filters.png، history.png)، این کامنت را پاک کن و به‌جاش این را بگذار:

| خانه | فیلترها | تاریخچه |
|---|---|---|
| ![خانه](docs/screenshots/home.png) | ![فیلترها](docs/screenshots/filters.png) | ![تاریخچه](docs/screenshots/history.png) |
-->

---

## 🛠 ساخت از سورس و انتشار (برای توسعه‌دهندگان)

اپ با Kotlin نیتیو نوشته شده (minSdk 24، targetSdk 35) و ساخت و تستش با Gradle است:

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
# خروجی: android/app/build/outputs/apk/debug/app-debug.apk
```

نیاز: JDK 17 و Android SDK Platform 35 + Build-Tools 35.

**ساخت کلید امضا (یک‌بار):**

```bash
./scripts/make-keystore.sh
```

سپس در GitHub مسیر **Settings ← Secrets and variables ← Actions** این چهار سکرت را تنظیم کن: `KEYSTORE_BASE64`، `KEYSTORE_PASSWORD`، `KEY_ALIAS` (مقدار `zzonotif`) و `KEY_PASSWORD`. از فایل keystore بکاپ امن بگیر؛ گم‌شدنش یعنی دیگران نمی‌توانند روی نسخهٔ قبلی آپدیت کنند.

**انتشار نسخه:** شمارهٔ نسخه را در `android/app/build.gradle.kts` هماهنگ کن، بعد تگ بزن و پوش کن:

```bash
git tag v1.2.2
git push origin main v1.2.2
```

ورک‌فلو [`.github/workflows/build.yml`](.github/workflows/build.yml) روی پوش/PR تست‌ها را اجرا و APK دیباگ را می‌سازد؛ روی تگ `v*` نسخهٔ امضاشده را می‌سازد، امضا را تأیید می‌کند و GitHub Release می‌سازد. (اگر سکرت‌ها نباشند، قبل از بیلد با خطای روشن متوقف می‌شود.)

**ساختار پروژه:**

```
android/                        اپ نیتیو Kotlin + تست‌های JUnit
.github/workflows/build.yml     CI و انتشار (تست، بیلد، امضا، Release)
scripts/make-keystore.sh        ساخت کلید امضا و راهنمای سکرت‌ها
docs/screenshots/               اسکرین‌شات‌ها برای README
```

---

## 📄 مجوز

این پروژه تحت مجوز [MIT](LICENSE) منتشر شده — استفاده، تغییر و توزیع آزاد است.
Copyright (c) 2026 Pouya (pwoyam)

---

## English Summary

**zzoNotif** forwards Android notifications, SMS, and one-time passwords (OTP codes) straight to [Bale](https://bale.ai) — lightweight (~2 MB), encrypted on-device, with **no intermediary server and no VPN needed**.

- **Direct to Bale** via the official Bot API (`tapi.bale.ai`); no relay server.
- **Automatic OTP detection** for Persian and English messages (including Persian/Arabic-Indic digits), shown on a clear separate line.
- **AES-256-GCM encryption** for stored credentials and the offline queue (up to 100 items / 24 h), built on Android Keystore.
- **App filters & dedup** so only what you care about is forwarded, once.
- **Full SMS forwarding** — long messages are split into ordered parts and never truncated.

**Quick start:** download [`zzonotif-v1.2.1.apk`](https://github.com/pwoyam/zzonotif/releases/latest) → create a bot with `@BotFather` in Bale (`/newbot`) → send `/start` and read your Chat ID from `https://tapi.bale.ai/bot<TOKEN>/getUpdates` (`result[].message.chat.id`) → enter the token + Chat ID in the app, grant notification access, SMS permission, and battery exemption → tap **«تست اتصال بله»** (Test Bale connection). When the status badge says **«آماده»** (Ready), you're done.

**License:** [MIT](LICENSE) © 2026 Pouya (pwoyam)
