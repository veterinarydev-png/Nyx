# Nyx

منصة Android مزدوجة تجمع بين **Nyx Messenger** و**Nyx Parental Control / Family** في تطبيق واحد، لخدمة مستخدمي المراسلة والأسر/الأوصياء. (`com.nyx.app`). الـ zip ده فيه: الملفات المرجعية + تطبيق شغال **على الجهاز بدون سيرفر** + خط البناء على GitHub Actions.

> الحالة الحالية 2026-11-02: من غير Supabase. Worker الخاص بـ Nyx منشور ومربوط بقاعدة D1 مستقلة، وتم تطبيق 9 migrations. الميزات الأساسية للشات والمجموعات وStories والبلاغات والإدارة موجودة في الكود. R2 وFirebase/FCM ما زالا يحتاجان إعدادًا خارجيًا قبل تفعيل المرفقات وPush الحقيقي. الإشراف الأسري الأساسي متاح، لكن بث الكاميرا/المايك يظل مقفولًا حتى إعداد TURN ومراقبة الاستهلاك واختبارات الموافقة. تفاصيل التغطية: `docs/04-feature-coverage.md`، وقرارات الأمان: `docs/05-security-and-admin-decisions.md`.
> تحديث النشر 2026-11-02: تم نشر Worker باسم `nyx-server` وربطه بقاعدة D1 المستقلة `nyx-db` (Region EEUR)، وتم تطبيق 9 migrations والتحقق من سجلّها. عنوان الخدمة وبيانات البنية التحتية إعداد داخلي للتطبيق، ولا تظهر للمستخدم العادي. R2 وFirebase/FCM ما زالا معطلين لحين تهيئة الخدمات. مشروعات Supabase الأخرى ليست جزءًا من Nyx.

## اللي في الـ zip

| المسار | الوظيفة |
| --- | --- |
| `docs/01-nyx-reference-v2.md` | المرجع النهائي v2 (الـ "إيه") |
| `docs/02-nyx-review-and-plan.md` | المراجعة والخطة (الـ "إزاي") |
| `docs/03-open-items.md` | التناقضات والبنود المفتوحة وقايمة المرحلة 0 |
| `docs/04-feature-coverage.md` | خريطة بند بند: إيه اتبنى وإيه ناقص ولماذا |
| `docs/05-security-and-admin-decisions.md` | حدود تسجيل الدخول والجلسات وأدوار Super Admin/Admin والإشراف الأبوي الجديد |
| `docs/06-major-features-implementation.md` | ما نُفذ في المجموعات والوسائط والبلاغات والإدارة والإشعارات ومتطلبات التشغيل |
| `docs/13-mobile-redesign-and-navigation.md` | تصميم Nyx الجديد، خريطة الشاشات، التنقل والإجراءات السياقية وروابط Figma/Canva |
| `app/` | تطبيق Kotlin + Compose + Material 3: موافقة الشروط (مؤقتة) ← ملف شخصي ← قفل PIN/بصمة ← قائمة محادثات + شات (رسائل محفوظة) + إعدادات + مسح طارئ، مع حماية شاشة إلزامية وعربي/إنجليزي RTL |
| `gradle/libs.versions.toml` | كل الإصدارات في مكان واحد |
| `.github/workflows/android.yml` | بناء APK تجريبي (debug) + اختبارات الوحدة مع كل push |
| `.github/workflows/release.yml` | بناء APK موقّع (release + R8) يدويًا |
| `.github/workflows/deploy-server.yml` | نشر السيرفر على Cloudflare يدويًا |
| `server/` | السيرفر (Worker + D1) وشرح النشر في `server/README.md` |

## إنشاء مستودع GitHub جديد

اتبع ملف `docs/11-github-first-upload.md`؛ جهزت الحزمة لتُرفع من جذر المستودع مباشرة. أنشئ مستودعًا باسم `Nyx` واجعله **Private**، ثم ارفع محتويات الحزمة إلى فرع `main`. لا ترفع ملف ZIP نفسه إلى المستودع ولا تضع أي مفاتيح أو كلمات مرور داخل Git.

بعد أول `push` سيبدأ Workflow بناء Debug APK والاختبارات تلقائيًا.

## الـ APK الموقّع (release)

1. من Codespaces ولّد مفتاح التوقيع (مرة واحدة):
   ```bash
   keytool -genkeypair -v -keystore nyx-release.jks -alias nyx \
     -keyalg RSA -keysize 4096 -validity 10000
   base64 -w0 nyx-release.jks
   ```
2. في الـ repo: Settings ← Secrets and variables ← Actions ← أضف:
   `KEYSTORE_BASE64` (ناتج base64) و `KEYSTORE_PASSWORD` و `KEY_ALIAS` (nyx) و `KEY_PASSWORD`.
3. Actions ← **Release APK (signed)** ← Run workflow ← نزّل `nyx-release-apk` (فيه الـ APK و SHA256SUMS و mapping.txt).

⚠️ احتفظ بملف `.jks` في مكانين منفصلين خارج الإنترنت. لو ضاع مش هتقدر تحدّث التطبيق على الأجهزة اللي عليها النسخة. ممنوع يتعمله commit (الـ `.gitignore` بيمنعه).

## جرّب بعد التثبيت

1. وافق على الشروط المؤقتة ← أنشئ ملفك (اسم + username) ← هتلاقي "الرسائل المحفوظة".
2. اكتب رسالة، واضغط عليها ضغطة طويلة: رد / نسخ / تفاعل / نجمة / تعديل (15 دقيقة) / حذف.
3. اضغط ضغطة طويلة على المحادثة في القايمة: تثبيت / أرشفة / كتم / رسائل مؤقتة.
4. من الإعدادات: القفل بـ PIN والبصمة، والثيم، وزرار الطوارئ.
5. نسخة الـ debug فيها زرار "+" ← "إضافة محادثة تجريبية" عشان تجرّب شكل المحادثة مع طرف تاني.
6. **حماية الشاشة:** مفعّلة دائمًا. `FLAG_SECURE` يمنع التقاط محتوى Nyx في لقطات الشاشة وتسجيل/مشاركة الشاشة على الأجهزة المدعومة، ويظهر كارت Nyx أسود في Recents. في تقسيم الشاشة يظل جزء Nyx محميًا حتى لو التطبيق الآخر يسمح بالتصوير؛ لا يمكن لـ Nyx تعطيل التصوير عن التطبيق الآخر أو منع كاميرا خارجية أو تجاوزات الأجهزة المعدّلة.

## هوية المنتج: Messenger + Parental Control

Nyx منتج بمسارين مستقلين داخل تطبيق واحد: مراسلة يومية للجمهور العام، وأدوات إشراف أسري للآباء والأوصياء والحسابات المرتبطة. استخدام المراسلة لا يتطلب تفعيل الإشراف الأسري. راجع `docs/09-product-positioning.md`.

## الميزات الجماعية والوسائط والإدارة

تمت إضافة أساس المجموعات وإدارة الأعضاء والرسائل والمرفقات والبلاغات ولوحة Admin/Super Admin وFCM. راجع `docs/06-major-features-implementation.md` لإعداد Cloudflare R2 وFirebase. الإشراف الأبوي يبقى مقفولًا حتى اعتماد الفريق القانوني.

## بدء المحادثة

1. أنشئ حسابًا من ملفك الشخصي أو سجّل الدخول.
2. افتح الدردشات واضغط زر (+)، ثم أدخل اسم المستخدم للطرف الآخر وأرسل طلب المحادثة.
3. بعد قبول الطرف الآخر للطلب، افتح المحادثة وابدأ المراسلة.

عنوان الخدمة وإعدادات الاتصال داخلية ولا تحتاج إلى إدخالها أو تعديلها من واجهة المستخدم.

## التصميم الجديد

- التصميم القابل للتحرير: Figma، موثق في `docs/13-mobile-redesign-and-navigation.md`.
- العرض البصري: Canva، في المستند نفسه.
- التنقل الأساسي: الدردشات (وفيها Stories)، المجموعات، الإعدادات.
- قائمة المجموعة تفتح من الضغط المطوّل أو ⋮، وتتضمن التثبيت والمفضلة وVIP والكتم المؤقت/الدائم والإبلاغ.

## ملاحظات

- لم يتم إجراء اختبار قبول على هاتف حقيقي أو اختبار جهازين فعليًا بعد. نجاح CI وبناء APK لا يغني عن تجربة التسجيل والمراسلة والمجموعات على أجهزة فعلية.
- الإصدارات (Kotlin 2.4.20 / AGP 9.3.2 / Compose BOM 2026.09.00) اتأكدت يوم 2026-11-01؛ مكتبات androidx الصغيرة متثبّتة على إصدارات معروفة وتتحدّث لاحقًا.

## Major features and current verification

- Current feature coverage: `docs/04-feature-coverage.md`
- Security, Super Admin and Admin decisions: `docs/05-security-and-admin-decisions.md`
- Implemented large features and required external setup: `docs/06-major-features-implementation.md`
- Local verification, deployment setup and acceptance tests: `docs/07-qa-and-handoff.md`

The Worker is deployed at `https://nyx-server.nyxapp.workers.dev` and is bound to the dedicated Nyx D1 database. All nine D1 migrations are applied. R2 media storage and Firebase/FCM remain unconfigured, so attachment uploads and real push delivery are not active. Basic Family linking is enabled; live camera/microphone remains disabled until TURN credentials, the free-tier usage guard and device-consent tests are complete. Device-to-device acceptance testing is still required.


## Parental live camera/microphone (disabled pending legal approval)

See [`docs/08-parental-live-media.md` و`docs/09-product-positioning.md`](docs/08-parental-live-media.md). Family linking is enabled on the current Worker, but live camera/microphone remains disabled (`PARENTAL_LIVE_MEDIA_ENABLED=false`) until Cloudflare TURN keys and monthly usage analytics are configured and verified. The live flow still requires acceptance on the child's own device, Android runtime permissions, and explicit foreground start; there is no remote or hidden sensor activation. TURN usage stops at the 850 GB safety threshold, with 15-minute credentials renewed every 5 minutes during an active session.


## تحديث جلسة الإشراف المباشر

لا يوجد حد زمني ثابت لجلسة الكاميرا/المايك. يستمر الاتصال ما دام الطرفان متصلين؛ لكل طرف heartbeat مستقل، وتنتهي الجلسة بعد 90 ثانية من توقف أحدهما عن الاتصال. لا يرسم Nyx مؤشر بث إضافيًا داخل الواجهة ويعتمد على مؤشرات الخصوصية الأصلية في Android 12+؛ لا تتاح جلسات البث على إصدارات Android الأقدم. يظل طلب القاصر وأذونات Android شرطين إلزاميين، وتظل الميزة مقفولة على Worker حتى اعتماد الفريق القانوني وإعداد TURN.

## Firebase / FCM setup

لإعداد الإشعارات خطوة بخطوة من الهاتف، افتح `docs/12-firebase-setup-ar.md`. لا يلزم رفع `google-services.json` للمستودع في تصميم Nyx الحالي؛ استخرج منه أربعة معرفات غير سرية نسبيًا وضعها في GitHub Actions Secrets، وضع مفتاح حساب الخدمة منفصلًا كسرّ للخادم فقط.


## Sticker & Emoji picker

- The built-in picker is offline-first and contains more than 180 sticker-style emoji entries plus a separate Unicode emoji grid.
- Categories include reactions, animals, pets, love, food, celebrations, nature, travel, sports, technology, study/work, games and symbols.
- Search works over Arabic labels, category names, English keywords and IDs. Favorites and recent selections are saved locally per Nyx account.
- The original sticker message IDs remain supported so previously sent stickers continue to render.
- Stipop remains an optional future provider: its Android SDK currently requires a Stipop dashboard app, a downloaded `Stipop.json`, and its own Activity/Fragment picker integration. It is not enabled by default or bundled into this offline build; this avoids a mandatory third-party key and an incompatible UI dependency. See the official [Android integration guide](https://docs.stipop.io/en/sdk/android/get-started/before-you-begin).


## OpenMoji sticker library

Nyx includes 87 illustrated OpenMoji 17.0 stickers across five categories, alongside the existing local sticker packs and the separate Unicode emoji picker. Images are fetched lazily from the pinned official OpenMoji 17.0.0 asset path, cached on-device and replaced by their Unicode fallback when offline or unavailable. Chat messages synchronize only the compact catalog ID, never image bytes. The picker displays attribution and the CC BY-SA 4.0 license; see `docs/15-openmoji-sticker-library.md`.

Image requests contact GitHub's raw content host, which can see the device IP and request metadata for requested image files. Nyx does not send message text, account identity, recipient, or location with these requests.
