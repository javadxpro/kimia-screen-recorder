# چک‌لیست واردکردن سکرت‌های امضای ریلیز — برای فردا صبح

> همه‌چیز از طرف برنامه آماده است: CI فقط نسخه‌ی **امضاشده** می‌سازد (دیگر دیباگ ساخته نمی‌شود)،
> تست‌ها سبزند و مرحله‌ی امضا فقط منتظر همین ۴ سکرت است. ران آزمایشی
> [`53187169763`](https://github.com/javadxpro/kimia-screen-recorder/actions/runs/53187169763)
> دقیقاً با خطای «سکرت نیست» متوقف شد — یعنی بقیه‌ی مسیر درست کار می‌کند.

## قدم ۰ — اگر کی‌استور نداری، یک بار بسازش

```bash
keytool -genkeypair -v -keystore kimia.keystore -alias kimia -keyalg RSA -keysize 2048 -validity 10000
```

- رمزهایی که می‌گذاری را همین‌جا یادداشت کن (قدم ۲ لازمشان داری).
- از فایل `kimia.keystore` حتماً یک نسخه‌ی پشتیبان امن نگه دار: آپدیت‌های بعدی باید با **همین** کلید امضا شوند.
- اگر `keytool` نداری: اندروید استودیو را داری؟ `keytool` داخل پوشه‌ی JBR آن هست:
  `C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe` (ویندوز)
- اسکریپت آماده هم هست (لینوکس/مک): `./scripts/prepare_signing_secrets.sh`

## قدم ۱ — خروجی base64 بگیر (یک خط)

ویندوز (PowerShell):

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("kimia.keystore")) | Set-Content release-keystore-base64.txt
```

لینوکس: `base64 -w 0 kimia.keystore > release-keystore-base64.txt` — مک: `base64 -i kimia.keystore > release-keystore-base64.txt`

## قدم ۲ — چهار سکرت را در گیت‌هاب اضافه کن

صفحه‌ی مستقیم: https://github.com/javadxpro/kimia-screen-recorder/settings/secrets/actions ← دکمه‌ی **New repository secret**

| نام سکرت | مقدارش |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | کل یک خط محتوای `release-keystore-base64.txt` |
| `RELEASE_KEYSTORE_PASSWORD` | رمز فایل کی‌استور (همان که در قدم ۰ گذاشتی) |
| `RELEASE_KEY_ALIAS` | `kimia` |
| `RELEASE_KEY_PASSWORD` | رمز کلید (اگر در قدم ۰ یکی گذاشتی، همان) |

## قدم ۳ — بیلد بگیر و تأیید کن

یکی از این راه‌ها: در گیت‌هاب به تب **Actions** برو ← ورک‌فلو «build» ← **Run workflow** (شاخه‌ی `arena/5cceb77f-kimia-screen-recorder`) — یا کافی است به من بگویی «سکرت‌ها رو وارد کردم» تا خودم ران بگیرم.

باید این سه مرحله سبز شوند: `Assemble signed release APK` ✓ ← `Verify release signature` ✓ ← `Upload signed release APK` ✓

خروجی: آرتی‌فکت **`kimia-screen-recorder-signed-release-apk`** با فایل `app-release.apk` (قابل نصب مستقیم، بدون امضای دستی).
مرحله‌ی Verify اثر انگشت SHA-256 گواهی را چاپ می‌کند؛ برای اطمینان می‌توانی با این دستور روی کی‌استور خودت مقایسه‌اش کنی:
`keytool -list -v -keystore kimia.keystore -alias kimia`

## قدم ۴ — انتشار در صفحه‌ی ریلیز

آرتی‌فکت امضاشده را دانلود کن ← به صفحه‌ی ریلیز پیش‌نویس v1.0.0 ضمیمه کن (دکمه‌ی Edit) ← **Publish release**.

## ⚠️ چند تذکر ایمنی

- رمزها و فایل کی‌استور را هیچ‌جا عمومی نگذار: نه در چت، نه در کامیت، نه در اسکرین‌شات. (`.gitignore` مخزن هم `*.keystore` را مسدود کرده است.)
- اگر سکرتی را اشتباه وارد کردی، از همان صفحه‌ی Secrets ویرایشش کن و دوباره بیلد بگیر؛ خطای CI نام سکرت مشکل‌دار را دقیق می‌گوید.
