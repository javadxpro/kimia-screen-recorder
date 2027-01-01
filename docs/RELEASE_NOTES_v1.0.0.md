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
> مسیر انتشار: کلیدت را یک بار در GitHub Secrets ثبت کن (راهنما پایین صفحه و در `docs/BUILD.md`) ← GitHub Actions نسخه‌ی **امضاشده** (`app-release.apk`) می‌سازد ← آرتی‌فکت امضاشده را دانلود و به همین صفحه ضمیمه کن ← روی **Publish** بزن.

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

### انتشار این نسخه (امضای خودکار با کلید خودت در CI)

از این نسخه، GitHub Actions ریلیز را **با کلید شخصی تو** امضا می‌کند؛ کلید و رمزها فقط در
GitHub Secrets نگهداری می‌شوند و هیچ‌وقت داخل مخزن قرار نمی‌گیرند:

1. **کلیدت را یک بار بساز** (اگر نداری) و حتماً نسخه‌ی پشتیبان نگه دار — آپدیت‌های بعدی باید با همان کلید امضا شوند:

   ```bash
   keytool -genkeypair -v -keystore kimia.keystore -alias kimia \
     -keyalg RSA -keysize 2048 -validity 10000
   ```

2. **چهار Secret** را در مسیر Settings ← Secrets and variables ← Actions اضافه کن (دستور ساخت مقدار base64 برای ویندوز/لینوکس/مک در [`docs/BUILD.md`](https://github.com/javadxpro/kimia-screen-recorder/blob/arena/5cceb77f-kimia-screen-recorder/docs/BUILD.md)):
   - `RELEASE_KEYSTORE_BASE64` — محتوای base64 فایل کلید
   - `RELEASE_KEYSTORE_PASSWORD` — رمز فایل کلید
   - `RELEASE_KEY_ALIAS` — نام مستعار کلید (مثلاً `kimia`)
   - `RELEASE_KEY_PASSWORD` — رمز کلید

3. CI حالا فقط نسخه‌ی **امضاشده** می‌سازد (دیگر APK دیباگ ساخته نمی‌شود)، امضا را هم با `apksigner` بررسی می‌کند و خروجی می‌دهد: آرتی‌فکت `kimia-screen-recorder-signed-release-apk` با فایل `app-release.apk` — **قابل نصب مستقیم، بدون امضای دستی**. اگر حتی یکی از Secretها نباشد، بیلد با خطای واضح متوقف می‌شود تا APK بدون امضا تولید نشود.
4. **انتشار:** آرتی‌فکت امضاشده را دانلود کن، به همین صفحه ضمیمه کن و روی **Publish release** بزن.

### سازگاری و محدودیت شناخته‌شده

- Android 10 (API 29) و بالاتر؛ سازگار با Android 13؛ روت و اینترنت لازم نیست.
- پخش فایل‌های ضبط‌شده در برخی پخش‌کننده‌های سخت‌گیر (مثل بعضی گالری‌ها) هنوز در دست بررسی است؛ فایل‌ها در Google Photos پخش می‌شوند.

---

## 🇬🇧 English (summary)

High-performance Android screen recorder: `MediaProjection` + `MediaCodec` hardware encoding, mic + system audio, live measured stats with adaptive bitrate/FPS degradation under thermal/CPU pressure, EN/FA (RTL/LTR) UI, recordings library with real thumbnails/search/sort, countdown, auto-stop, keep-awake, collapsible overlay. No root, no INTERNET permission, Android 10+ (API 29), Android 13 compatible.

> ⚠️ **This release page is a draft with no file attached — on purpose.** GitHub Actions signs the release APK automatically with the owner's keystore held only in GitHub Secrets (setup guide in `docs/BUILD.md`): download the signed artifact (`app-release.apk`), attach it here, then publish. Keep the keystore backed up — future updates must be signed with the same key.
