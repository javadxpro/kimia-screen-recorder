# KIMIA Screen Recorder — نسخه ۱.۰.۰ (v1.0.0)

## 📱 توضیحات برای کاربران

**صفحه‌نمایش گوشی‌ات را ضبط کن؛ بدون روت، بدون تبلیغات، و طوری که بازی‌ات لگ نگیرد.**

کیمیا یک ضبط‌کننده‌ی صفحه برای اندروید است؛ ساخته‌شده برای گیمرها و همه‌ی کسانی که
می‌خواهند از صفحه‌ی گوشی فیلم بگیرند. بازی یا برنامه‌ای را ضبط کن، هم‌زمان صدای خودت یا
صدای بازی را هم داشته باش، و بگذار برنامه خودش کیفیت ضبط را طوری تنظیم کند که بازی‌ات
روان بماند. کاملاً فارسی، بدون نیاز به روت، بدون تبلیغات و بدون اینترنت.

- 🎮 **بازی اول، ضبط دوم:** اگر گوشی داغ کند، کیمیا کیفیت ضبط را کم می‌کند تا بازی لگ نگیرد.
- 🎤 **صدای کامل:** میکروفون، صدای بازی، هر دو، یا بدون صدا — انتخاب با توست.
- 📊 **آمار واقعی حین ضبط:** سرعت ضبط، دما و مصرف حافظه را زنده ببین؛ عددها اندازه‌گیری واقعی‌اند.
- 🗂️ **کتابخانه‌ی ضبط‌ها:** بندانگشتی واقعی، جست‌وجو و مرتب‌سازی؛ فیلم‌ها در پوشه‌ی `Movies/KIMIA` ذخیره می‌شوند.
- 🔒 **حریم خصوصی:** بدون اینترنت، بدون تبلیغات، بدون حساب کاربری؛ فیلم‌هایت روی گوشی خودت می‌مانند.

**شروع در ۳۰ ثانیه:** پروفایل را انتخاب کن ← دکمه‌ی قرمز ضبط را بزن ← اجازه‌ی ضبط صفحه را تأیید کن ← ضبط شروع شد!
توضیحات کامل کاربری (آموزش، مجوزها و پرسش‌های پرتکرار): [`docs/USER_DESCRIPTION.md`](https://github.com/javadxpro/kimia-screen-recorder/blob/arena/5cceb77f-kimia-screen-recorder/docs/USER_DESCRIPTION.md)

🇬🇧 *Record your screen — no root, no ads, and without lagging your game. KIMIA is a
performance-first Android screen recorder with live measured stats, adaptive quality under
heat/CPU pressure, mic + in-game audio, and a Persian/English UI. No INTERNET permission;
recordings stay on your device.*

> ⚠️ **توجه ناشر (قبل از انتشار): این صفحه فعلاً پیش‌نویس (Draft) است و هیچ فایلی به آن ضمیمه نشده — به عمد.**
> فایل APK ساخته‌شده در CI بدون امضا است و اندروید آن را نصب نمی‌کند.
> مسیر انتشار: فایل بدون امضا را از CI دانلود کن ← با کلید خودت امضا کن ← فایل امضاشده را به همین صفحه ضمیمه کن ← روی **Publish** بزن. (مراحل کامل پایین صفحه آمده است.)

## 🇮🇷 فارسی — جزئیات فنی این نسخه

### قابلیت‌ها

- ضبط صفحه با `MediaProjection` و `MediaCodec` (رمزگذار سخت‌افزاری) — **بدون نیاز به روت**
- ضبط صدای میکروفون و صدای سیستم (از Android 10 به بالا)
- **عملکرد در اولویت:** آمار زنده‌ی واقعی حین ضبط (FPS ضبط، بیت‌ریت، فریم‌های از دست‌رفته، دمای CPU، مصرف RAM) و کاهش تطبیقی خودکار کیفیت زیر فشار حرارتی/CPU — همه‌ی اعداد اندازه‌گیری واقعی‌اند، نه نمایشی
- رابط کاربری فارسی و انگلیسی (راست‌چین/چپ‌چین)، سازگار با Android 13
- کتابخانه‌ی ضبط‌ها: بندانگشتی واقعی از روی فایل، جست‌وجو، مرتب‌سازی (جدیدترین/قدیمی‌ترین/بزرگ‌ترین/نام)، پخش، اشتراک‌گذاری و حذف
- شمارش معکوس قابل تنظیم پیش از ضبط، توقف خودکار پس از مدت مشخص، بیدار نگه‌داشتن گوشی حین ضبط، و هشدار کمبود فضای ذخیره‌سازی
- دکمه‌ی شناور (Overlay) جمع‌شونده، کنترل از منوی اعلان
- بدون دسترسی اینترنت؛ ذخیره در `Movies/KIMIA` با MediaStore (بدون مجوز ذخیره‌سازی)

### نصب و امضا با کلید شخصی

1. **دانلود نسخه‌ی بدون امضا از CI:** آرتی‌فکت
   [`kimia-screen-recorder-release-unsigned-apk`](https://github.com/javadxpro/kimia-screen-recorder/actions/runs/52514099275/artifacts)
   (حجم: ۳٬۱۳۴٬۴۳۹ بایت) — داخل آن فایل `app-release-unsigned.apk` است.
2. **ساخت کلید امضا (فقط یک بار):** از کلیدت نسخه‌ی پشتیبان بگیر؛ اگر گم شود، آپدیت‌های بعدی با کلید جدید روی گوشی نصب نمی‌شوند.

   ```bash
   keytool -genkeypair -v -keystore kimia.keystore -alias kimia \
     -keyalg RSA -keysize 2048 -validity 10000
   ```

3. **هم‌ترازی (align) و امضا:**

   ```bash
   zipalign -p -f 4 app-release-unsigned.apk kimia-aligned.apk
   apksigner sign --ks kimia.keystore --ks-key-alias kimia \
     --out kimia-screen-recorder-v1.0.0.apk kimia-aligned.apk
   apksigner verify --verbose kimia-screen-recorder-v1.0.0.apk
   ```

4. **انتشار:** فایل امضاشده را («Edit» همین ریلیز) به‌عنوان دارایی (asset) ضمیمه کن، فایل‌های بدون امضا را ضمیمه نکن، و در پایان روی **Publish release** بزن.

### سازگاری و محدودیت شناخته‌شده

- Android 10 (API 29) و بالاتر؛ سازگار با Android 13؛ روت و اینترنت لازم نیست.
- پخش فایل‌های ضبط‌شده در برخی پخش‌کننده‌های سخت‌گیر (مثل بعضی گالری‌ها) هنوز در دست بررسی است؛ فایل‌ها در Google Photos پخش می‌شوند.

---

## 🇬🇧 English (summary)

High-performance Android screen recorder: `MediaProjection` + `MediaCodec` hardware encoding, mic + system audio, live measured stats with adaptive bitrate/FPS degradation under thermal/CPU pressure, EN/FA (RTL/LTR) UI, recordings library with real thumbnails/search/sort, countdown, auto-stop, keep-awake, collapsible overlay. No root, no INTERNET permission, Android 10+ (API 29), Android 13 compatible.

> ⚠️ **This release page is a draft with no file attached — on purpose.** The CI build is an *unsigned* APK (`app-release-unsigned.apk`) and Android will not install it. Download it from the CI artifact linked above, align + sign it with your own keystore (`zipalign` → `apksigner sign` → `apksigner verify`), attach the signed APK to this release, then publish. Keep your keystore backed up — future updates must be signed with the same key.
